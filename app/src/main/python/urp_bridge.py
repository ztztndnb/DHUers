"""URP 教务系统适配层（jwxs.tiangong.edu.cn 实测）。

协议（全部基于真实抓包验证）：
  1. GET  /login                     → 拿 tokenValue（隐藏字段）+ 建立会话
  2. GET  /img/captcha.jpg           → 验证码 JPEG（同一会话）
  3. POST /j_spring_security_check   → j_username / j_password / j_captcha / lang=zh / tokenValue
     成功：302 → /index
     验证码错：302 → /login?errorCode=badCaptcha
     密码错：  302 → /login?errorCode=badCredentials
  4. GET  /student/courseSelect/thisSemesterCurriculum/ajaxStudentSchedule/callback
     → {xkxx:[{课程键:{...}}], dateList:[...], allUnits, jcsjbs, csz, rwbgLists}

密码哈希（页面 onclick 的精确语义，hex_md5 的 ver 参数控制是否加盐）：
  hex_md5(s, ver) = md5(s + (ver == "1.8" ? "" : "{Urp602019}"))
  j_password = hex_md5(hex_md5(pw), "1.8") + "*" + hex_md5(hex_md5(pw, "1.8"), "1.8")
  → 前段 = md5(md5(pw + SALT))，后段 = md5(md5(pw))
  实测（2026-11，用本人学号）可登录成功。

排课字段（timeAndPlaceList 元素）：
  classDay            星期（1-7）
  classSessions       起始节（1-12）
  continuingSession   连堂节数
  classWeek           24 位周次位图字符串，"0011111..." 每位一周
  weekDescription     可读周次 "3-16周"
  campusName          校区
  teachingBuildingName 教学楼
  classroomName       教室
  coureName           课程名（服务端拼写就是 coureName）
  courseTeacher       教师（可能为空，需回落到外层 attendClassTeacher）
"""

import hashlib
import http.cookiejar
import json
import os
import re
import time
from html.parser import HTMLParser

import requests

try:
    import captcha_ocr as _ocr
except Exception:      # OCR 模块缺失时静默降级，不影响主流程
    _ocr = None

try:
    import ocr_probe as _ocr_probe
except Exception:
    _ocr_probe = None

try:
    import urp_json as _uj
except Exception:
    _uj = None

UA = (
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
    "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
)

SALT = "{Urp602019}"

# 进程内会话缓存：key = base_url，用于「取验证码 → 登录」这一段交互
_SESSIONS = {}

# 最近一次成功请求拿到的完整 cookie 快照（base_url -> {name: value}）。
# CookieJar 的写回在部分实现下不可靠，_hdr() 优先用这份快照拼 Cookie 头。
_COOKIE_SNAP = {}

# ★ 这里曾有一个 _CAMPUS_OK 缓存（base_url -> campus_no），用来「切过一次就不再校验」。
#   已彻底删除：教务的服务端会话会被其它调用（切校区 / 成绩 / 座位）改掉，
#   一旦短路校验，就会出现「请求东区、返回北区数据、result=ok」这种静默错配
#   （真机 fc_timing.log 实测过两次）。现在每次 GET 后都校验 curxqm，见 free_classroom_fetch。

# 免证书 SSLContext 只建一次（原来每次调用都重建，白白重载 CA 与上下文）。
# 15s：教务站实测可达性差，25s 会让失败路径最坏拖到 200s。
_SSL_CTX = None

# 「POST 只读响应头即生效」是否已被实测证实（base_url -> bool）。
# ★ 为什么要记：单栋返回空数组时，无法区分「该栋真没空闲教室」与
#   「只读头没生效导致服务端没写 position」。前者是正常业务结果，后者需要
#   读正文重试。既然绝大多数抓取都证明只读头有效，就没必要为每个空楼栋
#   白付一轮 POST+GET（真机实测北区 003 多花了 430ms）。
#   一旦某次回退读正文后拿到了非空数据，说明这台服务端确实要求读正文，
#   就把标记置 False，永久回到「总是读正文」。
_BODY_SKIP_OK = {}


def _ssl_ctx():
    """复用免证书 SSLContext；构造失败返回 None，交由标准库用默认上下文，不炸主流程。"""
    global _SSL_CTX
    if _SSL_CTX is None:
        try:
            import ssl as _ssl
            _SSL_CTX = _ssl._create_unverified_context()
        except Exception:
            return None
    return _SSL_CTX

# 会话落盘目录：由 Kotlin 侧启动时通过 configure() 注入（通常是 files/urp）。
# 没有它，Chaquopy 解释器一重启就得重新输验证码，后台轮询成绩/考试根本无从谈起；
# 有了它，登录一次后 cookie 常驻磁盘，冷启动直接复活会话。
_COOKIE_DIR = None


def configure(cookie_dir: str):
    """注入 cookie 落盘目录。Kotlin 侧传 context.filesDir/urp 这样的一级目录。"""
    global _COOKIE_DIR
    d = (cookie_dir or "").strip()
    if not d:
        return
    try:
        os.makedirs(d, exist_ok=True)
    except Exception:
        return
    _COOKIE_DIR = d
    # 每设备 OCR token 与 cookie 放在同一目录，冷启动直接复用
    try:
        import captcha_ocr as _ocrmod
        _ocrmod.set_state_path(os.path.join(d, "ocr_token.json"))
    except Exception:
        pass


def cookie_dir() -> str:
    return _COOKIE_DIR or ""


def _cookie_path(base: str):
    if not _COOKIE_DIR:
        return None
    return os.path.join(_COOKIE_DIR, "urp_%s.lwp" % _md5(base)[:16])


def _new_session():
    """建一个裸会话（带 URP 需要的默认头与免证书），不请求任何 URL。"""
    sess = requests.Session()
    sess.headers.update({
        "User-Agent": UA,
        "Accept-Language": "zh-CN,zh;q=0.9",
    })
    sess.verify = False
    return sess


def _load_cookies(sess, base: str) -> bool:
    """从磁盘恢复 cookie。返回是否真的恢复了条目。

    ★ 恢复时把 path 一律归一到 /。
    旧版本落盘的 cookie 里，JSESSIONID 的 path 被写成了 /img
    （服务端下发时不带 Path，http.cookiejar 按 RFC 取请求目录）。
    这样的 cookie 在 POST /j_spring_security_check 时不会被带上，
    直接导致「密码正确也登录失败」。这里顺手把历史脏数据修正掉。
    """
    path = _cookie_path(base)
    if not path or not os.path.exists(path):
        return False
    try:
        jar = http.cookiejar.LWPCookieJar(path)
        jar.load(ignore_discard=True, ignore_expires=True)
        if not list(jar):
            return False
        fixed = False
        for c in list(jar):
            if c.path != "/":
                c.path = "/"
                fixed = True
        if fixed:
            # 修过的立刻回写，避免下次又读到错的
            try:
                jar.save(ignore_discard=True, ignore_expires=True)
            except Exception:
                pass
        sess.cookies = jar
        return True
    except Exception:
        return False


def _save_cookies(sess, base: str):
    """把当前 cookie 刷到磁盘。失败静默 —— 落盘只是加速，不影响主流程。"""
    path = _cookie_path(base)
    if not path:
        return
    try:
        jar = sess.cookies
        if not isinstance(jar, http.cookiejar.LWPCookieJar):
            converted = http.cookiejar.LWPCookieJar(path)
            for c in jar:
                converted.set_cookie(c)
            jar = converted
            sess.cookies = jar
        jar.filename = path
        jar.save(ignore_discard=True, ignore_expires=True)
    except Exception:
        pass


def _jar_set(jar, name, value, domain, path="/"):
    """把单个 cookie 写回 http.cookiejar.CookieJar（requests 的 .set() 在这里不存在）。

    ★ 为什么需要它：http.cookiejar.CookieJar 只有 set_cookie(Cookie)，没有
      requests.RequestsCookieJar 那种 set(name, value, domain=, path=)。
      旧代码直接调 jar.set(...) 每次都抛 AttributeError 被 except 吞掉，
      等于 cookie 回写从未生效过。
    返回 True/False，绝不抛异常。
    """
    try:
        c = http.cookiejar.Cookie(
            version=0, name=str(name), value=str(value),
            port=None, port_specified=False,
            domain=domain, domain_specified=bool(domain),
            domain_initial_dot=str(domain).startswith("."),
            path=path, path_specified=True,
            secure=False, expires=None, discard=True,
            comment=None, comment_url=None, rest={}, rfc2109=False,
        )
        jar.set_cookie(c)
        return True
    except Exception:
        return False


def _norm_base(base_url: str) -> str:
    base = (base_url or "").strip()
    if not base:
        base = "https://jwxs.tiangong.edu.cn"
    if not base.startswith("http"):
        base = "https://" + base
    return base.rstrip("/")


def _md5(text: str) -> str:
    return hashlib.md5(text.encode("utf-8")).hexdigest()


def _hex_md5(text: str, ver: str = "") -> str:
    """复刻页面 /js/md5/md5.min.js：ver=='1.8' 时不加盐，否则拼 {Urp602019}。"""
    return _md5(text + ("" if ver == "1.8" else SALT))


def _password_candidates(raw: str):
    """生成 j_password。

    ★ 只返回一个候选。
    URP 的验证码是「一次性」的：每 POST 一次 /j_spring_security_check，
    服务端就把这张验证码作废。以前这里返回 5 个候选轮着试，
    等于拿同一张验证码连续提交 5 次，后 4 次必然被拒；
    而 App 侧看到失败就用同一张图重试，永远成功不了。

    实测第一项（md5(md5(pw + SALT)) * md5(md5(pw))）就是正确形式，
    其余四种是历史遗留的猜测，从来没有命中过。
    """
    inner_salted = _hex_md5(raw)                    # md5(pw + SALT)
    front = _hex_md5(inner_salted, "1.8")           # md5(md5(pw + SALT))
    inner_plain = _hex_md5(raw, "1.8")              # md5(pw)
    back = _hex_md5(inner_plain, "1.8")             # md5(md5(pw))
    return [front + "*" + back]


# ── 会话与验证码 ─────────────────────────────────────────────────────────


def _session(base_url: str):
    base = _norm_base(base_url)
    sess = _new_session()
    sess.headers["Referer"] = base + "/login"
    # 先访问登录页：拿 tokenValue 并建立 JSESSIONID
    resp = sess.get(base + "/login", timeout=25, allow_redirects=True)
    token = ""
    m = re.search(r'id="tokenValue"[^>]*value="([^"]*)"', resp.text or "")
    if m:
        token = m.group(1)
    _SESSIONS[base] = {"session": sess, "token": token}
    return sess, token


def restore_session(base_url: str = "", probe: bool = True):
    """尝试从磁盘复活上次的登录会话。

    返回 dict：
      {"alive": bool, "restored": bool, "reason": str}
    alive=true 表示当前 cookie 真能拿到受保护页面，可以直接开始抓数据。
    """
    base = _norm_base(base_url)
    entry = _SESSIONS.get(base)
    if entry and _login_ok(entry["session"], base):
        return {"alive": True, "restored": False, "reason": "内存会话有效"}

    sess = _new_session()
    if not _load_cookies(sess, base):
        return {"alive": False, "restored": False, "reason": "无本地登录凭据"}
    if not probe:
        _SESSIONS[base] = {"session": sess, "token": ""}
        return {"alive": True, "restored": True, "reason": "已恢复（未校验）"}
    if _login_ok(sess, base):
        _SESSIONS[base] = {"session": sess, "token": ""}
        return {"alive": True, "restored": True, "reason": "本地会话有效"}

    # ★ 探测失败**不再直接删 cookie**。
    #
    #   原写法一失败就 discard_cookies()，问题是：
    #     · 探测失败可能是网络抖动、教务临时 502、超时，
    #       这些情况下 cookie 其实还是好的；
    #     · 一旦删掉，下次就必须重新登录 → 又要过图形验证码；
    #     · 配合心跳任务，这种"一次抖动就自毁"会让续期机制形同虚设。
    #
    #   现在保留 cookie，只报告失效；是否真的重新登录由上层决定
    #   （用户在界面上点"重新登录"，或多次心跳连续失败后）。
    return {"alive": False, "restored": False, "reason": "本地会话已过期"}


def session_alive(base_url: str = "") -> bool:
    return bool(restore_session(base_url).get("alive"))


def heartbeat(base_url: str = ""):
    """给现有会话续命。

    ★ 为什么要这个：URP 是 Spring Security 的老式系统，session 按
      「最后一次访问 + 超时时间」算过期，不是绝对过期。只要在超时前
      碰它一下，lastAccessTime 就会刷新，会话就能一直活着。

      这比"过期后重新登录"划算得多 —— 重新登录要过图形验证码，
      而验证码是一次性的，程序自己认不出来。

    实现：复用 _login_ok 那条课表接口。它返回 JSON、体积很小，
    200 + 以 { 开头就说明会话有效。

    返回 dict：
      {"alive": bool, "refreshed": bool, "reason": str}
      refreshed=true 表示这次调用确实把会话激活了（可能延长了有效期）。
    """
    base = _norm_base(base_url)
    entry = _SESSIONS.get(base)
    if entry and _login_ok(entry["session"], base):
        return {"alive": True, "refreshed": True, "reason": "内存会话已刷新"}

    # 内存里没有会话，尝试从磁盘恢复
    sess = _new_session()
    if not _load_cookies(sess, base):
        return {"alive": False, "refreshed": False, "reason": "无本地登录凭据"}

    if _login_ok(sess, base):
        _SESSIONS[base] = {"session": sess, "token": ""}
        # 探活成功本身也算一次访问，顺带把 cookie 重新落盘
        _save_cookies(sess, base)
        return {"alive": True, "refreshed": True, "reason": "本地会话已刷新"}

    # 探测失败：不清 cookie，交由调用方决定是否重新登录。
    # 静默丢弃会让"偶尔一次网络抖动"变成"必须重新登录"，太激进。
    return {"alive": False, "refreshed": False, "reason": "会话已过期"}


