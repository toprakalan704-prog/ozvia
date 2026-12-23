import test from "node:test";
import assert from "node:assert/strict";
import crypto from "node:crypto";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { createServer } from "./server.mjs";

const { publicKey, privateKey } = crypto.generateKeyPairSync("rsa", { modulusLength: 2048 });
const jwks = { keys: [{ ...publicKey.export({ format: "jwk" }), kid: "k1" }] };
const MS = "9188040d-6c67-4c5b-b112-36a304b66dad";
const b64 = (o) => Buffer.from(JSON.stringify(o)).toString("base64url");
function idToken(claims, { key = privateKey, alg = "RS256" } = {}) {
  const t = Math.floor(Date.now() / 1000);
  const s = b64({ alg, kid: "k1" }) + "." + b64({ iat: t, exp: t + 600, ...claims });
  return s + "." + (alg === "none" ? "" : crypto.sign("RSA-SHA256", Buffer.from(s), key).toString("base64url"));
}
const google = (x = {}) => ({ iss: "https://accounts.google.com", aud: "g-id", email: "Me@Example.com", email_verified: true, ...x });
const microsoft = (x = {}) => ({ iss: `https://login.microsoftonline.com/${MS}/v2.0`, aud: "m-id", tid: MS, email: "me@example.com", ...x });

async function start(t, extra = {}) {
  const mails = []; let clock = 0, idt;
  const cfg = { secret: "s".repeat(32), invited: ["me@example.com", "pal@example.com"], publicUrl: "https://home.example/", google: { clientId: "g-id", clientSecret: "x" }, microsoft: { clientId: "m-id", clientSecret: "x" }, email: { resendKey: "x", from: "x" }, dataDir: fs.mkdtempSync(path.join(os.tmpdir(), "oz-")), ...extra };
  const s = createServer(cfg, { fetchJson: async () => jwks, exchange: async () => ({ id_token: idt }), sendMail: async (_, to, code) => { mails.push({ to, code }); }, now: () => Date.now() + clock });
  await new Promise((r) => s.listen(0, "127.0.0.1", r));
  t.after(() => s.close());
  const call = async (method, url, body, token) => {
    const r = await fetch(`http://127.0.0.1:${s.address().port}${url}`, { method, headers: token ? { authorization: "Bearer " + token } : {}, body: body && (typeof body === "string" ? body : JSON.stringify(body)) });
    return { status: r.status, ...(await r.json()) };
  };
  const get = (url) => fetch(`http://127.0.0.1:${s.address().port}${url}`, { redirect: "manual" });
  const verifier = "v".repeat(43), challenge = crypto.createHash("sha256").update(verifier).digest("base64url");
  // Plays the browser: start -> provider -> callback -> back to the app.
  const browser = async (p, make) => {
    const go = new URL((await get(`/auth/${p}/start?challenge=${challenge}`)).headers.get("location"));
    idt = make(go.searchParams.get("nonce"));
    const r = await get(`/auth/${p}/callback?code=abc&state=${encodeURIComponent(go.searchParams.get("state"))}`);
    return { go, back: new URL(r.headers.get("location")).searchParams };
  };
  const login = async (p, claims) => call("POST", "/auth/app", { code: (await browser(p, (nonce) => idToken({ nonce, ...claims }))).back.get("code"), verifier });
  return { url: `http://127.0.0.1:${s.address().port}`, call, get, browser, login, verifier, mails, skip: (ms) => { clock += ms; } };
}

test("Google and Microsoft sign-in work and share one account", async (t) => {
  const { call, login, browser } = await start(t);
  const g = await login("google", google()), m = await login("microsoft", microsoft());
  assert.equal(g.status, 200); assert.equal(m.status, 200);
  assert.equal((await call("PUT", "/sync", { version: 1, data: { dns: "quad9" } }, g.token)).status, 200);
  assert.deepEqual((await call("GET", "/sync", null, m.token)).data, { dns: "quad9" });
  const { go } = await browser("google", () => "x");
  assert.equal(go.origin, "https://accounts.google.com");
  assert.equal(go.searchParams.get("redirect_uri"), "https://home.example/auth/google/callback");
});

