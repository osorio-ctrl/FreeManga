# Reader references

- HakuNeko (https://hakuneko.download/documentation/): independent connectors, viewing and local library organization. Use as architectural reference.
- MangaConverter (https://www.mangaconverter.com/tools/webtoon-converter): converts supplied files, with preview and webtoon slicing; its full browser CBZ reader is described as planned (https://www.mangaconverter.com/tools/cbz-reader-online). FreeManga adds a session-only local image reader, vertical and paged modes, from the existing Account download icon. Archive import, persistent reading progress, panel slicing and image zoom remain pending.
- Extract.pics (https://extract.pics/docs/api/quickstart): remote image enumeration API requires credentials. Not integrated as a fallback for blocked sites; no user links, credentials or chapters are sent to this service. Appropriate only for public assets with permission, or a controlled test server.
- Newtoki: not added as a content source.

Chapter links open the original publication via Android Custom Tabs where available, falling back to the default browser. Authentication and access remain with the publisher. No extra navigation tabs. No copying of third-party reader code. The local reader does not retrieve remote images, import archives or automatically download chapters. Device/build validation pending.
