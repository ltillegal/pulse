/* OndaPlayer presentation site — shared behaviour for both languages. */

/* Sticky header state */
const header = document.getElementById("header");
const onScroll = () => {
  if (!header) return;
  header.classList.toggle("scrolled", window.scrollY > 10);
};
window.addEventListener("scroll", onScroll, { passive: true });
onScroll();

/* Mobile navigation */
const nav = document.getElementById("nav");
const menuToggle = document.getElementById("menu-toggle");
if (menuToggle && nav) {
  menuToggle.addEventListener("click", () => {
    const open = nav.classList.toggle("open");
    menuToggle.setAttribute("aria-expanded", open ? "true" : "false");
  });
  nav.querySelectorAll("a").forEach((a) => {
    a.addEventListener("click", () => {
      nav.classList.remove("open");
      menuToggle.setAttribute("aria-expanded", "false");
    });
  });
}

/* Scroll reveal */
const revealEls = document.querySelectorAll(".reveal");
if ("IntersectionObserver" in window) {
  const observer = new IntersectionObserver((entries) => {
    entries.forEach((entry) => {
      if (entry.isIntersecting) {
        entry.target.classList.add("visible");
        observer.unobserve(entry.target);
      }
    });
  }, { threshold: 0.12, rootMargin: "0px 0px -40px 0px" });

  revealEls.forEach((el) => observer.observe(el));
} else {
  revealEls.forEach((el) => el.classList.add("visible"));
}

/* Theme picker: swap the player screenshot and its status bar colours */
const themePicker = document.querySelector("[data-theme-picker]");
const themeShot = document.getElementById("theme-shot");
if (themePicker && themeShot) {
  const themeStatus = document.getElementById("theme-status");
  const themeScreen = themeShot.closest(".phone-screen");
  const buttons = Array.from(themePicker.querySelectorAll("button[data-shot]"));
  const loaded = new Set();
  let swapToken = 0;

  const preload = (src) => {
    if (!src || loaded.has(src)) return;
    loaded.add(src);
    new Image().src = src;
  };

  const select = (btn) => {
    const src = btn.dataset.shot;
    if (!src || themeShot.getAttribute("src") === src) return;

    buttons.forEach((b) => b.setAttribute("aria-pressed", String(b === btn)));

    const token = ++swapToken;
    themeShot.classList.add("is-swapping");
    window.setTimeout(() => {
      if (token !== swapToken) return;
      themeShot.src = src;
      const prefix = themeShot.dataset.altPrefix || "";
      const suffix = themeShot.dataset.altSuffix || "";
      themeShot.alt = (prefix + " " + (btn.dataset.name || "") + suffix).trim();
      if (themeStatus) {
        themeStatus.style.background = btn.dataset.statusBg || themeStatus.style.background;
        themeStatus.style.color = btn.dataset.statusFg || themeStatus.style.color;
      }
      if (themeScreen && btn.dataset.statusBg) themeScreen.style.background = btn.dataset.statusBg;
      requestAnimationFrame(() => {
        requestAnimationFrame(() => themeShot.classList.remove("is-swapping"));
      });
    }, 120);
  };

  buttons.forEach((btn) => {
    btn.addEventListener("mouseenter", () => preload(btn.dataset.shot), { once: true });
    btn.addEventListener("focus", () => preload(btn.dataset.shot), { once: true });
    btn.addEventListener("click", () => select(btn));
  });

  if ("IntersectionObserver" in window) {
    const warm = new IntersectionObserver((entries) => {
      entries.forEach((entry) => {
        if (!entry.isIntersecting) return;
        buttons.forEach((btn) => preload(btn.dataset.shot));
        warm.disconnect();
      });
    }, { rootMargin: "300px" });
    warm.observe(themePicker);
  }
}

/* Latest versions and download links. The HTML carries working fallbacks;
   this only refreshes them from the same manifest the apps use. */
const manifestUrl = "https://raw.githubusercontent.com/ltillegal/pulse-builds/main/latest.json";

/* The manifest is remote: never let it point the official download buttons
   at an arbitrary origin. Keep the static HTML href as the fallback. */
function trustedDownloadUrl(raw, platform) {
  try {
    const url = new URL(raw, window.location.href);
    if (url.protocol !== "https:") return null;
    if (url.hostname !== "github.com") return null;
    const prefix = "/ltillegal/pulse-builds/releases/download/";
    return platform === "android" || platform === "ios"
      ? (url.pathname.startsWith(prefix) ? url.href : null)
      : null;
  } catch (_) {
    return null;
  }
}