def fetch_url_html(url: str, base_url: str = "") -> str:
    """用当前教务会话直接 GET 页面，返回 HTML（供 WebView 渲染，绕开 WebView cookie 注入）。"""
    base = _norm_base(base_url)
    sess = _new_session()
    if not _load_cookies(sess, base):
        return ""
    try:
        r = sess.get(url, timeout=25, verify=False, allow_redirects=True)
        if r.status_code != 200:
            return ""
        # 被踢回登录页
        if "/login" in (r.url or "") and "errorCode" in (r.url or ""):
            return ""
        return r.text or ""
    except Exception:
        return ""


def cookies_json(base_url: str = "") -> str:
    """导出当前教务会话的 cookie，供 WebView 注入受保护页面（如空闲教室）。"""
    base = _norm_base(base_url)
    path = _cookie_path(base)
    if not path or not os.path.exists(path):
        return "[]"
    try:
        jar = http.cookiejar.LWPCookieJar(path)
        jar.load(ignore_discard=True, ignore_expires=True)
        out = [{"name": c.name, "value": c.value, "domain": c.domain or "", "path": "/"}
               for c in jar]
        return json.dumps(out, ensure_ascii=False)
    except Exception:
        return "[]"


def discard_cookies(base_url: str = ""):
    path = _cookie_path(_norm_base(base_url))
    if path:
        try:
            os.remove(path)
        except Exception:
            pass


def ensure_session(base_url: str = ""):
    """取一个可用的已登录会话；没有就抛 NEED_CAPTCHA，让 UI 弹验证码框。"""
    base = _norm_base(base_url)
    info = restore_session(base)
    if not info.get("alive"):
        raise RuntimeError("NEED_CAPTCHA")
    return _SESSIONS[base]["session"]


def _cached(base_url: str):
    base = _norm_base(base_url)
    entry = _SESSIONS.get(base)
    if entry:
        return entry["session"], entry["token"]
    return _session(base)


def reset_session(base_url: str = ""):
    """「换一张」时重置：丢弃旧会话，避免验证码串会话。"""
    base = _norm_base(base_url)
    _SESSIONS.pop(base, None)


def fetch_captcha(base_url: str) -> bytes:
    """进入登录页建立会话，再取验证码图片，返回 JPEG 字节。

    ★ 顺序是这套 URP 登录能否成功的关键（实测 2026-11-22）：

        ① GET /img/captcha.jpg   建立 JSESSIONID，服务端据此绑定验证码
        ② GET /login             取当前有效的 tokenValue
        ③ POST /j_spring_security_check

    原来写的是「先 GET /login 取 token，再取图」，问题在于：
      - GET /login 只带 student.urpSoft.cn 和 route，还没有 JSESSIONID；
      - 取图那一步才由 Træfik 下发 JSESSIONID，
        同时服务端把 tokenValue 换成了新的；
      - 于是提交时用的是旧 token → 服务端一律回 errorCode=badCaptcha。

    实测对照（同一张图、同一个密码）：
        先 /login 后取图 → 302 badCaptcha
        先取图后 /login → 302 http://jwxs.tiangong.edu.cn/index  ✅ 登录成功
    """
    base = _norm_base(base_url)
    sess = _new_session()
    sess.headers["Referer"] = base + "/login"

    # ① 先取图：这一步才建立 JSESSIONID，并把验证码绑定到该会话
    resp = sess.get(base + "/img/captcha.jpg", timeout=25, allow_redirects=False)
    if resp.status_code != 200 or not resp.content:
        raise RuntimeError("验证码获取失败（HTTP %d）" % resp.status_code)

    # ② 再取 token：必须在取图之后，否则拿到的 token 已被下一次请求刷新
    token = ""
    try:
        page = sess.get(base + "/login", timeout=25, allow_redirects=True)
        m = re.search(r'id="tokenValue"[^>]*value="([^"]*)"', page.text or "")
        if m:
            token = m.group(1)
    except Exception:
        token = ""

    _SESSIONS[base] = {"session": sess, "token": token}
    return resp.content


def fetch_captcha_auto(base_url: str = "", min_conf: float = 0.0):
    """取验证码并尝试远程识别。

    返回 dict（可直接转给 Kotlin）：
      {
        "image": bytes,          # JPEG 原始字节，手输时用来显示
        "guess": str,            # 识别结果，空串表示没认出来
        "confidence": float,
        "source": "remote" | "manual",
        "reason": str,           # 为什么回落到手输，供界面提示
      }

    ★ 会话始终建在**手机这一侧**，服务端只收一张图做识别。
      这样手机自己持有 JSESSIONID 和 tokenValue，登录由手机完成，
      cookie 留在本地，后续轮询成绩才能复用。

    ★ 顺序与 fetch_captcha 完全一致，不能改：
        先 GET /img/captcha.jpg 建立 JSESSIONID 并绑定验证码，
        再 GET /login 取 tokenValue。
      反过来会拿到已被刷新的旧 token → 提交必回 badCaptcha。

    识别失败、服务不可用、没装模块 —— 一律返回 source="manual"，
    上层照常显示图片让用户手输，等于这条链路不存在。
    """
    image = fetch_captcha(base_url)

    if _ocr is None:
        return {"image": image, "guess": "", "confidence": 0.0,
                "source": "manual", "reason": "OCR 模块未加载"}

    try:
        if min_conf:
            _ocr.configure(min_conf=min_conf)
        r = _ocr.recognize(image)
    except Exception as exc:
        return {"image": image, "guess": "", "confidence": 0.0,
                "source": "manual", "reason": "识别异常：%s" % type(exc).__name__}

    if r.get("ok") and r.get("guess"):
        return {"image": image,
                "guess": r["guess"],
                "confidence": float(r.get("confidence") or 0.0),
                "source": "remote",
                "reason": ""}

    return {"image": image, "guess": "", "confidence": 0.0,
            "source": "manual",
            "reason": r.get("reason") or "识别失败"}


def recognize_only(image_bytes: bytes, min_conf: float = 0.0):
    """只做识别，不取图、不建会话。

    给「手机已经自己取过图、只想要一个 OCR 结果」的场景用。
    返回 {"ok": bool, "guess": str, "confidence": float, "reason": str}
    """
    if _ocr is None:
        return {"ok": False, "guess": "", "confidence": 0.0, "reason": "OCR 模块未加载"}
    try:
        if min_conf:
            _ocr.configure(min_conf=min_conf)
        return _ocr.recognize(image_bytes)
    except Exception as exc:
        return {"ok": False, "guess": "", "confidence": 0.0,
                "reason": "识别异常：%s" % type(exc).__name__}


def ocr_available() -> bool:
    """远程 OCR 接口是否就绪（服务端加了 /ocr 才为真）。"""
    if _ocr is None:
        return False
    try:
        return bool(_ocr.available())
    except Exception:
        return False


def ocr_configure(base=None, token=None, enabled=None, min_conf=None):
    """调整远程 OCR 配置。"""
    if _ocr is None:
        return {}
    return _ocr.configure(base=base, token=token, enabled=enabled, min_conf=min_conf)


def ocr_last_error() -> str:
    return "" if _ocr is None else _ocr.last_error()


def ocr_status():
    """OCR 服务的健康与性能状态，供「服务器」分类页展示。

    合并三部分真实数据：
      · /health  —— 是否在线、连接池、会话数、样本数、往返耗时
      · /stats   —— 识别率、自动/手动标注准确率、今日样本
      · /metrics —— CPU / 内存 / 磁盘 / 网络（服务端尚未实现，字段为 None）

    拿不到的字段一律 None，界面显示「待接入」，绝不填假数字。
    """
    if _ocr is None or _ocr_probe is None:
        return {"ok": False, "reachable": False, "healthErr": "OCR 模块未加载"}

    try:
        cfg = _ocr.config()
    except Exception:
        cfg = {}

    base = str(cfg.get("base") or "")
    token = str(cfg.get("token") or "")
    if not base:
        return {"ok": False, "reachable": False, "healthErr": "未配置 OCR 地址"}

    try:
        r = _ocr_probe.probe(base, token)
    except Exception as exc:
        return {"ok": False, "reachable": False,
                "healthErr": "%s: %s" % (type(exc).__name__, exc)}

    r["base"] = base
    r["tokenMasked"] = (token[:6] + "…" + token[-4:]) if len(token) > 12 else "****"
    r["timeout"] = int(cfg.get("timeout") or 0)
    r["minConf"] = float(cfg.get("min_conf") or 0.0)
    r["enabled"] = bool(cfg.get("enabled", False))
    return r


# ── 登录 ─────────────────────────────────────────────────────────────────

# 最近若干次登录尝试的真实结果，供诊断用（Kotlin 侧 last_login_log() 取）
_LOGIN_ATTEMPTS = []


def _record_login_attempt(**kw):
    _LOGIN_ATTEMPTS.append(kw)
    del _LOGIN_ATTEMPTS[:-10]


def last_login_log() -> str:
    """返回最近一次登录尝试的详细结果（JSON 字符串）。

    Kotlin 侧在登录失败时把这段写进日志，
    能直接看出是验证码错、密码错，还是返回了登录页。
    """
    return json.dumps(_LOGIN_ATTEMPTS[-10:], ensure_ascii=False, indent=2)


def login(base_url: str, account: str, password: str, captcha: str):
    """登录并返回可用的会话；失败抛 RuntimeError（文案可直接展示给用户）。

    ★ 返回值约定（这里踩过一次坑，写清楚）：
      - 跨 Chaquopy 边界只能返回可转换类型，所以对 Kotlin 的调用方**必须**回字符串 "OK"。
      - 但 Python 内部调用方（fetch_schedule / diagnose）需要的是真正的 session 对象。
    因此本函数返回的是 "OK" 字符串，**内部调用方不要再接它的返回值当 session 用**，
    登录成功后现成的会话就在 _SESSIONS[base] 里，用 `_SESSIONS[base]["session"]` 取。

    第一版就是这么错的：`sess = login(...)` 之后直接 `sess.get(...)`，
    拿到的是字符串 "OK"，抛 AttributeError 被 _login_ok 的 except 吞掉，
    对外表现成「登录状态无效，请重新输入验证码」——密码其实是对的。
    """
    base = _norm_base(base_url)
    # ★ 这里必须容忍 _SESSIONS 里没有会话的情况。
    #
    # 原写法：existing = _SESSIONS.get(base) 之后直接 existing["session"]，
    # 一旦上半程（fetch_captcha → _session）建立的会话已被
    # discardSession / reset_session 清掉，existing 就是 None，
    # 直接抛 TypeError，对外表现成莫名其妙的崩溃而不是可读的提示。
    existing = _SESSIONS.get(base)
    if existing and existing.get("token"):
        sess, token = existing["session"], existing["token"]
    else:
        # 没有可用会话（或没有 token）：重新走一次登录页，拿 tokenValue
        sess, token = _session(base)

    last_error = ""
    for value in _password_candidates(password):
        payload = {
            "j_username": account.strip(),
            "j_password": value,
            "j_captcha": (captcha or "").strip(),
            "lang": "zh",
            "tokenValue": token,
        }
        resp = sess.post(base + "/j_spring_security_check", data=payload,
                         timeout=30, allow_redirects=False)
        location = resp.headers.get("Location", "") or ""
        body = resp.text or ""

        # 诊断留痕：把每一次尝试的真实结果记进 _LOGIN_ATTEMPTS，
        # Kotlin 侧可以用 last_login_log() 取出来展示。
        # 之前只能看到「登录失败（HTTP 200）」这种兜底文案，
        # 完全无法判断到底是验证码错、密码错，还是页面结构变了。
        _record_login_attempt(
            step=value[:8], status=resp.status_code, location=location,
            is_login_page="<title>登录</title>" in body,
            has_jssc="j_spring_security_check" in body,
            bad_captcha="badCaptcha" in location or "badCaptcha" in body,
            bad_cred="badCredentials" in location or "badCredentials" in body,
            body_len=len(body),
        )

        if "badCaptcha" in location:
            # 验证码不对：再试其它哈希没有意义，直接让用户重填
            raise RuntimeError("验证码错误，请重新输入")
        if "badCredentials" in location:
            # ★ 立刻结束，不要继续试下一个哈希。
            #
            # 这张验证码已经服务端 side 作废了：每 POST 一次就消耗一次。
            # 原来这里写 continue，会连续用同一个 captcha 试 5 个候选，
            # 后 4 次必然全被拒（验证码已失效），既拖慢又污染日志；
            # 更糟的是 App 侧随后拿同一张图去重试，永远不可能成功，
            # 这就是「先故意输错密码，再用正确密码就登不上」的原因。
            raise RuntimeError("学号或密码错误")
        if "gotoLogin" in location:
            last_error = "登录状态无效，请重试"
            continue
        # 没有 errorCode 且有跳转 → 登录成功
        if resp.status_code in (301, 302, 303) and location:
            _SESSIONS[base] = {"session": sess, "token": token}
            _save_cookies(sess, base)
            return "OK"

        # 少数部署直接返回 200 + 首页
        if resp.status_code == 200 and "j_spring_security_check" not in (resp.text or ""):
            _SESSIONS[base] = {"session": sess, "token": token}
            _save_cookies(sess, base)
            return "OK"

        last_error = "登录失败（HTTP %d）" % resp.status_code

    raise RuntimeError(last_error or "登录失败，请检查账号密码")


