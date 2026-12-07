package com.schedule.rachelding.ui.xuexitong

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import com.schedule.rachelding.R
import com.schedule.rachelding.data.xuexitong.XuexitongStore

/**
 * 学习通作业/通知的内置浏览器。
 *
 * 为什么自建 WebView 而不是跳外部浏览器：
 *  ① 外部浏览器要用户自己再登录一次学习通，网页会话与 App 内完全独立；
 *  ② 国产 ROM 上 ACTION_VIEW 会被 Via / UC 等轻量浏览器抢走，且这些浏览器
 *     对 mooc1-api 的 `enc` 签名链接处理不一致，容易出现 404；
 *  ③ 页面跳来跳去会打断用户在 App 里的操作流。
 *
 * 这里直接复用 App 已保存的学习通 Cookie。Cookie 由 [XuexitongStore] 在登录
 * 流程里用加密方式落盘，这里只做「读出来注入 WebView」，不新建会话。
 *
 * JS / DOM Storage / 多窗口全部打开：作答页依赖大量 JS 与 iframe，关掉就是白屏。
 */
class XuexitongWebActivity : ComponentActivity() {

    /**
     * 供网页回调的桥。
     *
     * 目前只用一处：把「页面自己算出来的图片地址」送回原生。
     * 学习通的上传接口路径是运行时由 JS 拼的，原生去猜只会拿到 404/403，
     * 所以让页面自己传、自己给地址，原生只负责把地址带回上传面板。
     */
    inner class JsBridge {
        @android.webkit.JavascriptInterface
        fun onUploaded(url: String) {
            android.util.Log.d("XuexitongWeb", "bridge uploaded url=$url")
            if (url.isBlank()) return
            uploadUrls.add(url)
        }

        /**
         * 页面网络请求回调。命中疑似上传的请求时落盘，
         * 供分析真实端点（URL / method / body / 响应）。
         */
        @android.webkit.JavascriptInterface
        fun onNet(tag: String, url: String, method: String, body: String, resp: String) {
            android.util.Log.d("XuexitongNet", "$tag $method $url body=$body resp=$resp")
            runCatching {
                java.io.File(
                    getExternalFilesDir(null) ?: filesDir,
                    "net_hook.txt",
                ).appendText(
                    "\n----- " + tag + " " + method + " -----\n" +
                        "URL: " + url + "\n" +
                        "BODY: " + body + "\n" +
                        "RESP: " + resp + "\n"
                )
            }
        }

        @android.webkit.JavascriptInterface
        fun onUploadError(msg: String) {
            android.util.Log.w("XuexitongWeb", "bridge upload error=$msg")
            uploadError = msg
            setResult(RESULT_CANCELED, Intent().putExtra(EXTRA_UPLOAD_ERROR, msg))
        }
    }