fetch(manifestUrl, { cache: "no-store" })
  .then((res) => (res.ok ? res.json() : null))
  .then((data) => {
    if (!data) return;
    if (data.versionName) {
      document.querySelectorAll(".js-android-version").forEach((el) => { el.textContent = data.versionName; });
    }
    const apkUrl = trustedDownloadUrl(data.apkUrl, "android");
    if (apkUrl) {
      document.querySelectorAll('[data-download="android"]').forEach((el) => { el.href = apkUrl; });
    }
    if (data.ios) {
      if (data.ios.versionName) {
        document.querySelectorAll(".js-ios-version").forEach((el) => { el.textContent = data.ios.versionName; });
      }
      const ipaUrl = trustedDownloadUrl(data.ios.ipaUrl, "ios");
      if (ipaUrl) {
        document.querySelectorAll('[data-download="ios"]').forEach((el) => { el.href = ipaUrl; });
      }
    }
  })
  .catch(() => {});

/* Seasonal snowfall: December and January only, and never for reduced motion */
(() => {
  const month = new Date().getMonth();
  if (month !== 11 && month !== 0) return;
  if (!window.matchMedia || window.matchMedia("(prefers-reduced-motion: reduce)").matches) return;

  const canvas = document.createElement("canvas");
  canvas.className = "snow";
  canvas.setAttribute("aria-hidden", "true");
  document.body.appendChild(canvas);

  const ctx = canvas.getContext("2d");
  if (!ctx) return;

  let w = 0, h = 0, flakes = [], frame = 0, running = false;

  const spawn = (anywhere) => ({
    x: Math.random() * w,
    y: anywhere ? Math.random() * h : -8,
    r: 0.7 + Math.random() * 1.8,
    vy: 0.14 + Math.random() * 0.4,
    vx: -0.12 + Math.random() * 0.24,
    a: 0.22 + Math.random() * 0.38,
    phase: Math.random() * Math.PI * 2,
    wob: 0.004 + Math.random() * 0.009,
  });

  const resize = () => {
    // one device pixel per CSS pixel: the flakes are a few pixels wide, so a
    // retina backing store would only cost fill rate
    const dpr = 1;
    w = window.innerWidth;
    h = window.innerHeight;
    canvas.width = Math.round(w * dpr);
    canvas.height = Math.round(h * dpr);
    canvas.style.width = w + "px";
    canvas.style.height = h + "px";
    ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
    const count = Math.round(Math.min(110, Math.max(30, w / 14)));
    flakes = Array.from({ length: count }, () => spawn(true));
  };

  const tick = () => {
    ctx.clearRect(0, 0, w, h);
    for (const f of flakes) {
      f.phase += f.wob;
      f.x += f.vx + Math.sin(f.phase) * 0.3;
      f.y += f.vy;
      if (f.y > h + 6 || f.x < -12 || f.x > w + 12) Object.assign(f, spawn(false));
      ctx.beginPath();
      ctx.arc(f.x, f.y, f.r, 0, Math.PI * 2);
      ctx.fillStyle = `rgba(224,243,250,${f.a.toFixed(3)})`;
      ctx.fill();
    }
    frame = requestAnimationFrame(tick);
  };

  const start = () => {
    if (running) return;
    running = true;
    frame = requestAnimationFrame(tick);
  };

  const stop = () => {
    running = false;
    cancelAnimationFrame(frame);
  };

  resize();
  start();

  let resizeTimer = 0;
  window.addEventListener("resize", () => {
    clearTimeout(resizeTimer);
    resizeTimer = setTimeout(resize, 200);
  });
  document.addEventListener("visibilitychange", () => {
    if (document.hidden) stop();
    else start();
  });
})();

/* Android Full price. Regular €5; €3 during the winter holidays
   (15 December - 15 January, inclusive). The button label comes from the page
   so both languages stay translated. */
(() => {
  const now = new Date();
  const month = now.getMonth() + 1;
  const day = now.getDate();
  const holiday = (month === 12 && day >= 15) || (month === 1 && day <= 15);
  const price = holiday ? 3 : 5;
  document.querySelectorAll(".js-full-buy").forEach((link) => {
    const label = link.dataset.label || "Buy Full — €{price}";
    link.textContent = label.replace("{price}", String(price));
    link.href = `https://www.paypal.com/donate/?business=0eskimo0%40gmail.com&item_name=OndaPlayer%20Full&currency_code=EUR&amount=${price}`;
  });
})();
