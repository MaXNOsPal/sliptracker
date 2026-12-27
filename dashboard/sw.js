const CACHE_NAME = "slip-tracker-v2";
const STATIC_ASSETS = [
  "./",
  "./index.html",
  "./manifest.json",
  "./icon-192.png",
  "./icon-512.png"
];

self.addEventListener("install", (event) => {
  event.waitUntil(
    caches.open(CACHE_NAME).then((cache) => cache.addAll(STATIC_ASSETS))
  );
  self.skipWaiting();
});

self.addEventListener("activate", (event) => {
  event.waitUntil(
    caches.keys().then((keys) =>
      Promise.all(keys.filter((k) => k !== CACHE_NAME).map((k) => caches.delete(k)))
    )
  );
  self.clients.claim();
});

function isApiRequest(url) {
  if (
    url.hostname.includes("script.google.com") ||
    url.hostname.includes("googleusercontent.com") ||
    url.hostname.endsWith(".workers.dev")
  ) {
    return true;
  }
  const p = url.pathname;
  return (
    p.startsWith("/auth/") ||
    p.startsWith("/expenses") ||
    p.startsWith("/workspace") ||
    p.startsWith("/telegram") ||
    p.startsWith("/health") ||
    url.searchParams.has("key")
  );
}

self.addEventListener("fetch", (event) => {
  const url = new URL(event.request.url);

  // Never cache non-GET or dynamic API requests (Apps Script & Cloudflare Workers)
  if (event.request.method !== "GET" || isApiRequest(url)) {
    return;
  }

  // Network-first for app shell & static assets so updates arrive promptly
  event.respondWith(
    fetch(event.request)
      .then((res) => {
        if (res && res.status === 200 && url.origin === self.location.origin) {
          const copy = res.clone();
          caches.open(CACHE_NAME).then((cache) => cache.put(event.request, copy));
        }
        return res;
      })
      .catch(() => caches.match(event.request))
  );
});