    /**
     * 在页面里 hook XMLHttpRequest 与 fetch，把每一次网络请求的
     * URL / method / 请求体前若干字节 / 响应前若干字节，通过桥回传原生。
     *
     * 为什么这样做：学习通的上传接口是运行时拼的，硬猜实测全是 404。
     * 让页面自己在真实环境里发一次请求，我把它记下来，就能拿到
     * 确定可用的端点与参数格式 —— 这比继续猜可靠得多。
     *
     * 只记录「疑似上传」的请求（URL 或 body 里出现 upload/file/star3/ananas），
     * 避免把整页的埋点请求全灌进日志。
     */
    private fun installNetworkHook(view: WebView) {
        val js = """
            (function(){
              if(window.__tguHooked) return;
              window.__tguHooked = true;
              function send(tag,url,method,body,resp){
                try{ TguBridge.onNet(tag,String(url||''),String(method||''),
                    String(body||'').slice(0,600), String(resp||'').slice(0,600)); }catch(e){}
              }
              function interesting(u,b){
                var s=(String(u||'')+' '+String(b||'')).toLowerCase();
                // seatengine / data/apps 也记：用来定位「当前预约」到底是哪个接口
                return s.indexOf('data/apps/')>=0 || s.indexOf('seatengine')>=0
                    || s.indexOf('upload')>=0 || s.indexOf('star3')>=0
                    || s.indexOf('ananas')>=0 || s.indexOf('attach')>=0
                    || s.indexOf('file')>=0;
              }
              // 1) XMLHttpRequest
              try{
                var XO=XMLHttpRequest.prototype.open;
                var XS=XMLHttpRequest.prototype.send;
                XMLHttpRequest.prototype.open=function(m,u){
                  this.__tgu={m:m,u:u};
                  return XO.apply(this,arguments);
                };
                XMLHttpRequest.prototype.send=function(b){
                  var self=this;
                  try{
                    if(self.__tgu && interesting(self.__tgu.u,b)){
                      self.addEventListener('load',function(){
                        send('xhr',self.__tgu.u,self.__tgu.m,
                             (typeof b==='string'?b:'[non-string]'),
                             self.responseText);
                      });
                    }
                  }catch(e){}
                  return XS.apply(this,arguments);
                };
              }catch(e){}
              // 2) fetch
              try{
                var of=window.fetch;
                if(of){
                  window.fetch=function(input,init){
                    var u=(typeof input==='string')?input:(input&&input.url);
                    var m=(init&&init.method)||'GET';
                    var b=init&&init.body;
                    var p=of.apply(this,arguments);
                    try{
                      if(interesting(u,(typeof b==='string'?b:''))){
                        p.then(function(r){
                          try{ r.clone().text().then(function(t){ send('fetch',u,m,
                              (typeof b==='string'?b:'[non-string]'),t); }); }catch(e){}
                        });
                      }
                    }catch(e){}
                    return p;
                  };
                }
              }catch(e){}
              return 'hooked';
            })();
        """.trimIndent()

        runCatching { view.evaluateJavascript(js, null) }
    }

    /** 页面回传的已上传图片地址，按顺序累积 */
    private val uploadUrls = java.util.concurrent.CopyOnWriteArrayList<String>()
    /** 静默模式是否已安排过自动关闭，避免多页跳转重复排 */
    private var silentFinishScheduled = false
    private var uploadError: String? = null

    private lateinit var webView: WebView
    private lateinit var progress: ProgressBar
    private var lastLoadedUrl: String = ""

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val url = intent?.getStringExtra(EXTRA_URL).orEmpty().ifBlank {
            // 没有带 URL 时退回学习通通知中心，不让用户看到空白页
            "https://notice.chaoxing.com/pc/notice/myNotice"
        }

