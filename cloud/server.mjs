// Home Cloud: a small sync server you run on your own PC, for Ozvia and Cutvia. No dependencies, Node 22+.
// It stores Ozvia settings and Cutvia project files (edits, not media). It never carries anyone's internet traffic.
import http from "node:http";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import crypto from "node:crypto";
import { fileURLToPath } from "node:url";

const MAX_BODY = 128 * 1024;
// One saved copy per app and person. back() is where a finished browser sign-in returns to.
const APPS = {
  ozvia: { title: "Ozvia", maxSync: MAX_BODY, back: () => "ozvia://login" },
  "cutvia-mobile": { title: "Cutvia", maxSync: 4 * 1024 * 1024, back: () => "cutvia://login" },
  // A desktop app listens on its own PC during sign-in. Only these ports are ever used.
  "cutvia-studio": { title: "Cutvia", maxSync: 4 * 1024 * 1024, ports: ["53682", "53683", "53684"], back: (port) => `http://127.0.0.1:${port}/callback` },
};
const appOf = (name) => { const id = name ?? "ozvia"; if (!Object.hasOwn(APPS, id)) throw new HttpError(400, "Unknown app"); return id; };
const TOKEN_DAYS = 30;
const CODE_MINUTES = 10;
// Only personal Microsoft accounts: in work/school tenants an admin can put any address in "email".
const MS_CONSUMERS = "9188040d-6c67-4c5b-b112-36a304b66dad";
const CODE_RE = /^[A-Za-z0-9_-]{43}$/;
const PROVIDERS = {
  google: { authorize: "https://accounts.google.com/o/oauth2/v2/auth", token: "https://oauth2.googleapis.com/token", jwks: "https://www.googleapis.com/oauth2/v3/certs", iss: ["https://accounts.google.com", "accounts.google.com"] },
  microsoft: { authorize: "https://login.microsoftonline.com/consumers/oauth2/v2.0/authorize", token: "https://login.microsoftonline.com/consumers/oauth2/v2.0/token", jwks: `https://login.microsoftonline.com/${MS_CONSUMERS}/discovery/v2.0/keys`, iss: [`https://login.microsoftonline.com/${MS_CONSUMERS}/v2.0`] },
};

