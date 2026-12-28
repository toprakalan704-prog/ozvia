"use strict";
const $ = id => document.getElementById(id);
const key = location.hash.slice(1);
let state = null, quitting = false;

const api = path => fetch("/api/" + path, { method: "POST", headers: { "X-Ozvia": key } }).catch(() => {});
const size = n => n < 1e3 ? n + " B" : n < 1e6 ? (n / 1e3).toFixed(0) + " KB" : n < 1e9 ? (n / 1e6).toFixed(1) + " MB" : (n / 1e9).toFixed(2) + " GB";
const clock = s => [s / 3600, s / 60 % 60, s % 60].map(Math.floor).filter((v, i) => i || v).map(v => String(v).padStart(2, "0")).join(":");
const text = (id, v) => { const e = $(id); if (e.textContent !== v) e.textContent = v; };

const words = {
  off: ["Off", "Bypass is off", () => "Press the circle, or just open Studio."],
  finding: ["Checking", "Finding a way through", s => s.step],
  on: ["On", "Bypass is on", s => clock(s.seconds) + " · Same IP address"],
  partly: ["Partly", "Some addresses stay blocked", () => "Studio may open, but parts can be missing."],
  address: ["Off", "Only a VPN can help here", () => "This network blocks Roblox's servers themselves, not just the name."],
  failed: ["Off", "Nothing got through", () => "Every way was cut. Try another network or a VPN."],
  nodns: ["Off", "No encrypted DNS", () => "Check that the internet works, then press the circle again."],
};

function show(s) {
  state = s;
  document.body.dataset.status = s.status;
  const w = words[s.status], on = s.status === "on" || s.status === "partly", busy = s.status === "finding";
  text("pill", w[0]); text("title", w[1]); text("sub", w[2](s));
  text("powerLabel", on ? "Turn off" : busy ? "Stop checking" : "Turn on");
  $("studio").disabled = busy;
  text("studio", s.studio ? "Studio is open" : "Open Roblox Studio");
  text("note", s.note); $("note").hidden = !s.note;
  let vpn = "";
  if (s.vpn && (on || busy || s.status === "off")) vpn = s.vpn + " is on, so this check can't tell if Ozvia works by itself. Turn it off first, then press the circle.";
  else if (s.normal) vpn = "Roblox already opens on this network without Ozvia.";
  text("vpn", vpn); $("vpn").hidden = !vpn;
  $("stats").hidden = !on;
  text("down", size(s.down)); text("up", size(s.up)); text("active", String(s.active)); text("adjusted", String(s.adjusted));
  const sites = s.sites || [];
  $("sites").hidden = !sites.length;
  const sig = JSON.stringify(sites);
  if ($("list").dataset.sig !== sig) {
    $("list").dataset.sig = sig;
    $("list").replaceChildren(...sites.map(x => {
      const li = document.createElement("li"), name = document.createElement("span"), r = document.createElement("em");
      li.className = x.ok ? "" : "no"; name.textContent = x.host; r.textContent = x.ok ? "Opens" : x.reason;
      li.append(document.createElement("i"), name, r);
      return li;
    }));
  }
  $("browsers").checked = s.browsers;
  text("method", on ? s.method : "-"); text("dns", on ? s.dns : "-"); text("version", "Ozvia " + s.version);
  const log = (s.log || []).join("\n");
  if ($("log").textContent !== log) { const p = $("log"), end = p.scrollTop + p.clientHeight > p.scrollHeight - 20; p.textContent = log; if (end) p.scrollTop = p.scrollHeight; }
}

function closed() {
  document.body.dataset.status = "off";
  for (const id of ["stats", "sites", "vpn", "note"]) $(id).hidden = true;
  for (const id of ["power", "studio", "browsers", "quit"]) $(id).disabled = true;
  text("pill", "Closed"); text("title", "Ozvia is closed"); text("sub", quitting ? "Windows settings are back to normal. You can close this window." : "Open Ozvia again to go on.");
}

async function listen() {
  for (let tries = 0; tries < 3 && !quitting; tries++) {
    try {
      const res = await fetch("/api/events", { headers: { "X-Ozvia": key } });
      if (!res.ok) break;
      const rd = res.body.pipeThrough(new TextDecoderStream()).getReader();
      let buf = "";
      for (;;) {
        const { value, done } = await rd.read();
        if (done) break;
        tries = 0;
        const lines = (buf + value).split("\n");
        buf = lines.pop();
        if (lines.length) show(JSON.parse(lines.at(-1)));
      }
    } catch { /* try again below */ }
    await new Promise(r => setTimeout(r, 700));
  }
  closed();
}

$("power").onclick = () => api(["on", "partly", "finding"].includes(state?.status) ? "disconnect" : "connect");
$("studio").onclick = () => api("studio");
$("browsers").onchange = e => api("browsers?on=" + (e.target.checked ? 1 : 0));
$("quit").onclick = () => { quitting = true; api("quit"); };
listen();
