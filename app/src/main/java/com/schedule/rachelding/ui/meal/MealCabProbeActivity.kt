package com.schedule.rachelding.ui.meal

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.os.Bundle
import android.util.Log
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.schedule.rachelding.ui.theme.TimetableTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * ★ 调试用，取完接口结构后删除或改造。
 *
 * 外卖柜小程序页（http://cs.guangeiot.com/meal/?cabCode=XXX）在普通 WebView 里
 * 会无限转圈：页面脚本等 `WeixinJSBridge` / `wx.config` 的 ready 回调，等不到就
 * 一直不解 loading。这里用「微信 UA + wx stub」把它顶过转圈，同时给页面装一层
 * XHR / fetch 探针，把每一次请求的 URL / method / 请求体 / 响应状态 / 响应体
 * 通过 [MealProbeBridge] 回传 logcat（tag 固定 MEALPROBE），用于反推柜子的接口
 * 结构，之后再写正式原生界面。
 *
 * 刻意不做的事情：
 *  ① 不在正式 UI 加入口（用 `am start` 直接拉起即可，见下）；
 *  ② 不保存任何抓到的内容到磁盘，只打日志；
 *  ③ 不做常驻服务、不轮询。
 *
 * 拉起方式：
 *   adb shell am start -n com.schedule.rachelding/.ui.meal.MealCabProbeActivity \
 *       --es cabCode SYA535BVW3
 *   看日志：
 *   adb logcat -s MEALPROBE
 */
class MealCabProbeActivity : ComponentActivity() {

    /** 当前 WebView；Compose 里的 AndroidView 工厂里赋值，onDestroy 里销毁 */
    private var webView: WebView? = null

    /** 实际加载的地址，由 cabCode 或 url 之一决定 */
    private var targetUrl: String = ""

    /** 页面是否已经 onPageFinished（看门狗判断依据） */
    private var pageFinished = mutableStateOf(false)

    /** 15s 看门狗是否已经触发提示 */
    private var watchdogFired = mutableStateOf(false)

    /** 重新加载按钮的节拍器：变化即触发 webView.reload() */
    private var reloadTick = mutableStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val cabCode = intent?.getStringExtra(EXTRA_CAB_CODE).orEmpty().trim()
        val givenUrl = intent?.getStringExtra(EXTRA_URL).orEmpty().trim()
        // url 优先；否则用 cabCode 拼；两者都空就不加载，只在顶部提示用法
        targetUrl = givenUrl.ifBlank {
            if (cabCode.isBlank()) "" else BASE_URL + cabCode
        }

        setContent {
            TimetableTheme {
                val scope = rememberCoroutineScope()
                val finished by pageFinished
                val fired by watchdogFired
                val tick by reloadTick

                // 看门狗：启动 15 秒后仍未 onPageFinished，就在标题行下面补一句提示，
                // 免得用户对着白屏猜是 App 坏了还是页面还要微信环境。
                LaunchedEffect(Unit) {
                    scope.launch {
                        delay(WATCHDOG_MS)
                        if (!pageFinished.value) watchdogFired.value = true
                    }
                }

                // 重新加载：清掉完成标记与提示，再让 WebView 重走一遍
                LaunchedEffect(tick) {
                    if (tick > 0) {
                        pageFinished.value = false
                        watchdogFired.value = false
                        webView?.reload()
                    }
                }

                Column(modifier = Modifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = targetUrl.ifBlank { "缺少 cabCode，用 --es cabCode XXX 启动" },
                            fontSize = 11.sp,
                            lineHeight = 13.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { reloadTick.value = tick + 1 }) {
                            Text("重新加载", fontSize = 12.sp)
                        }
                    }

                    // 看门狗提示：加载超过 15s 还没完成时追加在这行小字后面
                    if (fired && !finished) {
                        Text(
                            text = "15s 未完成加载，可能仍需微信环境",
                            fontSize = 11.sp,
                            color = androidx.compose.material3.MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 4.dp),
                        )
                    }

