#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
0.25.0：OpenCode 自定义供应商配置助手（Termux 侧，仅用 Python 标准库）。

设计约束（安全）：
- 本脚本只读写 ~/.config/opencode/opencode.json 里的非密钥配置；
  不接收、不记录、不输出任何 API Key（密钥由 App 直接存入 OpenCode 凭据库）。
- 输出写到 /sdcard/Download/opencode/provider_helper_result.json，供 App 轮询；
  写入前先写同目录临时文件再 os.replace 原子替换。
- 修改 opencode.json 前备份到同目录 opencode.json.bak（权限 600），
  临时文件 fsync 后替换，最终 chmod 600；保留 plugins/mcp 等其他顶层字段。

用法（由 App 通过 Termux RUN_COMMAND 调用）：
  python3 opencode-provider-helper.py <action> <base64url(json)>
action: ping | list | upsert | delete
"""
import base64
import json
import os
import re
import shutil
import sys
import time
import urllib.parse

RESULT_DIR = "/sdcard/Download/opencode"
RESULT_PATH = RESULT_DIR + "/provider_helper_result.json"
HELPER_VERSION = 1
DEFAULT_PACKAGE = "@opencode/ai/providers/openai-compatible"
ID_RE = re.compile(r"^[A-Za-z0-9][A-Za-z0-9._-]{0,63}$")


def termux_home():
    home = os.environ.get("HOME", "")
    if home and os.path.isdir(home):
        return home
    # 脚本默认安装在 ~/.config/opencode/ 下，可由脚本路径反推 HOME
    here = os.path.abspath(__file__)
    guess = os.path.dirname(os.path.dirname(os.path.dirname(here)))
    if os.path.isdir(guess):
        return guess
    return "/data/data/com.termux/files/home"


def config_path():
    return os.path.join(termux_home(), ".config", "opencode", "opencode.json")


def load_config(path):
    if not os.path.exists(path):
        return {}
    with open(path, "r", encoding="utf-8") as f:
        text = f.read().strip()
    if not text:
        return {}
    data = json.loads(text)
    if not isinstance(data, dict):
        raise ValueError("opencode.json 顶层不是 JSON 对象")
    return data


def save_config(path, data):
    parent = os.path.dirname(path)
    os.makedirs(parent, exist_ok=True)
    if os.path.exists(path):
        try:
            bak = path + ".bak"
            shutil.copyfile(path, bak)
            os.chmod(bak, 0o600)
        except Exception:
            pass
    tmp = path + ".tmp." + str(os.getpid())
    fd = os.open(tmp, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600)
    try:
        with os.fdopen(fd, "w", encoding="utf-8") as f:
            json.dump(data, f, ensure_ascii=False, indent=2)
            f.write("\n")
            f.flush()
            os.fsync(f.fileno())
        os.replace(tmp, path)
    finally:
        try:
            if os.path.exists(tmp):
                os.remove(tmp)
        except Exception:
            pass
    os.chmod(path, 0o600)


def custom_providers(data):
    """从 opencode.json 的 providers 里提取非密钥元数据，按 id 排序。"""
    out = []
    provs = data.get("providers")
    if not isinstance(provs, dict):
        return out
    for pid, p in provs.items():
        if not isinstance(pid, str) or not isinstance(p, dict):
            continue
        st = p.get("settings")
        if not isinstance(st, dict):
            st = {}
        base_url = st.get("baseURL")
        if not isinstance(base_url, str):
            base_url = ""
        models = []
        ms = p.get("models")
        if isinstance(ms, dict):
            for mid, m in ms.items():
                if not isinstance(mid, str):
                    continue
                name = mid
                if isinstance(m, dict) and isinstance(m.get("name"), str) and m.get("name"):
                    name = m["name"]
                models.append({"id": mid, "name": name})
        name = p.get("name")
        if not isinstance(name, str) or not name.strip():
            name = pid
        pkg = p.get("package")
        if not isinstance(pkg, str):
            pkg = DEFAULT_PACKAGE
        out.append({
            "id": pid,
            "name": name,
            "baseURL": base_url,
            "package": pkg,
            "models": models,
        })
    out.sort(key=lambda x: x["id"].lower())
    return out


def normalize_base_url(url):
    url = (url or "").strip()
    if not url:
        raise ValueError("Base URL 不能为空")
    u = urllib.parse.urlparse(url)
    if u.scheme not in ("http", "https") or not u.netloc:
        raise ValueError("Base URL 必须以 http:// 或 https:// 开头且包含主机名")
    return url.rstrip("/")


def normalize_models(raw):
    models = []
    seen = set()
    if raw is None:
        return models
    if not isinstance(raw, list):
        raise ValueError("models 必须是数组")
    for item in raw:
        if isinstance(item, dict):
            mid = str(item.get("id", "")).strip()
            mname = str(item.get("name", "") or mid).strip()
        else:
            mid = str(item or "").strip()
            mname = mid
        if not mid:
            continue
        if any(ch in mid for ch in ("\x00", "\n", "\r")):
            raise ValueError("模型 ID 含有非法字符")
        if mid in seen:
            continue
        seen.add(mid)
        models.append((mid, mname or mid))
    return models


def do_upsert(req):
    pid = str(req.get("providerID", "")).strip()
    if not ID_RE.match(pid):
        raise ValueError("供应商 ID 只能用字母/数字开头，包含字母数字 . _ -，最长 64 位")
    name = str(req.get("name", "") or pid).strip() or pid
    base_url = normalize_base_url(req.get("baseURL", ""))
    models = normalize_models(req.get("models", []))

    path = config_path()
    data = load_config(path)
    provs = data.get("providers")
    if provs is None:
        provs = {}
        data["providers"] = provs
    if not isinstance(provs, dict):
        raise ValueError("opencode.json 中 providers 字段不是对象，已停止修改")

    existing = provs.get(pid)
    if not isinstance(existing, dict):
        existing = {}
    old_models = existing.get("models")
    if not isinstance(old_models, dict):
        old_models = {}
    old_settings = existing.get("settings")
    if not isinstance(old_settings, dict):
        old_settings = {}

    new_models = {}
    for mid, mname in models:
        prev = old_models.get(mid)
        if isinstance(prev, dict):
            entry = dict(prev)
            if not isinstance(entry.get("name"), str) or not entry.get("name"):
                entry["name"] = mname
        else:
            entry = {"name": mname}
        new_models[mid] = entry

    new_settings = dict(old_settings)
    new_settings["baseURL"] = base_url

    entry = dict(existing)
    entry["name"] = name
    pkg = entry.get("package")
    if not isinstance(pkg, str) or not pkg.strip():
        entry["package"] = DEFAULT_PACKAGE
    entry["settings"] = new_settings
    entry["models"] = new_models
    provs[pid] = entry

    save_config(path, data)
    return ("已保存供应商 " + name, data)


def do_delete(req):
    pid = str(req.get("providerID", "")).strip()
    if not ID_RE.match(pid):
        raise ValueError("供应商 ID 不合法")
    path = config_path()
    data = load_config(path)
    provs = data.get("providers")
    if isinstance(provs, dict) and pid in provs:
        del provs[pid]
        if not provs:
            data.pop("providers", None)
        save_config(path, data)
        return ("已删除供应商 " + pid, data)
    return ("供应商不存在，无需删除", data)


def write_result(result):
    try:
        os.makedirs(RESULT_DIR, exist_ok=True)
    except Exception:
        pass
    tmp = RESULT_PATH + ".tmp." + str(os.getpid())
    try:
        with open(tmp, "w", encoding="utf-8") as f:
            json.dump(result, f, ensure_ascii=False)
            f.flush()
        try:
            os.replace(tmp, RESULT_PATH)
        except Exception:
            # 个别共享存储挂载不支持同目录 rename：退回直接覆写
            with open(RESULT_PATH, "w", encoding="utf-8") as f:
                json.dump(result, f, ensure_ascii=False)
                f.flush()
    finally:
        try:
            if os.path.exists(tmp):
                os.remove(tmp)
        except Exception:
            pass


def decode_request(arg):
    if not arg:
        return {}
    pad = "=" * ((4 - len(arg) % 4) % 4)
    raw = base64.urlsafe_b64decode(arg + pad)
    obj = json.loads(raw.decode("utf-8"))
    if not isinstance(obj, dict):
        raise ValueError("请求不是 JSON 对象")
    return obj


def main():
    action = sys.argv[1] if len(sys.argv) > 1 else ""
    b64 = sys.argv[2] if len(sys.argv) > 2 else ""
    request_id = ""
    result = {
        "helperVersion": HELPER_VERSION,
        "ts": int(time.time() * 1000),
        "requestId": "",
        "action": action,
        "ok": False,
        "message": "",
        "providers": [],
    }
    try:
        req = decode_request(b64)
        request_id = str(req.get("requestId", "") or "")
        result["requestId"] = request_id
        path = config_path()
        if action == "ping":
            data = load_config(path)
            result["ok"] = True
            result["message"] = "ok"
            result["providers"] = custom_providers(data)
            result["configExists"] = os.path.exists(path)
            result["configPath"] = path
        elif action == "list":
            data = load_config(path)
            result["ok"] = True
            result["message"] = "ok"
            result["providers"] = custom_providers(data)
            result["configExists"] = os.path.exists(path)
        elif action == "upsert":
            msg, data = do_upsert(req)
            result["ok"] = True
            result["message"] = msg
            result["providers"] = custom_providers(data)
        elif action == "delete":
            msg, data = do_delete(req)
            result["ok"] = True
            result["message"] = msg
            result["providers"] = custom_providers(data)
        else:
            result["message"] = "未知操作: " + str(action)
    except Exception as e:
        result["ok"] = False
        msg = str(e)
        if request_id and request_id in msg:
            msg = msg.replace(request_id, "***")
        result["message"] = msg or e.__class__.__name__
    write_result(result)


if __name__ == "__main__":
    main()
