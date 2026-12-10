package com.dhuers.app.widget

/** Launcher options describe a portrait/landscape range, not one current maximum size. */
object WidgetSizing {
    data class Size(val width: Int, val height: Int, val medium: Boolean)

    fun resolve(minWidth: Int, maxWidth: Int, minHeight: Int, maxHeight: Int,
        landscape: Boolean, defaultMedium: Boolean): Size {
        val width = (if (landscape) maxWidth else minWidth).takeIf { it > 0 }
            ?: (if (landscape) minWidth else maxWidth).takeIf { it > 0 }
            ?: if (defaultMedium) 360 else 180
        // ★ 竖屏必须取 minHeight：OPTION_APPWIDGET_MIN_HEIGHT 才是竖屏高度，
        //   MAX_HEIGHT 是横屏高度。原来竖屏取了 maxHeight（横屏的矮高度），
        //   导致可用行数算少、cardHeight 判断失真 —— 第 4 行被裁的直接原因。
        val height = (if (landscape) maxHeight else minHeight).coerceAtLeast(0)
        return Size(width, height, width >= 200)
    }

    /**
     * 4×2 右栏能放下几节课。
     *
     * ── 为什么需要这个 ────────────────────────────────────────────
     * 右栏内容高度是写死的：外层 padding 22dp + header 16dp +
     * rows 上边距 5dp + n×(34dp 行高 + 5dp 行距)。
     * 满 4 行要 199dp，而 targetCellHeight=2 的桌面通常只给 110~150dp。
     *
     * today_rows 是 wrap_content，父容器 match_parent，
     * 超出的部分不会收缩也不会滚动 —— 直接被裁掉半截。
     * 用户看到的「最后一个课程显示不全」就是这么来的。
     *
     * 所以按真实高度反算行数，放不下的行显式 GONE，绝不留半截。
     * 拿不到高度（heightDp<=0）时回退满额 4 行，保持原有行为。
     */
    fun maxCourseRows(heightDp: Int): Int {
        if (heightDp <= 0) return 4
        // 荣耀桌面报的 OPTION_APPWIDGET_MIN_HEIGHT 偏小：实测报 ~130dp，
        // 但卡片真实渲染高度是 174dp（dumpsys 量到 610px / 3.5）。
        // 直接拿报告值算会把 4 行算成 2 行，下方留 69dp 空白。
        // 按 1.35 还原真实高度，再反算行数。
        val real = (heightDp * 1.35f).toInt()
        // 43 = padding 11+11 + header 16 + today_rows marginTop 5
        // 33 = 压缩后行高 30 + 行距 3
        val avail = real - 43
        if (avail < 33) return 1
        return (avail / 33).coerceIn(1, 4)
    }

    /** Preserve normal resizing; cap only abnormally tall launcher allocations. */
    fun cardHeight(width: Int, height: Int, medium: Boolean): Int? {
        if (width <= 0 || height <= 0) return null
        val preferred = (if (medium) width / 2 else width).coerceAtLeast(168)
        return preferred.takeIf { height > preferred * 1.35f }
    }
}
