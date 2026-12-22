// Ozvia Cloud: a small sync server you run on your own PC. No dependencies, Node 22+.
// It stores app settings only. It never carries or sees anyone's internet traffic.
import http from "node:http";
import fs from "node:fs";
import path from "node:path";
import crypto from "node:crypto";
import { fileURLToPath } from "node:url";

const MAX_BODY = 128 * 1024;
const TOKEN_DAYS = 30;
const CODE_MINUTES = 10;
// Only personal Microsoft accounts: in work/school tenants an admin can put any address in "email".
const MS_CONSUMERS = "9188040d-6c67-4c5b-b112-36a304b66dad";
const PROVIDERS = {
  google: { jwks: "https://www.googleapis.com/oauth2/v3/certs", iss: ["https://accounts.google.com", "accounts.google.com"] },
  microsoft: { jwks: `https://login.microsoftonline.com/${MS_CONSUMERS}/discovery/v2.0/keys`, iss: [`https://login.microsoftonline.com/${MS_CONSUMERS}/v2.0`] },
};

class HttpError extends Error { constructor(status, message) { super(message); this.status = status; } }
const sha = (s) => crypto.createHash("sha256").update(s).digest("hex");
const same = (a, b) => { const x = Buffer.from(a), y = Buffer.from(b); return x.length === y.length && crypto.timingSafeEqual(x, y); };
const cleanEmail = (e) => {
  const v = typeof e === "string" ? e.trim().toLowerCase() : "";
  if (v.length > 254 || !/^[^\s@<>"]+@[^\s@<>"]+\.[^\s@<>"]+$/.test(v)) throw new HttpError(400, "Enter a valid email");
  return v;
};

export function createServer(cfg, { fetchJson = defaultFetch, sendMail = resendMail, now = Date.now } = {}) {
  if (!cfg.secret || cfg.secret.length < 32) throw new Error("config: secret must be at least 32 characters");
  const invited = new Set((cfg.invited ?? []).map((e) => e.trim().toLowerCase()));
  const dir = path.resolve(cfg.dataDir ?? "data");
  fs.mkdirSync(dir, { recursive: true });
  const codes = new Map(), hits = new Map(), keys = new Map();
  const mac = (s) => crypto.createHmac("sha256", cfg.secret).update(s).digest("base64url");
  const fileOf = (email) => path.join(dir, sha(email) + ".json");

  function limit(key, max, ms) {
    const t = now();
    if (hits.size > 10_000) for (const [k, h] of hits) if (h.until < t) hits.delete(k);
    const h = hits.get(key);
    if (!h || h.until < t) { hits.set(key, { n: 1, until: t + ms }); return; }
    if (++h.n > max) throw new HttpError(429, "Too many tries. Wait a bit.");
  }

  function issue(email) {
    if (!invited.has(email)) throw new HttpError(403, "This cloud is invite only");
    const body = Buffer.from(JSON.stringify({ email, exp: now() + TOKEN_DAYS * 864e5 })).toString("base64url");
    return { token: body + "." + mac("session:" + body), email };
  }

  function user(req) {
    const [body, sig] = (req.headers.authorization ?? "").replace(/^Bearer /, "").split(".");
    if (!body || !sig || !same(sig, mac("session:" + body))) throw new HttpError(401, "Sign in again");
    const t = JSON.parse(Buffer.from(body, "base64url"));
    // The invite list is checked on every request, so removing someone locks them out at once.
    if (t.exp < now() || !invited.has(t.email)) throw new HttpError(401, "Sign in again");
    return t.email;
  }

  async function signingKey(name, kid) {
    let k = keys.get(name);
    if (!k || k.until < now() || (!k.list.some((x) => x.kid === kid) && k.at < now() - 60_000)) {
      k = { list: (await fetchJson(PROVIDERS[name].jwks)).keys ?? [], at: now(), until: now() + 36e5 };
      keys.set(name, k);
    }
    const jwk = k.list.find((x) => x.kid === kid && x.kty === "RSA");
    if (!jwk) throw new HttpError(401, "Unknown sign-in key");
    return crypto.createPublicKey({ key: jwk, format: "jwk" });
  }

  async function verifyIdToken(name, idToken) {
    const audience = cfg[name]?.clientId;
    if (!audience) throw new HttpError(404, "This sign-in is not set up");
    const bad = new HttpError(401, "Sign-in could not be verified");
    const parts = typeof idToken === "string" ? idToken.split(".") : [];
    if (parts.length !== 3) throw bad;
    let head, c;
    try { [head, c] = parts.slice(0, 2).map((p) => JSON.parse(Buffer.from(p, "base64url"))); } catch { throw bad; }
    if (head.alg !== "RS256") throw bad;
    const ok = crypto.verify("RSA-SHA256", Buffer.from(parts[0] + "." + parts[1]), await signingKey(name, head.kid), Buffer.from(parts[2], "base64url"));
    const t = now() / 1000;
    if (!ok || c.aud !== audience || !PROVIDERS[name].iss.includes(c.iss) || !(c.exp > t) || !(c.iat <= t + 300)) throw bad;
    if (name === "google" && c.email_verified !== true) throw bad;
    if (name === "microsoft" && c.tid !== MS_CONSUMERS) throw bad;
    return cleanEmail(c.email);
  }

  const routes = {
    "GET /health": () => ({ ok: true, name: cfg.name ?? "Ozvia Cloud", signIn: [...["google", "microsoft"].filter((p) => cfg[p]?.clientId), ...(cfg.email?.resendKey ? ["email"] : [])] }),

    "POST /auth/google": async (_, b) => issue(await verifyIdToken("google", b.idToken)),
    "POST /auth/microsoft": async (_, b) => issue(await verifyIdToken("microsoft", b.idToken)),

    "POST /auth/email/start": async (_, b) => {
      if (!cfg.email?.resendKey) throw new HttpError(404, "This sign-in is not set up");
      const email = cleanEmail(b.email);
      limit("mail:" + email, 3, 15 * 60_000);
      if (invited.has(email)) {
        const code = String(crypto.randomInt(1e6)).padStart(6, "0");
        codes.set(email, { hash: mac("code:" + email + code), until: now() + CODE_MINUTES * 60_000, tries: 0 });
        sendMail(cfg, email, code).catch((e) => console.error("Email failed:", e.message));
      }
      return { ok: true }; // Same answer either way, so nobody can find out who is invited.
    },

    "POST /auth/email/verify": (_, b) => {
      const email = cleanEmail(b.email), c = codes.get(email);
      const bad = new HttpError(401, "Wrong or expired code");
      if (!c || c.until < now() || ++c.tries > 5) { codes.delete(email); throw bad; }
      if (!same(c.hash, mac("code:" + email + String(b.code)))) throw bad;
      codes.delete(email);
      return issue(email);
    },

    "GET /sync": (req) => {
      const f = fileOf(user(req));
      return fs.existsSync(f) ? JSON.parse(fs.readFileSync(f, "utf8")) : { version: 0, data: null };
    },

    // The phone writes to every PC that is on, and reads the highest version. An old copy can never win.
    "PUT /sync": (req, b) => {
      const f = fileOf(user(req));
      if (!Number.isSafeInteger(b.version) || b.version < 1 || b.data === undefined) throw new HttpError(400, "Bad data");
      const old = fs.existsSync(f) ? JSON.parse(fs.readFileSync(f, "utf8")).version : 0;
      if (b.version <= old) throw new HttpError(409, "A newer copy is already saved");
      fs.writeFileSync(f + ".tmp", JSON.stringify({ version: b.version, data: b.data }), { mode: 0o600 });
      fs.renameSync(f + ".tmp", f);
      return { version: b.version };
    },

    "DELETE /sync": (req) => { fs.rmSync(fileOf(user(req)), { force: true }); return { ok: true }; },
  };

  return http.createServer(async (req, res) => {
    const reply = (status, body) => {
      res.writeHead(status, { "content-type": "application/json", "cache-control": "no-store", "x-content-type-options": "nosniff" });
      res.end(JSON.stringify(body));
    };
    try {
      const ip = (cfg.behindTunnel && req.headers["cf-connecting-ip"]) || req.socket.remoteAddress;
      limit("ip:" + ip, 120, 60_000);
      const route = routes[req.method + " " + req.url.split("?")[0]];
      if (!route) throw new HttpError(404, "Not found");
      let body = {};
      if (req.method === "POST" || req.method === "PUT") {
        const chunks = []; let size = 0;
        for await (const c of req) { if ((size += c.length) > MAX_BODY) throw new HttpError(413, "Too big"); chunks.push(c); }
        try { body = JSON.parse(Buffer.concat(chunks)); } catch { throw new HttpError(400, "Bad JSON"); }
        if (!body || typeof body !== "object" || Array.isArray(body)) throw new HttpError(400, "Bad JSON");
      }
      reply(200, await route(req, body));
    } catch (e) {
      if (!(e instanceof HttpError)) console.error(e);
      reply(e.status ?? 500, { error: e instanceof HttpError ? e.message : "Something went wrong" });
    }
  });
}

async function defaultFetch(url) {
  const r = await fetch(url, { signal: AbortSignal.timeout(8000) });
  if (!r.ok) throw new Error(`${url}: ${r.status}`);
  return r.json();
}

async function resendMail(cfg, to, code) {
  const r = await fetch("https://api.resend.com/emails", {
    method: "POST", signal: AbortSignal.timeout(8000),
    headers: { authorization: `Bearer ${cfg.email.resendKey}`, "content-type": "application/json" },
    body: JSON.stringify({ from: cfg.email.from, to, subject: `${code} is your Ozvia code`, text: `Your Ozvia code is ${code}. It works for ${CODE_MINUTES} minutes.\n\nIf you didn't ask for it, ignore this email.` }),
  });
  if (!r.ok) throw new Error("Resend answered " + r.status);
}

if (process.argv[1] && path.resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  const file = path.join(path.dirname(fileURLToPath(import.meta.url)), "config.json");
  if (!fs.existsSync(file)) {
    fs.writeFileSync(file, JSON.stringify({
      name: "Ozvia Cloud", port: 8787, behindTunnel: true, secret: crypto.randomBytes(32).toString("hex"),
      invited: ["you@example.com"], google: { clientId: "" }, microsoft: { clientId: "" },
      email: { resendKey: "", from: "Ozvia <login@yourdomain.com>" },
    }, null, 2), { mode: 0o600 });
    console.log("Made config.json. Fill it in, then start me again. Use the same file on your second PC.");
  } else {
    const cfg = JSON.parse(fs.readFileSync(file, "utf8"));
    cfg.dataDir ??= path.join(path.dirname(file), "data");
    // Local only on purpose: the tunnel is the way in, so no router port has to be opened.
    createServer(cfg).listen(cfg.port ?? 8787, "127.0.0.1", () => console.log(`${cfg.name} is on at http://127.0.0.1:${cfg.port ?? 8787}`));
  }
}
