// The service worker that makes the page an installable app - and makes sure the page
// itself is never an old one.
//
// THE VERSION, the same as jrock.jar's (VERSION in JRock.java) and the page's
// (WEB_VERSION in index.html), checked by JRockWebVersionTest. It is also what makes a
// release reach an installed app: the browser compares this file byte for byte on every
// visit, so a new number is a new worker, which takes over and has the page reload
// itself once (see "controllerchange" in index.html).
const VERSION = "6.26.2";

// NOTHING IS CACHED. There is no cache key, because there is no cache: caching a 100+ MB
// runtime and a jar whose SHA-256 the page shows for checking is not this file's
// business, and a worker that answered from a stale copy would show the hash of a build
// that is no longer the one served.
//
// The one thing done is the opposite of caching: the PAGE ITSELF (a navigation) is
// always fetched past the browser's HTTP cache, so an installed app - which has no
// reload button to press - opens the page as it is on the server now. Everything else -
// jrock.jar, CheerpJ, Bedrock, the icons - goes to the network exactly as it would with
// no worker at all.
self.addEventListener("install", function () { self.skipWaiting(); });
self.addEventListener("activate", function (event) {
  event.waitUntil(self.clients.claim());
});
self.addEventListener("fetch", function (event) {
  if (event.request.mode !== "navigate") return;
  event.respondWith(
    fetch(new Request(event.request, { cache: "no-store" }))
      .catch(function () { return fetch(event.request); })
  );
});