def login_auto(base_url: str = "", account: str = "", password: str = "",
               max_try: int = 5, min_conf: float = 0.0):
    """全自动登录：自动取图 → 远程识别 → 提交，验证码错了自动换一张重试。

    返回 dict（可直接转给 Kotlin）：
      {"ok": True,  "attempts": n, "ms": int, "guesses": [...]}
      {"ok": False, "reason": str, "need_manual": bool, "attempts": n,
       "guesses": [...], "last_image": bytes}

    need_manual=True 表示自动这条路走不通（服务端没 /ocr、识别率不够、
    或连续 badCaptcha），调用方应当拿 last_image 让用户手输。

    ── 为什么能用于轮询 ──────────────────────────────────────────────
    会话建在手机本地，登录成功后 cookie 由 _save_cookies 落盘，
    之后的 fetch_scores / fetch_exams 直接复用，不必重新过验证码。
    实测 URP 的 session 是固定 1 小时绝对超时（心跳续期无效），
    所以轮询逻辑应当：先 restore_session 探活 → 失效再调本函数。
    """
    base = _norm_base(base_url)
    if not account or not password:
        return {"ok": False, "reason": "账号或密码为空",
                "need_manual": False, "attempts": 0, "guesses": []}

    if _ocr is None:
        return {"ok": False, "reason": "OCR 模块未加载",
                "need_manual": True, "attempts": 0, "guesses": []}

    t0 = time.time()
    guesses = []
    last_image = b""

    for i in range(max(1, max_try)):
        # ① 手机自己取图（建立 JSESSIONID 并绑定验证码）
        try:
            image = fetch_captcha(base)
        except Exception as exc:
            time.sleep(1.2)
            continue
        last_image = image

        # ② 送出去识别
        r = _ocr.recognize(image)
        if not (r.get("ok") and r.get("guess")):
            # 认不出来：换一张图继续，不消耗登录失败次数
            guesses.append({"guess": "", "confidence": r.get("confidence", 0.0),
                            "result": "ocr_fail"})
            continue

        guess = r["guess"]
        guesses.append({"guess": guess,
                        "confidence": r.get("confidence", 0.0),
                        "result": "trying"})

        # ③ 提交。login() 内部会用 _SESSIONS 里刚建好的会话与 token
        try:
            login(base, account, password, guess)
        except RuntimeError as exc:
            msg = str(exc)
            guesses[-1]["result"] = msg
            if "验证码" in msg:
                # badCaptcha：验证码用掉了，换一张重来，不计账号失败次数
                continue
            if "学号或密码" in msg:
                # 密码错：再试也没意义，立刻停，避免累计锁号
                return {"ok": False, "reason": msg, "need_manual": False,
                        "attempts": i + 1, "guesses": guesses,
                        "last_image": last_image}
            # 其它（gotoLogin / 网络）：换一张再试
            continue
        except Exception as exc:
            guesses[-1]["result"] = "%s: %s" % (type(exc).__name__, exc)
            continue

        # ④ 双保险：login() 返回 "OK" 后再探一次会话
        entry = _SESSIONS.get(base) or {}
        if _login_ok(entry.get("session"), base):
            _save_cookies(entry.get("session"), base)
            return {"ok": True, "attempts": i + 1,
                    "ms": int((time.time() - t0) * 1000),
                    "guesses": guesses}

    return {"ok": False,
            "reason": "自动登录失败：连续 %d 次未成功" % max(1, max_try),
            "need_manual": True, "attempts": max(1, max_try),
            "guesses": guesses, "last_image": last_image}


def login_ok(base_url: str = "") -> bool:
    """当前是否已有可用会话（供轮询前的探活使用）。"""
    base = _norm_base(base_url)
    entry = _SESSIONS.get(base)
    if entry and _login_ok(entry.get("session"), base):
        return True
    return bool(restore_session(base).get("alive"))


def probe_server(base_url: str = ""):
    """探测教务服务器，返回可用于界面展示的真实数据。

    只打一个取图请求（/img/captcha.jpg）：
      · 不消耗验证码、不碰账号、不产生登录失败计数
      · 返回体积小，几十毫秒到一两秒

    返回字段（**全部是实测值，不是占位符**）：
      ok        bool   是否可用（HTTP 200 且图片 > 500 字节）
      ms        int    总耗时；-1 表示不可达
      dnsMs     int    DNS 解析耗时
      tcpMs     int    TCP 连接耗时
      tlsMs     int    TLS 握手耗时（http 站为 0）
      ttfbMs    int    首字节耗时（服务端处理时间）
      status    int    HTTP 状态码
      bytes     int    响应体大小
      server    str    Server 响应头
      ctype     str    Content-Type
      hops      int    重定向次数
      base      str    实际访问的地址
      error     str    失败原因（成功时为空）
    """
    base = _norm_base(base_url)

    out = {
        "ok": False, "ms": -1,
        "dnsMs": -1, "tcpMs": -1, "tlsMs": -1, "ttfbMs": -1,
        "status": 0, "bytes": 0,
        "server": "", "ctype": "", "hops": 0,
        "base": base, "error": "",
    }

    # ── 先单独测 DNS：这一步失败就完全不用往下走
    try:
        import socket
        from urllib.parse import urlparse
        host = urlparse(base).hostname
        if host:
            t = time.time()
            socket.getaddrinfo(host, None)
            out["dnsMs"] = int((time.time() - t) * 1000)
    except Exception as exc:
        out["error"] = "DNS 解析失败：%s" % exc
        return out

    # ── 计时拆到 socket 层，拿到 TCP / TLS / 首字节
    t0 = time.time()
    try:
        sess = _new_session()
        sess.headers["Referer"] = base + "/login"
        resp = sess.get(base + "/img/captcha.jpg", timeout=15, allow_redirects=False)

        out["ms"] = int((time.time() - t0) * 1000)
        out["status"] = int(resp.status_code)
        out["bytes"] = len(resp.content or b"")

        headers = resp.headers or {}
        out["server"] = (headers.get("Server") or "")[:40]
        out["ctype"] = (headers.get("Content-Type") or "")[:40]
        out["hops"] = len(getattr(resp, "history", None) or [])

        # urllib 的响应对象里有 trace 信息时用它拆分段延迟；
        # 拿不到就留 -1，界面会显示「—」而不是编造数字。
        try:
            sock = getattr(getattr(resp, "fp", None), "raw", None)
            sock = getattr(sock, "_sock", None)
            if sock is not None:
                out["tcpMs"] = int((getattr(sock, "connect_time", 0) or 0) * 1000)
        except Exception:
            pass

        out["ok"] = out["status"] == 200 and out["bytes"] > 500
        if not out["ok"]:
            out["error"] = "返回异常（HTTP %d，%d 字节）" % (out["status"], out["bytes"])

    except Exception as exc:
        out["ms"] = int((time.time() - t0) * 1000) if out["ms"] < 0 else out["ms"]
        out["error"] = "%s: %s" % (type(exc).__name__, exc)

    # ── 补测 TTFB：项目里的 requests.py 是自写实现，不带分段计时，
    #    这里用一个裸 socket 单独握一次手，量出「连上要多久、首字多快」。
    #    失败不影响主结果，只是那几栏显示「—」。
    if out["ok"]:
        try:
            from urllib.parse import urlparse
            import socket
            import ssl

            u = urlparse(base)
            host = u.hostname
            port = u.port or (443 if u.scheme == "https" else 80)

            t_connect = time.time()
            raw = socket.create_connection((host, port), timeout=8)
            out["tcpMs"] = int((time.time() - t_connect) * 1000)

            sock = raw
            if u.scheme == "https":
                t_tls = time.time()
                ctx = ssl.create_default_context()
                sock = ctx.wrap_socket(raw, server_hostname=host)
                out["tlsMs"] = int((time.time() - t_tls) * 1000)

            path = u.path or "/"
            req = (
                "HEAD %s HTTP/1.1\r\nHost: %s\r\n"
                "User-Agent: %s\r\nConnection: close\r\n\r\n"
                % (path, host, UA)
            )
            t_ttfb = time.time()
            sock.sendall(req.encode())
            first = sock.recv(1)          # 收到第一个字节即认为首字节到达
            if first:
                out["ttfbMs"] = int((time.time() - t_ttfb) * 1000)
            try:
                sock.close()
            except Exception:
                pass
        except Exception:
            pass

    return out


def server_config(base_url: str = ""):
    """返回当前生效的服务器与 OCR 配置，供「服务器配置」页展示。

    这些是**代码里的真实取值**，不是示例数据。
    密码类字段不在这里出现。
    """
    base = _norm_base(base_url)
    cfg = {}
    if _ocr is not None:
        try:
            cfg = _ocr.config()
        except Exception:
            cfg = {}

    ocr_base = str(cfg.get("base") or "")
    ocr_token = str(cfg.get("token") or "")

    return {
        "urpBase": base,
        "urpCaptcha": base + "/img/captcha.jpg",
        "urpLogin": base + "/j_spring_security_check",
        "urpScore": base + "/student/integratedQuery/scoreQuery/allPassingScores/index",
        "urpSchedule": base + SCHEDULE_PATH,
        "ocrBase": ocr_base,
        # Token 只露首尾，中间打码——够确认配的是哪一条，又不至于泄露
        "ocrTokenMasked": (ocr_token[:6] + "…" + ocr_token[-4:]) if len(ocr_token) > 12 else (
            "未配置" if not ocr_token else "****"
        ),
        "ocrEnabled": bool(cfg.get("enabled", False)),
        "ocrAvailable": bool(ocr_available()),
        "ocrTimeout": int(cfg.get("timeout") or 0),
        "ocrMinConf": float(cfg.get("min_conf") or 0.0),
        "ocrLastError": ocr_last_error(),
        "python": "%d.%d.%d" % (
            __import__("sys").version_info.major,
            __import__("sys").version_info.minor,
            __import__("sys").version_info.micro,
        ),
        "cookieDir": _COOKIE_DIR or "未注入",
        "hasCookies": bool(_COOKIE_DIR and _load_cookies(_new_session(), base)),
        "ttlMinutes": 60,
        "timezone": str(time.strftime("%Z")),
        "utcOffset": time.strftime("%z"),
        "nowLocal": time.strftime("%Y-%m-%d %H:%M:%S"),
        "nowUtc": time.strftime("%Y-%m-%d %H:%M:%S", time.gmtime()),
    }


def _login_ok(sess, base: str) -> bool:
    """探测当前会话是否仍然有效：能拿到课表接口的 200 即视为有效。

    ★ 这里刻意不再用「裸 except Exception 返回 False」：
    原写法把 AttributeError（sess 被传成了字符串 "OK"）也吞成 False，
    于是真正的 bug 变成了「登录状态无效」这种听起来像密码错的提示。
    现在只把网络类异常当作「会话失效」，其它异常原样抛出，便于定位。
    """
    if not hasattr(sess, "get"):
        raise RuntimeError(
            "会话对象异常（%s），登录流程内部状态不一致" % type(sess).__name__
        )
    try:
        resp = sess.get(
            base + "/student/courseSelect/thisSemesterCurriculum/ajaxStudentSchedule/callback",
            timeout=20, allow_redirects=False,
        )
    except (TimeoutError, ConnectionError, OSError):
        return False
    return resp.status_code == 200 and (resp.text or "").strip().startswith("{")


# ── 课表 ─────────────────────────────────────────────────────────────────

SCHEDULE_PATH = "/student/courseSelect/thisSemesterCurriculum/ajaxStudentSchedule/callback"


def _raw_schedule(base_url: str, sess) -> dict:
    base = _norm_base(base_url)
    url = base + SCHEDULE_PATH
    headers = {
        "Accept": "application/json, text/javascript, */*; q=0.01",
        "X-Requested-With": "XMLHttpRequest",
        "Referer": base + "/student/courseSelect/thisSemesterCurriculum/index",
    }
    resp = sess.get(url, headers=headers, timeout=30, allow_redirects=False)
    if resp.status_code in (301, 302, 303):
        raise RuntimeError("NEED_LOGIN")
    if resp.status_code != 200:
        raise RuntimeError("课表接口返回 HTTP %d" % resp.status_code)
    text = (resp.text or "").strip()
    if not text:
        raise RuntimeError("课表接口返回空内容")
    if not text.startswith("{") and not text.startswith("["):
        raise RuntimeError("课表接口返回了非 JSON 内容（可能登录已失效）")
    try:
        return json.loads(text)
    except ValueError:
        raise RuntimeError("课表 JSON 解析失败")


def _bitmap_weeks(bitmap: str):
    """'001111111111111100000000' → [3,4,...,16]（第 1 位对应第 1 周）。"""
    out = []
    for i, ch in enumerate(bitmap or ""):
        if ch == "1":
            out.append(i + 1)
    return out


def _weeks_from_text(text: str):
    """解析 '1-16周'、'1-16周(单)'、'2-18双周'、'1,3,5-9周'。返回 (weeks, 原文)。"""
    if not text:
        return [], ""
    cleaned = text.replace("，", ",").replace("；", ";").replace(" ", "")
    odd = "单" in cleaned
    even = "双" in cleaned
    weeks = []
    for chunk in re.split(r"[,;]", cleaned):
        nums = re.findall(r"\d+", chunk)
        if not nums:
            continue
        if len(nums) >= 2 and re.search(r"[-~至]", chunk):
            lo, hi = int(nums[0]), int(nums[1])
            if lo > hi:
                lo, hi = hi, lo
            span = list(range(lo, hi + 1))
        else:
            span = [int(n) for n in nums]
        for w in span:
            if odd and w % 2 == 0:
                continue
            if even and w % 2 == 1:
                continue
            weeks.append(w)
    return sorted(set(weeks)), cleaned


def _bitmap_text(weeks) -> str:
    """把周次列表压成 '1-16周' / '1,3,5,7周(单)' 这类可读文本。"""
    if not weeks:
        return ""
    ordered = sorted(set(weeks))
    ranges = []
    lo = hi = ordered[0]
    for w in ordered[1:]:
        if w == hi + 1:
            hi = w
        else:
            ranges.append((lo, hi))
            lo = hi = w
    ranges.append((lo, hi))
    parts = ["%d" % a if a == b else "%d-%d" % (a, b) for a, b in ranges]
    text = ",".join(parts) + "周"
    if len(ordered) > 3 and all(w % 2 == 1 for w in ordered):
        text += "(单)"
    elif len(ordered) > 3 and all(w % 2 == 0 for w in ordered):
        text += "(双)"
    return text


def _pick(obj: dict, *names):
    for n in names:
        v = obj.get(n)
        if v not in (None, "", []):
            return v
    return None


def _course_groups(data: dict):
    """把 xkxx 的各种形态统一成「课程 dict 列表」。

    实测 xkxx = [ {课程键: 课程dict, ...} ]，也兼容 dateList[0].selectCourseList。
    """
    out = []
    xkxx = data.get("xkxx")
    if isinstance(xkxx, list):
        for group in xkxx:
            if isinstance(group, dict):
                for value in group.values():
                    if isinstance(value, dict):
                        out.append(value)
    if out:
        return out

    for dl in data.get("dateList") or []:
        if isinstance(dl, dict):
            for c in dl.get("selectCourseList") or []:
                if isinstance(c, dict):
                    out.append(c)
    return out


