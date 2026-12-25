import test from "node:test";
import assert from "node:assert/strict";
import fs from "node:fs";

const html = fs.readFileSync(new URL("./index.html", import.meta.url), "utf8");
const js = fs.readFileSync(new URL("./app.js", import.meta.url), "utf8");
const csp = fs.readFileSync(new URL("./vercel.json", import.meta.url), "utf8");

test("download button is a real hosted Android 17 APK link", () => {
  assert.match(html, /id="dl"[^>]*href="\/Ozvia-0\.5\.0\.apk"/);
  assert.match(html, /id="gh"[^>]*href="https:\/\/github.com\/toprakalan704-prog\/ozvia-releases\/releases"/);
  assert.doesNotMatch(html, /Coming soon/);
  assert.doesNotMatch(html, /isn't released yet/);
  assert.doesNotMatch(html, /aria-disabled="true"/);
});

test("site never points downloads at the source repo releases", () => {
  assert.doesNotMatch(html, /github\.com\/toprakalan704-prog\/ozvia\/releases/);
  assert.doesNotMatch(js, /github\.com\/toprakalan704-prog\/ozvia\/releases/);
  assert.match(js, /ozvia-releases/);
});

test("CSP allows the GitHub releases feed", () => {
  assert.match(csp, /connect-src https:\/\/api\.github\.com/);
});

test("SHA-256 and signing fingerprint are published on the page", () => {
  assert.match(html, /3edf88fcf238b6b8d07eaa3b5a54684167b41f5716f36289d2e26ddfcc557efc/);
  assert.match(html, /95cd3fd82cca1975e7da47af05336682ee761c0e5260a717d02fd367cb384a1a/);
});

test("language rewrite does not wrap the GitHub releases link", () => {
  assert.match(html, /<span data-t="dN">/);
  assert.doesNotMatch(html, /<p class="quiet" data-t="dN">/);
});

test("the Android 17 APK is hosted next to the site", () => {
  const apk = fs.readFileSync(new URL("./Ozvia-0.5.0.apk", import.meta.url));
  assert.equal(apk.length, 44839608);
});
