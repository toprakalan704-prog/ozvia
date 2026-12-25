// Public downloads live on the releases-only repo, so they keep working if the source repo is private.
const RELEASES_OWNER = "toprakalan704-prog";
const RELEASES_REPO = "ozvia-releases";
const RELEASES_PAGE = `https://github.com/${RELEASES_OWNER}/${RELEASES_REPO}/releases`;
const RELEASES_API = `https://api.github.com/repos/${RELEASES_OWNER}/${RELEASES_REPO}/releases`;

// Known Android 17 build. Used until the live GitHub feed answers, and if that feed is unreachable.
const FALLBACK = {
  version: "0.5.0",
  size: "42.8 MB",
  apk: "/Ozvia-0.5.0.apk",
  sha256: "3edf88fcf238b6b8d07eaa3b5a54684167b41f5716f36289d2e26ddfcc557efc",
  cert: "95cd3fd82cca1975e7da47af05336682ee761c0e5260a717d02fd367cb384a1a",
  page: RELEASES_PAGE,
};

const TR = {
  title: "Ozvia: Android 17 için DPI aşma ve VPN",
  skip: "İçeriğe geç", nav1: "İki mod", nav2: "İnternet sağlayıcın", nav3: "Kurulum", get: "İndir",
  h1: "Ağının filtrelediği siteleri aç.",
  lead: "Ozvia’da iki yol var: telefonunda çalışan Bypass ve kendi sunucuna bağlanan VPN. Düğmeyi dene.",
  pick: "Mod seç", p1: "Telefonun", p2: "Web sitesi", p3: "Sunucun",
  by: "Her bağlantının başlangıcı yeniden biçimlendirilir, böylece filtre hangi siteyi açtığını okuyamaz. Arada hiçbir sunucu yoktur.",
  vp: "Trafiğin, eklediğin WireGuard sunucusuna kadar şifrelenir. Siteler senin IP adresin yerine o sunucununkini görür.",
  cH: "Hangi mod sana göre?", cP: "Bypass ile başla, başka bir şey gerekmez. Yetmezse ve bir sunucun varsa VPN’i kullan.",
  r1: "Gereken", r1b: "Yalnızca uygulama", r1v: "Bir WireGuard sunucusu, örneğin kendi bilgisayarın",
  r2: "Site adını okuyan filtreler", r2b: "Çoğu zaman aşar", r2v: "Sunucunun ağı filtreli değilse aşar",
  r3: "IP adresiyle engellenen siteler", r3b: "Yardımcı olamaz", r3v: "Aynı koşulla aşar",
  r4: "IP adresin", r4b: "Görünür kalır", r4v: "Siteler sunucununkini görür",
  r5: "Nereye bağlandığını kim görür", r5b: "DNS sağlayıcın ve IP adresinden internet sağlayıcın", r5v: "Sunucuyu işleten kişi",
  cN: "İki mod da seni anonim yapmaz ve aynı anda yalnızca biri çalışır.",
  iH: "Her sağlayıcıda neyin çalıştığını hatırlar",
  iP: "Filtreler sağlayıcıdan sağlayıcıya değişir. Wi-Fi sağlayıcını bir kez seç; Ozvia onun ve mobil operatörün için ayrı yöntem tutar, ağın değişince kendisi geçiş yapar.",
  iF: "Hangi yöntemi seçeceğini bilmiyor musun? Finder, listelediğin sitelerde hepsini dener ve en iyisini seçer.",
  aH: "Uygulamada ayrıca", aP: "Reklam yok, analiz yok ve verilerinin gideceği bir Ozvia sunucusu yok.",
  a1: "Şifreli DNS", a1p: "Cloudflare, Quad9, Google, AdGuard, Mullvad ya da kendi sunucun.",
  a2: "Reklam ve izleyici engelleme", a2p: "Hazır liste ve senin engelleme/izin listelerin. Bypass modunda çalışır.",
  a3: "Uygulama kuralları", a3p: "Banka uygulamanı dışarıda bırak ya da yalnızca seçtiklerini kapsa.",
  a4: "Ev bulutu", a4p: "İsteğe bağlı. Ayarlarını kendi bilgisayarında sakla; Google, Microsoft veya e-posta ile giriş yap.",
  nH: "Kurulum", s1: "Katı Özel DNS’i kapat", s1p: "Android ağ ayarlarında Özel DNS’i Kapalı veya Otomatik yap. Yoksa Ozvia’nın önüne geçer.",
  s2: "APK’yı kur", s2p: "İndirdiğin dosyayı aç ve Android sorduğunda tarayıcına kurma izni ver.",
  s3: "VPN isteğine izin ver", s3p: "Android bunu iki modda da gösterir, çünkü bir uygulama trafiği ancak böyle işleyebilir.",
  s4: "Büyük düğmeye dokun", s4p: "Bir site hâlâ açılmıyorsa Finder’ı çalıştır.",
  dH: "İndir", dP: "Android 17 APK’sını indir. Kurmadan önce SHA-256 ve imza sertifikasını kontrol et.",
  soon: "APK indir",
  dN: "Yalnızca Android 17. Ozvia’yı yalnızca bu siteden veya herkese açık sürüm deposundan indir.",
  gh: "GitHub sürümleri",
  sha: "APK SHA-256",
  cert: "İmza sertifikası (SHA-256)", priv: "Gizlilik",
  debug: "Bu APK Android Debug sertifikasıyla imzalı. İlk resmi yayın anahtarı hazır olunca parmak izi değişir.",
};

