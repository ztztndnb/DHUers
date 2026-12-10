package com.dhuers.app.widget

/**
 * 小组件外观设置：**只有深浅**。
 *
 * 为什么小组件需要独立的深浅色设置：
 * 小组件用 RemoteViews + `@color/xxx` 资源引用取色，`values-night` 只跟随
 * **系统**夜间模式。App 内那个「外观：深色/浅色」是本地开关，对 RemoteViews
 * 完全无效 —— 所以「App 设成深色、桌面小组件还是白的」是必然结果。
 *
 * 关于透明度：一度做过三档不透明度，但已移除。原因：
 *  - RemoteViews 无法模糊背景，壁纸会**清晰透出**，观感比纯色差；
 *  - 为做透明必须替换卡片背景 drawable，会破坏布局自带的 28dp 圆角与
 *    values-night 自动变色链路，导致「浅色小组件与源仓库不一致」。
 * 现在只调深浅，且只在**强制深/浅**时才接管背景，跟随系统时零改动。
 */
enum class WidgetDarkMode(val stored: String, val label: String) {
    /** 跟随系统夜间模式（默认，存量行为完全不变） */
    System("system", "跟随系统"),

    /** 强制浅色 */
    Light("light", "浅色"),

    /** 强制深色 */
    Dark("dark", "深色"),
    ;

    companion object {
        fun of(stored: String?): WidgetDarkMode =
            entries.firstOrNull { it.stored == stored } ?: System
    }
}

/** 小组件外观的完整快照，渲染时一次性读完 */
data class WidgetAppearance(
    val darkMode: WidgetDarkMode = WidgetDarkMode.System,
) {
    /** 实际是否走深色（跟随系统时由系统决定） */
    fun isDark(systemDark: Boolean): Boolean = when (darkMode) {
        WidgetDarkMode.System -> systemDark
        WidgetDarkMode.Light -> false
        WidgetDarkMode.Dark -> true
    }
}
