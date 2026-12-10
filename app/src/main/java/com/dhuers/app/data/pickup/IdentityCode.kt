package com.dhuers.app.data.pickup

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri

/**
 * 身份码快捷入口。
 *
 * ── 做法来源 ──────────────────────────────────────────────────────
 * 反编译本机的「快递取件 2.1」(`cn.pickup.launcher`) 得到的真实 deep link。
 * 那个 App 本身只有 30KB，没有 WebView、没有自己生成二维码 ——
 * 它就是个桌面快捷方式：点一下用 ACTION_VIEW 打开淘宝/拼多多，
 * 由对方 App 自己弹出身份码。
 *
 * 所以这里也只做同样的事：拼好 URI 交给系统。
 *
 * ── 为什么不用 WebView 自己加载 ────────────────────────────────────
 * 身份码要登录态才显示。WebView 里没有淘宝/拼多多的登录 cookie，
 * 打开只会看到一个登录页，没用。必须走对方 App。
 */
object IdentityCode {

    const val PKG_TAOBAO = "com.taobao.taobao"
    const val PKG_PINDUODUO = "com.xunmeng.pinduoduo"

    /**
     * 淘宝身份码。
     *
     * 外层是淘宝的 tbopen 中转协议，h5Url 参数必须是 URL 编码后的目标页，
     * 否则淘宝 App 会忽略参数只打开首页。
     */
    private const val TAOBAO_URI =
        "taobao://m.taobao.com/tbopen/index.html" +
            "?h5Url=https%3A%2F%2Fpages-fast.m.taobao.com%2Fwow%2Fz%2Funiapp%2F1011717" +
            "%2Flast-mile-fe%2Fend-collect-platform%2Fidentity-code%3Fx-ssr%3Dtrue"

    /**
     * 拼多多身份码。
     *
     * tab=ID_CODE 是直接跳到身份码页的关键参数；
     * entry_source=11 是「App 外部唤起」的来源标记，缺了可能被拦。
     */
    private const val PINDUODUO_URI =
        "pinduoduo://com.xunmeng.pinduoduo/mdkd/package?tab=ID_CODE&entry_source=11"

    /** 这个 app 有没有装。 */
    fun installed(context: Context, pkg: String): Boolean = runCatching {
        context.packageManager.getPackageInfo(pkg, 0)
        true
    }.getOrDefault(false)

    /**
     * 打开淘宝身份码。
     *
     * @return true 表示成功唤起；false 表示没装或唤起失败（调用方负责提示）
     */
    fun openTaobao(context: Context): Boolean = fire(context, TAOBAO_URI, PKG_TAOBAO)

    /** 打开拼多多身份码。 */
    fun openPinduoduo(context: Context): Boolean = fire(context, PINDUODUO_URI, PKG_PINDUODUO)

    /**
     * 先尝试 deep link，失败再退到 H5。
     *
     * 退到 H5 不是为了显示身份码（WebView 里没有登录态），
     * 而是给用户一个「用浏览器打开」的兜底 —— 部分浏览器
     * 会自己再唤起对应的 App，比直接报失败好一点。
     */
    private fun fire(context: Context, uri: String, pkg: String): Boolean {
        if (!installed(context, pkg)) return false

        // ① 显式指定包名的 deep link（最可靠）
        runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(uri)).apply {
                    setPackage(pkg)
                    addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_CLEAR_TOP
                    )
                }
            )
            return true
        }

        // ② 不带包名，交给系统解析
        runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(uri)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            )
            return true
        }

        return false
    }

    /** 打开应用商店详情页（没装时引导安装）。 */
    fun openStore(context: Context, pkg: String) {
        runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$pkg")).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            )
        }.onFailure {
            runCatching {
                context.startActivity(
                    Intent(
                        Intent.ACTION_VIEW,
                        Uri.parse("https://app.mi.com/details?id=$pkg"),
                    ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                )
            }
        }
    }
}
