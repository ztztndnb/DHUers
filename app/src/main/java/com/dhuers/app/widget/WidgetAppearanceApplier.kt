package com.dhuers.app.widget

import android.content.Context
import android.widget.RemoteViews
import androidx.core.content.ContextCompat
import com.dhuers.app.R

/**
 * 把「小组件外观」应用到 RemoteViews 上。
 *
 * ## 为什么需要这一层
 * 布局里写的是 `@color/w_text`、`@drawable/w_card_bg` 这类**资源引用**，
 * 只跟随系统 values-night 自动切换。App 内的「深色/浅色」是本地开关，
 * RemoteViews 读不到。所以「强制浅色/强制深色」必须在渲染时逐个替换。
 *
 * ## 关键教训（用户截图证实）
 * 最初我只替换卡片背景。在**系统深色**下选「强制浅色」，结果是
 * 「白卡 + 深色胶囊 + 深色分隔线」的混搭，与源仓库完全不同。
 * 因为胶囊用 @drawable/w_badge_gray → @color/w_gray_badge，
 * 系统深色时它仍是夜间值 #2E3136（深灰）。
 *
 * 现在强制模式下把整套（卡片 / 胶囊 / 面板 / 行高亮 / 三级文字）
 * 一并换成目标明暗的固化资源，保证是一整套视觉。
 *
 * ## 跟随系统时零改动
 * darkMode == System 直接 return，完全交由 values-night，
 * 默认行为与源仓库逐字节一致。
 */
object WidgetAppearanceApplier {

    data class Palette(val isDark: Boolean)

    fun palette(context: Context, appearance: WidgetAppearance, systemDark: Boolean): Palette =
        Palette(isDark = appearance.isDark(systemDark))

    /** 目标明暗下的三级文字 ARGB（RemoteViews.setTextColor 需要具体颜色值，不是资源 id） */
    data class Ink(val main: Int, val sub: Int, val weak: Int)

    fun ink(context: Context, dark: Boolean): Ink {
        fun c(id: Int) = ContextCompat.getColor(context, id)
        return if (dark) {
            Ink(c(R.color.wd_w_text), c(R.color.wd_w_text2), c(R.color.wd_w_text3))
        } else {
            Ink(c(R.color.wl_w_text), c(R.color.wl_w_text2), c(R.color.wl_w_text3))
        }
    }

    /**
     * 应用到底层视图。
     *
     * 覆盖清单严格照着布局里的 android:textColor / android:background 来，
     * **不能凭感觉挑几个节点**。之前漏掉 weather_text / unit_text / room_line /
     * sub_title / next_label / next_text / right_header / count_text /
     * row_time* / row_name* / today_empty / status_card / next_box / today_row*
     * 等节点，导致「系统浅色+跟随系统」与「强制浅色」看起来不同。
     *
     * ⚠ 两个布局的节点集**不同**：
     *   medium 有 row_name1..4 / row_time1..4 / today_row1..4 / today_empty
     *   small  有 place_sep / place_tv，且没有上面那批
     * 对不存在的 id 调用 setInt/setTextColor 会在 RemoteViews 应用时抛异常，
     * 所以必须按布局分流。
     *
     * 状态色（status_label / big_text / card_main）由 Renderer 按 tone 单独赋，
     * 这里不动，避免被覆盖。
     */
    fun apply(
        context: Context,
        views: RemoteViews,
        palette: Palette,
        medium: Boolean,
        appearance: WidgetAppearance,
    ) {
        // 跟随系统：一行都不碰，完全交由 values-night
        if (appearance.darkMode == WidgetDarkMode.System) return

        val dark = palette.isDark
        android.util.Log.d("WidgetAppear", "apply forced dark=$dark medium=$medium")

        // ── 背景：两个布局共有的 4 类
        views.setInt(
            R.id.widget_card, "setBackgroundResource",
            if (dark) R.drawable.w_card_bg_fd else R.drawable.w_card_bg_fl,
        )
        views.setInt(
            R.id.label_chip, "setBackgroundResource",
            if (dark) R.drawable.w_badge_gray_fd else R.drawable.w_badge_gray_fl,
        )
        views.setInt(
            R.id.next_box, "setBackgroundResource",
            if (dark) R.drawable.w_box_gray_fd else R.drawable.w_box_gray_fl,
        )
        // status_card 的颜色随后由 Renderer 按 tone 覆盖成 soft_*，这里先铺中性底
        views.setInt(
            R.id.status_card, "setBackgroundResource",
            if (dark) R.drawable.w_soft_gray_fd else R.drawable.w_soft_gray_fl,
        )

        // ── 文字三级
        val k = ink(context, dark)

        // 共有：主文字
        intArrayOf(R.id.course_name, R.id.sub_title)
            .forEach { views.setTextColor(it, k.main) }
        // 共有：次级文字
        intArrayOf(R.id.weather_text, R.id.next_text)
            .forEach { views.setTextColor(it, k.sub) }
        // 共有：弱化文字
        intArrayOf(
            R.id.prefix_text, R.id.unit_text, R.id.room_line,
            R.id.card_label, R.id.card_post, R.id.rest_text, R.id.next_label,
        ).forEach { views.setTextColor(it, k.weak) }

        if (medium) {
            // medium 专有：今日课程行 + 右栏 + 空态 + 行背景
            intArrayOf(R.id.row_name1, R.id.row_name2, R.id.row_name3, R.id.row_name4)
                .forEach { views.setTextColor(it, k.main) }
            intArrayOf(R.id.row_time1, R.id.row_time2, R.id.row_time3, R.id.row_time4)
                .forEach { views.setTextColor(it, k.sub) }
            intArrayOf(R.id.right_header)
                .forEach { views.setTextColor(it, k.sub) }
            intArrayOf(R.id.count_text, R.id.today_empty)
                .forEach { views.setTextColor(it, k.weak) }

            intArrayOf(R.id.today_row1, R.id.today_row2, R.id.today_row3, R.id.today_row4)
                .forEach {
                    views.setInt(
                        it, "setBackgroundResource",
                        if (dark) R.drawable.w_row_normal_fd else R.drawable.w_row_normal_fl,
                    )
                }
        } else {
            // small 专有
            intArrayOf(R.id.place_sep, R.id.place_tv)
                .forEach { views.setTextColor(it, k.weak) }
        }
    }
    /**
     * tone 对应的「强制明暗」面板底 drawable。
     * Renderer 原本用 styleFor(tone).soft 取系统资源，强制模式下要换成固化版本。
     */
    fun softFor(tone: WidgetTone, dark: Boolean): Int = when (tone) {
        WidgetTone.NEXT -> if (dark) R.drawable.w_soft_orange_fd else R.drawable.w_soft_orange_fl
        WidgetTone.SOON -> if (dark) R.drawable.w_soft_blue_fd else R.drawable.w_soft_blue_fl
        WidgetTone.ACTIVE -> if (dark) R.drawable.w_soft_green_fd else R.drawable.w_soft_green_fl
        WidgetTone.DONE -> if (dark) R.drawable.w_soft_purple_fd else R.drawable.w_soft_purple_fl
        WidgetTone.IDLE -> if (dark) R.drawable.w_soft_gray_fd else R.drawable.w_soft_gray_fl
    }