test("forged or wrong identity tokens are refused", async (t) => {
  const { browser } = await start(t);
  const other = crypto.generateKeyPairSync("rsa", { modulusLength: 2048 }).privateKey;
  const cases = [
    ["google", (nonce) => idToken(google({ nonce }), { key: other })], ["google", (nonce) => idToken(google({ nonce }), { alg: "none" })],
    ["google", (nonce) => idToken(google({ nonce, aud: "another-app" }))], ["google", (nonce) => idToken(google({ nonce, email_verified: false }))],
    ["google", (nonce) => idToken(google({ nonce, exp: 1 }))], ["google", (nonce) => idToken(microsoft({ nonce, aud: "g-id" }))],
    ["google", () => idToken(google({ nonce: "from-another-login" }))], ["google", () => idToken(google())],
    ["microsoft", (nonce) => idToken(microsoft({ nonce, tid: "evil-tenant" }))], ["microsoft", (nonce) => idToken(microsoft({ nonce, iss: "https://login.microsoftonline.com/evil/v2.0" }))],
    ["google", () => "junk"], ["google", () => undefined],
    ["google", (nonce) => idToken(google({ nonce, email: "stranger@example.com" }))],
  ];
  for (const [p, make] of cases) { const { back } = await browser(p, make); assert.equal(back.get("code"), null); assert.ok(back.get("error")); }
});

test("the login link only works once, in the app that started it", async (t) => {
  const { call, get, browser, verifier, skip } = await start(t);
  const code = async () => (await browser("google", (nonce) => idToken(google({ nonce })))).back.get("code");
  const use = (c, v = verifier) => call("POST", "/auth/app", { code: c, verifier: v });
  const stolen = await code();
  assert.equal((await use(stolen, "w".repeat(43))).status, 401);
  assert.equal((await use(stolen)).status, 401);
  const c = await code();
  assert.equal((await use(c)).status, 200); assert.equal((await use(c)).status, 401);
  const late = await code(); skip(3 * 60_000);
  assert.equal((await use(late)).status, 401);
  assert.equal((await get("/auth/google/start?challenge=short")).status, 400);
  assert.equal((await get("/auth/google/callback?code=a&state=forged.sig")).status, 400);
});

test("email codes: work once, expire, and lock after 5 wrong tries", async (t) => {
  const { call, mails, skip } = await start(t);
  const e = "me@example.com", go = (code) => call("POST", "/auth/email/verify", { email: e, code });
  await call("POST", "/auth/email/start", { email: e });
  assert.equal((await go(mails[0].code)).status, 200);
  assert.equal((await go(mails[0].code)).status, 401);
  await call("POST", "/auth/email/start", { email: e });
  const wrong = mails[1].code === "000000" ? "000001" : "000000";
  for (let i = 0; i < 5; i++) assert.equal((await go(wrong)).status, 401);
  assert.equal((await go(mails[1].code)).status, 401);
  await call("POST", "/auth/email/start", { email: e });
  skip(11 * 60_000);
  assert.equal((await go(mails[2].code)).status, 401);
});

test("strangers get no email and no hint", async (t) => {
  const { call, mails } = await start(t);
  const r = await call("POST", "/auth/email/start", { email: "stranger@example.com" });
  assert.deepEqual(r, { status: 200, ok: true }); assert.equal(mails.length, 0);
});

test("people only see their own data, and old copies never win", async (t) => {
  const { call, login } = await start(t);
  const me = (await login("google", google())).token;
  const pal = (await login("google", google({ email: "pal@example.com" }))).token;
  await call("PUT", "/sync", { version: 5, data: "new" }, me);
  assert.equal((await call("PUT", "/sync", { version: 5, data: "old" }, me)).status, 409);
  assert.equal((await call("GET", "/sync", null, pal)).data, null);
  await call("DELETE", "/sync", null, me);
  assert.equal((await call("GET", "/sync", null, me)).version, 0);
});

