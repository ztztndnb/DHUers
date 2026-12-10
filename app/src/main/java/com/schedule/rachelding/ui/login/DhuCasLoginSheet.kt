package com.schedule.rachelding.ui.login

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.schedule.rachelding.data.dhu.DhuRepository
import com.schedule.rachelding.data.dhu.DhuResult
import com.schedule.rachelding.data.dhu.DhuSession
import com.schedule.rachelding.data.local.DHU_BASE_URL
import com.schedule.rachelding.ui.theme.BrandGreen
import com.schedule.rachelding.ui.theme.CardWhite
import com.schedule.rachelding.ui.theme.InkDark
import com.schedule.rachelding.ui.theme.InkGray
import com.schedule.rachelding.ui.theme.SageBg
import com.schedule.rachelding.ui.theme.cds.CdsIcons
import com.schedule.rachelding.ui.theme.cds.CdsSpace
import com.schedule.rachelding.ui.theme.cds.CdsType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private const val DHU_ENTRY_URL = "$DHU_BASE_URL/studenthome.jsp"
private const val DHU_COOKIE_ORIGIN = "https://jwgl.dhu.edu.cn"
private const val EXPIRE_COOKIE_ATTR = "Expires=Thu, 01 Jan 1970 00:00:00 GMT"

private val DHU_COOKIE_DOMAINS = listOf(
    "https://jwgl.dhu.edu.cn",
    "https://auth.dhu.edu.cn",
    "https://cas.dhu.edu.cn",
    "https://dhu.edu.cn",
)

/**
 * 仅清理东华教务与统一身份认证域名下的 WebView Cookie，不波及快递等其它 WebView 业务。
 *
 * 退出登录或切换账号时按域名逐条使东华会话 Cookie 过期，
 * 避免再次打开认证页时自动复用上一个账号，同时保留应用内其它第三方域登录态。
 */
fun clearDhuWebViewCookies() {
    try {
        val cm = CookieManager.getInstance()
        for (origin in DHU_COOKIE_DOMAINS) {
            val extraPaths = when (origin) {
                DHU_COOKIE_ORIGIN -> listOf("/dhu", "/dhu/")
                "https://auth.dhu.edu.cn" -> listOf("/authserver", "/authserver/")
                "https://cas.dhu.edu.cn" -> listOf("/cas", "/cas/")
                else -> emptyList()
            }
            val names = linkedSetOf<String>()
            val readUrls = buildList {
                add(origin)
                extraPaths.forEach { add("$origin$it") }
            }
            for (url in readUrls) {
                val raw = cm.getCookie(url).orEmpty()
                for (pair in raw.split(';')) {
                    val name = pair.substringBefore('=').trim()
                    if (name.isNotEmpty()) names.add(name)
                }
            }
            for (name in names) {
                cm.setCookie(origin, "$name=; $EXPIRE_COOKIE_ATTR; Path=/")
                cm.setCookie(origin, "$name=; $EXPIRE_COOKIE_ATTR; Path=/; Domain=.dhu.edu.cn")
                for (path in extraPaths) {
                    cm.setCookie(origin, "$name=; $EXPIRE_COOKIE_ATTR; Path=$path")
                }
            }
        }
        cm.flush()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        // 某些精简 ROM 在未初始化 WebView 时获取 CookieManager 可能失败，忽略以免阻断退出流程
    }
}

