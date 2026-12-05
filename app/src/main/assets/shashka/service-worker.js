const CACHE_NAME = 'shashka-uz-offline-v8';
const SHELL = [
  './', './index.html', './styles.css', './app.js', './rules.js', './ai.js', './audio.js', './home-music.js',
  './manifest.webmanifest', './icon.svg', './audio/greeting.wav', './audio/voice/index.json',
  './audio/effects/move.wav', './audio/effects/win.wav', './audio/effects/loss.wav',
];

self.addEventListener('install', (event) => {
  event.waitUntil((async () => {
    const cache = await caches.open(CACHE_NAME);
    await cache.addAll(SHELL);
    const response = await fetch('./audio/voice/index.json');
    const voiceIndex = await response.json();
    const voiceUrls = [...new Set(Object.values(voiceIndex).map((path) => `./audio/${path}`))];
    await cache.addAll(voiceUrls);
    await self.skipWaiting();
  })());
});

self.addEventListener('activate', (event) => {
  event.waitUntil((async () => {
    const names = await caches.keys();
    await Promise.all(names.filter((name) => name.startsWith('shashka-') && name !== CACHE_NAME).map((name) => caches.delete(name)));
    await self.clients.claim();
  })());
});

self.addEventListener('fetch', (event) => {
  if (event.request.method !== 'GET' || new URL(event.request.url).origin !== self.location.origin) return;
  event.respondWith((async () => {
    const cached = await caches.match(event.request);
    if (cached) return cached;
    try {
      const response = await fetch(event.request);
      if (response.ok) {
        const cache = await caches.open(CACHE_NAME);
        cache.put(event.request, response.clone());
      }
      return response;
    } catch {
      return new Response('Oflayn rejimda bu fayl topilmadi.', { status: 503, headers: { 'Content-Type': 'text/plain; charset=utf-8' } });
    }
  })());
});