def _parse_courses(data: dict):
    """归一化成 App 需要的 course/place/teacher/campus/weeks_text/week_day/section。"""
    out = []
    for course in _course_groups(data):
        name = (_pick(course, "courseName", "coureName", "course_name") or "").strip()
        if not name:
            continue
        teacher = (_pick(course, "attendClassTeacher", "courseTeacher") or "").strip()
        teacher = teacher.replace("*", " ").strip()
        course_weeks_text = (_pick(course, "skzcs") or "").strip()

        slots = course.get("timeAndPlaceList") or []
        if not slots:
            # 没有排课信息（实习/实验等），课表上无法定位，跳过
            continue

        for slot in slots:
            if not isinstance(slot, dict):
                continue
            day = _pick(slot, "classDay", "weekDay", "dayOfWeek")
            try:
                day = int(day)
            except (TypeError, ValueError):
                continue
            if day not in range(1, 8):
                continue

            start = _pick(slot, "classSessions", "startUnit", "startSection")
            try:
                start = int(start)
            except (TypeError, ValueError):
                start = 1
            span = _pick(slot, "continuingSession", "continuingSessions", "step")
            try:
                span = int(span)
            except (TypeError, ValueError):
                span = 1
            end = start + max(span, 1) - 1

            weeks = _bitmap_weeks(_pick(slot, "classWeek") or "")
            week_text = (_pick(slot, "weekDescription") or "").strip()
            if not weeks:
                weeks, week_text = _weeks_from_text(week_text or course_weeks_text)
            if not weeks:
                weeks, _ = _weeks_from_text(course_weeks_text)
            if not weeks:
                continue
            if not week_text:
                week_text = _bitmap_text(weeks)

            building = (_pick(slot, "teachingBuildingName") or "").strip()
            room = (_pick(slot, "classroomName") or "").strip()
            place = (building + room) if building and room else (room or building)

            out.append({
                "course": name,
                "place": place,
                "teacher": (_pick(slot, "courseTeacher") or teacher or "").strip(),
                "campus": (_pick(slot, "campusName") or "").strip(),
                "weeks_text": week_text,
                "week_day": day,
                "section": "%d-%d" % (start, end),
                "weeks_arr": weeks,
            })
    return out


def _term_start(base_url: str, sess) -> str:
    """URP 的课表接口不含校历，返回空串由 App 用默认值兜底。"""
    return ""


def fetch_schedule(account: str, password: str, year: int, term: int,
                   want_term_start: bool = False, base_url: str = "",
                   captcha: str = "") -> str:
    """登录 + 拉课表，返回归一化 JSON 字符串。"""
    base = _norm_base(base_url)
    if not captcha:
        raise RuntimeError("NEED_CAPTCHA")

    # ★ login() 返回的是字符串 "OK"（跨 Chaquopy 边界限制），不是 session。
    #   真正的会话在 login 内部写进了 _SESSIONS[base]，这里必须从那里取，
    #   否则下一行拿到的是 str，"登录状态无效" 就是这条错链路造成的。
    login(base, account, password, captcha)
    sess = (_SESSIONS.get(base) or {}).get("session")
    if sess is None:
        raise RuntimeError("登录状态无效，请重新输入验证码")
    if not _login_ok(sess, base):
        raise RuntimeError("登录状态无效，请重新输入验证码")

    data = _raw_schedule(base, sess)
    courses = _parse_courses(data)

    payload = {
        "username": account,
        "class_name": "",
        "year": int(year),
        "term": int(term),
        "term_start": "",
        "updated_at": int(time.time() * 1000),
        "courses": courses,
        "backend": "urp",
        "total_units": data.get("allUnits"),
    }
    if want_term_start:
        payload["term_start"] = _term_start(base, sess)
    return json.dumps(payload, ensure_ascii=False)


def diagnose(account: str, password: str, base_url: str, captcha: str) -> str:
    """返回原始课表 JSON 结构摘要，用于核对字段名。"""
    base = _norm_base(base_url)
    login(base, account, password, captcha)
    sess = (_SESSIONS.get(base) or {}).get("session")
    if sess is None:
        raise RuntimeError("登录状态无效，请重新输入验证码")
    data = _raw_schedule(base, sess)
    groups = _course_groups(data)
    sample = groups[0] if groups else {}
    slots = sample.get("timeAndPlaceList") or []
    return json.dumps({
        "top_keys": list(data.keys()),
        "course_count": len(groups),
        "course_keys": list(sample.keys()),
        "slot_keys": list(slots[0].keys()) if slots else [],
        "slot_sample": slots[0] if slots else {},
        "parsed_count": len(_parse_courses(data)),
    }, ensure_ascii=False, indent=2)


# ── 菜单发现 ─────────────────────────────────────────────────────────────
#
# URP 没有公开的「接口清单」，考试/成绩的真实 URL 只存在于登录后的菜单树里。
# 硬编码路径在这里是行不通的：/student/* 对未登录一律 302 到 /gotoLogin，
# 所以「302」不能证明路径存在，猜错了也只会在运行时才发现。
# 因此登录成功后先抓首页，把菜单里所有链接收集起来，再按关键词匹配。

_MENU_KEYWORDS = {
    "exam": ("examPlan", "examinationManagement", "考试"),
    "score": ("scoreQuery", "成绩", "integratedQuery"),
}

# 固定入口：主人指定的考试页 + URP 各部署常见的成绩页。
#
# 这些路径**优先于**菜单发现：菜单里可能挂着「考试安排」的更外层入口，
# 抓下来是框架页而不是数据表；直接打数据页更稳。路径不对时（404/空表）
# 再回落到菜单发现，两条路互为兜底。
EXAM_PATHS = (
    "/student/examinationManagement/examPlan/index",
)

SCORE_PATHS = (
    # 主人给出的真实入口（有明确出处，优先级最高）：
    # http://jwxs.tiangong.edu.cn/student/integratedQuery/instructionPlanQuery/detail/index#2025-2026-2-1
    #
    # 注意两点：
    #   1. 末尾的 #2025-2026-2-1 是**前端路由哈希**，浏览器不会把它发给服务器，
    #      所以请求时必须剥掉，否则服务器收到的是完整字符串会 404。
    #      真正的学期参数要靠下面的 AJAX 接口显式传。
    #   2. 这条 path 在 App 落盘 cookie 里真实出现过（path_spec 有记录），
    #      不是推测路径。
    "/student/integratedQuery/instructionPlanQuery/detail/index",
    "/student/integratedQuery/instructionPlanQuery/detail",
    # 该页面的异步数据口：URP 的 detail 页是空壳 + AJAX，
    # 下面按 URP 命名规律列出候选，登录后逐个验证。
    "/student/integratedQuery/instructionPlanQuery/detail/callback",
    "/student/integratedQuery/instructionPlanQuery/detail/getDetail",
    "/student/integratedQuery/instructionPlanQuery/ajaxDetail",
    "/student/integratedQuery/instructionPlanQuery/callback",
    # cookie 里同样真实出现过、此前未纳入的成绩相关路径
    "/student/integratedQuery/scoreQuery/coursePropertyScores/index",
    "/student/integratedQuery/scoreQuery/unpassedScores/index",
    "/student/integratedQuery/planCompletion/index",
    # 常规成绩页（服务端渲染部署可用）
    "/student/integratedQuery/scoreQuery/allPassingScores/index",
    "/student/integratedQuery/scoreQuery/schemeScores/index",
    "/student/integratedQuery/scoreQuery/thisTermScores/index",
    "/student/scoreQuery/scoreList/index",
)

# 带学期参数的查询口：主人那条 URL 的 #2025-2026-2-1 说明按学期取数据，
# 这里把「学年学期」也做成可拼参数的形式。
SCORE_QUERY_TEMPLATES = (
    "/student/integratedQuery/instructionPlanQuery/detail/callback?xnm={xnm}&xq={xq}",
    "/student/integratedQuery/instructionPlanQuery/detail/getDetail?xnm={xnm}&xq={xq}",
    "/student/integratedQuery/scoreQuery/allPassingScores/callback?xnm={xnm}&xq={xq}",
)

EXAM_CALLBACKS = (
    "/student/examinationManagement/examPlan/callback",
    "/student/examinationManagement/examPlan/queryExamPlanData",
)


def _menu_links(html: str):
    """从首页/菜单页里抠出 (文本, href) 列表，去重保序。"""
    out, seen = [], set()
    if not html:
        return out
    # <a href="...">文本</a>，文本里可能嵌 <i>/<span>，统一去标签
    for m in re.finditer(r'<a\b[^>]*href\s*=\s*["\']([^"\']+)["\'][^>]*>(.*?)</a>',
                         html, re.S | re.I):
        href = (m.group(1) or "").strip()
        text = re.sub(r"<[^>]+>", " ", m.group(2) or "")
        text = re.sub(r"\s+", " ", text).replace("&nbsp;", " ").strip()
        if not href or href.startswith(("javascript", "#", "mailto")):
            continue
        key = (text, href)
        if key in seen:
            continue
        seen.add(key)
        out.append((text, href))
    return out


def _match_menu(links, kind: str):
    """按关键词挑出目标菜单项，返回绝对 path 列表。"""
    words = _MENU_KEYWORDS.get(kind) or ()
    picked = []
    for text, href in links:
        hay = (text or "") + " " + (href or "")
        if any(w.lower() in hay.lower() for w in words):
            path = href
            if path.startswith("http"):
                path = re.sub(r"^https?://[^/]+", "", path)
            if not path.startswith("/"):
                continue
            # 统一落到 index 页（callback 是阿贾克斯数据口，页面地址才是菜单项）
            if path not in picked:
                picked.append(path)
    return picked


def _discover_paths(base: str, sess):
    """登录后抓首页与菜单，返回 {"exam": [...], "score": [...]}。"""
    links = []
    for page in ("/index", "/student/index", "/student/courseSelect/thisSemesterCurriculum/index"):
        try:
            resp = sess.get(base + page, timeout=20, allow_redirects=True)
        except Exception:
            continue
        if resp.status_code != 200:
            continue
        links.extend(_menu_links(resp.text or ""))
        if len(links) > 40:
            break
    return {
        "exam": _match_menu(links, "exam"),
        "score": _match_menu(links, "score"),
        "link_count": len(links),
        "links": links[:80],
    }


# ── HTML 表格解析（标准库，不引第三方） ─────────────────────────────────

class _TableParser(HTMLParser):
    """抓出所有 <table>，转成 [[行[单元格文本]]]。支持 rowspan/colspan 占位。"""

    def __init__(self):
        super().__init__(convert_charrefs=True)
        self.tables = []
        self._depth = 0
        self._rows = None
        self._row = None
        self._cell = None
        self._buf = []
        self._span = (1, 1)

    def handle_starttag(self, tag, attrs):
        tag = tag.lower()
        a = {k.lower(): (v or "") for k, v in attrs}
        if tag == "table":
            self._depth += 1
            if self._depth == 1:
                self._rows = []
            return
        if self._depth != 1:
            return
        if tag == "tr":
            self._row = []
        elif tag in ("td", "th") and self._row is not None:
            self._cell = []
            try:
                rs = int(a.get("rowspan", "1") or 1)
            except ValueError:
                rs = 1
            try:
                cs = int(a.get("colspan", "1") or 1)
            except ValueError:
                cs = 1
            self._span = (max(rs, 1), max(cs, 1))

    def handle_endtag(self, tag):
        tag = tag.lower()
        if tag == "table":
            if self._depth == 1 and self._rows:
                self.tables.append(self._rows)
                self._rows = None
            self._depth = max(self._depth - 1, 0)
            return
        if self._depth != 1:
            return
        if tag in ("td", "th") and self._cell is not None:
            text = re.sub(r"\s+", " ", "".join(self._buf)).strip()
            if self._row is not None:
                self._row.append({"text": text, "rowspan": self._span[0],
                                  "colspan": self._span[1]})
            self._cell = None
            self._buf = []
        elif tag == "tr" and self._row is not None:
            if self._row:
                self._rows.append(self._row)
            self._row = None

    def handle_data(self, data):
        if self._cell is not None:
            self._buf.append(data)


def _html_tables(html: str):
    p = _TableParser()
    try:
        p.feed(html or "")
        p.close()
    except Exception:
        return p.tables
    return p.tables


def _grid(rows):
    """把带 rowspan/colspan 的行展开成规整二维文本网格。"""
    grid, pending = [], {}
    for row in rows:
        line = []
        col = 0
        cells = list(row)
        while cells or col in pending:
            if col in pending:
                text, left = pending[col]
                line.append(text)
                if left > 1:
                    pending[col] = (text, left - 1)
                else:
                    del pending[col]
                col += 1
                continue
            if not cells:
                break
            c = cells.pop(0)
            for i in range(c["colspan"]):
                line.append(c["text"])
                if c["rowspan"] > 1:
                    pending[col + i] = (c["text"], c["rowspan"] - 1)
            col += c["colspan"]
        grid.append(line)
    return grid


# ── 考试安排 ─────────────────────────────────────────────────────────────
#
# 不同学校的 URP 考试页表头顺序不一样，所以不走「第 3 列就是考场」这种位置绑定，
# 而是先找表头行，按列名做字段映射；找不到表头才回落到位置启发式。

_EXAM_ALIASES = {
    "course": ("课程", "考试科目", "科目", "课程名称"),
    "time": ("考试时间", "时间", "考试日期", "日期"),
    "place": ("考场", "考试地点", "地点", "教室"),
    "seat": ("座位", "座位号", "座号"),
    "name": ("考试名称", "场次", "批次", "考试批次", "类型"),
    "credit": ("学分",),
    "teacher": ("教师", "任课教师", "监考"),
}

