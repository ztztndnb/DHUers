# -*- coding: utf-8 -*-
"""远程验证码 OCR 客户端。

── 设计前提（2026-11-26 实测得出，别再走弯路）────────────────────────

1. **session 必须留在手机，服务端只做识别。**
   实测过「服务端取图 + 服务端登录」这条路，走不通：
   /captcha 返回的 cookies 里 `student.urpSoft.cn` 才是真 JSESSIONID
   （同名字段 JSESSIONID 是假线索），注入后能拿到登录页，
   但服务端 /login 成功后**不返回任何 cookie**，登录态锁死在它进程里，
   手机拿不到，也就取不了成绩。

   所以正确分工是：
       手机：GET /img/captcha.jpg 建 session、GET /login 拿 token、POST 提交
       服务端：收一张 base64 图，回 {"guess": "xxxx"}

2. **必须用手机自己的 session 提交。**
   让手机去 GET /login 会刷新验证码绑定，
   服务端刚认出来的结果立刻作废（实测 badCaptcha）。

3. 服务端没提供 /ocr 接口时，这里返回 None，
   上层自动回落到「用户手输」，现有流程完全不受影响。

── 服务端需要的接口 ──────────────────────────────────────────────────

    POST /ocr
    Header: X-Token: <token>
    Body  : {"image": "<base64 jpg，不带 data:image/... 前缀>"}
    返回  : {"guess": "a1b2", "confidence": 0.93}

识别率参考（服务端 /stats 实测）：
    ok4_rate 75.9%   手动标注真实准确率 56.4%
手机本地 ddddocr 实测 87.5%，更高但需要 90MB 的 onnxruntime。

── 第二后端：OCR.space（2026-12-07 实测）──────────────────────────────

配置 provider="ocrspace" + ocrspace_key="<自己的免费 key>" 后启用。
不配就仍走自建 /ocr，行为与以前完全一致。

实测记录（tgu 真验证码，180x60，4 位）：
    · 共享 demo key "helloworld"：3 张里 1 张给 4 位、1 张空、
      1 张给 5 位（长度就错）；4 倍放大后再传，直接把
      "this demo key is for testing only" 的提示文案当成正文返回。
      → 共享 key 只能验证链路，不能上生产。
    · 必须自己注册 key：https://ocr.space/ocrapi/freekey
    · 免费层额度约 25000 次/月、500 次/天，文件 ≤1MB。
    · 通用文档 OCR 对带噪点/扭曲的验证码准确率明显低于 ddddocr，
      建议先用自己的 key 跑 20 张样本比对，再决定是否切为主力。
"""
import base64
import json
import os
import time
import urllib.error
import urllib.parse
import urllib.request
import uuid

# 默认配置；App 侧可通过 configure() 覆盖
_DEFAULT_BASE = "http://de2.nodaroo.fun:26020"
_DEFAULT_TOKEN = ""   # 不再内置共享凭据，只走 /token/issue 申领
_UA = "tgu-captcha-client/1.0"
_OCRSPACE_URL = "https://api.ocr.space/parse/image"

_CFG = {
    "base": _DEFAULT_BASE,
    "token": _DEFAULT_TOKEN,
    "enabled": True,     # 关掉就完全走手输
    "timeout": 25,       # 单次请求超时（秒）
    "min_conf": 0.0,     # 低于此置信度视为识别失败，回落手输
    "last_error": "",
    "provider": "selfhost",   # selfhost | ocrspace
    "ocrspace_key": "",       # provider=ocrspace 时必填
    "code_len": 4,            # 验证码位数，OCR.space 结果按此裁剪
}


def configure(base=None, token=None, enabled=None, timeout=None, min_conf=None,
              provider=None, ocrspace_key=None, code_len=None):
    """覆盖远程 OCR 配置。传 None 表示该项不变。"""
    if base is not None:
        _CFG["base"] = str(base).rstrip("/")
    if token is not None:
        _CFG["token"] = str(token)
    if enabled is not None:
        _CFG["enabled"] = bool(enabled)
    if timeout is not None:
        _CFG["timeout"] = int(timeout)
    if min_conf is not None:
        _CFG["min_conf"] = float(min_conf)
    if provider is not None:
        _CFG["provider"] = str(provider)
    if ocrspace_key is not None:
        _CFG["ocrspace_key"] = str(ocrspace_key)
    if code_len is not None:
        _CFG["code_len"] = int(code_len)
    return dict(_CFG)


def config():
    return {k: v for k, v in _CFG.items()}


def last_error() -> str:
    """上一次识别失败的原因，供界面展示。空字符串表示没出错。"""
    return _CFG.get("last_error", "")