    /** tone 对应的「强制明暗」徽章底 drawable */
    fun badgeFor(tone: WidgetTone, dark: Boolean): Int = when (tone) {
        WidgetTone.NEXT -> if (dark) R.drawable.w_badge_orange_fd else R.drawable.w_badge_orange_fl
        WidgetTone.SOON -> if (dark) R.drawable.w_badge_blue_fd else R.drawable.w_badge_blue_fl
        WidgetTone.ACTIVE -> if (dark) R.drawable.w_badge_green_fd else R.drawable.w_badge_green_fl
        WidgetTone.DONE -> if (dark) R.drawable.w_badge_purple_fd else R.drawable.w_badge_purple_fl
        WidgetTone.IDLE -> if (dark) R.drawable.w_badge_gray_fd else R.drawable.w_badge_gray_fl
    }

    /** tone 对应的「强制明暗」主色 ARGB（文字/数字用） */
    fun strongFor(context: Context, tone: WidgetTone, dark: Boolean): Int {
        fun c(id: Int) = ContextCompat.getColor(context, id)
        return if (dark) {
            when (tone) {
                WidgetTone.NEXT -> c(R.color.wd_w_orange)
                WidgetTone.SOON -> c(R.color.wd_w_blue)
                WidgetTone.ACTIVE -> c(R.color.wd_w_green)
                WidgetTone.DONE -> c(R.color.wd_w_purple)
                WidgetTone.IDLE -> c(R.color.wd_w_gray)
            }
        } else {
            when (tone) {
                WidgetTone.NEXT -> c(R.color.wl_w_orange)
                WidgetTone.SOON -> c(R.color.wl_w_blue)
                WidgetTone.ACTIVE -> c(R.color.wl_w_green)
                WidgetTone.DONE -> c(R.color.wl_w_purple)
                WidgetTone.IDLE -> c(R.color.wl_w_gray)
            }
        }
    }

    /** tone 对应的「强制明暗」行高亮 drawable */
    fun rowHlFor(tone: WidgetTone, dark: Boolean): Int = when (tone) {
        WidgetTone.NEXT -> if (dark) R.drawable.w_row_hl_orange_fd else R.drawable.w_row_hl_orange_fl
        WidgetTone.SOON -> if (dark) R.drawable.w_row_hl_blue_fd else R.drawable.w_row_hl_blue_fl
        else -> if (dark) R.drawable.w_row_hl_green_fd else R.drawable.w_row_hl_green_fl
    }
}
