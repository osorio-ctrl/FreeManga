"""Bundle a bounded metadata seed from the last published snapshots. Optional and offline-safe."""
import concurrent.futures
import json
import pathlib
import urllib.request

ENDPOINT = "https://vclpxaaxlmaienligjsb.supabase.co/functions/v1/freemanga-catalog"
SOURCES = ["KuManga","Manga Oni","MangaVault","ManhwaWeb","MangaDex","Uchuujin Mangas",
           "MangaFire","MANGA Plus","Vortex Scans","Comix","LectorTMO","ZonaTMO","WEBTOON",
           "MGeko","NovelCool","Naver Webtoon"]
OUT = pathlib.Path("app/src/main/assets/catalog-seed")
OUT.mkdir(parents=True, exist_ok=True)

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
    counts = list(pool.map(fetch, range(len(SOURCES))))
print(f"Bundled {sum(counts)} metadata records from {sum(n > 0 for n in counts)} sources; built-in covers remain available.")