def _post(path, body, timeout, tries=3, _auth_retried=False):
    """带重试的 JSON POST。返回 dict；失败抛异常。"""
    tok = _ensure_token()
    if not tok:
        raise RuntimeError(_CFG.get("last_error") or "没有可用的 OCR 凭据")
    url = _CFG["base"] + path
    payload = json.dumps(body).encode("utf-8")
    headers = {
        "Content-Type": "application/json",
        "X-Token": tok,
        "User-Agent": _UA,
    }
    last = None
    for i in range(tries):
        try:
            req = urllib.request.Request(url, data=payload, headers=headers)
            with urllib.request.urlopen(req, timeout=timeout) as resp:
                return json.loads(resp.read().decode("utf-8", "replace"))
        except urllib.error.HTTPError as e:
            # 401/403：token 失效（被停用 / 服务端换发过），清缓存重新申领后重试一次
            if e.code in (401, 403) and not _auth_retried:
                _token_reset()
                if _ensure_token():
                    return _post(path, body, timeout, tries, _auth_retried=True)
                raise RuntimeError("OCR 设备凭据失效，需要重新授权")
            if e.code == 401:
                raise RuntimeError("OCR 服务 Token 无效")
            last = e
        except Exception as e:          # 网络抖动 / 超时
            last = e
        if i < tries - 1:
            time.sleep(1.2 * (i + 1))
    raise RuntimeError("OCR 服务不可用：%s" % type(last).__name__)



# ── 每设备独立 token（网关 /token/issue）────────────────────────────
_STATE_PATH = None
_TOKEN = {"value": None, "next_try": 0.0}


def set_state_path(path: str):
    """由 urp_bridge.configure 注入，通常为 files/urp/ocr_token.json。"""
    global _STATE_PATH
    _STATE_PATH = path or None


def _state_load() -> dict:
    if not _STATE_PATH:
        return {}
    try:
        with open(_STATE_PATH, "r", encoding="utf-8") as f:
            d = json.load(f)
        return d if isinstance(d, dict) else {}
    except (OSError, ValueError):
        return {}


def _state_save(d: dict):
    if not _STATE_PATH:
        return
    try:
        os.makedirs(os.path.dirname(_STATE_PATH), exist_ok=True)
        with open(_STATE_PATH, "w", encoding="utf-8") as f:
            json.dump(d, f)
    except OSError:
        pass


def _token_reset():
    """服务端换了 token（被停用/换发）时，清掉本地缓存，下次重新申领。"""
    _TOKEN["value"] = None
    _TOKEN["next_try"] = 0.0
    st = _state_load()
    if st.get("token"):
        st["token"] = ""
        _state_save(st)


def _device_id() -> str:
    st = _state_load()
    dev = str(st.get("device") or "")
    if len(dev) < 16:
        dev = uuid.uuid4().hex
        st["device"] = dev
        _state_save(st)
    return dev


def _ensure_token() -> str:
    """本次请求要用的 token。

    优先用本机已申领的独立 token；没有就向 /token/issue 申领一次；
    申领失败（旧服务 404 / 网络问题）回落到内置 token，并冷却 5 分钟。
    """
    if _TOKEN["value"]:
        return _TOKEN["value"]
    st = _state_load()
    tok = str(st.get("token") or "")
    if tok:
        _TOKEN["value"] = tok
        return tok
    if time.time() < _TOKEN["next_try"]:
        return _CFG["token"]
    _TOKEN["next_try"] = time.time() + 300
    try:
        dev = _device_id()
        body = json.dumps({"device": dev}).encode("utf-8")
        req = urllib.request.Request(
            _CFG["base"] + "/token/issue", data=body, method="POST",
            headers={"Content-Type": "application/json", "User-Agent": _UA},
        )
        with urllib.request.urlopen(req, timeout=10) as resp:
            obj = json.loads(resp.read().decode("utf-8", "replace"))
        tok = str(obj.get("token") or "").strip()
        if tok:
            st.update({"device": dev, "token": tok})
            _state_save(st)
            _TOKEN["value"] = tok
            return tok
        if str(obj.get("status") or "") == "pending":
            _CFG["last_error"] = "设备待管理员批准，批准后重新打开 App 即可"
            _TOKEN["next_try"] = time.time() + 60
            return ""
    except Exception as exc:
        _CFG["last_error"] = "token 申领失败：%s" % str(exc)[:80]
    return _CFG["token"]


# ── OCR.space 后端 ───────────────────────────────────────────────────

def _multipart(fields, file_field, filename, filedata, content_type):
    """手写 multipart/form-data，避免依赖 requests。"""
    boundary = "----tguocr" + uuid.uuid4().hex
    out = bytearray()
    for k, v in fields.items():
        out += ("--%s\r\nContent-Disposition: form-data; name=\"%s\"\r\n\r\n%s\r\n"
                % (boundary, k, v)).encode("utf-8")
    out += ("--%s\r\nContent-Disposition: form-data; name=\"%s\"; filename=\"%s\"\r\n"
            "Content-Type: %s\r\n\r\n" % (boundary, file_field, filename, content_type)).encode("utf-8")
    out += filedata
    out += ("\r\n--%s--\r\n" % boundary).encode("utf-8")
    return bytes(out), "multipart/form-data; boundary=%s" % boundary


