# Naver reference

Inspired by [comic.naver-downloader](https://github.com/ZilverSick/comic.naver-downloader), MIT (copyright 2024 kikunayar). See the retained upstream license.

The Kotlin implementation adapts the concepts of per-episode organization, concurrent source work, duplicate prevention and atomic file writes. It is not a direct port of the image extraction or range enumeration in nava.py.

Naver and international WEBTOON have separate public series/episode link recognition. Other sites use the conservative public link parser; MangaDex retains its public API. Generic parsing is best effort and not evidence of complete catalog coverage. No authenticated chapter retrieval, paywall/CAPTCHA bypass, or third-party image harvesting. OfflinePageStore imports authorized local image streams only and is not yet wired to a reader.

All tests use invented fixtures. Live coverage must be verified separately.