class HttpError extends Error { constructor(status, message) { super(message); this.status = status; } }
const sha = (s) => crypto.createHash("sha256").update(s).digest("hex");
const same = (a, b) => { const x = Buffer.from(a), y = Buffer.from(b); return x.length === y.length && crypto.timingSafeEqual(x, y); };
const cleanEmail = (e) => {
  const v = typeof e === "string" ? e.trim().toLowerCase() : "";
  if (v.length > 254 || !/^[^\s@<>"]+@[^\s@<>"]+\.[^\s@<>"]+$/.test(v)) throw new HttpError(400, "Enter a valid email");
  return v;
};

export function createServer(cfg, { fetchJson = defaultFetch, exchange = exchangeCode, sendMail = resendMail, now = Date.now } = {}) {
  if (!cfg.secret || cfg.secret.length < 32) throw new Error("config: secret must be at least 32 characters");
  const invited = new Set((cfg.invited ?? []).map((e) => e.trim().toLowerCase()));
  const dir = path.resolve(cfg.dataDir ?? "data");
  fs.mkdirSync(dir, { recursive: true });
  const codes = new Map(), logins = new Map(), hits = new Map(), keys = new Map();
  const mac = (s) => crypto.createHmac("sha256", cfg.secret).update(s).digest("base64url");
  const fileOf = (email, app) => path.join(dir, sha(email) + (app === "ozvia" ? "" : "." + app) + ".json");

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

  const ready = (p) => Boolean(cfg.publicUrl && cfg[p]?.clientId && cfg[p]?.clientSecret);
  const callbackUrl = (p) => `${cfg.publicUrl.replace(/\/+$/, "")}/auth/${p}/callback`;

  // The browser part of sign-in. [challenge] is a hash of a secret only the app that started it knows,
  // so another app that catches the ozvia:// link can't use the code in it.
  function startLogin(name, query) {
    if (!ready(name)) throw new HttpError(404, "This sign-in is not set up");
    const challenge = query.get("challenge") ?? "";
    if (!CODE_RE.test(challenge)) throw new HttpError(400, "Open this from the app");
    const app = appOf(query.get("app") ?? undefined), port = query.get("port") ?? undefined;
    if (APPS[app].ports ? !APPS[app].ports.includes(port) : port !== undefined) throw new HttpError(400, "Open this from the app");
    const nonce = crypto.randomBytes(16).toString("base64url");
    const body = Buffer.from(JSON.stringify({ name, app, port, challenge, nonce, exp: now() + CODE_MINUTES * 60_000 })).toString("base64url");
    const q = new URLSearchParams({ client_id: cfg[name].clientId, redirect_uri: callbackUrl(name), response_type: "code", scope: "openid email", state: body + "." + mac("state:" + body), nonce, prompt: "select_account" });
    return { redirect: `${PROVIDERS[name].authorize}?${q}` };
  }

  async function finishLogin(name, query) {
    if (!ready(name)) throw new HttpError(404, "This sign-in is not set up");
    const [body, sig] = (query.get("state") ?? "").split(".");
    if (!body || !sig || !same(sig, mac("state:" + body))) throw new HttpError(400, "Start again from the app");
    const st = JSON.parse(Buffer.from(body, "base64url"));
    if (st.name !== name || st.exp < now()) throw new HttpError(400, "This took too long. Start again from the app");
    const back = (q) => ({ redirect: APPS[appOf(st.app)].back(st.port) + "?" + new URLSearchParams(q) });
    if (!query.get("code")) return back({ error: "Sign-in was cancelled" });
    try {
      const t = await exchange(PROVIDERS[name].token, { client_id: cfg[name].clientId, client_secret: cfg[name].clientSecret, code: query.get("code"), redirect_uri: callbackUrl(name), grant_type: "authorization_code" });
      const session = issue(await verifyIdToken(name, t.id_token, st.nonce));
      for (const [k, v] of logins) if (v.until < now()) logins.delete(k);
      const code = crypto.randomBytes(32).toString("base64url");
      logins.set(code, { session, challenge: st.challenge, until: now() + 2 * 60_000 });
      return back({ code });
    } catch (e) {
      if (!(e instanceof HttpError)) console.error("Sign-in failed:", e.message);
      return back({ error: e instanceof HttpError ? e.message : "Sign-in failed. Try again." });
    }
  }

  async function verifyIdToken(name, idToken, nonce) {
    const audience = cfg[name].clientId;
    const bad = new HttpError(401, "Sign-in could not be verified");
    const parts = typeof idToken === "string" ? idToken.split(".") : [];
    if (parts.length !== 3) throw bad;
    let head, c;
    try { [head, c] = parts.slice(0, 2).map((p) => JSON.parse(Buffer.from(p, "base64url"))); } catch { throw bad; }
    if (head.alg !== "RS256") throw bad;
    const ok = crypto.verify("RSA-SHA256", Buffer.from(parts[0] + "." + parts[1]), await signingKey(name, head.kid), Buffer.from(parts[2], "base64url"));
    const t = now() / 1000;
    if (!ok || c.aud !== audience || c.nonce !== nonce || !PROVIDERS[name].iss.includes(c.iss) || !(c.exp > t) || !(c.iat <= t + 300)) throw bad;
    if (name === "google" && c.email_verified !== true) throw bad;
    if (name === "microsoft" && c.tid !== MS_CONSUMERS) throw bad;
    return cleanEmail(c.email);
  }

  const routes = {
    "GET /health": () => ({ ok: true, name: cfg.name || os.hostname(), apps: Object.keys(APPS), signIn: [...["google", "microsoft"].filter(ready), ...(cfg.email?.resendKey ? ["email"] : [])] }),

    "GET /auth/google/start": (_, __, q) => startLogin("google", q),
    "GET /auth/google/callback": (_, __, q) => finishLogin("google", q),
    "GET /auth/microsoft/start": (_, __, q) => startLogin("microsoft", q),
    "GET /auth/microsoft/callback": (_, __, q) => finishLogin("microsoft", q),

    "POST /auth/app": (_, b) => {
      const l = logins.get(b.code);
      logins.delete(b.code); // one try only
      const ok = l && l.until >= now() && typeof b.verifier === "string" && same(l.challenge, crypto.createHash("sha256").update(b.verifier).digest("base64url"));
      if (!ok) throw new HttpError(401, "Sign-in expired. Try again.");
      return l.session;
    },

    "POST /auth/email/start": async (_, b) => {
      if (!cfg.email?.resendKey) throw new HttpError(404, "This sign-in is not set up");
      const email = cleanEmail(b.email), app = appOf(b.app);
      limit("mail:" + email, 3, 15 * 60_000);
      if (invited.has(email)) {
        const code = String(crypto.randomInt(1e6)).padStart(6, "0");
        codes.set(email, { hash: mac("code:" + email + code), until: now() + CODE_MINUTES * 60_000, tries: 0 });
        sendMail(cfg, email, code, APPS[app].title).catch((e) => console.error("Email failed:", e.message));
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

    "GET /sync": (req, _, q) => {
      const f = fileOf(user(req), appOf(q.get("app") ?? undefined));
      return fs.existsSync(f) ? JSON.parse(fs.readFileSync(f, "utf8")) : { version: 0, data: null };
    },

    // The phone writes to every PC that is on, and reads the highest version. An old copy can never win.
    "PUT /sync": (req, b, q) => {
      const f = fileOf(user(req), appOf(q.get("app") ?? undefined));
      if (!Number.isSafeInteger(b.version) || b.version < 1 || b.data === undefined) throw new HttpError(400, "Bad data");
      const old = fs.existsSync(f) ? JSON.parse(fs.readFileSync(f, "utf8")).version : 0;
      if (b.version <= old) throw new HttpError(409, "A newer copy is already saved");
      fs.writeFileSync(f + ".tmp", JSON.stringify({ version: b.version, data: b.data }), { mode: 0o600 });
      fs.renameSync(f + ".tmp", f);
      return { version: b.version };
    },

    "DELETE /sync": (req, _, q) => { fs.rmSync(fileOf(user(req), appOf(q.get("app") ?? undefined)), { force: true }); return { ok: true }; },
  };

  return http.createServer(async (req, res) => {
    const reply = (status, body) => {
      res.writeHead(status, { "content-type": "application/json", "cache-control": "no-store", "x-content-type-options": "nosniff", ...(req.complete ? {} : { connection: "close" }) });
      res.end(JSON.stringify(body));
    };
    try {
      // The tunnel writes the last address itself. Anything before it comes from the visitor and can be faked.
      const ip = (cfg.behindTunnel && req.headers["x-forwarded-for"]?.split(",").at(-1).trim()) || req.socket.remoteAddress;
      limit("ip:" + ip, 120, 60_000);
      const [urlPath, search = ""] = req.url.split("?");
      const route = Object.hasOwn(routes, req.method + " " + urlPath) && routes[req.method + " " + urlPath];
      if (!route) throw new HttpError(404, "Not found");
      let body = {};
      if (req.method === "POST" || req.method === "PUT") {
        const chunks = []; let size = 0, max = MAX_BODY;
        // Bigger bodies only for signed-in people, checked before anything is read.
        if (urlPath === "/sync") { user(req); max = APPS[appOf(new URLSearchParams(search).get("app") ?? undefined)].maxSync; }
        for await (const c of req) { if ((size += c.length) > max) throw new HttpError(413, "Too big"); chunks.push(c); }
        try { body = JSON.parse(Buffer.concat(chunks)); } catch { throw new HttpError(400, "Bad JSON"); }
        if (!body || typeof body !== "object" || Array.isArray(body)) throw new HttpError(400, "Bad JSON");
      }
      const out = await route(req, body, new URLSearchParams(search));
      if (out.redirect) { res.writeHead(302, { location: out.redirect, "cache-control": "no-store", "referrer-policy": "no-referrer" }); res.end(); return; }
      reply(200, out);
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

async function exchangeCode(url, form) {
  const r = await fetch(url, { method: "POST", body: new URLSearchParams(form), signal: AbortSignal.timeout(8000) });
  if (!r.ok) throw new Error("token endpoint answered " + r.status);
  return r.json();
}

async function resendMail(cfg, to, code, title) {
  const r = await fetch("https://api.resend.com/emails", {
    method: "POST", signal: AbortSignal.timeout(8000),
    headers: { authorization: `Bearer ${cfg.email.resendKey}`, "content-type": "application/json" },
    body: JSON.stringify({ from: cfg.email.from, to, subject: `${code} is your ${title} code`, text: `Your ${title} code is ${code}. It works for ${CODE_MINUTES} minutes.\n\nIf you didn't ask for it, ignore this email.` }),
  });
  if (!r.ok) throw new Error("Resend answered " + r.status);
}

if (process.argv[1] && path.resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  const file = path.join(path.dirname(fileURLToPath(import.meta.url)), "config.json");
  if (!fs.existsSync(file)) {
    fs.writeFileSync(file, JSON.stringify({
      port: 8787, behindTunnel: true, secret: crypto.randomBytes(32).toString("hex"),
      publicUrl: "https://your-tunnel-address", invited: ["you@example.com"],
      google: { clientId: "", clientSecret: "" }, microsoft: { clientId: "", clientSecret: "" },
      email: { resendKey: "", from: "Home Cloud <login@yourdomain.com>" },
    }, null, 2), { mode: 0o600 });
    console.log("Made config.json. Fill it in, then start me again. Use the same file on your second PC.");
  } else {
    // Exit code 3 tells start.bat that trying again would not help.
    const stop = (why) => { console.log(why); process.exit(3); };
    let cfg;
    try { cfg = JSON.parse(fs.readFileSync(file, "utf8").replace(/^\uFEFF/, "")); } catch (e) { stop("config.json has a mistake, often a missing quote or comma: " + e.message.split("\n")[0].replace(/"[^"]*"\.{0,3}/g, "...")); }
    cfg.dataDir ??= path.join(path.dirname(file), "data");
    // Local only on purpose: the tunnel is the way in, so no router port has to be opened.
    createServer(cfg).on("error", (e) => {
      if (e.code === "EADDRINUSE") stop("Home Cloud is already running in another window.");
      throw e;
    }).listen(cfg.port ?? 8787, "127.0.0.1", () => console.log(`Home Cloud is on: ${cfg.name || os.hostname()} at http://127.0.0.1:${cfg.port ?? 8787}`));
  }
}