def _recognize_ocrspace(image_bytes) -> dict:
    key = (_CFG.get("ocrspace_key") or "").strip()
    if not key:
        return {"ok": False, "guess": "", "confidence": 0.0,
                "reason": "未配置 OCR.space key", "provider": "ocrspace"}

    fields = {
        "apikey": key,
        "language": "eng",
        "OCREngine": "2",      # 2 = 对单行短文本更稳；3 需付费额度
        "scale": "true",
        "isOverlayRequired": "false",
        "detectOrientation": "false",
    }
    body, ctype = _multipart(fields, "file", "captcha.jpg", image_bytes, "image/jpeg")
    req = urllib.request.Request(_OCRSPACE_URL, data=body, method="POST",
                                 headers={"Content-Type": ctype, "User-Agent": _UA})
    t0 = time.time()
    with urllib.request.urlopen(req, timeout=_CFG["timeout"]) as resp:
        r = json.loads(resp.read().decode("utf-8", "replace"))
    ms = int((time.time() - t0) * 1000)

    if r.get("IsErroredOnProcessing"):
        detail = r.get("ErrorMessage") or r.get("ErrorDetails") or "OCR.space 处理失败"
        return {"ok": False, "guess": "", "confidence": 0.0,
                "reason": str(detail)[:200], "provider": "ocrspace"}

    text = ""
    results = r.get("ParsedResults") or []
    if results:
        text = str(results[0].get("ParsedText") or "")

    # 只保留字母数字，过滤 OCR.space 塞进来的提示文案
    cleaned = "".join(ch for ch in text if ch.isalnum())
    if "testingonly" in cleaned.lower() or "freeocr" in cleaned.lower():
        return {"ok": False, "guess": "", "confidence": 0.0,
                "reason": "共享 demo key 返回了提示文案，请换用自己的 key",
                "provider": "ocrspace"}

    want = max(1, int(_CFG.get("code_len") or 4))
    guess = cleaned[:want]
    if len(guess) < want:
        return {"ok": False, "guess": guess, "confidence": 0.0,
                "reason": "识别结果长度不足（%d/%d）" % (len(guess), want),
                "provider": "ocrspace"}

    # OCR.space 不给逐字置信度，长度正确即视为可用
    return {"ok": True, "guess": guess, "confidence": 1.0,
            "reason": "", "ms": ms, "provider": "ocrspace"}


def recognize(image_bytes) -> dict:
    """识别一张验证码图片。

    返回 {"ok": bool, "guess": str, "confidence": float, "reason": str}
    ok=False 时 guess 为空，上层应当回落到手输。

    这个函数**从不抛异常**——OCR 失败不该让整个登录流程崩掉，
    最坏情况就是退回到用户手输。
    """
    if not image_bytes:
        return {"ok": False, "guess": "", "confidence": 0.0, "reason": "空图片"}
    if not _CFG["enabled"]:
        return {"ok": False, "guess": "", "confidence": 0.0, "reason": "远程识别已关闭"}

    if _CFG.get("provider") == "ocrspace":
        try:
            return _recognize_ocrspace(image_bytes)
        except Exception as exc:
            _CFG["last_error"] = str(exc)
            return {"ok": False, "guess": "", "confidence": 0.0,
                    "reason": "OCR.space 请求失败：%s" % str(exc)[:160],
                    "provider": "ocrspace"}

    try:
        b64 = base64.b64encode(image_bytes).decode("ascii")
        t0 = time.time()
        r = _post("/ocr", {"image": b64}, _CFG["timeout"])
        ms = int((time.time() - t0) * 1000)
    except Exception as exc:
        msg = str(exc)
        _CFG["last_error"] = msg
        return {"ok": False, "guess": "", "confidence": 0.0, "reason": msg}

    guess = str(r.get("guess") or "").strip()
    conf = float(r.get("confidence") or 0.0)
    _CFG["last_error"] = ""

    # 服务端可能返回 error 字段（比如认不出来）
    if not guess:
        return {"ok": False, "guess": "", "confidence": conf,
                "reason": str(r.get("error") or "服务端没有返回识别结果")}

    if conf < _CFG["min_conf"]:
        return {"ok": False, "guess": guess, "confidence": conf,
                "reason": "置信度 %.2f 低于阈值 %.2f" % (conf, _CFG["min_conf"])}

    return {"ok": True, "guess": guess, "confidence": conf, "reason": "", "ms": ms}


def available() -> bool:
    """探测 /ocr 接口是否已经就绪。

    服务端还没加这个接口时会 404，这里返回 False，上层直接走手输，
    不必每次都白等一次超时。
    """
    if not _CFG["enabled"]:
        return False
    if _CFG.get("provider") == "ocrspace":
        return bool((_CFG.get("ocrspace_key") or "").strip())
    try:
        # 传一个极小的假图，只看接口是否存在
        # 404 = 未实现；400/200 = 接口在，能接受请求
        b64 = base64.b64encode(b"\xff\xd8\xff\xd9").decode("ascii")
        req = urllib.request.Request(
            _CFG["base"] + "/ocr",
            data=json.dumps({"image": b64}).encode("utf-8"),
            headers={
                "Content-Type": "application/json",
                "X-Token": _ensure_token(),
                "User-Agent": _UA,
            },
        )
        with urllib.request.urlopen(req, timeout=8) as resp:
            return resp.status != 404
    except urllib.error.HTTPError as e:
        return e.code != 404
    except Exception:
        return False
