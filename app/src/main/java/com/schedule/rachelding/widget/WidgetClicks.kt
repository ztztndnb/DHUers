package com.schedule.rachelding.widget

import android.app.PendingIntent
import android.content.Context
import android.content.Intent


/** Widget 点击链路：根区域打开 App；课程区打开课程详情（deep link extras） */
object WidgetClicks {

    const val ACTION_OPEN_COURSE = "com.schedule.rachelding.widget.OPEN_COURSE"
    const val EXTRA_COURSE_KEY = "com.schedule.rachelding.widget.EXTRA_COURSE_KEY"

    private const val RC_OPEN_APP = 1001
    private const val RC_OPEN_COURSE_BASE = 2000

    private val FLAGS = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT

    /**
     * 打开课程表 App（默认即定位当前日期）。
     *
     * ★ 必须解析「当前启用的 launcher 组件」而不是写死 MainActivity：
     *   从桌面图标启动时，系统是通过 activity-alias（.LauncherDefault / .LauncherStar）
     *   进入的，会走完整的 SplashScreen；而小组件用 PendingIntent 直达 MainActivity，
     *   跳过了 alias，系统就退回用 applicationInfo.icon（adaptive-icon 铺满）——
     *   于是「点图标」和「点小组件」的启动图标大小不一样。
     *
     *   这里查一下当前真正启用的 launcher 组件，让小组件也走同一个入口，
     *   两条路径的启动画面就一致了。
     */
    fun openApp(context: Context): PendingIntent =
        PendingIntent.getActivity(
            context,
            RC_OPEN_APP,
            Intent()
                .setComponent(resolveLauncherComponent(context))
                .setAction(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            FLAGS,
        )

    /**
     * 找到当前启用的 launcher 入口组件。
     *
     * 依次尝试两个 alias，哪个 enabled 就用哪个；都不可用时回退 MainActivity。
     * 注意：applicationId（context.packageName）与 Manifest 的 namespace（组件类名前缀）
     * 可能不同，因此 ComponentName 第一个参数取 context.packageName，类名固定走 namespace。
     */
    private const val COMPONENT_NAMESPACE = "com.schedule.rachelding"

    private fun resolveLauncherComponent(context: Context): android.content.ComponentName {
        val pkg = context.packageName
        val candidates = listOf("$COMPONENT_NAMESPACE.LauncherDefault", "$COMPONENT_NAMESPACE.LauncherStar")
        val pm = context.packageManager
        for (cls in candidates) {
            val state = runCatching {
                pm.getComponentEnabledSetting(android.content.ComponentName(pkg, cls))
            }.getOrDefault(android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DEFAULT)
            val usable = state == android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED ||
                // DEFAULT 视为可用（Manifest 里默认 enabled=true 的那个）
                (state == android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DEFAULT && cls.endsWith("LauncherDefault"))
            if (usable) return android.content.ComponentName(pkg, cls)
        }
        return android.content.ComponentName(pkg, "$COMPONENT_NAMESPACE.MainActivity")
    }

    /** 打开指定课程详情 */
    fun openCourse(context: Context, courseKey: String): PendingIntent =
        PendingIntent.getActivity(
            context,
            RC_OPEN_COURSE_BASE + (courseKey.hashCode().and(0x7FFFFFFF) % 100000),
            Intent()
                .setComponent(resolveLauncherComponent(context))
                .setAction(ACTION_OPEN_COURSE)
                .putExtra(EXTRA_COURSE_KEY, courseKey)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            FLAGS,
        )
}