        // 外层容器：竖向 进度条 + WebView
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
        }

        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            visibility = ProgressBar.GONE
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(3),
            )
        }

        webView = WebView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
        }

        root.addView(progress)
        root.addView(webView)
        setContentView(root)

        // 静默模式：窗口缩成 1x1 且透明，用户看不到页面，但 WebView 仍正常加载并执行 JS。
        // 用于「扫码签到 / 扫回座位」这类只需服务端完成、无需用户看页面的场景。
        if (intent?.getBooleanExtra(EXTRA_SILENT, false) == true) {
            runCatching {
                window.setLayout(1, 1)
                window.setGravity(android.view.Gravity.TOP or android.view.Gravity.START)
                window.addFlags(android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)
                root.alpha = 0f
            }
        }

        configureWebView()
        // 注册 JS 桥：页面里的上传函数把结果回调回原生
        runCatching {
            webView.addJavascriptInterface(JsBridge(), "TguBridge")
        }
        val html = intent?.getStringExtra(EXTRA_HTML).orEmpty()
        if (html.isNotBlank()) {
            // 直接渲染 App 会话抓回来的 HTML，不依赖 WebView 的 cookie
            webView.loadDataWithBaseURL(url, html, "text/html", "UTF-8", null)
        } else {
            injectCookies(url)
            webView.loadUrl(url)
        }
        lastLoadedUrl = url

        // 系统返回键优先让网页后退，退到底才关页面
        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (webView.canGoBack()) {
                        webView.goBack()
                    } else {
                        isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                    }
                }
            },
        )
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configureWebView() {
        val settings: WebSettings = webView.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.databaseEnabled = true
        settings.setSupportMultipleWindows(false)
        settings.javaScriptCanOpenWindowsAutomatically = true
        settings.loadWithOverviewMode = true
        settings.useWideViewPort = true
        settings.builtInZoomControls = true
        settings.displayZoomControls = false
        settings.cacheMode = WebSettings.LOAD_DEFAULT

        // 学习通部分页面会检查 UA 决定是否给移动端布局；这里保留系统 UA，
        // 只补一个 App 标识，方便服务端区分（不影响渲染）。
        settings.userAgentString = settings.userAgentString + " SchedR/1.6.2"

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        }

        // third-party cookie：作答页在 iframe 里取题，必须允许
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                setAcceptThirdPartyCookies(webView, true)
            }
        }

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView,
                request: WebResourceRequest,
            ): Boolean {
                val target = request.url
                // 只在 App 内处理 http(s)；其余 scheme（tel/mailto/chaoxing://）交回系统
                return if (target.scheme == "http" || target.scheme == "https") {
                    false
                } else {
                    runCatching {
                        startActivity(Intent(Intent.ACTION_VIEW, target))
                    }
                    true
                }
            }

            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                progress.visibility = ProgressBar.VISIBLE
                progress.progress = 0
                installNetworkHook(view)
            }

            override fun onPageFinished(view: WebView, url: String?) {
                progress.visibility = ProgressBar.GONE
                if (url != null) lastLoadedUrl = url
                // 每页加载完都尝试抄一次签名：作答页的隐藏 input 这时才有了。
                // 抄到就存起来，供原生「图片提交」使用；抄不到也无所谓，
                // 用户照样可以在网页里手动作答。
                // ★ 顺序：先探针，再收签名。
                //   harvest 模式下签名一旦收齐就会 finish()，
                //   如果先收签名，探针根本没机会跑（实测踩过这个坑）。
                // 装网络 hook：必须在页面脚本发出请求之前/同时装好，
                // 所以 onPageStarted 也会装一次（见下），这里兜底补装。
                installNetworkHook(view)
                injectReadabilityCss(view)
                if (intent?.getBooleanExtra(EXTRA_HARVEST, false) == true) {
                    probeUpload(view)
                }
                harvestSign(view)
                if (intent?.getBooleanExtra(EXTRA_SILENT, false) == true && !silentFinishScheduled) {
                    silentFinishScheduled = true
                    // 给页面脚本留 1.5s 完成签到提交，然后自动关闭
                    view.postDelayed({ runCatching { finish() } }, 1500)
                }
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) {
                progress.progress = newProgress
                progress.visibility =
                    if (newProgress in 1..99) ProgressBar.VISIBLE else ProgressBar.GONE
            }

            /**
             * ★ 必须实现，否则页面里的 <input type="file"> 点了完全没反应。
             *
             * WebView 默认不处理文件选择：页面调用 input.click() 后
             * Chromium 回调到宿主，宿主不实现 onShowFileChooser，
             * 这次点击就静默丢弃 —— 用户看到的就是「按钮点了没反应」。
             * 学习通的图片上传正是走这条路，所以这个回调不补，
             * 网页版作答永远传不了图。
             */
            override fun onShowFileChooser(
                view: WebView,
                filePathCallback: ValueCallback<Array<Uri>>,
                fileChooserParams: FileChooserParams,
            ): Boolean {
                // 上一次还没回结果就再来一次时，必须先取消上一次，
                // 否则回调会被永久挂着（Chromium 只允许一个待决的 chooser）。
                pendingFileCallback?.onReceiveValue(null)
                pendingFileCallback = filePathCallback

                return runCatching {
                    val intent = fileChooserParams.createIntent().apply {
                        // 允许多选：学习通支持一次传多张
                        if (fileChooserParams.mode == FileChooserParams.MODE_OPEN_MULTIPLE) {
                            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                        }
                    }
                    fileChooserLauncher.launch(intent)
                    true
                }.getOrElse {
                    pendingFileCallback = null
                    false
                }
            }
        }
    }

    /** 等待文件的回调，必须在 Activity 里持有，供 launcher 结果里回填 */
    private var pendingFileCallback: ValueCallback<Array<Uri>>? = null

    /** 文件选择器 launcher：把用户选中的文件回填给 WebView */
    private val fileChooserLauncher = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val cb = pendingFileCallback ?: return@registerForActivityResult
        pendingFileCallback = null

        val uris: Array<Uri>? = runCatching {
            if (result.resultCode != RESULT_OK) return@runCatching null
            val data = result.data
            // 多选走 clipData，单选走 data
            val clip = data?.clipData
            when {
                clip != null && clip.itemCount > 0 ->
                    Array(clip.itemCount) { clip.getItemAt(it).uri }
                data?.data != null -> arrayOf(data.data!!)
                else -> null
            }
        }.getOrNull()

        // 无论成功失败都必须回调，否则 input 会一直处于「正在选择」状态，
        // 用户再点就彻底没反应了。
        cb.onReceiveValue(uris)
    }

    /**
     * 把 App 已保存的学习通 Cookie 注入 WebView。
     *
     * [com.schedule.rachelding.data.xuexitong.XuexitongStore.cookies] 返回的是
     * [com.schedule.rachelding.data.xuexitong.XuexitongCookieJar.dump] 存下的
     * JSON 数组，每项形如 {"name":..,"value":..,"domain":..,"path":..}。
     * 这里逐条塞进 CookieManager，用于免登录直达作答页。
     *
     * 注入失败不阻断加载：最坏情况是用户需要在页面里手动登录一次。
     */
    private fun injectCookies(url: String) {
        // 优先用调用方传入的 cookie（教务页面），否则回落到学习通自己的 cookie
        val custom = intent?.getStringExtra(EXTRA_COOKIE_JSON).orEmpty()
        val raw = if (custom.isNotBlank()) custom
                  else runCatching { XuexitongStore(this).cookies() }.getOrNull().orEmpty()
        if (raw.isBlank()) return

        val cm = CookieManager.getInstance()
        val arr = runCatching { org.json.JSONArray(raw) }.getOrNull() ?: return

        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val name = item.optString("name")
            val value = item.optString("value")
            if (name.isBlank()) continue
            // 原始 Cookie 自带 domain（如 .chaoxing.com），优先用它，
            // 这样 App 和学习通各子域天然对齐；缺失时才退回当前 host。
            val domain = item.optString("domain").ifBlank {
                runCatching { Uri.parse(url).host }.getOrNull().orEmpty()
            }
            val path = item.optString("path").ifBlank { "/" }
            if (domain.isBlank()) continue
            // setCookie 第一个参数必须是**完整 URL**，裸域名会被当成路径丢掉整条 cookie，
            // 页面于是看不到登录态、直接跳 passport 登录。这里拼成 https://host/path。
            val host = domain.removePrefix(".")
            runCatching {
                cm.setCookie("https://$host$path", "$name=$value; path=$path; domain=$domain")
            }
        }
        runCatching { cm.flush() }
    }

    /**
     * 从当前页面抄出作答签名（隐藏 input）。
     *
     * 学习通 dowork 页把这些参数做成 `<input type="hidden" id="courseId" value="...">`
     * 之类的字段，服务端渲染时填好。原生 OkHttp 直连 403 拿不到，
     * 但在 WebView 里用 JS 读 DOM 是合法的 —— 页面已经加载完了。
     *
     * 抄到的结果落到 [onSignHarvested]，由调用方决定拿去干什么
     * （这里是存进 SharedPreferences，供原生图片提交使用）。
     *
     * 失败不报错：页面可能还没跳到 dowork，或者本来就不是作答页。
     */
    private fun harvestSign(view: WebView) {
        val js = """
            (function(){
              try{
                function v(keys){
                  for(var i=0;i<keys.length;i++){
                    var el=document.getElementsByName(keys[i])[0]
                      || document.getElementById(keys[i]);
                    if(el && el.value) return el.value;
                    // 学习通有时候把作答表单塞在 iframe 里，
                    // 主文档取不到就下沉一层试试（同源才能读，跨域会被 catch 掉）。
                    try{
                      for(var f=0;f<window.frames.length;f++){
                        var d=window.frames[f].document;
                        if(!d) continue;
                        var el2=d.getElementsByName(keys[i])[0]
                          || d.getElementById(keys[i]);
                        if(el2 && el2.value) return el2.value;
                      }
                    }catch(e){}
                  }
                  return '';
                }
                var r={
                  courseId:v(['courseId','courseid']),
                  classId:v(['classId','clazzId','clazzid']),
                  cpi:v(['cpi']),
                  workId:v(['workId','workid']),
                  answerId:v(['answerId']),
                  standardEnc:v(['standardEnc']),
                  enc:v(['enc'])
                };
                return JSON.stringify(r);
              }catch(e){ return ''; }
            })();
        """.trimIndent()

        runCatching {
            view.evaluateJavascript(js) { raw ->
                // raw 是带引号的 JSON 字符串字面量，先去掉外层引号与转义
                val text = raw?.trim()?.removeSurrounding("\"")?.replace("\\\"", "\"")
                if (text.isNullOrBlank() || text == "null") return@evaluateJavascript
                val obj = runCatching { org.json.JSONObject(text) }.getOrNull()
                    ?: return@evaluateJavascript
                val sign = com.schedule.rachelding.data.xuexitong.WorkSign(
                    courseId = obj.optString("courseId"),
                    classId = obj.optString("classId"),
                    cpi = obj.optString("cpi"),
                    workId = obj.optString("workId"),
                    answerId = obj.optString("answerId"),
                    standardEnc = obj.optString("standardEnc"),
                    enc = obj.optString("enc"),
                )
                android.util.Log.d(
                    "XuexitongWeb",
                    "harvest sign complete=${sign.isComplete} missing=${sign.missing()} " +
                        "work=${sign.workId} answer=${sign.answerId}",
                )
                if (sign.isComplete) {
                    com.schedule.rachelding.data.xuexitong.WorkSignStore(this)
                        .save(sign)

                    // ★ 同时把整页 HTML 存下来。
                    //   交卷表单的字段（token / totalQuestionNum / answerwqbid /
                    //   uploadUid / uploadEnc …）只有页面里才有，
                    //   原生必须拿到才能上传和交卷。
                    //   存原始 HTML 而不存解析结果：字段会随改版增减，
                    //   存原文既不丢字段，也方便事后排查。
                    view.evaluateJavascript(
                        "(function(){try{return document.documentElement.outerHTML;}catch(e){return '';}})();"
                    ) { html ->
                        val raw = html?.trim()
                            ?.removeSurrounding("\"")
                            ?.replace("\\\"", "\"")
                            ?.replace("\\/", "/")
                            ?.replace("\\n", "\n")
                            ?.replace("\\t", "\t")
                        if (raw != null && raw.length >= 500) {
                            val wid = sign.workId
                            com.schedule.rachelding.data.xuexitong.WorkPageStore(this)
                                .saveHtml(wid, raw)
                            android.util.Log.d(
                                "XuexitongWeb",
                                "saved page html work=$wid len=" + raw.length,
                            )
                        }
                    }

                    // ★ 抄到完整签名就自动关掉本页。
                    //   本页的存在意义就是「把签名抄回来」，
                    //   抄完还让用户自己按返回，等于把一件事拆成两步。
                    //   只关「为抓签名而开」的实例（EXTRA_HARVEST），
                    //   普通浏览路径不受影响。
                    if (intent?.getBooleanExtra(EXTRA_HARVEST, false) == true) {
                        android.util.Log.d("XuexitongWeb", "sign harvested, auto-finish")
                        setResult(RESULT_OK)
                        finish()
                    }
                }
            }
        }
    }

    /**
     * 注入样式修正，让作答页在手机上好用。
     *
     * 解决一个很具体的体验问题（用户反馈）：
     *   学习通作答页的答案编辑区（UE 编辑器）有固定高度 + overflow:hidden，
     *   插入一张竖版照片后只露出最上面一小条，
     *   必须点一下编辑区才把高度撑开 —— 看起来像「图片没传完」。
     *
     * 做法：把编辑器容器与图片改成自适应高度，
     * 并对图片加 max-width:100%，避免横向溢出。
     * 只影响显示，不改任何数据与提交逻辑。
     */
    private fun injectReadabilityCss(view: WebView) {
        val css = """
            (function(){
              try{
                if(document.getElementById('tgu-css')) return;
                var st=document.createElement('style');
                st.id='tgu-css';
                st.innerHTML = [
                  /* UE 编辑器正文区：允许随内容增高 */
                  '.edui-editor{height:auto !important;min-height:120px !important;}',
                  '.edui-editor-iframeholder{height:auto !important;}',
                  '.edui-editor iframe,iframe.edui-body-frame{height:auto !important;min-height:110px !important;}',
                  '.edui-body-container,.view{height:auto !important;min-height:110px !important;overflow:visible !important;}',
                  /* 答案/题目容器：别再用固定高度裁切 */
                  '.answerBg,.stuAnswerContent,.mark_answer,.answerCon{height:auto !important;max-height:none !important;overflow:visible !important;}',
                  /* 图片完整显示 */
                  '.edui-body-container img,.view img,.answerBg img,.stuAnswerContent img{max-width:100% !important;height:auto !important;display:block;}',
                  /* 题干图片在手机上别溢出 */
                  '.questionLi img,.qtContent img{max-width:100% !important;height:auto !important;}'
                ].join('');
                (document.head||document.documentElement).appendChild(st);
              }catch(e){}
            })();
        """.trimIndent()
        runCatching { view.evaluateJavascript(css, null) }
    }

    /**
     * 探测页面真实的上传能力。
     *
     * 为什么要探：学习通的上传接口路径与参数是运行时由 JS 拼出来的，
     * 硬编码候选路径实测全是 404/403（mooc-ans/upload、uploadFile、common/upload…）。
     * 与其继续猜，不如直接问页面自己：
     *   ① window 上有哪些和 upload/image/file 相关的全局对象（编辑器、上传器）
     *   ② 页面里所有 script 的 src（上传逻辑通常在这些独立文件里）
     *   ③ 内联脚本里出现的所有疑似上传 URL
     *   ④ form 的 action
     * 结果整段打成一条日志，供反向确定真实端点。
     */
    private fun probeUpload(view: WebView) {
        // 用 Kotlin 原始字符串（三引号），里面出现的反斜杠原样保留给 JS，
        // 不再经过一层 Kotlin 转义。注意：原始字符串里不能直接写 ${'$'}，
        // 这里刻意避开美元符号，避免和模板插值冲突。
        val js = """
            (function(){
              var r={href:location.href,globals:[],scripts:[],urls:[],forms:[],inputs:[]};
              try{
                for(var k in window){
                  try{
                    if(/upload|image|attach|file|editor|ugc/i.test(k)){
                      r.globals.push(k+"="+(typeof window[k]));
                    }
                  }catch(e){}
                }
              }catch(e){}
              try{
                var ss=document.getElementsByTagName('script');
                for(var i=0;i<ss.length&&i<60;i++){ if(ss[i].src) r.scripts.push(ss[i].src); }
              }catch(e){}
              try{
                var html=document.documentElement.innerHTML;
                var re=/https?:\/\/[^"'\s<>()]{0,140}(?:upload|Upload)[^"'\s<>()]{0,140}/g;
                var m, seen={};
                while((m=re.exec(html))!==null){
                  var u=m[0];
                  if(!seen[u]){ seen[u]=1; r.urls.push(u); }
                  if(r.urls.length>40) break;
                }
              }catch(e){}
              try{
                var fs=document.getElementsByTagName('form');
                for(var i=0;i<fs.length&&i<10;i++){
                  r.forms.push((fs[i].action||'')+"|"+(fs[i].method||""));
                }
              }catch(e){}
              try{
                var ins=document.getElementsByTagName('input');
                for(var i=0;i<ins.length&&i<40;i++){
                  var t=(ins[i].type||"").toLowerCase();
                  if(t==="file") r.inputs.push((ins[i].name||"")+"|"+(ins[i].id||""));
                }
              }catch(e){}
              return JSON.stringify(r);
            })();
        """.trimIndent()

        runCatching {
            view.evaluateJavascript(js) { raw ->
                val text = raw?.trim()
                    ?.removeSurrounding("\"")
                    ?.replace("\\\"", "\"")
                if (text.isNullOrBlank()) return@evaluateJavascript
                // 分段打印：单条日志太长会被 logcat 截断
                text.chunked(900).forEachIndexed { i, part ->
                    android.util.Log.d("XuexitongProbe", "part" + i + "=" + part)
                }
                // 同时落盘：logcat 会被后续日志挤掉，文件更可靠。
                // 追加写而不是覆盖：作答页会多次跳转（intoexamorwork → dowork），
                // 只有落到 dowork 的那次才含上传线索，覆盖会把它冲掉。
                runCatching {
                    val f = java.io.File(
                        getExternalFilesDir(null) ?: filesDir,
                        "upload_probe.txt",
                    )
                    f.appendText(
                        "\n===== " + java.text.SimpleDateFormat(
                            "HH:mm:ss", java.util.Locale.US
                        ).format(java.util.Date()) + " =====\n" + text + "\n"
                    )
                }
            }
        }
    }

    override fun onDestroy() {
        // 必须销毁，否则 WebView 会泄漏 Activity
        runCatching {
            (webView.parent as? ViewGroup)?.removeView(webView)
            webView.stopLoading()
            webView.webChromeClient = null
            webView.destroy()
        }
        super.onDestroy()
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    companion object {
        const val EXTRA_URL = "com.schedule.rachelding.EXTRA_WEB_URL"
        const val EXTRA_COOKIE_JSON = "com.schedule.rachelding.EXTRA_WEB_COOKIE_JSON"
        const val EXTRA_HTML = "com.schedule.rachelding.EXTRA_WEB_HTML"
        const val EXTRA_SILENT = "com.schedule.rachelding.EXTRA_WEB_SILENT"

        /** 供 [XuexitongLauncher] 调用；内部打开，不再外跳浏览器 */
        fun start(context: Context, url: String) {
            runCatching { context.startActivity(intentFor(context, url)) }
        }

        /** 直接渲染抓好的 HTML（教务受保护页） */
        fun startWithHtml(context: Context, baseUrl: String, html: String) {
            runCatching {
                context.startActivity(
                    intentFor(context, baseUrl)
                        .putExtra(EXTRA_HTML, html)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
        }

        /** 带自定义 cookie 打开（教务受保护页，如空闲教室） */
        fun startWithCookies(context: Context, url: String, cookieJson: String) {
            runCatching {
                context.startActivity(
                    intentFor(context, url)
                        .putExtra(EXTRA_COOKIE_JSON, cookieJson)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
        }

        /** 静默打开：不显示页面，加载完成后自动关闭（用于扫码签到 / 回座） */
        fun startSilent(context: Context, url: String) {
            runCatching {
                context.startActivity(
                    intentFor(context, url, silent = true)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
        }

        /**
         * 造一个 Intent，给需要 result 回调的场景用
         * （例如「上传图片」里自动抓签名，抓完要回到面板刷新）。
         *
         * 不在这里 addFlags NEW_TASK：带 result 启动必须由 Activity 发起，
         * 而且不能带 NEW_TASK；调用方是 Composable 里的 launcher，天然满足。
         */
        /** 抓签名的额外标记：抄到完整签名后本页会自动关闭 */
        const val EXTRA_HARVEST = "com.schedule.rachelding.EXTRA_HARVEST_SIGN"

        /** 上传失败时回传给调用方的错误文案 */
        const val EXTRA_UPLOAD_ERROR = "com.schedule.rachelding.EXTRA_UPLOAD_ERROR"

        fun intentFor(context: Context, url: String, harvest: Boolean = false, silent: Boolean = false): Intent =
            Intent(context, XuexitongWebActivity::class.java).apply {
                putExtra(EXTRA_URL, url)
                if (harvest) putExtra(EXTRA_HARVEST, true)
                if (silent) putExtra(EXTRA_SILENT, true)
            }
    }
}
