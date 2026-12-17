/* NurtureLog offline helper — keeps a copy of the app on the phone so it opens with no internet. */
const VER = 'nl-offline-v2';
const CORE = ['./', './index.html', './manifest.webmanifest', './icon-192.png', './icon-512.png'];
const BABY = ["./baby/crawl-boy.webp", "./baby/crawl-girl.webp", "./baby/hat-rain.webp", "./baby/hat-sun.webp", "./baby/hat-witch.webp", "./baby/nb-boy.webp", "./baby/nb-girl.webp", "./baby/r/crawl-boy-arm.webp", "./baby/r/crawl-boy-base.webp", "./baby/r/crawl-boy-head.webp", "./baby/r/crawl-boy-leg.webp", "./baby/r/crawl-girl-arm.webp", "./baby/r/crawl-girl-base.webp", "./baby/r/crawl-girl-head.webp", "./baby/r/crawl-girl-leg.webp", "./baby/r/nb-boy-base.webp", "./baby/r/nb-boy-head.webp", "./baby/r/nb-girl-base.webp", "./baby/r/nb-girl-head.webp", "./baby/r/toddle-boy-armL.webp", "./baby/r/toddle-boy-armR.webp", "./baby/r/toddle-boy-base.webp", "./baby/r/toddle-boy-head.webp", "./baby/r/toddle-boy-legL.webp", "./baby/r/toddle-boy-legR.webp", "./baby/r/toddle-girl-armL.webp", "./baby/r/toddle-girl-armR.webp", "./baby/r/toddle-girl-base.webp", "./baby/r/toddle-girl-head.webp", "./baby/r/toddle-girl-legL.webp", "./baby/r/toddle-girl-legR.webp", "./baby/r/tummy-boy-arm.webp", "./baby/r/tummy-boy-base.webp", "./baby/r/tummy-boy-feet.webp", "./baby/r/tummy-boy-head.webp", "./baby/r/tummy-girl-arm.webp", "./baby/r/tummy-girl-base.webp", "./baby/r/tummy-girl-feet.webp", "./baby/r/tummy-girl-head.webp", "./baby/r/walk-boy-armB.webp", "./baby/r/walk-boy-armF.webp", "./baby/r/walk-boy-base.webp", "./baby/r/walk-boy-head.webp", "./baby/r/walk-boy-stepA.webp", "./baby/r/walk-boy-stepB.webp", "./baby/r/walk-girl-armB.webp", "./baby/r/walk-girl-armF.webp", "./baby/r/walk-girl-base.webp", "./baby/r/walk-girl-head.webp", "./baby/r/walk-girl-stepA.webp", "./baby/r/walk-girl-stepB.webp", "./baby/toddle-boy.webp", "./baby/toddle-girl.webp", "./baby/tummy-boy.webp", "./baby/tummy-girl.webp", "./baby/walk-boy.webp", "./baby/walk-girl.webp"];
const SDK = ['app', 'auth', 'firestore'].map((m) => `https://www.gstatic.com/firebasejs/11.6.1/firebase-${m}.js`);

self.addEventListener('install', (e) => {
  e.waitUntil((async () => {
    const c = await caches.open(VER);
    await Promise.all([...CORE, ...BABY, ...SDK].map((u) => c.add(new Request(u, { cache: 'reload' })).catch(() => {})));
    self.skipWaiting();
  })());
});

self.addEventListener('activate', (e) => {
  e.waitUntil((async () => {
    for (const k of await caches.keys()) if (k !== VER) await caches.delete(k);
    await self.clients.claim();
  })());
});

const SWR_HOSTS = ['www.gstatic.com', 'fonts.googleapis.com', 'fonts.gstatic.com'];

self.addEventListener('fetch', (e) => {
  const req = e.request;
  if (req.method !== 'GET') return;
  const url = new URL(req.url);
  const same = url.origin === self.location.origin;

  // The app page: try the internet first (so updates arrive), fall back to the saved copy after 4 s.
  if (req.mode === 'navigate' || (same && /\/(index\.html)?$/.test(url.pathname))) {
    if (url.searchParams.has('check')) return; // the update check must see the live file
    e.respondWith((async () => {
      const c = await caches.open(VER);
      const net = fetch(req).then((r) => { if (r.ok) c.put('./index.html', r.clone()); return r; });
      const timeout = new Promise((res) => setTimeout(res, 4000));
      try {
        const r = await Promise.race([net, timeout]);
        if (r) return r;
      } catch (err) {}
      const saved = await c.match('./index.html');
      if (saved) { net.catch(() => {}); return saved; }
      return net;
    })());
    return;
  }

  // Pictures, icons, Firebase code and fonts: use the saved copy at once, refresh it in the background.
  if ((same && /\.(webp|png|webmanifest)$/.test(url.pathname)) || (SWR_HOSTS.includes(url.hostname) && !url.pathname.includes('/v1/'))) {
    e.respondWith((async () => {
      const c = await caches.open(VER);
      const saved = await c.match(req, { ignoreSearch: same });
      const net = fetch(req).then((r) => { if (r.ok || r.type === 'opaque') c.put(same ? url.origin + url.pathname : req, r.clone()); return r; });
      if (saved) { net.catch(() => {}); return saved; }
      return net;
    })());
  }
  // Everything else (cloud sync, sign-in, Raj's voice) goes straight to the internet as before.
});

// Tapping a NurtureLog notification opens the app
self.addEventListener('notificationclick', (e) => {
  e.notification.close();
  e.waitUntil((async () => {
    const all = await self.clients.matchAll({ type: 'window', includeUncontrolled: true });
    for (const c of all) { if ('focus' in c) return c.focus(); }
    return self.clients.openWindow('./');
  })());
});
