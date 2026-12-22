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
  const mails = []; let clock = 0;
  const cfg = { secret: "s".repeat(32), invited: ["me@example.com", "pal@example.com"], google: { clientId: "g-id" }, microsoft: { clientId: "m-id" }, email: { resendKey: "x", from: "x" }, dataDir: fs.mkdtempSync(path.join(os.tmpdir(), "oz-")), ...extra };
  const s = createServer(cfg, { fetchJson: async () => jwks, sendMail: async (_, to, code) => { mails.push({ to, code }); }, now: () => Date.now() + clock });
  await new Promise((r) => s.listen(0, "127.0.0.1", r));
  t.after(() => s.close());
  const call = async (method, url, body, token) => {
    const r = await fetch(`http://127.0.0.1:${s.address().port}${url}`, { method, headers: token ? { authorization: "Bearer " + token } : {}, body: body && (typeof body === "string" ? body : JSON.stringify(body)) });
    return { status: r.status, ...(await r.json()) };
  };
  return { call, mails, skip: (ms) => { clock += ms; } };
}

test("Google and Microsoft sign-in work and share one account", async (t) => {
  const { call } = await start(t);
  const g = await call("POST", "/auth/google", { idToken: idToken(google()) });
  const m = await call("POST", "/auth/microsoft", { idToken: idToken(microsoft()) });
  assert.equal(g.status, 200); assert.equal(m.status, 200);
  assert.equal((await call("PUT", "/sync", { version: 1, data: { dns: "quad9" } }, g.token)).status, 200);
  assert.deepEqual((await call("GET", "/sync", null, m.token)).data, { dns: "quad9" });
});

test("forged or wrong identity tokens are refused", async (t) => {
  const { call } = await start(t);
  const other = crypto.generateKeyPairSync("rsa", { modulusLength: 2048 }).privateKey;
  const cases = [
    ["google", idToken(google(), { key: other })], ["google", idToken(google(), { alg: "none" })],
    ["google", idToken(google({ aud: "another-app" }))], ["google", idToken(google({ email_verified: false }))],
    ["google", idToken(google({ exp: 1 }))], ["google", idToken(microsoft({ aud: "g-id" }))],
    ["microsoft", idToken(microsoft({ tid: "evil-tenant" }))], ["microsoft", idToken(microsoft({ iss: "https://login.microsoftonline.com/evil/v2.0" }))],
    ["google", "junk"], ["google", undefined],
  ];
  for (const [p, tok] of cases) assert.equal((await call("POST", "/auth/" + p, { idToken: tok })).status, 401);
  assert.equal((await call("POST", "/auth/google", { idToken: idToken(google({ email: "stranger@example.com" })) })).status, 403);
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
  const { call } = await start(t);
  const me = (await call("POST", "/auth/google", { idToken: idToken(google()) })).token;
  const pal = (await call("POST", "/auth/google", { idToken: idToken(google({ email: "pal@example.com" })) })).token;
  await call("PUT", "/sync", { version: 5, data: "new" }, me);
  assert.equal((await call("PUT", "/sync", { version: 5, data: "old" }, me)).status, 409);
  assert.equal((await call("GET", "/sync", null, pal)).data, null);
  await call("DELETE", "/sync", null, me);
  assert.equal((await call("GET", "/sync", null, me)).version, 0);
});

test("sessions: no token, edited token, expired token, removed person", async (t) => {
  const { call, skip } = await start(t);
  const tok = (await call("POST", "/auth/google", { idToken: idToken(google()) })).token;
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
  assert.equal((await call("POST", "/auth/google", "{oops")).status, 400);
  assert.equal((await call("POST", "/auth/google", "null")).status, 400);
  assert.equal((await call("GET", "/../config.json")).status, 404);
  let last; for (let i = 0; i < 125; i++) last = await call("GET", "/health");
  assert.equal(last.status, 429);
});