const nodes = [...document.querySelectorAll("[data-t]")].map((el) => [el, el.dataset.t, el.textContent]);
const enTitle = document.title;
const button = document.getElementById("lang");
let current = FALLBACK;

function formatSize(bytes) {
  if (!bytes && bytes !== 0) return "";
  return `${(bytes / 1048576).toFixed(1)} MB`;
}

function pickApk(release) {
  const assets = release?.assets || [];
  return assets.find((a) => /\.apk$/i.test(a.name)) || null;
}

function fromRelease(release) {
  const apk = pickApk(release);
  if (!apk) return null;
  const body = release.body || "";
  const sha = (body.match(/SHA-256:\s*`?([0-9a-fA-F]{64})`?/) || [])[1] || (apk.digest || "").replace(/^sha256:/i, "") || FALLBACK.sha256;
  const cert = (body.match(/Signing certificate SHA-256:\s*`?([0-9a-fA-F]{64})`?/) || [])[1] || FALLBACK.cert;
  const version = String(release.tag_name || "").replace(/^v/, "") || FALLBACK.version;
  return {
    version,
    size: formatSize(apk.size) || FALLBACK.size,
    apk: apk.browser_download_url,
    sha256: sha.toLowerCase(),
    cert: cert.toLowerCase(),
    page: release.html_url || RELEASES_PAGE,
  };
}

function applyRelease(release, lang) {
  current = release;
  const tr = lang === "tr";
  const a = document.getElementById("dl");
  a.href = release.apk;
  a.setAttribute("download", `Ozvia-${release.version}.apk`);
  a.removeAttribute("aria-disabled");
  a.removeAttribute("data-t");
  a.textContent = `${tr ? "APK indir" : "Download APK"} · ${release.version}`;
  document.getElementById("dlinfo").textContent = tr
    ? `Android 17 · ${release.size}. Kurmadan önce SHA-256 ve imza sertifikasını kontrol et.`
    : `Android 17 · ${release.size}. Check the SHA-256 and signing certificate before you install.`;
  document.getElementById("shav").textContent = release.sha256;
  document.getElementById("certv").textContent = release.cert;
  document.getElementById("facts").hidden = false;
  const gh = document.getElementById("gh");
  if (gh) gh.href = release.page || RELEASES_PAGE;
  const note = document.getElementById("debugnote");
  if (note) note.hidden = release.cert !== FALLBACK.cert;
}

function show(lang) {
  const tr = lang === "tr";
  document.documentElement.lang = lang;
  document.title = tr ? TR.title : enTitle;
  for (const [el, key, en] of nodes) el.textContent = tr ? TR[key] ?? en : en;
  button.textContent = tr ? "English" : "Türkçe";
  button.lang = tr ? "en" : "tr";
  applyRelease(current, lang);
}

async function loadRelease() {
  try {
    const latest = await fetch(`${RELEASES_API}/latest`, { headers: { Accept: "application/vnd.github+json" } });
    if (latest.ok) {
      const parsed = fromRelease(await latest.json());
      if (parsed) { applyRelease(parsed, document.documentElement.lang); return; }
    }
    const list = await fetch(RELEASES_API, { headers: { Accept: "application/vnd.github+json" } });
    if (!list.ok) return;
    const releases = await list.json();
    const parsed = (releases || []).filter((r) => !r.draft).map(fromRelease).find(Boolean);
    if (parsed) applyRelease(parsed, document.documentElement.lang);
  } catch { /* keep the fallback download */ }
}

let saved = null;
try { saved = localStorage.getItem("ozvia-lang"); } catch { /* storage can be blocked */ }
show(saved === "tr" || saved === "en" ? saved : navigator.language?.startsWith("tr") ? "tr" : "en");
button.hidden = false;
button.addEventListener("click", () => {
  const next = document.documentElement.lang === "tr" ? "en" : "tr";
  show(next);
  try { localStorage.setItem("ozvia-lang", next); } catch { /* keeps working for this visit */ }
});
loadRelease();
