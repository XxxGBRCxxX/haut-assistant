package com.haut.assistant.ai

/**
 * **给代码工具用的 Python 小库**（2026-12-03 用户要求「增加一个 Python 库」）。
 *
 * Android 上没有现成的 Python 环境，装包也无从谈起；能确定拿到的只有标准库
 * （`json` / `urllib` / `os` / `hashlib`…）。所以这里的"库"是**跟着工具一起落盘的一个
 * `haut.py`**：代码工具只要 `from haut import ...` 就能用下面这些函数，
 * 不用每段脚本都写一遍读参数、拼 URL、读文件。
 *
 * ## 里面有啥
 * | 名字 | 作用 |
 * |---|---|
 * | `ARGS` / `arg(k, 默认)` | 工具调用传进来的参数（JSON） |
 * | `home()` | 应用私有目录（脚本能读写的地方） |
 * | `say(x)` | 把结果写进 stdout（= 工具返回值） |
 * | `http_text(url, data=None, headers=None)` | 发请求，回文本 |
 * | `http_json(url, …)` | 发请求，回解析好的对象 |
 * | `read_text(name)` / `write_text(name, s)` | 读写 `home()` 下的文件（自动建目录） |
 * | `sha256(bytes)` | 十六进制摘要 |
 *
 * ## 边界（写进注释也是给模型看的）
 * 这个解释器**没有网络权限之外的特殊能力**：它跑在应用沙箱里，读不到别的应用的私有目录，
 * 也碰不到系统设置。SAF 工作区（用户选的那个目录）Python 读不到 —— 那是 ContentProvider，
 * 要用应用里的 `file.*` 工具。
 */
object PyLib {

    /** 每次跑代码工具时写到 `filesDir/py/haut.py` 的那一份。 */
    val PRELUDE: String = """
# haut.py —— HAUT给代码工具准备的小库（自动生成，别手改）
import json, os, urllib.request, urllib.parse, hashlib, time

ARGS = json.loads(os.environ.get("HAUT_ARGS") or "{}")


def arg(name, default=""):
    v = ARGS.get(name)
    return default if v is None else v


def home():
    return os.environ.get("HAUT_HOME") or os.getcwd()


def say(*parts):
    print(" ".join(str(p) for p in parts))


def http_text(url, data=None, headers=None, timeout=15):
    body = None
    if data is not None:
        body = urllib.parse.urlencode(data).encode() if isinstance(data, dict) else str(data).encode()
    req = urllib.request.Request(url, data=body, headers=headers or {})
    with urllib.request.urlopen(req, timeout=timeout) as r:
        raw = r.read()
    for enc in ("utf-8", "gbk", "latin-1"):
        try:
            return raw.decode(enc)
        except Exception:
            pass
    return raw.decode("utf-8", "replace")


def http_json(url, data=None, headers=None, timeout=15):
    return json.loads(http_text(url, data, headers, timeout))


def _path(name):
    p = os.path.join(home(), name)
    d = os.path.dirname(p)
    if d and not os.path.isdir(d):
        os.makedirs(d, exist_ok=True)
    return p


def read_text(name):
    with open(_path(name), "r", encoding="utf-8") as f:
        return f.read()


def write_text(name, text):
    with open(_path(name), "w", encoding="utf-8") as f:
        f.write(text)
    return _path(name)


def sha256(data):
    if isinstance(data, str):
        data = data.encode("utf-8")
    return hashlib.sha256(data).hexdigest()
""".trimIndent()

    /**
     * **Python 库里的现成工具**（管理器里一键添加）。
     *
     * 每个都是能直接跑的短脚本：`ARGS` 由 [PRELUDE] 提供。
     * 名字会走 `ToolPlugin.normalizeName`，所以都用 ASCII。
     */
    data class Sample(
        val name: String,
        val title: String,
        val desc: String,
        val code: String
    )

    val SAMPLES: List<Sample> = listOf(
        Sample(
            "calc",
            "算一算",
            "四则运算与幂（只认数字和运算符，不 eval 任意代码）",
            """
from haut import arg, say
expr = str(arg("expr", "1+2*3"))
allowed = set("0123456789+-*/(). %")
if any(ch not in allowed for ch in expr):
    say("只支持数字和 + - * / ( ) . %")
else:
    try:
        say(expr, "=", eval(expr, {"__builtins__": {}}, {}))
    except Exception as e:
        say("算不了：", e)
""".trimIndent()
        ),
        Sample(
            "text_stat",
            "文本统计",
            "字数、行数、词频前五",
            """
from haut import arg, say
import re
text = str(arg("text", ""))
if not text:
    say("把 text 传进来")
else:
    words = re.findall(r"[\w']+", text.lower())
    freq = {}
    for w in words:
        freq[w] = freq.get(w, 0) + 1
    top = sorted(freq.items(), key=lambda kv: -kv[1])[:5]
    say("字数", len(text), "行数", text.count(chr(10)) + 1, "词数", len(words))
    say("高频：", "、".join(w + "(" + str(n) + ")" for w, n in top))
""".trimIndent()
        ),
        Sample(
            "http_json",
            "取一段 JSON",
            "GET 一个接口并按字段名取值",
            """
from haut import arg, http_json, say
url = str(arg("url", ""))
key = str(arg("key", ""))
if not url:
    say("把 url 传进来")
else:
    try:
        data = http_json(url, headers={"User-Agent": "haut-assistant"})
        if key:
            cur = data
            for part in key.split("."):
                cur = cur[int(part)] if isinstance(cur, list) else cur.get(part)
            say(key, "=", cur)
        else:
            say(str(data)[:1500])
    except Exception as e:
        say("请求失败：", e)
""".trimIndent()
        ),
        Sample(
            "hash_file",
            "算文件指纹",
            "读应用目录里的文件算 SHA-256",
            """
from haut import arg, read_text, sha256, say
name = str(arg("name", ""))
if not name:
    say("把 name 传进来（应用目录里的文件名）")
else:
    try:
        say(sha256(read_text(name)))
    except Exception as e:
        say("读不到：", e)
""".trimIndent()
        ),
        Sample(
            "md_table",
            "JSON 转表格",
            "把 JSON 数组画成 Markdown 表格",
            """
from haut import arg, say
import json
raw = str(arg("json", "[]"))
try:
    rows = json.loads(raw)
    if not isinstance(rows, list) or not rows:
        say("要一个非空 JSON 数组")
    else:
        keys = list(rows[0].keys())
        say("| " + " | ".join(keys) + " |")
        say("|" + "---|" * len(keys))
        for r in rows[:20]:
            say("| " + " | ".join(str(r.get(k, "")) for k in keys) + " |")
except Exception as e:
    say("解析失败：", e)
""".trimIndent()
        )
    )
}
