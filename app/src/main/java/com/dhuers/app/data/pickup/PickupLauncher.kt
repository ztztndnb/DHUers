package com.dhuers.app.data.pickup

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.widget.Toast

/**
 * 取件 / 扫车快捷入口。
 *
 * ── 数据来源 ──────────────────────────────────────────────────────
 * 反编译本机「快递取件 2.1」(`cn.pickup.launcher`) 的 `Destination` 枚举，
 * 拿到全部 deep link。那个 App 本身只有 30KB，没有 WebView、不生成二维码，
 * 就是把这些 URI 交给系统 —— 由各官方 App 自己弹出取件码。
 *
 * ── 跳转策略（照抄官方 DeepLinkLauncher）──────────────────────────
 *   ① 逐个尝试该目标的 appUris
 *   ② 单个 URI 先用 `resolveActivity` 预校验，能解析才 startActivity
 *      —— 直接 startActivity 再 catch 会踩坑：系统可能弹出「用哪个应用打开」
 *         的选择器，或者被目标 App 拒绝后什么都不发生
 *   ③ 全部失败 → 退到 webUri（浏览器打开）
 *   ④ webUri 也失败 → Toast 提示
 *
 * ── 踩过的坑 ──────────────────────────────────────────────────────
 * 第一版没做 resolveActivity，拼多多那次 `setPackage + startActivity` 抛了
 * 异常，被外层 onFailure 吞掉后我写了「跳应用商店」，用户看到的就是
 * 打开应用市场。正确做法是预校验，而不是拿异常当失败信号。
 */
object PickupLauncher {

    /** 一个取件目标。 */
    data class Target(
        val key: String,
        /** 显示名 */
        val title: String,
        /** 角标字（一个汉字） */
        val mark: String,
        /** 目标 App 包名 */
        val pkg: String,
        /** 依次尝试的 deep link */
        val appUris: List<String>,
        /** 兜底网址 */
        val webUri: String,
        /** deep link 全失败时是否直接打开 App 首页 */
        val openAppFallback: Boolean = false,
        /** 这个 App 是否装着（运行时填充，不参与构造相等） */
        val installed: Boolean = false,
    )

    // ── 七个取件目标（与快递取件 2.1 完全一致）──────────────────────

    private const val TAOBAO_ID_CODE =
        "taobao://m.taobao.com/tbopen/index.html" +
            "?h5Url=https%3A%2F%2Fpages-fast.m.taobao.com%2Fwow%2Fz%2Funiapp%2F1011717" +
            "%2Flast-mile-fe%2Fend-collect-platform%2Fidentity-code%3Fx-ssr%3Dtrue"

    private const val TAOBAO_PENDING_URI =
        "taobao://m.taobao.com/tbopen/index.html" +
            "?h5Url=https%3A%2F%2Fpages-fast.m.taobao.com%2Fwow%2Fz%2Funiapp%2F1100333" +
            "%2Flast-mile-fe%2Fm-end-school-tab%2Fhome"

