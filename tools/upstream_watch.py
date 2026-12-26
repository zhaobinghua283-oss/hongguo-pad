#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""上游巡检（hongguo-pad）。

每 6 小时（或手机手动触发）检查两个上游仓库：
  - it00021hot/hongguo-desktop（桌面版，官方 APK 签名取流路径）
  - tsukiyo-zero/hongguoTV（TV 版，本 App 的取流配置跟随它的 7.4.7.32 形态）
有新提交 / 新 Release 时，自动提取「单集取流」相关参数并与本仓库
config/playback.json 对比，创建一条 GitHub Issue 提醒（手机 GitHub App 会推送）。

设计原则（2026-12-26 定稿，方案 B+A 混合）：
  - 只提醒，不自动改 config/playback.json，不自动发版；改配置/发版仍由人决定。
  - 首次运行（没有 state）只记录基线，不发 issue。
  - --force 即使没有新提交也生成一份「上游状态报告」。
  - --dry-run 只打印报告，不创建 issue、不写 state。

环境变量：
  GITHUB_TOKEN        Actions 自动提供；本地用 `gh auth token` 的 token。
  GITHUB_REPOSITORY   默认 zhaobinghua283-oss/hongguo-pad。
"""

import argparse
import copy
import datetime
import json
import os
import re
import sys
import urllib.error
import urllib.request

API = "https://api.github.com"
RAW_BASE = "https://raw.githubusercontent.com"
STATE_PATH = ".github/upstream-state.json"
CONFIG_PATH = "config/playback.json"
UA = "hongguo-pad-upstream-watch/1.0"

UPSTREAMS = [
    {
        "repo": "it00021hot/hongguo-desktop",
        "short": "hongguo-desktop",
        "form": "官方 APK 签名路径（MetaSec v5 + 嵌套 biz_param）",
        "files": {
            "device": "crates/hongguo-signer/src/device.rs",
            "params": "crates/hongguo-api/src/params.rs",
            "client": "crates/hongguo-api/src/client.rs",
        },
    },
    {
        "repo": "tsukiyo-zero/hongguoTV",
        "short": "hongguoTV",
        "form": "TV 扁平请求体（本 App 的 config 跟随此形态）",
        "files": {
            "playback": "kotlin-tv/core/src/main/kotlin/com/hongguotv/core/MobilePlayback.kt",
            "doc": "kotlin-tv/PLAYBACK_V5.md",
        },
    },
]

# 判定「代码级变化」的文件（签名/信封/请求体/取流逻辑）；其余规则见 classify_file。
VERSION_FILES = {
    "crates/hongguo-signer/src/device.rs",
    "crates/hongguo-signer/src/ticket.rs",
    "crates/hongguo-signer/src/lib.rs",
}
PROTOCOL_FILES = {
    "crates/hongguo-api/src/client.rs",
    "crates/hongguo-api/src/params.rs",
    "crates/hongguo-api/src/play_url.rs",
    "crates/hongguo-api/src/metasec.rs",
    "crates/hongguo-api/src/medusa.rs",
    "crates/hongguo-signer/src/medusa.rs",
    "crates/hongguo-signer/src/metasec.rs",
    "kotlin-tv/core/src/main/kotlin/com/hongguotv/core/MobilePlayback.kt",
    "kotlin-tv/core/src/main/kotlin/com/hongguotv/core/PlaybackShapes.kt",
    "kotlin-tv/core/src/main/kotlin/com/hongguotv/core/PlaybackKeys.kt",
}


# --------------------------------------------------------------------------- #
# HTTP
# --------------------------------------------------------------------------- #
def _headers(token=None, accept="application/vnd.github+json"):
    h = {"Accept": accept, "User-Agent": UA}
    if token:
        h["Authorization"] = "Bearer " + token
    return h


def api_get(token, path):
    req = urllib.request.Request(API + path, headers=_headers(token))
    try:
        with urllib.request.urlopen(req, timeout=30) as r:
            return r.status, json.loads(r.read().decode("utf-8"))
    except urllib.error.HTTPError as e:
        text = e.read().decode("utf-8", "replace")
        return e.code, {"error": text[:300]}
    except Exception as e:  # 网络错误
        return 0, {"error": str(e)[:300]}


def api_post(token, path, payload):
    data = json.dumps(payload, ensure_ascii=False).encode("utf-8")
    req = urllib.request.Request(
        API + path,
        data=data,
        method="POST",
        headers={**_headers(token), "Content-Type": "application/json; charset=utf-8"},
    )
    try:
        with urllib.request.urlopen(req, timeout=30) as r:
            return r.status, json.loads(r.read().decode("utf-8"))
    except urllib.error.HTTPError as e:
        text = e.read().decode("utf-8", "replace")
        return e.code, {"error": text[:300]}
    except Exception as e:
        return 0, {"error": str(e)[:300]}


def raw_get(repo, sha, path):
    url = f"{RAW_BASE}/{repo}/{sha}/{path}"
    req = urllib.request.Request(url, headers={"User-Agent": UA})
    try:
        with urllib.request.urlopen(req, timeout=30) as r:
            return r.read().decode("utf-8", "replace")
    except Exception:
        return None


# --------------------------------------------------------------------------- #
# 上游参数提取
# --------------------------------------------------------------------------- #
def _search(pattern, text, flags=0):
    if not text:
        return None
    m = re.search(pattern, text, flags)
    return m.group(1) if m else None


def extract_desktop(src):
    """从 hongguo-desktop 源码提取（拿不到就返回 None）。"""
    out = {"version": None, "code": None, "path": None, "host": None, "bodyKeys": None}
    device = src.get("device") or ""
    out["version"] = _search(r'APP_VERSION_NAME\s*:\s*&str\s*=\s*"([^"]+)"', device)
    out["code"] = _search(r'APP_VERSION_CODE_STR\s*:\s*&str\s*=\s*"([^"]+)"', device)
    params = src.get("params") or ""
    out["path"] = _search(r'SINGLE_MODEL_PATH\s*:\s*&str\s*=\s*"([^"]+)"', params)
    m = re.search(r"struct\s+SingleModelPayload\s*\{(.*?)\}", params, re.S)
    if m:
        keys = re.findall(r"^\s*(?:pub\s+)?([a-z_][a-z0-9_]*)\s*:", m.group(1), re.M)
        out["bodyKeys"] = sorted(keys)
    client = src.get("client") or ""
    out["host"] = _search(r'SINFONLINEA_API_ORIGIN\s*:\s*&str\s*=\s*"([^"]+)"', client)
    return out


def extract_tv(src):
    """从 hongguoTV 的 MobilePlayback.kt 提取 videoModelCurrent 的参数。"""
    out = {"version": None, "code": None, "path": None, "host": None, "bodyKeys": None}
    mp = src.get("playback") or ""
    if not mp:
        return out
    idx = mp.find("fun videoModelCurrent")
    chunk = mp[idx : idx + 8000] if idx >= 0 else ""
    out["host"] = _search(r'(https://[a-z0-9.\-]+)', chunk)
    out["path"] = _search(r'"(/novel/player/video_model/v1/?)"', chunk)
    m = re.search(r'payload\s*=\s*"""(\{.*?\})"""', chunk, re.S)
    if m:
        try:
            out["bodyKeys"] = sorted(json.loads(m.group(1)).keys())
        except Exception:
            pass
    idx2 = mp.find("currentAppQuery")
    chunk2 = mp[idx2 : idx2 + 5000] if idx2 >= 0 else ""
    out["code"] = _search(r'"version_code"\s+to\s+"(\d+)"', chunk2)
    out["version"] = _search(r'"version_name"\s+to\s+"([^"]+)"', chunk2)
    return out


def extract_upstream_params(up, snap, token):
    """抓取并提取一个上游的取流参数。"""
    repo, sha, files = up["repo"], snap["latest"]["sha"], up["files"]
    src = {}
    for key, path in files.items():
        src[key] = raw_get(repo, sha, path)
    if repo.endswith("hongguo-desktop"):
        params = extract_desktop(src)
    else:
        params = extract_tv(src)
        if params["version"] is None and src.get("doc"):
            params["version"] = _search(r"(7\.\d+\.\d+\.\d+)", src["doc"])
    params["fetched"] = sum(1 for v in src.values() if v)
    params["missing"] = [p for k, p in files.items() if src.get(k) is None]
    return params


# --------------------------------------------------------------------------- #
# 分类与判断
# --------------------------------------------------------------------------- #
def classify_file(path):
    p = path.lower()
    if p.endswith(".md") or p.startswith("docs/") or p.startswith(".agents/") or p.startswith(".") or "changelog" in p or p.startswith("readme"):
        return "doc"
    if path in VERSION_FILES:
        return "version"
    if path in PROTOCOL_FILES or "playback" in p or "signer" in p or "metasec" in p:
        return "protocol"
    return "other"


def patch_code_lines(patch):
    """返回 diff 中「非注释」的新增/删除行；拿不到 patch 返回 None。"""
    if patch is None:
        return None
    out = []
    for ln in patch.splitlines():
        if ln.startswith("+++") or ln.startswith("---") or ln.startswith("@@"):
            continue
        if not (ln.startswith("+") or ln.startswith("-")):
            continue
        body = ln[1:].strip()
        if not body:
            continue
        if body.startswith(("//", "#", "/*", "*", "*/", "<!--", "--")):
            continue
        out.append(body)
    return out


def file_category(f):
    """在 classify_file 基础上看 diff：只有注释/空行改动的「协议文件」降级为 doc。"""
    base = classify_file(f["filename"])
    if base in ("protocol", "version"):
        code = patch_code_lines(f.get("patch"))
        if code is not None and not code:
            return "doc"
    return base


CAT_LABEL = {
    "protocol": "协议/签名/取流代码",
    "version": "版本/设备参数（可能配置级）",
    "doc": "文档/说明",
    "other": "其它",
}


def _fmt_ts(iso):
    if not iso:
        return "?"
    try:
        dt = datetime.datetime.fromisoformat(iso.replace("Z", "+00:00"))
        return dt.strftime("%Y-%m-%d %H:%M UTC")
    except Exception:
        return iso


def build_candidate(our_config, tv, now):
    """仅当 TV 上游（本 App 配置跟随的形态）版本号/路径变化时，生成候选配置。"""
    if not tv:
        return None, []
    changes = []
    cand = copy.deepcopy(our_config)
    sc = cand["singleCurrent"]
    ap = sc["appParameters"]

    def setif(key, new):
        old = ap.get(key)
        if new and str(old) != str(new):
            changes.append((f"appParameters.{key}", old, new))
            ap[key] = new

    setif("version_name", tv.get("version"))
    setif("version_code", tv.get("code"))
    setif("update_version_code", tv.get("code"))
    setif("manifest_version_code", tv.get("code"))

    if tv.get("path") and sc["endpoints"] and not sc["endpoints"][0].endswith(tv["path"]):
        old = sc["endpoints"][0]
        if tv.get("host"):
            new = tv["host"].rstrip("/") + tv["path"]
            changes.append(("singleCurrent.endpoints[0]", old, new))
            sc["endpoints"][0] = new

    if changes:
        cand["configVersion"] = int(our_config.get("configVersion", 0)) + 1
        cand["name"] = f"单集取流（{tv.get('version') or ap.get('version_name')}）"
        cand["publishedAt"] = now
        cand["notes"] = (
            f"由上游巡检自动生成的候选配置（未验证）：跟随 hongguoTV 的 "
            f"{tv.get('version')} / {tv.get('code')}。若播放失败请回退上一版。"
        )
        return cand, changes
    return None, []


def build_issue_body(state, snaps, params, compares, our_config, force, now, candidate, changes):
    lines = []
    add = lines.append
    sec_no = [0]

    def sec(title):
        sec_no[0] += 1
        add(f"### {sec_no[0]}. {title}")
        add("")

    our = our_config["singleCurrent"]
    our_ap = our["appParameters"]
    our_ver = f"{our_ap.get('version_name')}（{our_ap.get('version_code')}）"
    our_host = ", ".join(e.split("/novel/")[0] for e in our["endpoints"])
    our_path = "/novel/" + our["endpoints"][0].split("/novel/", 1)[1] if "/novel/" in our["endpoints"][0] else our["endpoints"][0]
    our_keys = sorted(our["body"].keys())

    changed_repos = [r for r in snaps if state.get("repos", {}).get(r, {}).get("sha") and state["repos"][r]["sha"] != snaps[r]["latest"]["sha"]]
    prev_state = state.get("repos", {})

    add(f"## 上游巡检报告（{now}）")
    add("")
    add("> 本 issue 由 GitHub Actions「上游巡检（接口变更提醒）」自动生成。")
    add("> **只提醒，不自动改配置、不自动发版** —— 是否处理、怎么处理由人决定。")
    add("")
    if not changed_repos and force:
        add("本次为**手动触发**的状态报告（上游自上次巡检以来没有新提交）。")
        add("")
    sec("上游有什么新变化")
    add("| 上游仓库 | 最新提交 | 提交时间 | 提交说明 | 最新 Release |")
    add("|---|---|---|---|---|")
    for up in UPSTREAMS:
        r = up["repo"]
        l = snaps[r]["latest"]
        rel = snaps[r].get("release")
        rel_txt = f"[{rel['tag']}]({rel['url']})" if rel else "—"
        msg = l["message"].replace("|", "\\|")
        add(f"| [{up['short']}](https://github.com/{r}) | [`{l['sha'][:8]}`]({l['url']}) | {_fmt_ts(l['date'])} | {msg} | {rel_txt} |")
    add("")

    any_change = False
    for up in UPSTREAMS:
        r = up["repo"]
        prev = prev_state.get(r, {})
        if r not in changed_repos:
            if prev.get("sha"):
                add(f"**{up['short']}**：自上次巡检（`{str(prev.get('sha', ''))[:8]}`）以来无新提交。")
            else:
                add(f"**{up['short']}**：首次记录（此前没有基线）。")
            add("")
            continue
        any_change = True
        cmp_ = compares.get(r)
        add(f"**{up['short']}**：上次巡检 `{str(prev.get('sha', ''))[:8]}` → 现在 `{snaps[r]['latest']['sha'][:8]}`。")
        if cmp_ is None:
            add("- （没有可比较的旧提交）")
        elif "error" in cmp_:
            add(f"- 比较文件失败（{cmp_['error']}），请直接点开提交链接人工查看。")
        else:
            files = cmp_.get("files", [])
            add(f"- 新提交 {cmp_.get('aheadBy', 0)} 个，改动文件 {len(files)} 个：")
            for f in files:
                cat = file_category(f)
                add(f"  - `{f['filename']}`（{CAT_LABEL[cat]}，+{f.get('additions', 0)}/-{f.get('deletions', 0)}）")
            if cmp_.get("commits"):
                add("- 提交记录：")
                for c in cmp_["commits"][:8]:
                    add(f"  - [`{c['sha']}`]({c['url']}) {c['message']}")
        add("")

    sec("自动提取：上游取流参数 vs 我们的配置")
    add("| 项目 | hongguo-desktop | hongguoTV | 我们（config/playback.json） |")
    add("|---|---|---|---|")
    d = params.get("it00021hot/hongguo-desktop", {})
    t = params.get("tsukiyo-zero/hongguoTV", {})

    def fmt_p(p, key, fmt=lambda v: v):
        v = p.get(key) if p else None
        return fmt(v) if v not in (None, "", []) else "（未提取到）"

    add(f"| 版本 | {fmt_p(d, 'version')}（{fmt_p(d, 'code')}） | {fmt_p(t, 'version')}（{fmt_p(t, 'code')}） | {our_ver} |")
    add(f"| 单集路径 | {fmt_p(d, 'path')} | {fmt_p(t, 'path')} | {our_path} |")
    add(f"| 主机 | {fmt_p(d, 'host')} | {fmt_p(t, 'host')} | {our_host} |")
    add(f"| 请求体 | {fmt_p(d, 'bodyKeys', lambda k: str(len(k)) + ' 字段')} | {fmt_p(t, 'bodyKeys', lambda k: str(len(k)) + ' 字段')} | {len(our_keys)} 字段 |")
    add("")
    if t.get("bodyKeys"):
        add(f"- hongguoTV 请求体字段：`{', '.join(t['bodyKeys'])}`")
    if d.get("bodyKeys"):
        add(f"- hongguo-desktop 请求体字段：`{', '.join(d['bodyKeys'])}`")
    add(f"- 我们请求体字段：`{', '.join(our_keys)}`")
    for r, p in params.items():
        if p.get("missing"):
            add(f"- ⚠️ 未能从 {r} 读取：{', '.join('`' + m + '`' for m in p['missing'])}（上游可能改了文件路径，自动提取可能不完整）")
    add("")

    sec("判断与建议")
    cats = {}
    for r, cmp_ in compares.items():
        if cmp_ and "error" not in cmp_:
            for f in cmp_.get("files", []):
                cats.setdefault(file_category(f), []).append(f["filename"])
    if changed_repos:
        if cats.get("protocol"):
            add(f"- ⚠️ **代码级变化**：`{'`、`'.join(cats['protocol'])}` 有改动（签名 / 信封 / 请求体 / 取流逻辑相关）。只改 config 通常不够，需要人工适配代码。**把本 issue 链接发给 AI**。")
        if cats.get("version"):
            add(f"- **可能是配置级**：`{'`、`'.join(cats['version'])}` 有改动（版本/设备参数）。可先试下面的候选配置；改完仍失败，说明是代码级变化。")
        if cats.get("doc") and not (cats.get("protocol") or cats.get("version") or cats.get("other")):
            add("- 只有文档/说明变化，预计无需处理；看一眼提交说明即可。")
        if cats.get("other"):
            add(f"- 有其它源码改动（`{'`、`'.join(cats['other'][:6])}` 等），需人工判断；把本 issue 链接发给 AI 最省事。")
    tv_ver_same = (t.get("version") == our_ap.get("version_name") and str(t.get("code")) == str(our_ap.get("version_code")))
    desk_ver = d.get("version")
    if desk_ver and desk_ver != our_ap.get("version_name"):
        add(f"- 提醒：hongguo-desktop 上游已是 **{desk_ver}**（官方 APK 签名路径：MetaSec v5 + 嵌套 biz_param），我们的配置跟的是 **hongguoTV 的 {t.get('version') or '?'} 扁平形态**，两者不能直接照搬。")
    if tv_ver_same:
        add(f"- 目前 hongguoTV 仍是 **{t.get('version')}**，与我们的配置一致；**没有证据表明当前线路已失效**，播放正常就可以先不动。")
    add("")

    if candidate and changes:
        sec("候选配置（自动生成，未验证）")
        add("按下面改动（GitHub 网页直接编辑 `config/playback.json` → Commit，1–3 分钟后 App 自动生效）：")
        add("")
        for path_, old, new in changes:
            add(f"- `{path_}`：`{old}` → `{new}`")
        add("")
        add("**怎么用**：")
        add("1. 打开 https://github.com/zhaobinghua283-oss/hongguo-pad/blob/main/config/playback.json → 铅笔图标编辑 → 用下面的完整候选 JSON 全选替换 → Commit changes。")
        add("2. 等 1–3 分钟，手机打开 App 播放一集验证（我的 → 关于软件 → 取流配置 应显示新版本；可点「刷新」立即拉取）。")
        add("3. 如果播放失败或没生效：把 `configVersion` 改回旧值（或 GitHub 网页 History → Revert），把本 issue 链接发给 AI 做代码级适配。")
        add("")
        add("<details><summary>候选 config/playback.json（点击展开）</summary>")
        add("")
        add("```json")
        add(json.dumps(candidate, ensure_ascii=False, indent=2))
        add("```")
        add("")
        add("</details>")
        add("")

    sec("手机怎么处理（三句话）")
    add("1. **只是版本/参数变化**：按上面「候选配置」改 `config/playback.json`，1–3 分钟自动生效（不用发版、不用装包）。")
    add("2. **签名/信封/请求体/取流逻辑变了（代码级）**：改 config 没用，需要改 Kotlin 代码 → 把本 issue 链接发给 AI，改完用 Actions「云端发版」发新版。")
    add("3. **播放正常、没空处理**：先放着不管，等播放出问题再回来看这个 issue；处理完请关闭本 issue，下次上游再变会开新的。")
    add("")
    add("---")
    add(f"*巡检时间：{now} · 状态文件：`.github/upstream-state.json` · 工作流：`.github/workflows/upstream-watch.yml`*")
    return "\n".join(lines) + "\n"


# --------------------------------------------------------------------------- #
# 状态
# --------------------------------------------------------------------------- #
def load_state():
    if not os.path.exists(STATE_PATH):
        return {"schemaVersion": 1, "repos": {}}
    try:
        with open(STATE_PATH, encoding="utf-8-sig") as f:
            data = json.load(f)
        if not isinstance(data, dict) or not isinstance(data.get("repos"), dict):
            raise ValueError("bad state")
        return data
    except Exception as e:
        print(f"[warn] 状态文件读取失败，按首次运行处理：{e}", file=sys.stderr)
        return {"schemaVersion": 1, "repos": {}}


def save_state(state):
    os.makedirs(os.path.dirname(STATE_PATH), exist_ok=True)
    with open(STATE_PATH, "w", encoding="utf-8", newline="\n") as f:
        json.dump(state, f, ensure_ascii=False, indent=2)
        f.write("\n")


# --------------------------------------------------------------------------- #
# main
# --------------------------------------------------------------------------- #
def main():
    try:
        sys.stdout.reconfigure(encoding="utf-8")
        sys.stderr.reconfigure(encoding="utf-8")
    except Exception:
        pass

    ap = argparse.ArgumentParser(description="上游巡检（hongguo-pad）")
    ap.add_argument("--force", action="store_true", help="即使上游没有新提交也生成一份状态报告")
    ap.add_argument("--dry-run", action="store_true", help="只打印 issue 内容，不创建 issue、不写 state")
    args = ap.parse_args()

    token = os.environ.get("GITHUB_TOKEN") or os.environ.get("GH_TOKEN") or ""
    repo_full = os.environ.get("GITHUB_REPOSITORY") or "zhaobinghua283-oss/hongguo-pad"
    if "/" not in repo_full:
        print(f"[error] GITHUB_REPOSITORY 格式不对：{repo_full}", file=sys.stderr)
        return 2

    now = datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%d %H:%M UTC")
    state = load_state()
    prev_repos = state.get("repos", {})
    baseline = not prev_repos

    with open(CONFIG_PATH, encoding="utf-8-sig") as f:
        our_config = json.load(f)

    snaps, params, compares = {}, {}, {}
    for up in UPSTREAMS:
        r = up["repo"]
        st, commits = api_get(token, f"/repos/{r}/commits?per_page=5")
        if st != 200 or not isinstance(commits, list) or not commits:
            print(f"[error] 读取上游 {r} 提交失败：HTTP {st} {str(commits)[:200]}", file=sys.stderr)
            return 3
        head = commits[0]
        snap = {
            "latest": {
                "sha": head["sha"],
                "date": head["commit"]["author"]["date"],
                "message": head["commit"]["message"].splitlines()[0],
                "url": head.get("html_url", ""),
            },
            "recent": [
                {"sha": c["sha"][:8], "date": c["commit"]["author"]["date"], "message": c["commit"]["message"].splitlines()[0], "url": c.get("html_url", "")}
                for c in commits[:5]
            ],
            "release": None,
        }
        st2, rel = api_get(token, f"/repos/{r}/releases/latest")
        if st2 == 200 and isinstance(rel, dict) and rel.get("tag_name"):
            snap["release"] = {"tag": rel["tag_name"], "url": rel.get("html_url", ""), "publishedAt": rel.get("published_at", "")}
        snaps[r] = snap

    changed = [r for r in snaps if prev_repos.get(r, {}).get("sha") and prev_repos[r]["sha"] != snaps[r]["latest"]["sha"]]

    if baseline and not args.force:
        # 首次运行：只记录基线，不发 issue。
        state = {"schemaVersion": 1, "checkedAt": datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"), "repos": {}}
        for r, s in snaps.items():
            state["repos"][r] = {"sha": s["latest"]["sha"], "date": s["latest"]["date"], "message": s["latest"]["message"], "checkedAt": state["checkedAt"]}
        print(f"[baseline] 已记录上游基线（不发提醒）：")
        for r, s in snaps.items():
            print(f"  {r}: {s['latest']['sha'][:8]} {s['latest']['message']}")
        if not args.dry_run:
            save_state(state)
        return 0

    if not changed and not args.force:
        print("上游没有新提交，不提醒。")
        return 0

    for up in UPSTREAMS:
        r = up["repo"]
        params[r] = extract_upstream_params(up, snaps[r], token)
        if r in changed:
            compares[r] = fetch_compare(token, r, prev_repos.get(r, {}).get("sha", ""), snaps[r]["latest"]["sha"])

    tv = params.get("tsukiyo-zero/hongguoTV", {})
    candidate, changes = build_candidate(our_config, tv, datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%S+00:00"))

    body = build_issue_body(state, snaps, params, compares, our_config, args.force, now, candidate, changes)
    date_tag = datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%d")
    if changed:
        title = "[上游巡检] 上游有新提交：" + "、".join(r.split("/")[-1] for r in changed) + f"（{date_tag}）"
    else:
        title = f"[上游巡检·手动] 上游状态报告（{date_tag}）"

    if args.dry_run:
        print("=== TITLE ===")
        print(title)
        print("=== BODY ===")
        print(body)
        return 0

    st, issue = api_post(token, f"/repos/{repo_full}/issues", {"title": title, "body": body})
    if st != 201 or not isinstance(issue, dict) or "number" not in issue:
        print(f"[error] 创建 issue 失败：HTTP {st} {str(issue)[:300]}", file=sys.stderr)
        return 4
    issue_no = issue["number"]
    print(f"[issue] 已创建 #{issue_no}：{issue.get('html_url', '')}")

    checked_at = datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
    state = {"schemaVersion": 1, "checkedAt": checked_at, "lastIssue": issue_no, "lastIssueAt": checked_at, "repos": {}}
    for r, s in snaps.items():
        state["repos"][r] = {
            "sha": s["latest"]["sha"],
            "date": s["latest"]["date"],
            "message": s["latest"]["message"],
            "checkedAt": checked_at,
            "lastIssue": issue_no,
        }
    save_state(state)
    print(f"[state] 已写回 {STATE_PATH}")
    return 0


def fetch_compare(token, repo, base, head):
    if not base or base == head:
        return None
    st, data = api_get(token, f"/repos/{repo}/compare/{base}...{head}")
    if st != 200 or not isinstance(data, dict):
        return {"error": f"HTTP {st}"}
    return {
        "status": data.get("status", ""),
        "aheadBy": data.get("ahead_by", 0),
        "commits": [
            {"sha": c["sha"][:8], "message": c["commit"]["message"].splitlines()[0], "date": c["commit"]["author"]["date"], "url": c.get("html_url", "")}
            for c in data.get("commits", [])[:10]
        ],
        "files": [
            {
                "filename": f["filename"],
                "status": f.get("status", ""),
                "additions": f.get("additions", 0),
                "deletions": f.get("deletions", 0),
                "patch": (f.get("patch") or "")[:20000] if f.get("patch") is not None else None,
            }
            for f in (data.get("files") or [])
        ],
    }


if __name__ == "__main__":
    sys.exit(main())