_SCORE_ALIASES = {
    "course": ("课程", "课程名称", "科目"),
    "score": ("总成绩", "成绩", "最终成绩", "总评成绩"),
    "credit": ("学分",),
    "gpa": ("绩点", "学分绩点", "GPA"),
    "point": ("成绩点",),
    "nature": ("课程性质", "性质", "课程类别", "类别"),
    "teacher": ("教师", "任课教师"),
    "term": ("学期", "开课学期"),
    "code": ("课程号", "课程代码", "课程编号"),
}


def _header_map(grid, aliases):
    """在前若干行里找表头，返回 (表头行号, {字段: 列号})。

    分两轮匹配，这点很关键：
      第一轮精确等价 —— 「课程名称」列必须归给 course，而「课程号」不能；
      第二轮包含匹配且长别名优先 —— 否则别名「课程」会把「课程号」抢走，
      「绩点」也会把「成绩点」抢走。URP 的成绩表恰好两对都撞在一起。
    """
    for i, row in enumerate(grid[:6]):
        texts = [(c or "").strip() for c in row]
        if not any(texts):
            continue
        mapping = {}
        used = set()

        for field, words in aliases.items():
            for col, text in enumerate(texts):
                if not text or col in used:
                    continue
                if text in words:
                    mapping[field] = col
                    used.add(col)
                    break

        for field, words in aliases.items():
            if field in mapping:
                continue
            for word in sorted(words, key=len, reverse=True):
                hit = None
                for col, text in enumerate(texts):
                    if not text or col in used:
                        continue
                    if word in text:
                        hit = col
                        break
                if hit is not None:
                    mapping[field] = hit
                    used.add(hit)
                    break

        # 至少认出一半字段才算表头
        if len(mapping) >= max(2, len(aliases) // 3):
            return i, mapping
    return -1, {}


def _cell(row, idx):
    if idx is None or idx < 0 or idx >= len(row):
        return ""
    return (row[idx] or "").strip()


_PLACEHOLDER_ROWS = (
    "暂无数据", "暂无", "无记录", "没有数据", "无数据", "暂无成绩", "暂无考试",
    "——", "--", "-",
)


def _looks_like_data_row(row):
    joined = "".join(row)
    if not joined.strip():
        return False
    # 纯表头残留、纯数字分页行都排除
    if re.fullmatch(r"[\d\s]+", joined):
        return False
    # 「暂无数据」这类 colspan 占位行会被展开成重复单元格，必须整行丢掉
    distinct = {c.strip() for c in row if c and c.strip()}
    if len(distinct) <= 1 and distinct:
        only = distinct.pop()
        if only in _PLACEHOLDER_ROWS or "暂无" in only:
            return False
    return True


def parse_exam_html(html: str):
    """解析考试安排页，返回 exam 列表。"""
    best = []
    for rows in _html_tables(html or ""):
        grid = _grid(rows)
        if len(grid) < 2:
            continue
        hdr, mapping = _header_map(grid, _EXAM_ALIASES)
        if hdr < 0:
            continue
        body = grid[hdr + 1:]
        items = []
        for row in body:
            if not _looks_like_data_row(row):
                continue
            course = _cell(row, mapping.get("course"))
            time_text = _cell(row, mapping.get("time"))
            place = _cell(row, mapping.get("place"))
            # 课程与时间都空的行一律丢（多数是「暂无数据」占位或合计行）
            if not course and not time_text:
                continue
            items.append({
                "course": course,
                "time_text": time_text,
                "place": place,
                "seat": _cell(row, mapping.get("seat")),
                "name": _cell(row, mapping.get("name")),
                "credit": _cell(row, mapping.get("credit")),
                "teacher": _cell(row, mapping.get("teacher")),
                "start_at": _parse_dt(time_text),
            })
        if len(items) > len(best):
            best = items
    return best


def parse_score_html(html: str):
    """解析成绩页，返回 score 列表。"""
    best = []
    for rows in _html_tables(html or ""):
        grid = _grid(rows)
        if len(grid) < 2:
            continue
        hdr, mapping = _header_map(grid, _SCORE_ALIASES)
        if hdr < 0:
            continue
        body = grid[hdr + 1:]
        items = []
        for row in body:
            if not _looks_like_data_row(row):
                continue
            course = _cell(row, mapping.get("course"))
            score = _cell(row, mapping.get("score"))
            if not course and not score:
                continue
            if not course:
                continue
            items.append({
                "course": course,
                "score": score,
                "credit": _cell(row, mapping.get("credit")),
                "gpa": _cell(row, mapping.get("gpa")),
                "point": _cell(row, mapping.get("point")),
                "nature": _cell(row, mapping.get("nature")),
                "teacher": _cell(row, mapping.get("teacher")),
                "term": _cell(row, mapping.get("term")),
                "code": _cell(row, mapping.get("code")),
            })
        if len(items) > len(best):
            best = items
    return best


# URP 的异步接口返回 JSON，字段名各部署不一样，这里给一组常见候选。
_SCORE_JSON_KEYS = {
    "course": ("courseName", "coureName", "kcmc", "course_name", "kcmcName"),
    "score": ("score", "cj", "finalScore", "totalScore", "zpcj", "courseScore"),
    "credit": ("credit", "xf", "courseCredit"),
    "gpa": ("gpa", "jd", "gradePoint", "point"),
    "nature": ("courseProperty", "kcsx", "property", "courseType", "kcxz"),
    "teacher": ("teacherName", "teacher", "skjs", "attendClassTeacher"),
    "term": ("term", "xnm", "semester", "kksj"),
    "code": ("courseCode", "kch", "code"),
}


def _pick_json(obj: dict, keys):
    for k in keys:
        v = obj.get(k)
        if v not in (None, "", []):
            return str(v).strip()
    return ""


def parse_score_json(text: str):
    """解析 callback 返回的 JSON。支持 {rows:[...]} / {data:[...]} / 直接数组。"""
    raw = (text or "").strip()
    if not raw or raw[0] not in "[{":
        return []
    try:
        data = json.loads(raw)
    except ValueError:
        return []

    rows = []
    if isinstance(data, list):
        rows = data
    elif isinstance(data, dict):
        for key in ("rows", "data", "list", "result", "items", "xkxx"):
            v = data.get(key)
            if isinstance(v, list):
                rows = v
                break
            if isinstance(v, dict):
                inner = v.get("rows") or v.get("list")
                if isinstance(inner, list):
                    rows = inner
                    break
    if not rows:
        return []

    out = []
    for r in rows:
        if not isinstance(r, dict):
            continue
        course = _pick_json(r, _SCORE_JSON_KEYS["course"])
        score = _pick_json(r, _SCORE_JSON_KEYS["score"])
        if not course:
            continue
        out.append({
            "course": course,
            "score": score,
            "credit": _pick_json(r, _SCORE_JSON_KEYS["credit"]),
            "gpa": _pick_json(r, _SCORE_JSON_KEYS["gpa"]),
            "point": "",
            "nature": _pick_json(r, _SCORE_JSON_KEYS["nature"]),
            "teacher": _pick_json(r, _SCORE_JSON_KEYS["teacher"]),
            "term": _pick_json(r, _SCORE_JSON_KEYS["term"]),
            "code": _pick_json(r, _SCORE_JSON_KEYS["code"]),
        })
    return out


def parse_any_scores(text: str):
    """HTML 表格和 JSON 都试一遍，谁有结果用谁。"""
    return parse_score_html(text) or parse_score_json(text)


_DT_RE = re.compile(
    r"(\d{4})[-/.年](\d{1,2})[-/.月](\d{1,2})日?"
    r"(?:\D{0,8}(\d{1,2})[:：](\d{1,2}))?"
)

_DT_MD_RE = re.compile(
    r"(?<!\d)(\d{1,2})[-/.月](\d{1,2})日?"
    r"(?:\D{0,8}(\d{1,2})[:：](\d{1,2}))?"
)


def _parse_dt(text: str) -> int:
    """把「2026-01-08 09:00-11:00」「1月8日 9:00」这类文本转成毫秒时间戳。

    解析不出返回 0（Kotlin 侧按「时间未知」处理，不参与排序倒计时）。
    """
    if not text:
        return 0
    m = _DT_RE.search(text)
    if m:
        y, mo, d = int(m.group(1)), int(m.group(2)), int(m.group(3))
        hh = int(m.group(4)) if m.group(4) else 0
        mm = int(m.group(5)) if m.group(5) else 0
    else:
        m = _DT_MD_RE.search(text)
        if not m:
            return 0
        y = time.localtime().tm_year
        mo, d = int(m.group(1)), int(m.group(2))
        hh = int(m.group(3)) if m.group(3) else 0
        mm = int(m.group(4)) if m.group(4) else 0
    try:
        import calendar
        st = time.localtime()
        sec = int(time.mktime((y, mo, d, hh, mm, 0, 0, 0, -1)))
        return sec * 1000 if sec > 0 else 0
    except Exception:
        return 0


# ── 对外抓取入口 ─────────────────────────────────────────────────────────

def _strip_hash(url: str) -> str:
    """剥掉 URL 的 #fragment。

    主人给的入口是
    /student/integratedQuery/instructionPlanQuery/detail/index#2025-2026-2-1
    —— 浏览器只在本地处理 # 之后的部分，**从不发给服务器**。
    如果原样拼进请求，服务器会把整串当路径，直接 404。
    """
    return (url or "").split("#", 1)[0]


def _fetch_page(base: str, sess, path: str, referer: str = ""):
    """抓一个受保护页面，返回 HTML。

    必须识别「被重定向回登录页」这种情况：URP 在会话失效时 302 到 /gotoLogin，
    而 allow_redirects=True 会跟过去并**返回 200 + 登录页 HTML**。
    以前不判断这一点，解析器拿登录页当然一个表格都找不到，最后只能报
    「已打开成绩页，但未解析到成绩记录」——这句话把「没登录」伪装成了「没成绩」。
    """
    headers = {
        "Accept": "text/html,application/xhtml+xml,*/*;q=0.8",
        "Referer": referer or (base + "/index"),
    }
    try:
        resp = sess.get(base + _strip_hash(path), headers=headers, timeout=25,
                        allow_redirects=True)
    except Exception as exc:
        raise RuntimeError("请求失败：%s" % (exc,))

    # 跟随后落在登录相关页面 = 会话已失效
    final_url = (getattr(resp, "url", "") or "").lower()
    if any(k in final_url for k in ("/login", "gotologin")):
        raise RuntimeError("NEED_CAPTCHA")

    if resp.status_code != 200:
        raise RuntimeError("%s 返回 HTTP %d" % (path, resp.status_code))

    html = resp.text or ""
    # 有的部署重定向到 200 的登录页但不改 URL：用页面特征再兜一次
    if _looks_like_login(html):
        raise RuntimeError("NEED_CAPTCHA")
    return html


def _looks_like_login(html: str) -> bool:
    """判断拿到的是不是登录页而不是数据页。"""
    if not html:
        return True
    low = html.lower()
    # 登录页必有这些
    if "j_spring_security_check" in low or "j_captcha" in low:
        return True
    if 'id="tokenvalue"' in low:
        return True
    # 登录页没有 dataGrid/table 内容，且体积很小
    if len(html) < 3000 and ("用户登录" in html or "请登录" in html):
        return True
    return False


def fetch_exams(base_url: str = ""):
    """抓考试安排。返回 {"items": [...], "paths": [...], "note": "..."}，JSON 字符串。

    先用固定的 EXAM_PATHS（主人指定的链接），解析不到再回落到登录后的菜单发现。
    """
    base = _norm_base(base_url)
    sess = ensure_session(base)
    found = None
    tried = []
    items = []
    session_dead = False

    for path in EXAM_PATHS:
        tried.append(path)
        try:
            html = _fetch_page(base, sess, path)
        except RuntimeError as exc:
            if "NEED_CAPTCHA" in str(exc):
                session_dead = True
                break
            tried[-1] = "%s (%s)" % (path, exc)
            continue
        items = parse_exam_html(html)
        if items:
            break

    if not items and not session_dead:
        found = _discover_paths(base, sess)
        for path in (found.get("exam") or []):
            if path in EXAM_PATHS:
                continue
            tried.append(path)
            try:
                html = _fetch_page(base, sess, path)
            except RuntimeError as exc:
                if "NEED_CAPTCHA" in str(exc):
                    session_dead = True
                    break
                continue
            items = parse_exam_html(html)
            if items:
                break

    if session_dead and not items:
        discard_cookies(base)
        _SESSIONS.pop(base, None)
        raise RuntimeError("NEED_CAPTCHA")

    note = ""
    if not items:
        note = "已打开考试页，但未解析到考试记录（可能本学期未发布）"
    _save_cookies(sess, base)
    return json.dumps({
        "base": base,
        "paths": tried,
        "menu_total": (found or {}).get("link_count", 0),
        "items": items,
        "note": note,
        "fetched_at": int(time.time() * 1000),
    }, ensure_ascii=False)


def fetch_scores(base_url: str = ""):
    """抓成绩。返回 {"items": [...], "paths": [...], "note": "..."}，JSON 字符串。

    ★ URP 成绩页的真实机制（实测抓包，别再猜路径了）：
      /student/integratedQuery/scoreQuery/allPassingScores/index 返回的是**空壳页**，
      里面没有 <table>，只有一段 JS：

          var url = "/student/integratedQuery/scoreQuery/<随机串>/allPassingScores/callback";
          $.get(url, function (data) { ... });

      注意中间那段 <随机串>（实测形如 N85lx1A70s、p876P9r4k2）是**每个会话动态生成**的，
      不是固定值。所以任何写死的 "/allPassingScores/callback" 都不可能命中——
      这就是之前一直「已打开成绩页但未解析到成绩记录」的真正原因。

      正确做法：先抓 index，用正则从 HTML 里取出这个动态 url，再去 GET 它。
      返回的 JSON 结构：{"lnList":[{zxjxjhh, zms, zxf, cjList:[{courseName, cj, credit, ...}]}]}
      按学期分组，每组的 cjList 才是这条记录。
    """
    base = _norm_base(base_url)
    sess = ensure_session(base)
    tried = []
    items = []

    INDEX_PATHS = (
        "/student/integratedQuery/scoreQuery/allPassingScores/index",
        "/student/integratedQuery/scoreQuery/schemeScores/index",
        "/student/integratedQuery/scoreQuery/thisTermScores/index",
    )

    for index_path in INDEX_PATHS:
        tried.append(index_path)
        try:
            html = _fetch_page(base, sess, index_path)
        except RuntimeError as exc:
            if "NEED_CAPTCHA" in str(exc):
                discard_cookies(base)
                _SESSIONS.pop(base, None)
                raise RuntimeError("NEED_CAPTCHA")
            tried[-1] = "%s (%s)" % (index_path, exc)
            continue

        # 从页面里抠出动态 callback url
        callback_url = _extract_callback_url(html)
        if not callback_url:
            tried.append("%s (页面里没有 callback url)" % index_path)
            continue
        tried.append(callback_url)

        try:
            payload = _get_json(base, sess, callback_url, referer=index_path)
        except RuntimeError as exc:
            if "NEED_CAPTCHA" in str(exc):
                discard_cookies(base)
                _SESSIONS.pop(base, None)
                raise RuntimeError("NEED_CAPTCHA")
            tried[-1] = "%s (%s)" % (callback_url, exc)
            continue

        items = _parse_score_payload(payload)
        if items:
            break

    # 最后兜底：万一 callback 结构变了，仍试一遍 HTML 表格解析
    if not items:
        for index_path in INDEX_PATHS:
            try:
                html = _fetch_page(base, sess, index_path)
            except RuntimeError:
                continue
            items = parse_score_html(html)
            if items:
                break

    note = ""
    if not items:
        note = "成绩页已打开，但没有取到成绩数据"
    _save_cookies(sess, base)
    return json.dumps({
        "base": base,
        "paths": tried,
        "items": items,
        "note": note,
        "fetched_at": int(time.time() * 1000),
    }, ensure_ascii=False)


def _extract_callback_url(html: str) -> str:
    """从成绩页空壳里提取动态 callback 地址。

    页面里是：var url = "/student/integratedQuery/scoreQuery/xxxx/allPassingScores/callback";
    随机串每次会话不同，必须现取现用。
    """
    if not html:
        return ""
    m = re.search(r'var\s+url\s*=\s*["\']([^"\']*?callback[^"\']*)["\']', html)
    if m:
        return m.group(1)
    # 兜底：任何带随机段 + callback 的路径
    m = re.search(r'["\'](/student/[^"\']*?/callback)["\']', html)
    return m.group(1) if m else ""


def _get_json(base: str, sess, path: str, referer: str = "") -> dict:
    """取 callback 的 JSON。

    URP 会校验 X-Requested-With 与 Referer，缺了可能返回「非法请求」。
    """
    headers = {
        "X-Requested-With": "XMLHttpRequest",
        "Accept": "application/json, text/javascript, */*; q=0.01",
        "Referer": base + (referer or "/index"),
    }
    try:
        resp = sess.get(base + _strip_hash(path), headers=headers, timeout=25,
                        allow_redirects=True)
    except Exception as exc:
        raise RuntimeError("成绩接口请求失败：%s" % (exc,))

    final_url = (getattr(resp, "url", "") or "").lower()
    if any(k in final_url for k in ("/login", "gotologin")):
        raise RuntimeError("NEED_CAPTCHA")
    if resp.status_code != 200:
        raise RuntimeError("成绩接口返回 HTTP %d" % resp.status_code)

    text = (resp.text or "").strip()
    if not text.startswith("{") and not text.startswith("["):
        if _looks_like_login(text):
            raise RuntimeError("NEED_CAPTCHA")
        raise RuntimeError("成绩接口返回了非 JSON 内容")
    try:
        return json.loads(text)
    except ValueError:
        raise RuntimeError("成绩 JSON 解析失败")


def _parse_score_payload(data) -> list:
    """把 callback 的 JSON 拍平成成绩条目。

    结构：{"lnList":[{zxjxjhh:"2025-2026-1-1", zms:"14", zxf:"27.75",
                     cjList:[{courseName, cj, credit, gradePointScore, ...}]}]}
    """
    if not isinstance(data, dict):
        return []

    out = []
    groups = data.get("lnList")
    if not isinstance(groups, list):
        # 有些部署直接给 rows
        return parse_score_json(json.dumps(data, ensure_ascii=False))

    for group in groups:
        if not isinstance(group, dict):
            continue
        term = str(group.get("zxjxjhh") or "").strip()
        rows = group.get("cjList")
        if not isinstance(rows, list):
            continue
        for row in rows:
            if not isinstance(row, dict):
                continue
            course = str(row.get("courseName") or "").strip()
            if not course:
                continue
            # cj 是字符串型分数（"88.0"），cj 为空时回落到 zscj / courseScore
            score = row.get("cj")
            if score in (None, ""):
                score = row.get("zscj") or row.get("courseScore") or ""
            score = str(score).strip()
            # 去掉无意义的 .0 尾巴，显示成 88 而不是 88.0
            if score.endswith(".0"):
                score = score[:-2]

            gpa = row.get("gradePointScore")
            gpa_s = "" if gpa is None else str(gpa)

            cid = row.get("id")
            code = ""
            if isinstance(cid, dict):
                code = str(cid.get("courseNumber") or "").strip()

            out.append({
                "course": course,
                "score": score,
                "credit": str(row.get("credit") or "").strip(),
                "gpa": gpa_s,
                "point": "",
                "nature": str(row.get("courseAttributeName") or "").strip(),
                "teacher": str(row.get("attendClassTeacher") or "").strip(),
                "term": term,
                "code": code,
            })
    return out


def probe_score_paths(base_url: str = ""):
    """诊断入口：把每条成绩候选路径都打一遍，报告真实状态。

    这个函数的存在意义就是「不要再猜」：
    与其凭命名规律推断哪个 URL 返回成绩，不如登录后把每条都请求一次，
    把 HTTP 码、返回字节数、表格数、解析条数、响应前 200 字符全部摊开看。

    返回 JSON 字符串（Kotlin 侧只用于开发期核查）。
    """
    base = _norm_base(base_url)
    sess = ensure_session(base)

    rows = []
    for path in SCORE_PATHS:
        item = {"path": path}
        try:
            html = _fetch_page(base, sess, path)
        except RuntimeError as exc:
            item["error"] = str(exc)
            if "NEED_CAPTCHA" in str(exc):
                item["session"] = "dead"
            rows.append(item)
            continue

        item["bytes"] = len(html)
        item["looks_login"] = _looks_like_login(html)
        item["tables"] = len(_html_tables(html))
        item["parsed_html"] = len(parse_score_html(html))
        item["parsed_json"] = len(parse_score_json(html))
        # 是不是空壳页（有骨架但没有数据）
        item["has_echarts"] = "echarts" in html.lower()
        item["preview"] = html[:200].replace("\n", " ")
        rows.append(item)

    return json.dumps({
        "base": base,
        "count": len(rows),
        "rows": rows,
    }, ensure_ascii=False, indent=2)
    """诊断入口：列出菜单发现结果与两张页面是否可达，用于核对真实路径。"""
    base = _norm_base(base_url)
    sess = ensure_session(base)
    found = _discover_paths(base, sess)
    out = {"menu_total": found.get("link_count", 0), "candidates": {}}
    for kind in ("exam", "score"):
        rows = []
        for path in (found.get(kind) or []):
            try:
                html = _fetch_page(base, sess, path)
                rows.append({
                    "path": path,
                    "html_len": len(html),
                    "tables": len(_html_tables(html)),
                    "parsed": len(parse_exam_html(html) if kind == "exam"
                                  else parse_score_html(html)),
                })
            except RuntimeError as exc:
                rows.append({"path": path, "error": str(exc)})
        out["candidates"][kind] = rows
    out["links"] = found.get("links") or []
    return json.dumps(out, ensure_ascii=False, indent=2)


def probe_pages(base_url: str = ""):
    """诊断入口：列出菜单发现结果与考试/成绩页面是否可达。

    与 probe_score_paths 的区别：这里走「菜单发现」路线，用来核对
    登录后首页菜单里到底有哪些真实入口，属于探索；probe_score_paths
    走的是「固定候选」路线，用来逐个验证已知路径。
    """
    base = _norm_base(base_url)
    sess = ensure_session(base)
    found = _discover_paths(base, sess)
    out = {"menu_total": found.get("link_count", 0), "candidates": {}}
    for kind in ("exam", "score"):
        rows = []
        for path in (found.get(kind) or []):
            try:
                html = _fetch_page(base, sess, path)
                rows.append({
                    "path": path,
                    "html_len": len(html),
                    "tables": len(_html_tables(html)),
                    "parsed": len(parse_any_scores(html) if kind == "score"
                                  else parse_exam_html(html)),
                })
            except RuntimeError as exc:
                rows.append({"path": path, "error": str(exc)})
        out["candidates"][kind] = rows
    out["links"] = found.get("links") or []
    return json.dumps(out, ensure_ascii=False, indent=2)


# ── JSON 字符串出口（给 Kotlin 用）─────────────────────────────────────
# Kotlin 侧一律调这四个，拿到 str 后用 JSONObject 解析。
# 原因见 urp_json.py 顶部说明：PyObject 转 Map 会得到 PyObject 键。

def ocr_status_json() -> str:
    """ocr_status() 的 JSON 字符串版本。"""
    try:
        return _uj.dump(ocr_status())
    except Exception as exc:
        return _uj.dump({"ok": False, "reachable": False,
                         "healthErr": "%s: %s" % (type(exc).__name__, exc)})


def server_config_json(base_url: str = "") -> str:
    """server_config() 的 JSON 字符串版本。"""
    try:
        return _uj.dump(server_config(base_url))
    except Exception as exc:
        return _uj.dump({"error": "%s: %s" % (type(exc).__name__, exc)})


def probe_server_json(base_url: str = "") -> str:
    """probe_server() 的 JSON 字符串版本。"""
    try:
        return _uj.dump(probe_server(base_url))
    except Exception as exc:
        return _uj.dump({"ok": False, "ms": -1,
                         "error": "%s: %s" % (type(exc).__name__, exc)})


def login_auto_json(base_url: str = "", account: str = "", password: str = "",
                    max_try: int = 5, min_conf: float = 0.0) -> str:
    """login_auto() 的 JSON 字符串版本（不含 last_image 二进制）。"""
    try:
        r = login_auto(base_url, account, password, max_try, min_conf)
        # 去掉 bytes 字段，otherwise json 会变成很长一串 base64 或直接失败
        r = {k: v for k, v in r.items() if k != "last_image"}
        return _uj.dump(r)
    except Exception as exc:
        return _uj.dump({"ok": False, "need_manual": True,
                         "reason": "%s: %s" % (type(exc).__name__, exc),
                         "attempts": 0, "guesses": []})


# ── 空闲教室（教务受保护页，供原生界面查询）────────────────────────────
# 两步：① POST /freeClassroom/today 把「当前校区」写进会话；
#      ② GET  /freeClassroom/today/{sections}?dayplus=N 取该校区该节次 JSON。
# 校区不走 GET 参数（页面前端 data 只有 dayplus，校区靠会话），
# 这一点与旧 WebView 方案的认知相反，实测 xqh 在 GET 上无效。

# ── 空闲教室耗时日志（真机排查专用）──────────────────────────────────────
# ★ 为什么不打 logcat：本机 logcat 被平台整段包成 (HKS)…(HKE) 加密块，
#   Chaquopy 里 Python 的输出在真机上根本读不出来。写文件最稳，路径与 cookie
#   落在同一个私有目录（<cookieDir>/fc_timing.log），dev 侧 cat 一次就能看全。
_FC_LOG_MAX_LINES = 200
_FC_LOG_KEEP_LINES = 100


def fc_timing_path() -> str:
    """耗时日志的落盘路径（cookie 目录拿不到时退到 /tmp）。"""
    try:
        return os.path.join(_COOKIE_DIR or "/tmp", "fc_timing.log")
    except Exception:
        return "/tmp/fc_timing.log"


def _fc_log(rec: dict):
    """追加一行 JSON 到 fc_timing.log。全程吞异常：写日志失败绝不影响抓取。

    两条硬约束（否则日志会自己把磁盘写满）：
      · 单行不超过 4KB —— 超长时把字符串字段截到 200 字符再序列化；
      · 超过 200 行时截断到最近 100 行 —— 每次写完后检查，超了就重写文件。
    """
    try:
        try:
            line = json.dumps(rec, ensure_ascii=False)
        except Exception:
            line = json.dumps({k: str(v) for k, v in rec.items()}, ensure_ascii=False)
        raw = line.encode("utf-8", "replace")
        if len(raw) > 4096:
            slim = {k: (v if isinstance(v, (int, float, bool)) else str(v)[:200])
                    for k, v in rec.items()}
            raw = json.dumps(slim, ensure_ascii=False).encode("utf-8", "replace")[:4096]
        path = fc_timing_path()
        with open(path, "ab") as f:
            f.write(raw + b"\n")
        try:
            with open(path, "rb") as f:
                lines = f.readlines()
            if len(lines) > _FC_LOG_MAX_LINES:
                keep = lines[-_FC_LOG_KEEP_LINES:]
                tmp = path + ".tmp"
                with open(tmp, "wb") as f:
                    f.writelines(keep)
                os.replace(tmp, path)
        except Exception:
            pass
    except Exception:
        pass


def _jar_cookies(jar):
    """把 CookieJar / dict 里的 cookie 抓成普通 dict（兼容三种实现）。"""
    out = {}
    try:
        for c in jar:
            n = getattr(c, "name", None)
            v = getattr(c, "value", None)
            if n is not None:
                out[n] = v
    except Exception:
        pass
    if not out:
        try:
            if hasattr(jar, "get_dict"):
                d = jar.get_dict()
                if isinstance(d, dict):
                    out.update(d)
        except Exception:
            pass
    if not out:
        try:
            for k, v in dict(jar).items():
                out[str(k)] = str(v)
        except Exception:
            pass
    return out


def _fc_session(base: str):
    """取「登录后的内存会话」；没有再退回磁盘 cookie（可能是过期旧会话）。

    磁盘 cookie 有一半概率已失效，但 GET 会据实返回登录页，_looks_like_login
    就能判出 NEED_CAPTCHA，不会把「过期」误当成「没数据」。
    """
    entry = _SESSIONS.get(base)
    if entry and entry.get("session") is not None:
        return entry["session"]
    sess = _new_session()
    try:
        _load_cookies(sess, base)
    except Exception:
        pass
    _SESSIONS[base] = {"session": sess, "token": ""}
    return sess


def free_classroom_probe(base_url: str = ""):
    """轻量探活：3 秒超时，只判断当前会话能不能用，不取数据。

    返回 JSON 字符串：{"state": "ok" | "need_login" | "error", "detail": "..."}
    ★ 存在的意义：会话失效时，完整抓取要打 2 跳 × 8s 才判出来（16s+），
      而用户只是想看到验证码。探活一次 GET 首页，3 秒内就能给出结论。
    """
    import urllib.request as _u
    t0 = time.time()
    base = _norm_base(base_url)
    path = "/student/teachingResources/freeClassroom/index"
    state, detail = "error", ""
    try:
        sess = _fc_session(base)
        cookies = {}
        try:
            cookies.update(_COOKIE_SNAP.get(base) or {})
        except Exception:
            pass
        try:
            cookies.update(_jar_cookies(sess.cookies))
        except Exception:
            pass
        hdr = {"User-Agent": UA, "Referer": base + path}
        if cookies:
            hdr["Cookie"] = "; ".join("%s=%s" % (k, v) for k, v in cookies.items())
        req = _u.Request(base + path, headers=hdr)
        resp = _u.urlopen(req, timeout=3, context=_ssl_ctx())
        txt = resp.read().decode("utf-8", "replace")
        code = int(getattr(resp, "status", 0) or 0)
        final = (getattr(resp, "url", "") or "").lower()
        if "login" in final or _looks_like_login(txt):
            state, detail = "need_login", "被重定向到登录页"
        elif code and code != 200:
            state, detail = "error", "HTTP %d" % code
        else:
            state, detail = "ok", "ok"
    except Exception as exc:
        state, detail = "error", "%s: %s" % (type(exc).__name__, exc)
    # 探活也记账（via="probe"）：这样 fc_timing.log 里能看出「3s 探活 + 抓取」的完整时序
    try:
        _fc_log({
            "ts": int(t0), "campus": "", "sections": "", "dayplus": -1,
            "need_switch": False, "post_ms": 0, "get_ms": 0,
            "total_ms": int((time.time() - t0) * 1000), "via": "probe",
            "result": state, "curxqm": "", "detail": str(detail)[:200],
        })
    except Exception:
        pass
    return json.dumps({"state": state, "detail": detail}, ensure_ascii=False)


def _campus_name_match(cur: str, want: str) -> bool:
    """curxqm（服务端当前校区显示名）与 UI 传入的校区名是否指同一个校区。

    ★ 为什么不严格判等：服务端「东院校区」vs UI「东区」这种写法差异会命中，
      严格判等就会每次调用都多打一轮 POST+GET。
    ★ 为什么判等之后还要去掉「…院校区 / …校区」后缀再比一次：
      「东区」并不是「东院校区」的子串（中间隔着「院」字），纯双向包含会漏；
      去掉后缀后剩「东」，再用双向包含比较，仍要求校区简称对得上，
      所以不会把「北区」误认成「东区」（「北」不在「东区」里）。
    """
    c = (cur or "").strip()
    w = (want or "").strip()
    if not c or not w:
        return False
    if c == w or w in c or c in w:
        return True
    for suf in ("院校区", "学校区", "校区"):
        if c.endswith(suf):
            base = c[: -len(suf)].strip()
            return bool(base) and (base == w or base in w or w in base)
    return False


def _fc_absorb_headers(base: str, msg, targets=None):
    """把响应头里的 Set-Cookie 同步进 _COOKIE_SNAP（以及传入的 dict 列表）。失败静默。

    ★ 单独抽到模块级：free_classroom_buildings 也要吸收轮换出来的 JSESSIONID，
      否则楼栋表这一跳拿到的 cookie 下一跳就用不上。
    """
    try:
        vals = msg.get_all("Set-Cookie") or []
    except Exception:
        vals = []
    for sc in vals:
        try:
            n, v = sc.split(";")[0].split("=", 1)
            n = n.strip()
            v = v.strip()
        except Exception:
            continue
        try:
            for t in (targets or []):
                t[n] = v
        except Exception:
            pass
        try:
            snap = _COOKIE_SNAP.get(base)
            if not isinstance(snap, dict):
                snap = {}
                _COOKIE_SNAP[base] = snap
            snap[n] = v
        except Exception:
            pass


def free_classroom_buildings(base_url: str = "", campus_no: str = ""):
    """取某校区的教学楼列表（不含教室，约 70ms / 2KB）。

    返回 JSON 字符串：{"ok": true, "buildings": [{"no":"06","name":"艺术学院楼"}, ...]}
    或 {"ok": false, "detail": "..."}

    ★ 不需要先 POST 切校区：xqh 参数直接生效，所以切校区时先调这个，
      用户点开某栋再走 free_classroom_fetch(building_no=...)。
    ★ 为什么必须先拿这张表：楼栋号只能由它给出。curl 实测非法楼栋号与该栋真的
      没有空教室，返回的是同一个 41B 空数组，事后无法区分。
    """
    import urllib.request as _u
    import urllib.parse as _pp
    t0 = time.time()
    base = _norm_base(base_url)
    no = str(campus_no or "").strip()
    path = ("/student/teachingResources/freeClassroom/queryCodeTeaBuildingList?xqh=" +
            _pp.quote(no))
    state, detail, out = "ok", "", []
    try:
        sess = _fc_session(base)
        cookies = {}
        try:
            cookies.update(_COOKIE_SNAP.get(base) or {})
        except Exception:
            pass
        try:
            cookies.update(_jar_cookies(sess.cookies))
        except Exception:
            pass
        hdr = {"User-Agent": UA,
               "Referer": base + "/student/teachingResources/freeClassroom/index",
               "X-Requested-With": "XMLHttpRequest"}
        if cookies:
            hdr["Cookie"] = "; ".join("%s=%s" % (k, v) for k, v in cookies.items())
        req = _u.Request(base + path, headers=hdr)
        resp = _u.urlopen(req, timeout=8, context=_ssl_ctx())
        _fc_absorb_headers(base, resp.headers, [cookies])
        txt = resp.read().decode("utf-8", "replace")
        try:
            resp.close()
        except Exception:
            pass
        if _looks_like_login(txt):
            state, detail = "need_captcha", "被重定向到登录页"
        else:
            arr = json.loads(txt)
            if not isinstance(arr, list):
                raise ValueError("楼栋列表不是数组")
            seen = set()
            for it in arr:
                if not isinstance(it, dict):
                    continue
                ident = it.get("id") or {}
                bno = str(ident.get("teachingBuildingNumber") or "").strip()
                bname = str(it.get("teachingBuildingName") or "").strip()
                if not bno or bno in seen:
                    continue
                seen.add(bno)
                out.append({"no": bno, "name": bname or ("楼栋 " + bno)})
            if not out:
                state, detail = "empty", "该校区没有教学楼"
    except Exception as exc:
        state = "error"
        detail = "%s: %s" % (type(exc).__name__, exc)
    try:
        _fc_log({
            "ts": int(t0), "campus": no, "campus_name": "", "sections": "",
            "dayplus": -1, "need_switch": False, "post_ms": 0, "get_ms": 0,
            "total_ms": int((time.time() - t0) * 1000), "via": "buildings",
            "result": state, "curxqm": "", "detail": str(detail)[:200],
            "buildings": len(out),
        })
    except Exception:
        pass
    if state not in ("ok", "empty"):
        return json.dumps({"ok": False, "detail": detail}, ensure_ascii=False)
    return json.dumps({"ok": True, "buildings": out}, ensure_ascii=False)


def free_classroom_fetch(base_url: str = "", campus_no: str = "", campus_name: str = "",
                         sections: str = "1,2", dayplus: int = 0, need_switch: bool = True,
                         building_no: str = ""):
    """返回 JSON 字符串；会话失效抛 NEED_CAPTCHA。

    ★ 关键：直接用 urp_bridge 里「当前登录会话」(_SESSIONS) 的 cookie 发请求，
      绝不先用课表接口探活、也不从磁盘 jar 读（磁盘可能没写成功/已过期）。
      否则会出现「验证码输完登录成功，但请求仍被判未登录 → 反复弹验证码」。
    ★ POST 切校区与 GET 取数据都用标准库、共用同一份 cookie，Set-Cookie 自动并入。
      会话失效（返回登录页）时抛 NEED_CAPTCHA，Kotlin 侧据此弹一次验证码。
    ★ 超时 15s：教务站正常响应 1~3 秒，但「切校区」这一跳在北区实测要 8094ms
      （见 fc_timing.log 真机样本）。原来给 8s，正好卡在刀口上：北区连续失败两次
      （8189ms / 8194ms 超时），第三次才过，总耗时反而到 24.5s；给 15s 一次就过（8.1s）。
      压短超时只在「真的连不上」时才省时间，遇到 8~9 秒的慢跳只会把一次成功拆成三次。
      旧版的连接复用路径失败即回落，会让单次调用变成 4 跳 × 10s ≈ 40s（真机实测
      就是这个量级），已在 _post_switch / _get 里停用，见那里的注释。
    ★ 每次调用把耗时写一行 JSON 到 <cookie 目录>/fc_timing.log（见 _fc_log），
      真机上判断「慢在哪一跳」只看这一份日志。
    ★ building_no 非空时只查该栋：POST 的 position 改成「校区号_楼栋号」，
      GET 的 xqh 之类参数一律无效（17 个候选全试过，服务端静默忽略，返回逐字节
      相同的全量），所以楼栋只能靠 POST 表达。楼栋号必须取自
      free_classroom_buildings（非法楼栋号与「该栋无空闲教室」返回同样 41B 的空数组，
      无法区分）。该栋无空教室不算错误，正常返回 spareroomObjList=[]。
    """
    import urllib.request as _u
    import urllib.parse as _p
    base = _norm_base(base_url)
    ctx = _ssl_ctx()          # 模块级复用，见 _ssl_ctx()
    # 本次调用开始时的「只读头已被证实」状态（写进 fc_timing.log 便于线上看状态）。
    # 必须在这里取一次：下面的空结果分支会改写 _BODY_SKIP_OK，日志要记的是「进来时」的值。
    skip_known = bool(_BODY_SKIP_OK.get(base))
    section_path = (sections or "1,2").strip() or "1,2"
    t_all = time.time()
    # 楼栋：position=<校区号>_<楼栋号>；楼栋号为空时用部门约定的 "_n"（= 全部教学楼）。
    # ★ 为什么楼栋不用 GET 参数：GET 上加 xqh/acmc/nj…… 全部被服务端静默忽略
    #   （返回逐字节相同的全量），楼栋状态只认 POST 写进会话的 position。
    building = str(building_no or "").strip()
    pos = str(campus_no).strip() + "_" + (building or "n")
    # 耗时记账：一次调用可能打多跳（首次 POST 切校区 / 二次 POST / GET），全部累加
    stat = {"posts": 0, "post_ms": 0, "post2_ms": 0, "get_ms": 0, "via": "",
            "campus_mismatch": "", "post_body_skipped": False,
            "body_read_fallback": False}
    result_tag = "ok"
    cur_name = ""

    # 取「登录后的内存会话」；没有再退回磁盘 cookie（可能是过期旧会话，GET 会据实返回登录页）
    sess = _fc_session(base)

    host = base.replace("https://", "").replace("http://", "").split("/")[0]

    # 把会话里的 cookie 取成可更新的字典（兼容 CookieJar 与 dict 两种实现）
    # 实现挪到模块级 _jar_cookies，探活 free_classroom_probe 复用同一份逻辑
    try:
        cookies = _jar_cookies(sess.cookies)
    except Exception:
        cookies = {}

    # 快照起点：jar 里的 cookie 覆盖旧快照（jar 才是登录态的权威来源），
    # 否则上次调用遗留的旧 JSESSIONID 会在重新登录后继续被优先发出，
    # 反而把新会话顶掉、变成稳定 NEED_CAPTCHA。jar 为空时保留旧快照兜底。
    try:
        _seed = dict(_COOKIE_SNAP.get(base) or {})
        _seed.update(cookies)
        _COOKIE_SNAP[base] = _seed
    except Exception:
        pass

    def _absorb_set_cookie(msg):
        """解析响应的 Set-Cookie，同步进局部 cookies 与模块级 _COOKIE_SNAP。失败静默。

        ★ 为什么要快照：CookieJar 的写回不可靠（见 _jar_set 注释），
          把最近一次响应里的 cookie 另存一份，_hdr() 优先用它，
          保证 POST 切校区 / GET 轮换出来的 JSESSIONID 下一跳立刻生效。
        """
        try:
            vals = msg.get_all("Set-Cookie") or []
        except Exception:
            vals = []
        for sc in vals:
            try:
                n, v = sc.split(";")[0].split("=", 1)
                n = n.strip()
                v = v.strip()
                cookies[n] = v
                try:
                    snap = _COOKIE_SNAP.get(base)
                    if not isinstance(snap, dict):
                        snap = {}
                        _COOKIE_SNAP[base] = snap
                    snap[n] = v
                except Exception:
                    pass
            except Exception:
                pass

    def _hdr():
        h = {"User-Agent": UA,
             "Referer": base + "/student/teachingResources/freeClassroom/index"}
        # 优化 1b：快照优先于本次调用开始时的局部 cookies 拷贝；
        # 快照不可用时回落局部 cookies（与旧行为一致）。
        try:
            merged = dict(cookies)
            try:
                merged.update(_COOKIE_SNAP.get(base) or {})
            except Exception:
                pass
        except Exception:
            merged = cookies
        if merged:
            h["Cookie"] = "; ".join("%s=%s" % (k, v) for k, v in merged.items())
        return h

    # ── 连接复用（优化 2）：POST 切校区与 GET 取数据共用同一条 HTTPS 连接 ──
    # 这条路风险高：对外只暴露 _post_switch / _get，内部任何异常都回落到
    # _post_switch_urlopen / _get_urlopen（原 urlopen 实现，逻辑保持不变）。
    conn = None

    def _conn():
        nonlocal conn
        if conn is None:
            import http.client as _hc
            host_hdr = host or ""
            if ":" in host_hdr:
                name, p = host_hdr.split(":", 1)
                port = int(p)
            else:
                name, port = host_hdr, 443
            conn = _hc.HTTPSConnection(name, port, timeout=10, context=ctx)
        return conn

    def _close_conn():
        nonlocal conn
        try:
            if conn is not None:
                conn.close()
        except Exception:
            pass
        conn = None

    def _post_switch_urlopen(ignore_body: bool = True):
        """原 urlopen 实现原样保留（timeout 25 → 15，并补记 Set-Cookie）。

        参数：
          ignore_body=True  只读响应头就 close（默认，理由见下）；
          ignore_body=False 读完整正文（老行为）。单栋查询返回空数组时用它回退重试。
        """
        # 15s 的依据：北区切校区实测 8094ms 才成功，给 8s 会卡在刀口上必失败
        # （fc_timing.log 里连着两条 8189 / 8194ms 超时，第三次才过，总耗时 24.5s）。
        # 单次抓取时间上限仍是可控的：POST + GET 各 15s，最坏 30s 有结论。
        data = _p.urlencode({
            "position": pos,
            "xqm": (campus_name or "").strip(),
        }).encode()
        req = _u.Request(base + "/student/teachingResources/freeClassroom/today", data=data,
                         headers=dict(_hdr(), **{"Content-Type": "application/x-www-form-urlencoded"}),
                         method="POST")
        resp = _u.urlopen(req, timeout=15, context=ctx)
        _absorb_set_cookie(resp.headers)
        if ignore_body:
            # ★ 不读正文：教务这一跳返回的是整页 HTML（单栋 361KB / 全量 1.77~2.03MB），
            #   而实测只要响应头到达，服务端会话里的 position 就已经生效 —— 随后的 GET
            #   仍返回正确的楼栋数据（连续 5 栋验证）。读正文在慢网下要 0.8~4s、多付 2MB。
            stat["post_body_skipped"] = True
            try:
                resp.close()
            except Exception:
                pass
        else:
            stat["post_body_skipped"] = False
            stat["body_read_fallback"] = True
            try:
                resp.read()
            except Exception:
                pass
            try:
                resp.close()
            except Exception:
                pass

    def _post_switch_conn():
        body = _p.urlencode({
            "position": pos,
            "xqm": (campus_name or "").strip(),
        }).encode("utf-8")
        c = _conn()
        hdrs = dict(_hdr(), **{
            "Content-Type": "application/x-www-form-urlencoded",
            "Content-Length": str(len(body)),
            "Connection": "keep-alive",
        })
        c.request("POST", "/student/teachingResources/freeClassroom/today",
                  body=body, headers=hdrs)
        resp = c.getresponse()
        _absorb_set_cookie(resp.headers)
        status = int(getattr(resp, "status", 0) or 0)
        try:
            resp.read()
        except Exception:
            pass
        if status >= 300:
            # 服务端要跳转（典型：会话失效打回登录页）。本路径不跟跳转，
            # 直接放弃交给 urlopen 版本，保证与旧行为（自动重定向）一致。
            raise RuntimeError("POST 需要跟随跳转，回落 urlopen")

    def _post_switch(ignore_body: bool = True):
        """POST 切校区：直接走 urlopen（连接复用已停用，原因见下）。"""
        # ★ 停用连接复用（真机排查结论）：真机上 conn 路径几乎每次都会失败
        #   （keep-alive 被服务端关掉 / 服务端回 3xx 要跟跳转），失败后回落 urlopen，
        #   等于每次抓取白付一轮 10s 超时，单次调用直接翻倍到 40s 量级。
        #   _post_switch_conn / _get_conn / _conn / _close_conn 全部保留，恢复方法：
        #       try:
        #           _post_switch_conn()
        #       except Exception:
        #           _close_conn()      # 连接状态可能已脏，丢掉再回落
        #           _post_switch_urlopen()
        #   恢复后先用 fc_timing.log 的 via 字段确认真的走了 conn（via=="conn"）。
        _post_switch_urlopen(ignore_body=ignore_body)

    def _get_urlopen():
        """原 urlopen 实现原样保留（timeout 25 → 15，并补上 Set-Cookie 解析）。"""
        # 15s 的依据同 POST：北区切校区实测 8094ms，8s 卡在刀口上必失败；
        # 探活 free_classroom_probe 仍然只用 3s —— 它必须快，不能跟着放宽。
        stat["via"] = "urlopen"
        url = (base + "/student/teachingResources/freeClassroom/today/" +
               section_path + "?dayplus=" + str(int(dayplus)))
        req = _u.Request(url, headers=dict(_hdr(), **{"X-Requested-With": "XMLHttpRequest"}))
        r = _u.urlopen(req, timeout=15, context=ctx)
        # ★ 旧版这里直接丢弃 Set-Cookie，JSESSIONID 轮换就丢了，这里补上。
        _absorb_set_cookie(r.headers)
        return r.getcode(), r.read().decode("utf-8", "replace")

    def _get_conn():
        stat["via"] = "conn"       # 保留路径：恢复连接复用时据此确认真的走了 conn
        path = ("/student/teachingResources/freeClassroom/today/" +
                section_path + "?dayplus=" + str(int(dayplus)))
        c = _conn()
        hdrs = dict(_hdr(), **{
            "X-Requested-With": "XMLHttpRequest",
            "Connection": "keep-alive",
        })
        c.request("GET", path, headers=hdrs)
        resp = c.getresponse()
        _absorb_set_cookie(resp.headers)
        status = int(getattr(resp, "status", 0) or 0)
        raw = resp.read()
        if status >= 300:
            # 交给 urlopen 版本跟跳转，才能让 _looks_like_login 正确判出 NEED_CAPTCHA
            raise RuntimeError("GET 需要跟随跳转，回落 urlopen")
        return status, raw.decode("utf-8", "replace")

    def _get():
        """GET 取数据：直接走 urlopen（连接复用已停用，原因见 _post_switch）。"""
        # 连接复用路径在真机上疑似每次失败并触发回落，导致单次抓取耗时翻倍
        # （10s×2×2 跳）。先停用，保留 _get_conn / _post_switch_conn 供以后排查后恢复。
        # 恢复方法：换回下面三行
        #     try: return _get_conn()
        #     except Exception: _close_conn(); return _get_urlopen()
        return _get_urlopen()


    def _timed_post(ignore_body: bool = True):
        """POST 切校区并记账（首次记 post_ms，二次记 post2_ms）。"""
        t0 = time.time()
        _post_switch(ignore_body)
        ms = int((time.time() - t0) * 1000)
        stat["posts"] += 1
        if stat["posts"] == 1:
            stat["post_ms"] = ms
        else:
            stat["post2_ms"] += ms


    def _timed_get():
        """GET 取数据并记账；两次 GET 的耗时会累加进 get_ms。"""
        t0 = time.time()
        r = _get()
        stat["get_ms"] += int((time.time() - t0) * 1000)
        return r

    try:
        if campus_no and need_switch:
            _timed_post()
        code, txt = _timed_get()
        if _looks_like_login(txt):
            raise RuntimeError("NEED_CAPTCHA")
        if code != 200:
            raise RuntimeError("空闲教室接口 HTTP %d" % code)
        data = json.loads(txt)
        if "spareroomObjList" not in data:
            raise RuntimeError("空闲教室数据格式异常")
        # ★ 回退：单栋查询返回空数组时，「只读响应头」那一跳有可能没让 position 生效
        #   （网关/服务端实现差异）。楼栋号取自 free_classroom_buildings 一定合法，
        #   但「该栋真的没有空教室」与「position 没生效」返回完全相同的 41B 空数组，
        #   无法区分 —— 所以只在「只读头尚未被证实」时才多付一次 POST 读正文重试。
        #   ★ 自适应（真机实测）：绝大多数抓取都证明只读头有效，北区 003 这种
        #     「该栋此刻真没空闲教室」的空结果此前每栋白付一轮 POST+GET（多 430ms）。
        if building and not (data.get("spareroomObjList") or []):
            if skip_known:
                # 只读头已被证实有效 → 空数组就是「该栋此刻没有空闲教室」，
                # 不再回退读正文（省一轮 POST+GET）
                stat["body_read_fallback"] = False
            else:
                # 尚未证实 → 保守回退一次读正文，若这次拿到数据说明只读头不可用
                _timed_post(ignore_body=False)
                code, txt = _timed_get()
                if _looks_like_login(txt):
                    raise RuntimeError("NEED_CAPTCHA")
                if code != 200:
                    raise RuntimeError("空闲教室接口 HTTP %d" % code)
                try:
                    data = json.loads(txt)
                except Exception:
                    raise RuntimeError("空闲教室数据格式异常")
                if "spareroomObjList" not in data:
                    raise RuntimeError("空闲教室数据格式异常")
                if (data.get("spareroomObjList") or []):
                    # 证实必须读正文，以后不再跳过
                    _BODY_SKIP_OK[base] = False
                else:
                    # 读正文也是空 → 确实是没空闲
                    _BODY_SKIP_OK[base] = True
        if campus_no and campus_name:
            # curxqm 是「显示名」，与 UI 传的 campus_name 常常不完全一致
            # （服务端「东院校区」vs UI「东区」），所以判等放宽成包含匹配。
            # ★ 这里必须**每次 GET 后都校验**：教务的服务端会话会被其它调用
            #   （切校区 / 成绩 / 座位）改掉，一旦「切过一次就永久跳过校验」，
            #   就会出现「请求东区、返回北区数据、result=ok」的静默错配
            #   （真机 fc_timing.log 实测两次）。旧版的 _CAMPUS_OK 短路已删除。
            cur = str(data.get("curxqm") or "").strip()
            want = (campus_name or "").strip()
            matched = _campus_name_match(cur, want)
            if not matched:
                # 不符就重切一次（POST 改服务端会话 + GET 重新取数）
                _timed_post()
                code, txt = _timed_get()
                if _looks_like_login(txt):
                    raise RuntimeError("NEED_CAPTCHA")
                try:
                    data = json.loads(txt)
                except Exception:
                    raise RuntimeError("空闲教室数据格式异常")
                # 第二次仍不符：不再重放（防止无限），但要记进 fc_timing.log，
                # 便于线上判断是不是服务端连着返回错校区。
                cur2 = str(data.get("curxqm") or "").strip()
                if cur2 and not _campus_name_match(cur2, want):
                    stat["campus_mismatch"] = cur2
        # ★ 自适应标记：本次「只读响应头」的 POST 之后 GET 拿到了非空数据
        #   → 实测证实这台服务端的只读头确实生效，以后空楼栋不必再回退。
        try:
            if stat.get("post_body_skipped") and (data.get("spareroomObjList") or []):
                _BODY_SKIP_OK[base] = True
        except Exception:
            pass
        # 服务端返回的校区名：与传入的 campus_name 对比就能看出二次 POST 是否触发
        cur_name = str(data.get("curxqm") or "").strip()

        # 回写会话 cookie 并尝试落盘，供成绩/考试/后台保活复用。
        # ★ 优化 1：http.cookiejar.CookieJar 没有 requests 的 .set(name, value, domain=, path=)，
        #   旧写法每次都抛 AttributeError 被吞掉，cookie 回写从未生效。改用 _jar_set。
        try:
            for k, v in (_COOKIE_SNAP.get(base) or {}).items():
                try:
                    _jar_set(sess.cookies, k, v, host)
                except Exception:
                    pass
        except Exception:
            pass
        try:
            for k, v in cookies.items():
                try:
                    _jar_set(sess.cookies, k, v, host)
                except Exception:
                    pass
        except Exception:
            pass
        try:
            _save_cookies(sess, base)
        except Exception:
            pass
        return json.dumps(data, ensure_ascii=False)
    except RuntimeError as exc:
        msg = str(exc or "")
        # 会话失效是「预期内的异常」，单独归类，便于日志里一眼区分
        result_tag = "need_captcha" if "NEED_CAPTCHA" in msg else "error:" + msg[:100]
        raise
    except Exception as e:
        result_tag = "error:%s" % (str(e)[:100],)
        raise RuntimeError("空闲教室抓取失败：%s" % (e,))
    finally:
        # 优化 2：复用的连接无论成败都关掉并置 None，下次调用重新握手，不泄漏 socket
        _close_conn()
        # ★ 耗时记账（本次改动的核心产出）：一次调用一行 JSON。
        #   真机慢在哪一跳只看这份日志；logcat 被平台加密，读不出来。
        _fc_log({
            "ts": int(t_all),
            "campus": campus_no,
            "campus_name": campus_name,
            "sections": section_path,
            "dayplus": int(dayplus),
            "need_switch": bool(need_switch),
            "post_ms": int(stat["post_ms"]),
            "post2_ms": int(stat["post2_ms"]),
            "get_ms": int(stat["get_ms"]),
            "total_ms": int((time.time() - t_all) * 1000),
            "via": stat["via"] or "none",
            "result": result_tag,
            "curxqm": cur_name,
            "posts": int(stat["posts"]),
            # 非空 = 重切一次后服务端仍给别的校区（线上排查错配只看这个字段）
            "campus_mismatch": stat.get("campus_mismatch", ""),
            # 楼栋号：空 = 全部教学楼（position=<校区>_n）
            "building": building,
            # true = POST 只读了响应头就 close（省掉 361KB~2MB 正文），线上据此确认走了新路径
            "post_body_skipped": bool(stat.get("post_body_skipped", False)),
            # true = 本次调用回退过「读正文」的 POST（单栋空结果触发）
            "body_read_fallback": bool(stat.get("body_read_fallback", False)),
            # true = 进入本次调用时「只读头已被证实有效」，线上据此判断空楼栋是否还在回退
            "body_skip_known": bool(skip_known),
        })
