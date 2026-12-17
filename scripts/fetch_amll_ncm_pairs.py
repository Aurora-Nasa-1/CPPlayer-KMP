"""批量拉取 AMLL TTML 逐字歌词，并与网易云对应歌曲的纯行级 LRC 配对（排除已有 YRC 逐字的曲目）。

用途：
    为 `KaraokeOfflineCalibrator` 构造真实「AMLL 真逐字 TTML（真值） vs 网易云行级 LRC（输入）」配对集，
    用于离线评估与拟合 `SmartKaraokeLrcSynthesizer` 权重。

用法：
    python scripts/fetch_amll_ncm_pairs.py --limit 60 --out build/amll-ncm-dataset
"""

import argparse
import json
import os
import re
import time
import urllib.error
import urllib.parse
import urllib.request

AMLL_BASE = "https://api.amll.dev/v1"
NCM_LYRIC_URL = "https://music.163.com/api/song/lyric"

DEFAULT_QUERIES = [
    # 中文
    "的", "爱", "你", "风", "夜", "梦", "光", "花",
    # 英文
    "love", "forever", "night", "heart", "dream", "time", "away",
    # 日文
    "の", "君", "夢", "恋", "涙", "空",
]

YRC_WORD_RE = re.compile(r"\(\d+,\d+,\d+\)")
ENHANCED_LRC_RE = re.compile(r"<\d{1,3}:\d{2}(?:\.\d{1,3})?>")
LRC_LINE_RE = re.compile(r"^\[\d{1,3}:\d{2}(?:[.:]\d{1,3})?\].+", re.MULTILINE)
TTML_WORD_SPAN_RE = re.compile(r"<span\b[^>]*\bbegin=['\"][^'\"]+['\"][^>]*\bend=['\"][^'\"]+['\"]", re.IGNORECASE)


def http_get_json(url: str, params: dict | None = None, headers: dict | None = None, retries: int = 2) -> dict | None:
    if params:
        url = f"{url}?{urllib.parse.urlencode(params, doseq=True)}"
    req_headers = {"User-Agent": "CPPlayer-Calibrator/1.0"}
    if headers:
        req_headers.update(headers)
    for attempt in range(retries + 1):
        req = urllib.request.Request(url, headers=req_headers)
        try:
            with urllib.request.urlopen(req, timeout=15) as resp:
                return json.loads(resp.read().decode("utf-8", errors="replace"))
        except urllib.error.HTTPError as e:
            if e.code == 429 and attempt < retries:
                time.sleep(1.2 * (attempt + 1))
                continue
            return None
        except Exception:
            if attempt < retries:
                time.sleep(0.5)
                continue
            return None
    return None


def is_word_level_yrc(yrc_text: str | None) -> bool:
    if not yrc_text or not yrc_text.strip():
        return False
    return bool(YRC_WORD_RE.search(yrc_text))


def is_pure_line_lrc(lrc_text: str | None) -> bool:
    if not lrc_text or not lrc_text.strip():
        return False
    if ENHANCED_LRC_RE.search(lrc_text):
        return False
    lines = LRC_LINE_RE.findall(lrc_text)
    return len(lines) >= 6


def has_word_level_ttml(ttml_text: str | None) -> bool:
    if not ttml_text:
        return False
    return len(TTML_WORD_SPAN_RE.findall(ttml_text)) >= 15


