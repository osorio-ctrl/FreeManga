"""Bundle a bounded metadata seed from the last published snapshots. Optional and offline-safe."""
import concurrent.futures
import json
import pathlib
import urllib.request

ENDPOINT = "https://vclpxaaxlmaienligjsb.supabase.co/functions/v1/freemanga-catalog"
SOURCES = {4:"MangaDex",5:"Uchuujin Mangas",11:"ZonaTMO",12:"WEBTOON",13:"MGeko"}
OUT = pathlib.Path("app/src/main/assets/catalog-seed")
OUT.mkdir(parents=True, exist_ok=True)
for path in OUT.glob("*.json"):
    if path.stem.isdecimal() and int(path.stem) not in SOURCES:
        path.unlink()

def fetch(i):
    try:
        with urllib.request.urlopen(f"{ENDPOINT}?source={i}", timeout=8) as response:
            raw = response.read(8 * 1024 * 1024 + 1)
        if len(raw) > 8 * 1024 * 1024:
            return 0
        data = json.loads(raw)
        if data.get("schema") != 1 or data.get("source") != SOURCES[i]:
            return 0
        rows = data.get("works", [])
        if not isinstance(rows, list):
            return 0
        # Prefer records with source-provided cover URLs; keep the APK seed small.
        if SOURCES[i] == "MangaDex":
            excluded = ("publisher:viz", "publisher:kmanga", "publisher:external-only")
            rows = [w for w in rows if not any((w.get("ranks") or {}).get(key) == 1 for key in excluded)]
        data["works"] = sorted(rows, key=lambda w: not bool(w.get("cover")))[:125]
        while data["works"]:
            payload = json.dumps(data, ensure_ascii=False, separators=(",", ":")).encode()
            if len(payload) <= 256 * 1024:
                (OUT / f"{i}.json").write_bytes(payload)
                return len(data["works"])
            data["works"] = data["works"][:len(data["works"]) // 2]
    except Exception:
        pass
    return 0

with concurrent.futures.ThreadPoolExecutor(max_workers=4) as pool:
    counts = list(pool.map(fetch, SOURCES.keys()))
print(f"Bundled {sum(counts)} metadata records from {sum(n > 0 for n in counts)} sources; built-in covers remain available.")

# A fresh install can draw the same ranking before the first live request finishes.
import re
from html.parser import HTMLParser
from urllib.parse import urljoin, urlparse

class ZonaRanking(HTMLParser):
    def __init__(self):
        super().__init__()
        self.levels = []
        self.current = None
        self.rows = []
        self.scope = {"pills-populars": "Populares", "pills-trending": "En tendencia"}
        self.void = {"img", "br", "input", "meta", "link", "hr", "area", "base", "source", "wbr", "embed"}
        self.counts = {}

    def handle_starttag(self, tag, pairs):
        a = dict(pairs)
        scope = self.scope.get(a.get("id")) or (self.levels[-1][1] if self.levels else None)
        audience = a.get("data-zt-adult", self.levels[-1][2] if self.levels else None)
        if tag not in self.void:
            self.levels.append((tag, scope, audience))
        if not scope:
            return
        if tag == "a" and a.get("href"):
            url = urljoin("https://zonatmo.org/", a["href"])
            path = urlparse(url)
            if path.scheme == "https" and path.hostname == "zonatmo.org" and re.fullmatch(
                    r"/library/[^/]+/\d+/[^/]+/?", path.path):
                self.current = {"url": url, "title": "", "source": "ZonaTMO",
                                "language": "es", "scope": scope, "audience": audience,
                                "category": path.path.split("/")[2]}
        if tag == "img" and self.current and not self.current.get("cover"):
            picture = urljoin("https://zonatmo.org/", a.get("data-src") or a.get("src") or "")
            host = urlparse(picture)
            if (host.scheme == "https" and host.hostname and host.hostname.endswith(".zonatmo.org")
                    and host.path not in ("", "/")) or (host.hostname == "zonatmo.org"
                    and host.scheme == "https" and host.path.startswith("/tc/")):
                self.current["cover"] = picture

    def handle_endtag(self, tag):
        if tag == "a" and self.current:
            row, self.current = self.current, None
            if row.get("cover") and row["title"].strip():
                scope = row.pop("scope")
                self.counts[scope] = self.counts.get(scope, 0) + 1
                row["title"] = " ".join(row["title"].split())
                row["ranks"] = {scope: self.counts[scope]}
                audience = row.pop("audience")
                if audience in {"0", "1"}:
                    row["ranks"]["publisher:zona-audience"] = 1
                    if audience == "1":
                        row["ranks"]["publisher:adult"] = 1
                self.rows.append(row)
        for i in range(len(self.levels) - 1, -1, -1):
            if self.levels[i][0] == tag:
                del self.levels[i:]
                break

    def handle_data(self, data):
        if self.current and any(level[0] == "h4" for level in self.levels):
            self.current["title"] += data

try:
    request = urllib.request.Request("https://zonatmo.org/", headers={
        "User-Agent": "FreeManga/0.2 (public catalog client)", "Accept": "text/html"})
    with urllib.request.urlopen(request, timeout=8) as response:
        parser = ZonaRanking()
        parser.feed(response.read(8 * 1024 * 1024).decode("utf-8", errors="replace"))
    rows = {row["url"]: row for row in reversed(parser.rows)}
    if rows:
        (OUT / "popular.json").write_text(json.dumps(list(rows.values())[-34:], ensure_ascii=False), encoding="utf-8")
        print(f"Bundled {min(34, len(rows))} public ZonaTMO ranking records.")
except (OSError, ValueError):
    pass