/**
 * 东华大学统一身份认证 WebView 覆盖层。
 *
 * 挂在现有单 Activity 的 EmilRoute 覆盖层内，打开教务主页触发 CAS 跳转；
 * 用户完成账号密码或企业微信扫码并回调到教务域后，提取 Cookie 交由 DhuRepository 验活并加密落盘。
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun DhuCasLoginSheet(
    dhu: DhuRepository,
    onSuccess: (DhuSession) -> Unit,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val currentOnSuccess by rememberUpdatedState(onSuccess)
    val currentOnDismiss by rememberUpdatedState(onDismiss)
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var loading by remember { mutableStateOf(true) }
    var verifying by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var done by remember { mutableStateOf(false) }

    // 覆盖层关闭时主动停止加载并销毁 WebView，防止持有 Activity 上下文导致内存泄漏
    DisposableEffect(Unit) {
        onDispose {
            webViewRef?.stopLoading()
            webViewRef?.destroy()
            webViewRef = null
        }
    }

    // 系统返回键优先在认证网页历史栈内回退，回到栈底再关闭覆盖层
    BackHandler {
        val wv = webViewRef
        if (wv != null && wv.canGoBack()) {
            wv.goBack()
        } else {
            currentOnDismiss()
        }
    }

    fun tryCaptureSession(url: String?) {
        if (done || verifying || url.isNullOrBlank()) return
        val isDhuHome = url.startsWith("https://jwgl.dhu.edu.cn/dhu/", ignoreCase = true) &&
            !url.contains("casLogout", ignoreCase = true) &&
            !url.contains("login", ignoreCase = true)
        if (!isDhuHome) return

        // Cookie 仅在内存中传递给仓库校验并加密保存，绝不明文落盘或写入日志
        val cookie = try {
            val cm = CookieManager.getInstance()
            cm.flush()
            cm.getCookie(DHU_COOKIE_ORIGIN).orEmpty()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            ""
        }
        if (cookie.isBlank()) return

        verifying = true
        errorText = null
        scope.launch {
            when (val res = dhu.verifyAndSaveSession(cookie)) {
                is DhuResult.Ok -> {
                    done = true
                    verifying = false
                    currentOnSuccess(res.data)
                }
                is DhuResult.NeedsLogin -> {
                    // 仍处于未登录跳转态，释放校验锁等待用户完成 CAS 登录
                    verifying = false
                }
                is DhuResult.Error -> {
                    verifying = false
                    errorText = res.message
                }
            }
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(SageBg)
            // 作为全屏覆盖层必须拦截非 WebView 区域（顶栏、错误条与系统栏内边距）的触控事件，
            // 防止点击穿透到底层的 WelcomeScreen、LoginScreen 或 MainScaffold
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) {}
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding(),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .background(CardWhite)
                .padding(horizontal = CdsSpace.sm, vertical = CdsSpace.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = { currentOnDismiss() }) {
                Icon(CdsIcons.Close, contentDescription = "关闭", tint = InkDark)
            }
            Column(Modifier.weight(1f)) {
                Text(
                    "东华统一身份认证",
                    fontSize = CdsType.title,
                    fontWeight = FontWeight.SemiBold,
                    color = InkDark,
                )
                Text(
                    if (verifying) "正在验证教务会话并读取学号…" else "登录后自动返回应用",
                    fontSize = CdsType.caption,
                    color = InkGray,
                )
            }
            if (verifying) {
                CircularProgressIndicator(
                    color = BrandGreen,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(CdsSpace.md))
            } else {
                IconButton(
                    onClick = {
                        errorText = null
                        val wv = webViewRef
                        if (wv == null) return@IconButton
                        if (wv.url.isNullOrBlank()) {
                            wv.loadUrl(DHU_ENTRY_URL)
                        } else {
                            wv.reload()
                        }
                    },
                ) {
                    Icon(CdsIcons.Refresh, contentDescription = "刷新", tint = InkDark)
                }
            }
        }

        if (loading || verifying) {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth(),
                color = BrandGreen,
            )
        }

        errorText?.let { msg ->
            Text(
                msg,
                fontSize = CdsType.bodySm,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(CardWhite)
                    .padding(horizontal = CdsSpace.lg, vertical = CdsSpace.sm),
            )
        }

        Box(Modifier.fillMaxSize()) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    WebView(ctx).apply {
                        val cm = CookieManager.getInstance()
                        cm.setAcceptCookie(true)
                        // CAS 跳转涉及 auth.dhu.edu.cn 与 jwgl.dhu.edu.cn 跨域种 Cookie，需开启第三方 Cookie
                        cm.setAcceptThirdPartyCookies(this, true)
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                        settings.useWideViewPort = true
                        settings.loadWithOverviewMode = true
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(
                                view: WebView?,
                                request: WebResourceRequest?,
                            ): Boolean = false

                            override fun onPageStarted(
                                view: WebView?,
                                url: String?,
                                favicon: Bitmap?,
                            ) {
                                loading = true
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                loading = false
                                tryCaptureSession(url)
                            }
                        }
                        loadUrl(DHU_ENTRY_URL)
                        webViewRef = this
                    }
                },
            )
        }
    }
}