    /** 全部目标。顺序就是面板里的显示顺序。 */
    val ALL: List<Target> = listOf(
        Target(
            key = "taobao",
            title = "淘宝取件码",
            mark = "淘",
            pkg = "com.taobao.taobao",
            appUris = listOf(
                TAOBAO_ID_CODE,
                TAOBAO_ID_CODE.replace("taobao://", "tbopen://"),
            ),
            webUri = "https://pages-fast.m.taobao.com/wow/z/uniapp/1011717" +
                "/last-mile-fe/end-collect-platform/identity-code?x-ssr=true",
        ),
        Target(
            key = "taobao_pending",
            title = "淘宝待取快递",
            mark = "淘",
            pkg = "com.taobao.taobao",
            appUris = listOf(
                TAOBAO_PENDING_URI,
                TAOBAO_PENDING_URI.replace("taobao://", "tbopen://"),
            ),
            webUri = "https://pages-fast.m.taobao.com/wow/z/uniapp/1100333" +
                "/last-mile-fe/m-end-school-tab/home",
        ),
        Target(
            key = "pinduoduo",
            title = "拼多多取件码",
            mark = "拼",
            pkg = "com.xunmeng.pinduoduo",
            appUris = listOf(
                // 带登录参数的优先：首次唤起时能直接落到身份码页
                "pinduoduo://com.xunmeng.pinduoduo/mdkd/package" +
                    "?tab=ID_CODE&entry_source=11&refer_page_name=login&refer_page_sn=10169",
                "pinduoduo://com.xunmeng.pinduoduo/mdkd/package?tab=ID_CODE&entry_source=11",
                "pinduoduo://com.xunmeng.pinduoduo/mdkd/package",
            ),
            webUri = "https://m.pinduoduo.net/mdkd/package" +
                "?entry_source=18&extra_params=from_wx_jump%3D1&p_channel=0",
        ),
        Target(
            key = "pinduoduo_pending",
            title = "拼多多待取快递",
            mark = "拼",
            pkg = "com.xunmeng.pinduoduo",
            // 官方这里只给了一个裸 scheme，落到 App 首页后再自己切「待取快递」
            appUris = listOf("pinduoduo://com.xunmeng.pinduoduo/mdkd/package"),
            webUri = "https://m.pinduoduo.net/mdkd/package" +
                "?entry_source=18&extra_params=from_wx_jump%3D1&p_channel=0",
        ),
        Target(
            key = "cainiao",
            title = "菜鸟身份码",
            mark = "菜",
            pkg = "com.cainiao.wireless",
            appUris = listOf("cainiao://desktop/station_code"),
            webUri = "https://market.m.taobao.com/app/cn-yz/multi-activity" +
                "/authCode.html?bizEntry=ALIPAY_GUOGUO",
            // 菜鸟没有公开直达链接时，打开 App 首页让用户自己找
            openAppFallback = true,
        ),
        Target(
            key = "jd",
            title = "京东待取快递",
            mark = "京",
            pkg = "com.jingdong.app.mall",
            appUris = listOf(
                "openjd://virtual?params=%7B%22category%22%3A%22jump%22%2C" +
                    "%22des%22%3A%22orderlist%22%7D"
            ),
            webUri = "https://order.jd.com/center/list.action",
        ),
        Target(
            key = "xhs",
            title = "小红书待取快递",
            mark = "书",
            pkg = "com.xingin.xhs",
            appUris = listOf("xhsdiscover://rn/lancer-order/order/list"),
            webUri = "https://www.xiaohongshu.com/",
        ),
    )

    /** 带安装状态的目标列表（每次都现查，用户可能中途装/卸）。 */
    fun targets(context: Context): List<Target> = ALL.map {
        it.copy(installed = installed(context, it.pkg))
    }

    fun installed(context: Context, pkg: String): Boolean = runCatching {
        context.packageManager.getPackageInfo(pkg, 0)
        true
    }.getOrDefault(false)

    /**
     * 打开一个取件目标。
     *
     * @return true 表示成功唤起；false 表示这个 App 没装
     */
    fun open(context: Context, t: Target): Boolean {
        if (!installed(context, t.pkg)) return false

        // ① 逐个 deep link 预校验
        for (uri in t.appUris) {
            if (tryOpen(context, uri, t.pkg)) return true
        }

        // ② 特定目标允许直接开 App 首页
        if (t.openAppFallback && openApp(context, t.pkg)) {
            toast(context, "${t.title}没有直达链接，已打开 App，请在内部查找")
            return true
        }

        // ③ 退到浏览器
        if (tryOpen(context, t.webUri, t.pkg) || tryOpen(context, t.webUri, null)) return true

        toast(context, "暂时无法打开${t.title}")
        return false
    }

    /** 打开应用商店（用户主动点「去安装」时才调）。 */
    fun openStore(context: Context, pkg: String) {
        if (tryOpen(context, "market://details?id=$pkg", null)) return
        tryOpen(context, "https://app.mi.com/details?id=$pkg", null)
    }

    // ── 底层 ──────────────────────────────────────────────────────────

    /**
     * 预校验 + 启动。
     *
     * ★ 必须先 `resolveActivity`：直接 startActivity 抛异常才判断失败，
     *   在某些 ROM 上表现为「弹选择器」或「静默无反应」，用户以为点坏了。
     */
    private fun tryOpen(context: Context, uri: String, pkg: String?): Boolean {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(uri)).apply {
            pkg?.let { setPackage(it) }
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            if (intent.resolveActivity(context.packageManager) == null) return false
            context.startActivity(intent)
            true
        }.getOrElse { false }
    }

    /** 直接启动某个 App 的首页。 */
    private fun openApp(context: Context, pkg: String): Boolean = runCatching {
        val i = context.packageManager.getLaunchIntentForPackage(pkg) ?: return false
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        context.startActivity(i)
        true
    }.getOrElse { false }

    private fun toast(context: Context, msg: String) {
        runCatching {
            Toast.makeText(context.applicationContext, msg, Toast.LENGTH_SHORT).show()
        }
    }
}