test("sessions: no token, edited token, expired token, removed person", async (t) => {
  const { call, login, skip } = await start(t);
  const tok = (await login("google", google())).token;
  const forged = b64({ email: "pal@example.com", exp: Date.now() + 1e9 }) + "." + tok.split(".")[1];
  for (const x of [undefined, "a.b", forged]) assert.equal((await call("GET", "/sync", null, x)).status, 401);
  const second = await start(t); // second PC, same secret
  assert.equal((await second.call("GET", "/sync", null, tok)).status, 200);
  const removed = await start(t, { invited: [] });
  assert.equal((await removed.call("GET", "/sync", null, tok)).status, 401);
  skip(31 * 864e5);
  assert.equal((await call("GET", "/sync", null, tok)).status, 401);
});

test("bad input and floods are handled", async (t) => {
  const { call } = await start(t);
  assert.equal((await call("POST", "/auth/app", "{oops")).status, 400);
  assert.equal((await call("POST", "/auth/app", "null")).status, 400);
  assert.equal((await call("GET", "/../config.json")).status, 404);
  let last; for (let i = 0; i < 125; i++) last = await call("GET", "/health");
  assert.equal(last.status, 429);
});

test("a visitor behind the tunnel can't dodge the limit with a fake address", async (t) => {
  const { url } = await start(t, { behindTunnel: true });
  const hit = async (real, i) => (await fetch(url + "/health", { headers: { "x-forwarded-for": `10.0.0.${i % 250}, ${real}`, "cf-connecting-ip": `10.1.0.${i % 250}` } })).status;
  let last; for (let i = 0; i < 121; i++) last = await hit("203.0.113.5", i);
  assert.equal(last, 429);
  assert.equal(await hit("203.0.113.6", 1), 200); // other people are not affected
});

test("each app has its own copy, its own way back and its own size limit", async (t) => {
  const { call, get, login, verifier } = await start(t);
  const { token } = await login("google", google());
  for (const [app, v] of [["", "settings"], ["?app=cutvia-mobile", "phone"], ["?app=cutvia-studio", "pc"]])
    assert.equal((await call("PUT", "/sync" + app, { version: 1, data: { v } }, token)).status, 200);
  assert.equal((await call("GET", "/sync", null, token)).data.v, "settings");
  assert.equal((await call("GET", "/sync?app=ozvia", null, token)).data.v, "settings");
  assert.equal((await call("GET", "/sync?app=cutvia-mobile", null, token)).data.v, "phone");
  assert.equal((await call("DELETE", "/sync?app=cutvia-mobile", null, token)).status, 200);
  assert.equal((await call("GET", "/sync?app=cutvia-studio", null, token)).data.v, "pc");
  for (const bad of ["other", "__proto__", "../x", ""]) assert.equal((await call("GET", "/sync?app=" + bad, null, token)).status, 400);

  const big = { version: 2, data: { v: "x".repeat(300_000) } };
  assert.equal((await call("PUT", "/sync?app=cutvia-studio", big, token)).status, 200);
  // Node may close the connection while the rest is still being sent, so a refusal can arrive as either.
  const refused = async (...a) => call(...a).then((r) => r.status, () => "closed");
  assert.ok([413, "closed"].includes(await refused("PUT", "/sync", big, token)));
  assert.ok([401, "closed"].includes(await refused("PUT", "/sync?app=cutvia-studio", big)));
  assert.equal((await call("GET", "/sync", null, token)).version, 1);
  assert.equal((await call("PUT", "/sync?app=cutvia-studio", { version: 3, data: {} })).status, 401);

  const c = "challenge=" + crypto.createHash("sha256").update(verifier).digest("base64url");
  const returnsTo = async (q) => {
    const go = await get(`/auth/google/start?${c}${q}`);
    if (go.status !== 302) return go.status;
    const state = new URL(go.headers.get("location")).searchParams.get("state");
    return (await get(`/auth/google/callback?error=x&state=${encodeURIComponent(state)}`)).headers.get("location").split("?")[0];
  };
  assert.equal(await returnsTo(""), "ozvia://login");
  assert.equal(await returnsTo("&app=cutvia-mobile"), "cutvia://login");
  assert.equal(await returnsTo("&app=cutvia-studio&port=53683"), "http://127.0.0.1:53683/callback");
  for (const bad of ["&app=cutvia-studio", "&app=cutvia-studio&port=80", "&app=cutvia-studio&port=1@evil.example", "&app=ozvia&port=53682", "&app=evil"])
    assert.equal(await returnsTo(bad), 400);
});
