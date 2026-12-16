"""Bundle a bounded metadata seed from the last published snapshots. Optional and offline-safe."""
import concurrent.futures
import json
import pathlib
import urllib.request

ENDPOINT = "https://vclpxaaxlmaienligjsb.supabase.co/functions/v1/freemanga-catalog"
SOURCES = {0:"KuManga",1:"Manga Oni",2:"MangaVault",4:"MangaDex",5:"Uchuujin Mangas",11:"ZonaTMO",12:"WEBTOON",13:"MGeko",14:"NovelCool"}
OUT = pathlib.Path("app/src/main/assets/catalog-seed")
OUT.mkdir(parents=True, exist_ok=True)

def fetch(i):
    try:
        with urllib.request.urlopen(f"{ENDPOINT}?source={i}", timeout=20) as response:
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
        # Keep a language-balanced seed, especially for MangaDex and WEBTOON.
        def languages(w):
            fixed = {"KuManga":"es","Manga Oni":"es","MangaVault":"es","Uchuujin Mangas":"es","ZonaTMO":"es","MGeko":"en","NovelCool":"en"}
            if w.get("source") in fixed:
                return {fixed[w["source"]]}
            if w.get("source") == "MangaDex":
                return {str(x).lower().split("-")[0] for x in w.get("availableLanguages", [])}
            return {str(w.get("language", "")).lower().split("-")[0]}
        valid = [w for w in rows if isinstance(w, dict) and w.get("url") and not any(w.get("ranks", {}).get(k)==1 for k in ("publisher:viz","publisher:kmanga"))]
        chosen = {}
        for lang in ("es", "en", "pt"):
            eligible = [w for w in valid if lang in languages(w)]
            for w in sorted(eligible, key=lambda w: not bool(w.get("cover")))[:250]:
                chosen[w["url"]] = w
        for w in valid:
            if len(chosen) >= 750:
                break
            chosen.setdefault(w["url"], w)
        data["works"] = list(chosen.values())
        while data["works"]:
            payload = json.dumps(data, ensure_ascii=False, separators=(",", ":")).encode()
            if len(payload) <= 1024 * 1024:
                (OUT / f"{i}.json").write_bytes(payload)
                return len(data["works"])
            data["works"] = data["works"][:len(data["works"]) // 2]
    except Exception:
        pass
    return 0

with concurrent.futures.ThreadPoolExecutor(max_workers=4) as pool:
    counts = list(pool.map(fetch, SOURCES.keys()))
print(f"Bundled {sum(counts)} metadata records from {sum(n > 0 for n in counts)} sources; built-in covers remain available.")
