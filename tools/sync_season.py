#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
从 BWIKI 生成 App 的兜底镜像 data/fallback.json（当前季节 + 复刻先祖排期）。

App 里 BWIKI 直连失败（手机网络/TLS/限流）时会回退读这份镜像，避免季节卡片、复刻卡片消失。
用法：python tools/sync_season.py            # 写 data/fallback.json
"""
import json
import os
import re
import sys
import urllib.parse
import urllib.request
from datetime import date, datetime, timedelta, timezone

UA = "Mozilla/5.0 (Linux; Android 14) SkyDailyHelper/1.0"
API = "https://wiki.biligame.com/sky/api.php?action=parse&page={page}&prop=wikitext&format=json&redirects=1"
SEASON_LIST_PAGE = "奇妙之旅"
SPIRITS_PAGE = "旅行先祖回归记录"
TZ = timezone(timedelta(hours=8))
ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(ROOT, "data", "fallback.json")


def http_get(url):
    req = urllib.request.Request(url, headers={"User-Agent": UA, "Accept": "application/json"})
    with urllib.request.urlopen(req, timeout=20) as r:
        return r.read().decode("utf-8")


def wiki_text(page):
    obj = json.loads(http_get(API.format(page=urllib.parse.quote(page))))
    if "error" in obj:
        raise RuntimeError("BWIKI error: %s" % obj["error"].get("info"))
    text = obj.get("parse", {}).get("wikitext", {}).get("*", "")
    if not text.strip():
        raise RuntimeError("BWIKI 返回为空: %s" % page)
    return text


def wiki_fields(block):
    mp = {}
    for line in block.split("\n"):
        t = line.strip()
        if t.startswith("|"):
            t = t[1:].strip()
        i = t.find("=")
        if i <= 0:
            continue
        k = t[:i].strip()
        if k and "{{" not in k and "}" not in k:
            mp[k] = t[i + 1:].strip()
    return mp


def parse_iso(s):
    try:
        return date.fromisoformat(s.replace("/", "-"))
    except Exception:
        return None


def parse_season_table(text):
    section = text.split("==季节列表==", 1)[1] if "==季节列表==" in text else text
    file_link = re.compile(r"\[\[\s*[Ff][Ii][Ll][Ee]\s*:[^\]]*\]\]")
    link = re.compile(r"\[\[([^\]|]+)(?:\|([^\]]*))?\]\]")
    dates_re = re.compile(r"\d{4}-\d{2}-\d{2}")
    rows = []
    for row in re.split(r"\n\|-", section):
        cleaned = file_link.sub("", row)
        m = link.search(cleaned)
        if not m:
            continue
        name = (m.group(2) or "").strip() or m.group(1).strip()
        dates = []
        for d in dates_re.findall(cleaned):
            p = parse_iso(d)
            if p:
                dates.append(p)
        if name and len(dates) >= 2 and not dates[0] > dates[1]:
            rows.append({"name": name, "start": dates[0], "end": dates[1]})
    uniq = {}
    for r in rows:
        uniq.setdefault(r["name"], r)
    return list(uniq.values())


def parse_ancestors(text):
    out = []
    for chunk in text.split("{{季节先祖板块")[1:]:
        flat = chunk.split("兑换图=", 1)[0]
        m = re.search(r"\r?\n\s*\}\}", flat)
        head = flat[:m.start()] if m else flat
        kv = wiki_fields(head)
        name = (kv.get("先祖中文名") or "").strip()
        if not name or "向导" in (kv.get("先祖类型") or ""):
            continue
        out.append({
            "name": name,
            "map": (kv.get("所在地图") or "").strip(),
            "items": [x.strip() for x in re.split(r"[、,，/]", kv.get("物品") or "") if x.strip()],
            "passItems": [x.strip() for x in re.split(r"[、,，/]", kv.get("季卡物品") or "") if x.strip()],
        })
    seen = set()
    res = []
    for a in out:
        if a["name"] not in seen:
            seen.add(a["name"])
            res.append(a)
    return res


def fetch_wiki_file_urls(files):
    """BWIKI 文件 → patchwiki 直链（批量 imageinfo 查询）"""
    if not files:
        return {}
    titles = "|".join("File:" + f for f in files)
    url = ("https://wiki.biligame.com/sky/api.php?action=query&prop=imageinfo&iiprop=url&format=json&titles="
           + urllib.parse.quote(titles))
    obj = json.loads(http_get(url))
    pages = obj.get("query", {}).get("pages", {})
    want = {f.replace("_", " ").strip().lower(): f for f in files}
    out = {}
    for p in pages.values():
        ii = (p.get("imageinfo") or [{}])[0]
        u = ii.get("url") or ""
        title = p.get("title") or ""
        fname = title.split(":", 1)[1] if ":" in title else title
        key = fname.replace("_", " ").strip().lower()
        if u and key in want:
            out[want[key]] = u
    return out


def attach_avatars(ancestors, page):
    """先祖立绘：季节页里的 [[file:UI-xxx.png|link=#先祖名]] → avatarUrl；失败只留空不影响其他字段"""
    if not ancestors or not page:
        return ancestors
    try:
        link_re = re.compile(r"\[\[\s*[Ff][Ii][Ll][Ee]\s*:\s*([^\]|]+?)\s*\|\s*link\s*=\s*#([^\]|]+?)\s*\]\]")
        fmap = {}
        for f, anchor in link_re.findall(page):
            fmap.setdefault(anchor.strip(), f.strip())
        need = {a["name"]: fmap[a["name"]] for a in ancestors if a["name"] in fmap}
        urls = fetch_wiki_file_urls(set(need.values()))
        for a in ancestors:
            f = need.get(a["name"])
            if f and f in urls:
                a["avatarUrl"] = urls[f]
    except Exception as e:
        print("  avatar resolve failed: %s" % e, file=sys.stderr)
    return ancestors


def fetch_season(today):
    rows = parse_season_table(wiki_text(SEASON_LIST_PAGE))
    if not rows:
        raise RuntimeError("未解析到季节列表")
    row = None
    for r in rows:
        if r["start"] <= today <= r["end"]:
            row = r
            break
    if row is None:
        upcoming = sorted([r for r in rows if r["start"] > today], key=lambda r: r["start"])
        ended = sorted([r for r in rows if r["end"] < today], key=lambda r: r["end"])
        row = upcoming[0] if upcoming else (ended[-1] if ended else None)
    if row is None:
        raise RuntimeError("未找到当前季节")

    page = ""
    try:
        page = wiki_text(row["name"])
    except Exception as e:  # 季节页偶发失败：仅输出档期
        print("  season page failed: %s" % e, file=sys.stderr)

    top_m = re.search(r"\{\{季节顶部\s*\|([\s\S]*?)\r?\n\s*\}\}", page)
    intro_m = re.search(r"\{\{季节简介\s*\|([\s\S]*?)\r?\n\s*\}\}", page)
    map_m = re.search(r"==\s*季节地图\s*==\s*\r?\n+===\s*([^=\n]+?)\s*===", page)
    top = wiki_fields(top_m.group(1)) if top_m else {}
    intro = wiki_fields(intro_m.group(1)) if intro_m else {}
    ancestors = attach_avatars(parse_ancestors(page), page)
    start = parse_iso(intro.get("开启时间", "")) or row["start"]
    end = parse_iso(intro.get("结束时间", "")) or row["end"]
    return {
        "name": (top.get("季节名") or "").strip() or row["name"],
        "slogan": (top.get("宣传语") or "").strip(),
        "startDate": start.isoformat(),
        "endDate": end.isoformat(),
        "ancestorCount": int(intro["先祖数量"]) if (intro.get("先祖数量") or "").isdigit() else len(ancestors),
        "taskCount": int(top["有无季节任务"]) if (top.get("有无季节任务") or "").isdigit() else 0,
        "prevSeason": (intro.get("上季") or "").strip(),
        "mapName": (map_m.group(1).strip() if map_m else ""),
        "ancestors": ancestors,
        "source": "GitHub 兜底镜像 · BWIKI「%s」季节页同步" % row["name"],
    }


def fetch_traveling(today):
    text = wiki_text(SPIRITS_PAGE)
    cut = (today - timedelta(days=120)).isoformat()
    out = []
    for m in re.finditer(r"\{\{复刻项\|([^{}]+)\}\}", text):
        kv = {}
        for part in m.group(1).split("|"):
            i = part.find("=")
            if i > 0:
                kv[part[:i].strip()] = part[i + 1:].strip()
        name = (kv.get("先祖中文名") or "").strip()
        sd = (kv.get("开始时间") or "").replace("/", "-")
        ed = (kv.get("结束时间") or "").replace("/", "-")
        if not name or not sd or not ed or ed < cut:
            continue
        out.append({
            "ancestor": name,
            "season": kv.get("所属季节", ""),
            "map": kv.get("所属地图", ""),
            "items": [x.strip() for x in (kv.get("装扮") or "").split("、") if x.strip()],
            "startAt": sd + "T06:00",
            "endAt": ed + "T12:00",
            "kind": (kv.get("复刻类型") or "").strip(),
            "source": "GitHub 兜底镜像 · BWIKI 旅行先祖回归记录",
        })
    # 按开始日去重
    uniq = {}
    for sp in sorted(out, key=lambda s: s["startAt"]):
        uniq.setdefault(sp["startAt"][:10], sp)
    return list(uniq.values())


def main():
    today = datetime.now(TZ).date()
    data = {
        "updated_at": datetime.now(TZ).isoformat(timespec="seconds"),
        "season": None,
        "traveling": [],
    }
    errors = []
    try:
        data["season"] = fetch_season(today)
        print("season:", data["season"]["name"], data["season"]["startDate"], "~", data["season"]["endDate"],
              "ancestors:", len(data["season"]["ancestors"]))
    except Exception as e:
        errors.append("season: %s" % e)
        print("season failed:", e, file=sys.stderr)
    try:
        data["traveling"] = fetch_traveling(today)
        print("traveling:", len(data["traveling"]), "periods")
    except Exception as e:
        errors.append("traveling: %s" % e)
        print("traveling failed:", e, file=sys.stderr)
    if errors:
        print("WARN:", "; ".join(errors), file=sys.stderr)
        if "--strict" in sys.argv:
            sys.exit(1)

    # 与已有镜像比较：赛季/复刻内容没变就沿用原来的 updated_at（文件完全不变，避免每日无意义提交）
    old = None
    if os.path.exists(OUT):
        try:
            old = json.load(open(OUT, encoding="utf-8"))
        except Exception:
            old = None
    if old:
        if data["season"] is None and old.get("season"):
            data["season"] = old["season"]
        if not data["traveling"] and old.get("traveling"):
            data["traveling"] = old["traveling"]
        if data["season"] == old.get("season") and data["traveling"] == old.get("traveling"):
            if old.get("updated_at"):
                data["updated_at"] = old["updated_at"]

    os.makedirs(os.path.dirname(OUT), exist_ok=True)
    with open(OUT, "w", encoding="utf-8", newline="\n") as f:
        json.dump(data, f, ensure_ascii=False, indent=2)
        f.write("\n")
    print("wrote", OUT)


if __name__ == "__main__":
    main()