                    AndroidView(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        factory = { ctx -> createWebView(ctx) },
                    )
                }
            }
        }
    }

    /**
     * 建 WebView：微信 UA + 全开 JS/DOM Storage + 明文混排，再挂桥和两个钩子。
     *
     * settings 与仓库里 [com.schedule.rachelding.ui.xuexitong.XuexitongWebActivity]
     * 的配置保持同一套（那边是能正常跑小程序类页面的最小集合）。
     */
    @SuppressLint("SetJavaScriptEnabled")
    private fun createWebView(ctx: Context): WebView {
        val view = WebView(ctx).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
        }

        view.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            cacheMode = WebSettings.LOAD_DEFAULT
            loadWithOverviewMode = true
            useWideViewPort = true
            // 微信内置浏览器的 UA：页面里的 isWeixin 判断靠它放行，
            // MicroMessenger 段是唯一必需的部分，其余保持真实机型信息。
            userAgentString =
                "Mozilla/5.0 (Linux; Android 14; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) " +
                    "Version/4.0 Chrome/120.0.0.0 Mobile Safari/537.36 " +
                    "MicroMessenger/8.0.44.1500(0x28002C35) WeChat/arm64 Weixin " +
                    "NetType/WIFI Language/zh_CN ABI/arm64"
        }

        // 调试壳：允许 chrome://inspect 远程调试这个 WebView
        WebView.setWebContentsDebuggingEnabled(true)

        // 页面回调的原生桥：三个方法都只打日志，绝不抛异常影响页面
        view.addJavascriptInterface(MealProbeBridge(), BRIDGE_NAME)

        view.webViewClient = object : WebViewClient() {
            // 第一次注入必须在页面自己的脚本跑之前，所以放 onPageStarted
            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                super.onPageStarted(view, url, favicon)
                if (view == null) return
                pageFinished.value = false
                injectWxStub(view)
                injectProbe(view)
            }

            // 再注一次兜底：部分页面会在 DOMContentLoaded 里覆盖 window.wx / window.fetch
            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                if (view == null) return
                pageFinished.value = true
                injectWxStub(view)
                injectProbe(view)
            }
        }

        // 页面 console 不出提示框；只保证 WebChromeClient 存在，便于 remote debug 看 console
        view.webChromeClient = WebChromeClient()

        if (targetUrl.isNotBlank()) {
            view.loadUrl(targetUrl)
        } else {
            Log.w(TAG, "没拿到 cabCode/url，未加载页面")
        }

        webView = view
        return view
    }

    /**
     * 抢注 `wx` stub。
     *
     * 页面登录/初始化流程是：等 wx.config 的 success，再进 wx.ready 回调里收尾。
     * 真机微信里这套 JSSDK 由客户端注入；普通 WebView 里 window.wx 根本不存在，
     * 页面就一直卡在 loading。这里给一套「全部立即 success」的空壳，
     * 让它认为授权已完成，从而继续跑自己的业务逻辑（进而发出我们想抓的请求）。
     *
     * 注意 error 回调故意留空不调：调了页面会走失败分支直接白屏。
     */
    private fun injectWxStub(view: WebView) {
        runCatching { view.evaluateJavascript(WX_STUB_JS, null) }
            .onFailure { Log.w(TAG, "wx stub 注入失败: ${it.message}") }
    }

    /** 装 XHR / fetch 探针（内部有 __mealProbeHooked 幂等标记，重复注入无副作用） */
    private fun injectProbe(view: WebView) {
        runCatching { view.evaluateJavascript(PROBE_JS, null) }
            .onFailure { Log.w(TAG, "探针注入失败: ${it.message}") }
    }

    override fun onDestroy() {
        runCatching {
            webView?.apply {
                stopLoading()
                destroy()
            }
        }
        webView = null
        super.onDestroy()
    }

    /**
     * 页面 → 原生的回调桥，名字必须和 [BRIDGE_NAME] 一致。
     *
     * ★ 三个方法都必须带 @JavascriptInterface：Android 4.2+ 起没有这个注解的
     *   方法会被 WebView 直接拦掉，JS 侧调用会抛「not found」而不是进断点。
     * ★ 每个方法外面再包一层 runCatching：日志格式化（例如 JSON 里有非法代理对）
     *   理论上也可能抛，一旦抛出去就变成页面里的 JS 异常，会把页面搞挂。
     */
    inner class MealProbeBridge {

        @JavascriptInterface
        fun onRequest(json: String) {
            runCatching { logChunked("REQ " + json) }
        }

        @JavascriptInterface
        fun onResponse(json: String) {
            runCatching { logChunked("RESP " + json) }
        }

        @JavascriptInterface
        fun onError(json: String) {
            runCatching { logChunked("ERR " + json) }
        }
    }

    /**
     * 按 [MAX_LOG_CHARS] 分片打印。
     *
     * 为什么分片：logcat 单条有上限（约 4KB），超长会被截断甚至整条丢弃，
     * 而响应体经常几 KB 起。分片后每片都带 `[part i/n]`，方便拼接复原。
     */
    private fun logChunked(text: String) {
        runCatching {
            val body = text.replace("\n", " ").replace("\r", " ")
            if (body.length <= MAX_LOG_CHARS) {
                Log.i(TAG, body)
                return
            }
            val total = (body.length + MAX_LOG_CHARS - 1) / MAX_LOG_CHARS
            for (i in 0 until total) {
                val start = i * MAX_LOG_CHARS
                val end = minOf(start + MAX_LOG_CHARS, body.length)
                Log.i(TAG, "[part ${i + 1}/$total] " + body.substring(start, end))
            }
        }
    }

    companion object {
        /** 固定 tag，抓日志用 `adb logcat -s MEALPROBE` */
        private const val TAG = "MEALPROBE"

        /** Intent 参数：柜号（必填） */
        const val EXTRA_CAB_CODE = "cabCode"

        /** Intent 参数：完整地址（可选，给了就无视 cabCode） */
        const val EXTRA_URL = "url"

        private const val BASE_URL = "http://cs.guangeiot.com/meal/?cabCode="

        /** JS 桥对象名 */
        private const val BRIDGE_NAME = "MealProbe"

        /** 单条日志上限，超过就分片 */
        private const val MAX_LOG_CHARS = 3000

        /** 看门狗时长 */
        private const val WATCHDOG_MS = 15_000L

        /**
         * wx JSSDK 空壳。onPageStarted 抢注 + onPageFinished 兜底各注一次，
         * 因为不少页面会在 DOM ready 后自己 `window.wx = {...}` 覆盖掉。
         */
        private const val WX_STUB_JS = """
(function(){
  window.wx = window.wx || {};
  ['config','ready','error','checkJsApi','getLocation','scanQRCode','chooseImage','openLocation','getNetworkType','onMenuShareAppMessage','updateAppMessageShareData','hideOptionMenu','showOptionMenu','closeWindow','miniProgram']
    .forEach(function(k){
      if (typeof window.wx[k] !== 'function') {
        window.wx[k] = function(o){
          if (o && typeof o.success === 'function') { try { o.success({}); } catch(e) {} }
          if (o && typeof o.complete === 'function') { try { o.complete({}); } catch(e) {} }
          return {};
        };
      }
    });
  window.wx.ready = function(cb){ if (typeof cb === 'function') { try { cb(); } catch(e) {} } };
  window.wx.error = function(cb){ /* 故意不调用，避免页面走失败分支 */ };
})();
"""

        /**
         * XHR / fetch 探针：把每次请求与响应经 [BRIDGE_NAME] 回传原生。
         *
         * 请求体/响应体都在 JS 侧先截断（2000 / 6000），因为一次页面加载可能有几十个
         * 请求，全文回传会把 logcat 冲掉；够看接口结构即可。
         */
        private const val PROBE_JS = """
(function(){
  if (window.__mealProbeHooked) return; window.__mealProbeHooked = true;
  function post(fn, obj){ try{ window.MealProbe[fn](JSON.stringify(obj)); }catch(e){} }
  var XO = XMLHttpRequest.prototype.open, XS = XMLHttpRequest.prototype.send, XH = XMLHttpRequest.prototype.setRequestHeader;
  XMLHttpRequest.prototype.open = function(m,u){ this.__m=m; this.__u=u; this.__h={}; return XO.apply(this, arguments); };
  XMLHttpRequest.prototype.setRequestHeader = function(k,v){ try{ this.__h[k]=v; }catch(e){} return XH.apply(this, arguments); };
  XMLHttpRequest.prototype.send = function(b){
    var self=this;
    post('onRequest', {via:'xhr', m:self.__m, u:String(self.__u), body:String(b==null?'':b).slice(0,2000), h:self.__h});
    self.addEventListener('load', function(){
      post('onResponse', {u:String(self.__u), s:self.status, ct:self.getResponseHeader&&self.getResponseHeader('content-type')||'', r:String(self.responseText==null?'':self.responseText).slice(0,6000)});
    });
    self.addEventListener('error', function(){ post('onError', {u:String(self.__u), e:'network'}); });
    return XS.apply(this, arguments);
  };
  if (window.fetch) {
    var F = window.fetch;
    window.fetch = function(input, init){
      var u = (typeof input==='string') ? input : (input && input.url) || '';
      var m = (init && init.method) || (input && input.method) || 'GET';
      var b = (init && init.body) ? String(init.body) : '';
      post('onRequest', {via:'fetch', m:m, u:String(u), body:b.slice(0,2000), h:(init&&init.headers)||{}});
      return F.apply(this, arguments).then(function(res){
        try { res.clone().text().then(function(t){ post('onResponse', {u:String(u), s:res.status, ct:res.headers.get('content-type')||'', r:String(t).slice(0,6000)}); }); } catch(e){}
        return res;
      });
    };
  }
})();
"""
    }
}
