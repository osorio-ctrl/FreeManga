# TMO pre-release connectivity check

This branch is not a release. It changes ordinary HTTPS transport and records network, HTTP, redirect and challenge failures. It follows at most four HTTPS redirects on the same publisher host (including www), never retries explicit denials and does not solve challenges or transfer browser clearance cookies.

The JVM workflow runs synthetic response fixtures and one ordinary homepage request per source. A successful homepage is **not** proof of a complete chapter. For a full integration test, use an explicitly authorized sample chapter provided by each publisher, with a known page count and ordered manifest, then compare against the published list and decode every image. No live manga images are downloaded in this transport probe. JavaScript-based reading remains a publisher-browser function, not an automated challenge-solving fallback.

No APK signing, publishing or catalog storage is performed by this workflow.
