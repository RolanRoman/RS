// Siempre pide la versión nueva a la red; la copia guardada solo se usa sin conexión.
self.addEventListener("install", e => {
  self.skipWaiting();
  e.waitUntil(caches.open("rs").then(k => k.addAll(["./", "detector.js", "cerca.js", "manifest.webmanifest", "icon.svg"])));
});
self.addEventListener("activate", e => e.waitUntil(self.clients.claim()));
self.addEventListener("fetch", e => {
  if (e.request.method !== "GET" || new URL(e.request.url).origin !== location.origin || e.request.url.endsWith(".apk")) return;
  e.respondWith(fetch(e.request, { cache: "no-cache" }).then(r => {
    if (r.ok) { const c = r.clone(); e.waitUntil(caches.open("rs").then(k => k.put(e.request, c))); }
    return r;
  }).catch(() => caches.match(e.request, { ignoreSearch: true })));
});