def detect_script_bucket(title: str, ttml_text: str) -> str:
    # 剥离内嵌翻译 / 罗马音 span 与 XML 标签，仅按主歌词语言归类
    cleaned = re.sub(r"<span\b[^>]*ttm:role=['\"]x-(?:translation|roman)['\"][^>]*>.*?</span>", "", ttml_text, flags=re.IGNORECASE | re.DOTALL)
    cleaned = re.sub(r"<[^>]+>", " ", cleaned)
    kana_count = len(re.findall(r"[\u3040-\u30FF]", cleaned))
    han_count = len(re.findall(r"[\u4E00-\u9FFF]", cleaned))
    latin_count = len(re.findall(r"[A-Za-z]", cleaned))
    if kana_count >= 10:
        return "ja"
    if han_count >= 10 and han_count * 2 >= latin_count:
        return "zh"
    return "en"


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--limit", type=int, default=60, help="目标收集配对曲目数")
    ap.add_argument("--out", default="build/amll-ncm-dataset", help="输出目录")
    ap.add_argument("--queries", default="", help="逗号分隔搜索词，留空用默认多语种词表")
    ap.add_argument("--max-per-bucket", type=int, default=25, help="每个语种桶最多采集数量")
    args = ap.parse_args()

    queries = [q.strip() for q in args.queries.split(",") if q.strip()] or DEFAULT_QUERIES
    out_dir = os.path.abspath(args.out)
    os.makedirs(out_dir, exist_ok=True)

    seen_ncm: set[str] = set()
    seen_amll: set[int] = set()
    saved = 0
    buckets = {"zh": 0, "en": 0, "ja": 0}
    for entry in os.listdir(out_dir):
        meta_path = os.path.join(out_dir, entry, "meta.json")
        if os.path.isfile(meta_path):
            try:
                meta = json.load(open(meta_path, encoding="utf-8"))
                seen_ncm.add(str(meta.get("ncmId", entry)))
                if meta.get("amllId"):
                    seen_amll.add(int(meta["amllId"]))
                b = meta.get("bucket")
                if b in buckets:
                    buckets[b] += 1
                saved += 1
            except Exception:
                pass
    stats = {
        "candidates": 0,
        "skipped_has_yrc": 0,
        "skipped_no_lrc": 0,
        "skipped_no_word_ttml": 0,
        "skipped_ncm_error": 0,
        "skipped_bucket_full": 0,
    }

    for q in queries:
        if saved >= args.limit:
            break
        for page in (1, 2):
            if saved >= args.limit:
                break
            search_resp = http_get_json(f"{AMLL_BASE}/lyrics/search", {"q": q, "page": page, "pageSize": 50})
            if not search_resp or search_resp.get("status") != 200:
                continue
            items = (search_resp.get("data") or {}).get("items") or []
            if not items:
                break

            for item in items:
                if saved >= args.limit:
                    break
                amll_id = item.get("id")
                ncm_ids = item.get("ncmMusicIds") or []
                if not amll_id or not ncm_ids or amll_id in seen_amll:
                    continue
                ncm_id = str(ncm_ids[0]).strip()
                if not ncm_id.isdigit() or ncm_id in seen_ncm:
                    continue
                seen_amll.add(amll_id)
                seen_ncm.add(ncm_id)
                stats["candidates"] += 1

                # 1) 查询网易云歌词：必须无逐字 YRC 且有纯行级 LRC
                ncm_data = http_get_json(
                    NCM_LYRIC_URL,
                    {"id": ncm_id, "lv": 1, "tv": -1, "rv": -1, "yv": 1},
                    headers={"Referer": "https://music.163.com/"},
                )
                time.sleep(0.08)
                if not ncm_data or ncm_data.get("code") != 200:
                    stats["skipped_ncm_error"] += 1
                    continue
                yrc_lyric = ((ncm_data.get("yrc") or {}).get("lyric"))
                if is_word_level_yrc(yrc_lyric):
                    stats["skipped_has_yrc"] += 1
                    continue
                lrc_lyric = ((ncm_data.get("lrc") or {}).get("lyric"))
                if not is_pure_line_lrc(lrc_lyric):
                    stats["skipped_no_lrc"] += 1
                    continue

                # 2) 拉取完整 AMLL TTML 并确认含真实逐字 span
                amll_resp = http_get_json(f"{AMLL_BASE}/lyrics/get", {"id": amll_id})
                time.sleep(0.05)
                ttml = ((amll_resp or {}).get("data") or {}).get("lyrics")
                if not has_word_level_ttml(ttml):
                    stats["skipped_no_word_ttml"] += 1
                    continue

                music_names = item.get("musicNames") or []
                title = music_names[0] if music_names else str(amll_id)
                bucket = detect_script_bucket(title, ttml)
                if buckets[bucket] >= args.max_per_bucket:
                    stats["skipped_bucket_full"] += 1
                    continue

                song_dir = os.path.join(out_dir, ncm_id)
                os.makedirs(song_dir, exist_ok=True)
                with open(os.path.join(song_dir, "amll.ttml"), "w", encoding="utf-8", newline="\n") as f:
                    f.write(ttml)
                with open(os.path.join(song_dir, "netease.lrc"), "w", encoding="utf-8", newline="\n") as f:
                    f.write(lrc_lyric)
                with open(os.path.join(song_dir, "meta.json"), "w", encoding="utf-8", newline="\n") as f:
                    json.dump(
                        {
                            "ncmId": ncm_id,
                            "amllId": amll_id,
                            "title": title,
                            "artists": item.get("artistNames") or [],
                            "bucket": bucket,
                        },
                        f,
                        ensure_ascii=False,
                        indent=2,
                    )

                saved += 1
                buckets[bucket] += 1
                print(f"[{saved}/{args.limit}] [{bucket}] ncm={ncm_id} amll={amll_id} title={title}", flush=True)

    print("Done.")
    print(f"Saved pairs: {saved} (buckets={buckets}), stats={stats}")
    print(f"Dataset dir: {out_dir}")


if __name__ == "__main__":
    main()
