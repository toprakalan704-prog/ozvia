// Set when the first signed release exists: { version, size, apk, cert }. Until then the page says "coming soon".
const RELEASE = null;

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
  dH: "İndir", dP: "Ozvia henüz yayınlanmadı. Gerçek telefonlardaki testler bitince APK burada olacak.", soon: "Çok yakında",
  dN: "Yalnızca Android 17. Ozvia’yı sadece bu siteden veya GitHub sürümlerinden indir.",
  cert: "İmza sertifikası (SHA-256)", priv: "Gizlilik",
};

const nodes = [...document.querySelectorAll("[data-t]")].map((el) => [el, el.dataset.t, el.textContent]);
const enTitle = document.title;
const button = document.getElementById("lang");

function show(lang) {
  const tr = lang === "tr";
  document.documentElement.lang = lang;
  document.title = tr ? TR.title : enTitle;
  for (const [el, key, en] of nodes) el.textContent = tr ? TR[key] ?? en : en;
  button.textContent = tr ? "English" : "Türkçe";
  button.lang = tr ? "en" : "tr";
  if (RELEASE) {
    const a = document.getElementById("dl");
    a.href = RELEASE.apk;
    a.removeAttribute("aria-disabled");
    a.textContent = `${tr ? "APK indir" : "Download APK"} · ${RELEASE.version}`;
    document.getElementById("dlinfo").textContent = `Android 17 · ${RELEASE.size}`;
    document.getElementById("certv").textContent = RELEASE.cert;
    document.getElementById("facts").hidden = false;
  }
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
