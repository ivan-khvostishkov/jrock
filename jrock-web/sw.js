// The service worker that makes the page an installable app, and nothing more.
//
// NO FETCH HANDLER, on purpose: every request - the page, jrock.jar, CheerpJ, Bedrock -
// goes to the network exactly as it does without one. Caching a 100+ MB runtime and a
// jar whose SHA-256 the page shows for checking is not this file's business, and a
// worker that answered from a stale cache would show the hash of a build that is no
// longer the one served. Browsers no longer ask for an offline page to install an app;
// they ask for a manifest, icons and a registered worker, and this is the worker.
self.addEventListener("install", function () { self.skipWaiting(); });
self.addEventListener("activate", function (event) {
  event.waitUntil(self.clients.claim());
});
