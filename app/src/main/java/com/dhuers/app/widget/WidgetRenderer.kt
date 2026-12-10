package com.dhuers.app.widget

import android.content.Context
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import androidx.core.content.ContextCompat
import com.dhuers.app.R

/**
 * 渲染器（1:1 设计稿终版）：白卡 + 六态同源配色 + 确定性环形计时器 + 省略号规避阶梯。
 * 省略号规避：课程名一级信息绝不硬截断，牺牲顺序 = 间距 → 教室缩写 → 课名缩字 → 课名简称 →
 * 最后才省略且保底 ≥4 字；全部由真实文本测量驱动（WidgetText）。
 */
object WidgetRenderer {

    fun render(
        context: Context,
        medium: Boolean,
        snap: WidgetSnapshot,
        weather: WidgetWeather.Info?,
        widthDp: Int = 0,
        heightDp: Int = 0,
        /** 外观：深浅 + 不透明度。默认值保持存量行为（跟随系统、不透明） */
        appearance: WidgetAppearance = WidgetAppearance(),
    ): RemoteViews {
        // ── 布局选择：四套（尺寸 × 强制明暗）
        //
        // 这是「强制浅色总漏一处」的根治方案。
        // 之前靠在代码里逐个 setTextColor/setBackgroundResource 覆盖，
        // 只要 render() 后面还有一处 c(R.color.w_text3)，
        // 覆盖就会被冲掉（竖线、分隔线、行高亮都属于这种漏网）。
        //
        // 现在改为：强制浅色/深色时，直接用**颜色全部写死**的布局文件，
        // XML 里没有任何一处会随 values-night 变色，
        // 因此与系统处于该明暗时的原生布局逐字节等价。
        val layoutRes = when {
            appearance.darkMode == WidgetDarkMode.System ->
                if (medium) R.layout.widget_next_class_medium
                else R.layout.widget_next_class_small

            appearance.darkMode == WidgetDarkMode.Light ->
                if (medium) R.layout.widget_next_class_medium_fl
                else R.layout.widget_next_class_small_fl

            else ->
                if (medium) R.layout.widget_next_class_medium_fd
                else R.layout.widget_next_class_small_fd
        }
        val views = RemoteViews(context.packageName, layoutRes)
        if (android.os.Build.VERSION.SDK_INT >= 31) {
            WidgetSizing.cardHeight(widthDp, heightDp, medium)?.let { height ->
                views.setViewLayoutHeight(R.id.widget_card, height.toFloat(), TypedValue.COMPLEX_UNIT_DIP)
            }
        }

        // 外观：只有深浅三档。
        //
        // forced=true 时必须把**整套**资源换成目标明暗的固化版本：
        // 卡片底、状态胶囊、面板底、行高亮、三级文字、状态主色。
        // 只换卡片会导致「白卡 + 深色胶囊」混搭 —— 这是用户截图证实的真实 bug。
        val systemDark = (context.resources.configuration.uiMode and
            android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        val palette = WidgetAppearanceApplier.palette(context, appearance, systemDark)
        val forced = appearance.darkMode != WidgetDarkMode.System
        val targetDark = palette.isDark

        /**
         * 统一取色入口。
         *
         * 强制明暗时从固化资源取（wl_ = 浅色 / wd_ = 深色），
         * 跟随系统时仍用原系统资源（自动随 values-night 切换）。
         *
         * 这样代码里原有的 c(R.color.w_text3) 之类调用
         * 全部换成 c(R.color.w_text3) 后，就不会在强制模式下拿到夜间值。
         */
        fun c(resId: Int): Int = if (!forced) {
            context.color(resId)
        } else {
            val name = context.resources.getResourceEntryName(resId)
            val target = (if (targetDark) "wd_" else "wl_") + name
            val id = context.resources.getIdentifier(target, "color", context.packageName)
            if (id != 0) androidx.core.content.ContextCompat.getColor(context, id)
            else context.color(resId)
        }

        val st = snap.status
        val emptyState = st.tone == WidgetTone.IDLE && st.kind != WidgetStatus.Kind.NO_DATA
        val baseStl = styleFor(st.tone)

        // 状态色：强制模式下换成固化版本，否则系统深色时仍是夜间橙/蓝
        val stl = if (forced) {
            baseStl.copy(
                strong = 0, // 不再使用资源 id，改用下面的 strong 值
                soft = WidgetAppearanceApplier.softFor(st.tone, targetDark),
                badge = WidgetAppearanceApplier.badgeFor(st.tone, targetDark),
            )
        } else baseStl

        val strong = if (forced) {
            WidgetAppearanceApplier.strongFor(context, st.tone, targetDark)
        } else {
            context.color(baseStl.strong)
        }

        // 与文本 px 测量同单位（sp→px 经 scaledDensity）
        val leftWidth = if (medium) (widthDp - 49) * 0.75f / 1.75f else (widthDp - 28).toFloat()
        val contentW = leftWidth.coerceAtLeast(60f) * context.resources.displayMetrics.density

        // ---- 状态徽章 + 天气（同基线） ----
        views.setTextViewText(R.id.status_label, st.label)
        views.setTextColor(R.id.status_label, strong)
        views.setInt(R.id.label_chip, "setBackgroundResource", stl.badge)
        views.setViewVisibility(R.id.weather_icon, if (weather != null) View.VISIBLE else View.GONE)
        views.setViewVisibility(R.id.weather_text, if (weather != null) View.VISIBLE else View.GONE)
        if (weather != null) {
            views.setTextViewText(R.id.weather_text, "${weather.temp}°")
            // ★ 按天气代码选图标。
            //
            // 原来这里只管显示/隐藏，从来没换过图，
            // 而布局里写死了 android:src="@drawable/i_rain"，
            // 所以不管什么天气都显示一朵雨云。
            views.setImageViewResource(R.id.weather_icon, weatherIconRes(weather.code))
        }

        // ---- 倒计时（徽章行下）：小标签 + 大数字（AutoSize：两位 36/32、三位 30/27、时刻 27/24） ----
        val big = st.bigNumber.orEmpty()
        views.setViewVisibility(R.id.big_row, if (big.isBlank()) View.GONE else View.VISIBLE)
        if (big.isNotBlank()) {
            views.setTextViewText(R.id.prefix_text, st.prefix)
            views.setViewVisibility(R.id.prefix_text, if (st.prefix.isNullOrBlank()) View.GONE else View.VISIBLE)
            views.setTextColor(R.id.prefix_text, c(R.color.w_text3))
            views.setTextViewText(R.id.big_text, big)
            views.setTextColor(
                R.id.big_text,
                if (forced) strong else c(stl.num),
            )
            val bigSp = when {
                big.length <= 2 -> if (medium) 32f else 36f
                big.length == 3 -> if (medium) 27f else 30f
                else -> if (medium) 24f else 27f
            }
            views.setTextViewTextSize(R.id.big_text, TypedValue.COMPLEX_UNIT_SP, bigSp)
            views.setTextViewText(R.id.unit_text, st.unit)
        }

        // ---- 标题行（省略号规避阶梯）+ 教室行（所有分支显式复位，杜绝上次状态残留） ----
        val countdown = st.tone == WidgetTone.NEXT || st.tone == WidgetTone.SOON
        val room = st.place.orEmpty()
        val titleSp = if (medium) 15f else 16f
        // 先全部复位（教室行已由 room_line 统一承担，📍 定位针行已删除）
        views.setViewVisibility(R.id.content_course, if (emptyState) View.GONE else View.VISIBLE)
        views.setViewVisibility(R.id.room_line, View.GONE)
        views.setViewVisibility(R.id.place_tv, View.GONE)
        views.setViewVisibility(R.id.place_sep, View.GONE)
        views.setViewVisibility(R.id.name_row, if (emptyState) View.GONE else View.VISIBLE)
        if (countdown) {
            if (medium) {
                // 4×2：「预计上课」框已移除，课名独占 + 教室独立行（与 2×2 的教室显示一致）
                val nameF = st.title
                val nameS = st.titleShort ?: st.title
                var text = nameF
                var sp = 15f
                when {
                    WidgetText.width(context, nameF, 15f, true) <= contentW -> Unit
                    WidgetText.width(context, nameF, 13f, true) <= contentW -> sp = 13f
                    WidgetText.width(context, nameS, 15f, true) <= contentW -> text = nameS
                    else -> {
                        text = WidgetText.ellipsize(context, nameF, 13f, contentW, minChars = 4, bold = true)
                        sp = 13f
                    }
                }
                views.setTextViewText(R.id.course_name, text)
                views.setTextViewTextSize(R.id.course_name, TypedValue.COMPLEX_UNIT_SP, sp)
                if (room.isNotBlank()) {
                    views.setTextViewText(R.id.room_line, room)
                    views.setViewVisibility(R.id.room_line, View.VISIBLE)
                }
            } else {
                // 2×2：课名独占 + 教室独立行（副标题在课程名下方，不与课名同行）
                val roomSp = 12f
                val roomW = WidgetText.width(context, room, roomSp)
                val aloneSp = 17f
                val nameF = st.title
                val nameS = st.titleShort ?: st.title

                val fitsAlone = { n: String, sp: Float -> WidgetText.width(context, n, sp, true) <= contentW }

                val text: String
                val chosenSp: Float
                when {
                    fitsAlone(nameF, aloneSp) -> {
                        text = nameF; chosenSp = aloneSp
                    }
                    else -> {
                        // 缩字 → 简称 → 保底省略（≥4 字）
                        var chosen: String? = null
                        var sp = aloneSp
                        for (cand in listOf(aloneSp - 1, aloneSp - 2)) {
                            if (fitsAlone(nameF, cand)) {
                                chosen = nameF; sp = cand; break
                            }
                        }
                        if (chosen == null) {
                            for (cand in listOf(aloneSp, aloneSp - 1, aloneSp - 2)) {
                                if (fitsAlone(nameS, cand)) {
                                    chosen = nameS; sp = cand; break
                                }
                            }
                        }
                        text = chosen
                            ?: WidgetText.ellipsize(context, nameF, 13f, contentW, minChars = 4, bold = true)
                        chosenSp = if (chosen == null) 13f else sp
                    }
                }
                views.setTextViewText(R.id.course_name, text)
                views.setTextViewTextSize(R.id.course_name, TypedValue.COMPLEX_UNIT_SP, chosenSp)
                if (room.isNotBlank()) {
                    views.setTextViewText(R.id.room_line, room)
                    views.setViewVisibility(R.id.room_line, View.VISIBLE)
                }
                views.setViewVisibility(R.id.place_tv, View.GONE)
                views.setViewVisibility(R.id.place_sep, View.GONE)
            }
        } else {
            val nameF = st.title
            val nameS = st.titleShort ?: st.title
            val fullSp = if (medium) 15f else 16f
            val text = when {
                WidgetText.width(context, nameF, fullSp, true) <= contentW -> nameF
                WidgetText.width(context, nameF, fullSp - 2f, true) <= contentW -> {
                    views.setTextViewTextSize(R.id.course_name, TypedValue.COMPLEX_UNIT_SP, fullSp - 2f)
                    nameF
                }
                WidgetText.width(context, nameS, fullSp, true) <= contentW -> nameS
                else -> WidgetText.ellipsize(context, nameF, fullSp - 2f, contentW.toFloat(), minChars = 4, bold = true)
            }
            views.setTextViewText(R.id.course_name, text)
            views.setTextViewTextSize(R.id.course_name, TypedValue.COMPLEX_UNIT_SP, fullSp)
            if (!emptyState && room.isNotBlank()) {
                views.setTextViewText(R.id.room_line, room)
                views.setViewVisibility(R.id.room_line, View.VISIBLE)
            }
        }
        views.setTextColor(R.id.course_name, c(R.color.w_text))

        // ---- 第二行（已下课=刚结束课名；课程已结束=辛苦啦！+礼花） ----
        val sub = st.subTitle.orEmpty()
        views.setTextViewText(R.id.sub_title, sub)
        views.setViewVisibility(R.id.sub_row, if (sub.isBlank()) View.GONE else View.VISIBLE)
        views.setViewVisibility(
            R.id.celebrate,
            if (st.kind == WidgetStatus.Kind.DAY_OVER) View.VISIBLE else View.GONE,
        )

        // ---- 今天无课空状态 ----
        views.setViewVisibility(R.id.content_empty, if (emptyState) View.VISIBLE else View.GONE)
        if (emptyState) {
            views.setTextViewText(R.id.rest_text, st.restText ?: "好好休息一下吧")
        }

        // ---- 底部状态胶囊（文案颜色按状态语义）+ 确定性进度环 ----
        val cardLabel = st.cardLabel.orEmpty()
        val cardMain = st.cardMain.orEmpty()
        val cardPost = st.cardPost.orEmpty()
        // 「下一节课 / 即将上课 / 已下课」态：底部框（含进度环）整体移除，
        // 已下课改由「课名 + 教室」两行呈现，下一节课改由课名下方教室行呈现
        val hideCard = st.tone == WidgetTone.NEXT || st.tone == WidgetTone.SOON || st.tone == WidgetTone.DONE
        views.setViewVisibility(
            R.id.status_card,
            if (cardLabel.isBlank() || hideCard) View.GONE else View.VISIBLE,
        )
        if (cardLabel.isNotBlank() && !hideCard) {
            views.setInt(R.id.status_card, "setBackgroundResource", stl.soft)
            views.setTextViewText(R.id.card_label, cardLabel)
            views.setTextViewText(R.id.card_main, cardMain)
            views.setTextViewText(R.id.card_post, cardPost)
            when (st.tone) {
                WidgetTone.ACTIVE -> {
                    views.setTextViewTextSize(R.id.card_label, TypedValue.COMPLEX_UNIT_SP, 9f)
                    views.setTextColor(R.id.card_label, c(R.color.w_text3))
                }
                else -> {
                    // 其余态：#49454F / 500
                    views.setTextViewTextSize(R.id.card_label, TypedValue.COMPLEX_UNIT_SP, if (medium) 10f else 11f)
                    views.setTextColor(R.id.card_label, c(R.color.w_text2))
                }
            }
            views.setViewVisibility(R.id.card_main, if (cardMain.isBlank()) View.GONE else View.VISIBLE)
            views.setTextColor(R.id.card_main, strong)
            views.setViewVisibility(R.id.card_post, if (cardPost.isBlank()) View.GONE else View.VISIBLE)
            views.setTextColor(R.id.card_post, c(R.color.w_text3))

            // 2×2 / 4×2 均展示进度环（位图尺寸与各自布局框一致）
            views.setImageViewBitmap(
                R.id.w_ring,
                ringBitmap(context, st.tone, st.ringProgress, if (medium) 34 else 40) { c(it) },
            )
            views.setImageViewResource(R.id.ring_icon, ringIconFor(st.tone))
            views.setInt(R.id.ring_icon, "setColorFilter", strong)
        }
        if (medium) {
            // ---- 右栏：今日课程 / 明日课程 ----
            val useTomorrow = snap.today.isEmpty() && snap.tomorrow.isNotEmpty()
            val items = if (useTomorrow) snap.tomorrow else snap.today
            views.setTextViewText(
                R.id.right_header,
                when {
                    snap.today.isNotEmpty() -> "今日课程"
                    useTomorrow -> snap.tomorrowLabel
                    st.kind == WidgetStatus.Kind.VACATION -> "假期中"
                    else -> "今日课程"
                },
            )
            views.setTextColor(
                R.id.right_header,
                // 「今日课程结束」时标题变橙，必须走固化取色，否则强制浅色下仍是夜间橙
                if (st.kind == WidgetStatus.Kind.DAY_OVER) {
                    if (forced) strong else c(R.color.w_orange)
                } else {
                    c(R.color.w_text2)
                },
            )
            views.setTextViewText(R.id.count_text, "${items.size} 节")
            if (items.isEmpty()) {
                views.setViewVisibility(R.id.today_rows, View.GONE)
                views.setViewVisibility(R.id.today_empty, View.VISIBLE)
                views.setTextViewText(
                    R.id.today_empty,
                    if (st.kind == WidgetStatus.Kind.VACATION) "暂无课程安排" else "今天没有课程",
                )
            } else {
                views.setViewVisibility(R.id.today_rows, View.VISIBLE)
                views.setViewVisibility(R.id.today_empty, View.GONE)
                // 行数按真实高度反算：桌面给多高就放几行，放不下的显式 GONE
                bindCourseList(
                    context, views, items, st, useTomorrow, widthDp,
                    WidgetSizing.maxCourseRows(heightDp),
                ) { c(it) }
            }
        }

        // ---- 交互：整体开 App；课名开详情 ----
        views.setOnClickPendingIntent(android.R.id.background, WidgetClicks.openApp(context))
        st.courseKey?.let {
            views.setOnClickPendingIntent(R.id.course_name, WidgetClicks.openCourse(context, it))
        }

        // 注意：这里**不再**做任何颜色覆盖。
        // 强制明暗已经在上面通过选择固化布局解决，
        // 代码里所有 context.color(R.color.w_text*) 在强制布局下
        // 仍会取到系统值，但那些节点在固化布局里本来就是写死颜色，
        // 只有在跟随系统时才需要它们按 values-night 工作。
        return views
    }

    /**
     * 今日课程行：28dp 固定标记槽（时间列全行对齐）；当前/即将行状态浅底胶囊+主色实心圆白▶+全行主色；
     * 结束行灰描边对勾圈+文字降灰。课名 AutoSize 13→12→11 保底 44dp，教室缩写右对齐优先被压缩。
     */
    private fun bindCourseList(
        context: Context,
        views: RemoteViews,
        items: List<WidgetCourse>,
        st: WidgetStatus,
        useTomorrow: Boolean,
        widthDp: Int,
        /** 按真实高度算出的可显示行数（1~4） */
        maxRows: Int,
        /** 统一取色入口：强制明暗时返回固化色，跟随系统时返回系统色 */
        colorOf: (Int) -> Int,
    ) {
        val shown = windowAround(items, maxRows = maxRows)
        val allDone = st.kind == WidgetStatus.Kind.DAY_OVER
        val highlightKey = if (!useTomorrow && !allDone) st.courseKey else null
        val hlRes = styleFor(st.tone).rowHl
        // 强制明暗时必须取固化色，否则系统深色下行高亮仍是夜间橙/蓝
        val hlColor = colorOf(styleFor(st.tone).strong)
        val rightCol = ((widthDp - 47).coerceAtLeast(60) / 1.75f) * context.resources.displayMetrics.density
        // 行内固定开销：标记槽 16dp + 时间左边距 4dp + 时间列(tnum 等宽，wrap 实测约 34dp)
        // + 课名左边距 5dp = 59dp；再扣行自身 paddingRight 8dp → 67dp。
        // 时间列 wrap_content + tnum：各 "HH:mm" 等宽且完整显示，起点固定 → 全行平齐。
        val nameAvail = (rightCol - dp(context, 67)).coerceAtLeast(dp(context, 44))

        for (i in 0 until 4) {
            val rowId = ROW_IDS[i]
            val c = shown.getOrNull(i)
            if (c == null) {
                views.setViewVisibility(rowId, View.GONE)
                continue
            }
            views.setViewVisibility(rowId, View.VISIBLE)
            // 兜底：某些外观变体的布局里名字列可能被别的路径置为 GONE，
            // 结果就是「时间有、名字空」。这里每次渲染都显式拉回 VISIBLE。
            views.setViewVisibility(NAME_IDS[i], View.VISIBLE)
            val highlighted = c.key == highlightKey
            val finished = allDone || (!highlighted && c.state == WidgetCourse.PAST)

            // 28dp 固定标记槽：三选一，全部槽内居中 → 时间列左边缘全行对齐
            views.setViewVisibility(PLAY_IDS[i], if (highlighted) View.VISIBLE else View.GONE)
            views.setViewVisibility(TRI_IDS[i], if (highlighted) View.VISIBLE else View.GONE)
            views.setViewVisibility(CHECK_IDS[i], if (finished) View.VISIBLE else View.GONE)
            views.setViewVisibility(DOT_IDS[i], if (!highlighted && !finished) View.VISIBLE else View.GONE)
            if (!highlighted && !finished) {
                views.setInt(DOT_IDS[i], "setColorFilter", colorOf(DOT_COLORS[i % 4]))
            }
            if (highlighted) views.setInt(PLAY_IDS[i], "setColorFilter", hlColor)

            // ★ 名字并入时间行。
            //
            //   名字列（row_name*）在 4x2 上一直画不出字：布局宽度、颜色、
            //   可见性都排除了，仍是一片空白。时间列能正常渲染，所以先把
            //   名字拼到同一行里，保证「看得见」；排版对齐的事之后再说。
            views.setTextViewText(TIME_IDS[i], c.start.toString())

            // 课名：flex 全宽；AutoSize 13→12→11 保底 44dp（教室列已按需求移除，宽度全给课名）
            // 兜底：名字为空时逐级回落，绝不让这一行留白
            // （真实数据里 name 不该为空，但显示成空行对用户来说就是"坏了"）
            var nameText = c.name.ifBlank { c.nameShort }.ifBlank { "课程" }
            var nameSp = 13f
            if (WidgetText.width(context, nameText, nameSp) > nameAvail) nameSp = 12f
            if (WidgetText.width(context, nameText, nameSp) > nameAvail) {
                val short = c.nameShort
                nameText = if (WidgetText.width(context, short, nameSp) <= nameAvail) short
                else WidgetText.ellipsize(context, nameText, nameSp, nameAvail, minChars = 4)
            }
            views.setTextViewText(NAME_IDS[i], nameText)
            views.setTextViewTextSize(NAME_IDS[i], TypedValue.COMPLEX_UNIT_SP, nameSp)

            if (highlighted) {
                views.setTextColor(TIME_IDS[i], hlColor)
                views.setTextColor(NAME_IDS[i], hlColor)
            } else {
                // ★ 非高亮时不再用代码设色。
                //
                //   「跟随系统」用的是原生布局（values / values-night 自动切换），
                //   而 colorOf(R.color.w_text) 解析的是**本 App 进程**的 uiMode ——
                //   当 App 自己锁了浅色、系统是深色时，就会深字压深底，整行字看不见。
                //   交给布局 XML 决定，两边的明暗判断就永远不会打架。
            }
            views.setOnClickPendingIntent(rowId, WidgetClicks.openCourse(context, c.key))
        }
    }

    /**
     * 决定小组件里显示哪几行课。
     *
     * ── 为什么不再保留「已上过的课」 ──────────────
     * 原来是围绕「当前/即将」取窗口，还刻意留一节已上过的课做参照。
     * 但一节占一行，留一节就等于少显示一节还没上的课 ——
     * 用户抱怨「右侧课程显示不全」正是这么来的。
     *
     * 现在的规则：
     *   ① 有还没上完的课 → 只显示这些（正在进行 + 后续），上过的直接隐藏
     *   ② 全部上完了     → 才回退显示最后几节，让格子不至于空着
     *
     * 这样同一块空间永远优先给「接下来要上的」，不会被历史课挤掉。
     */
    private fun windowAround(items: List<WidgetCourse>, maxRows: Int): List<WidgetCourse> {
        if (items.isEmpty()) return items

        // ① 优先取「没上完」的那一段
        val upcoming = items.dropWhile { it.state == WidgetCourse.PAST }
        if (upcoming.isNotEmpty()) {
            return if (upcoming.size <= maxRows) upcoming else upcoming.take(maxRows)
        }

        // ② 全上完了：回退显示最后几节
        return if (items.size <= maxRows) items else items.takeLast(maxRows)
    }

    private data class Style(val strong: Int, val soft: Int, val badge: Int, val rowHl: Int, val num: Int)

    private fun styleFor(tone: WidgetTone): Style = when (tone) {
        WidgetTone.NEXT -> Style(R.color.w_orange, R.drawable.w_soft_orange, R.drawable.w_badge_orange, R.drawable.w_row_hl_orange, R.color.w_orange)
        WidgetTone.SOON -> Style(R.color.w_blue, R.drawable.w_soft_blue, R.drawable.w_badge_blue, R.drawable.w_row_hl_blue, R.color.w_blue_num)
        WidgetTone.ACTIVE -> Style(R.color.w_green, R.drawable.w_soft_green, R.drawable.w_badge_green, R.drawable.w_row_hl_green, R.color.w_green)
        WidgetTone.DONE -> Style(R.color.w_purple, R.drawable.w_soft_purple, R.drawable.w_badge_purple, R.drawable.w_row_hl_purple, R.color.w_purple)
        WidgetTone.IDLE -> Style(R.color.w_gray, R.drawable.w_soft_gray, R.drawable.w_badge_gray, R.drawable.w_row_hl_gray, R.color.w_gray)
    }

    /**
     * 确定性环形计时器位图（非 loading，绝不旋转）：
     * 轨道 = 状态主色 12%；弧 = 状态主色实色，startAngle 165°、sweep = progress×300°、圆头线帽，
     * 固定在左下留 ~60° 缺口；已下课(100%)画满 360° 闭环。
     */
    private fun ringBitmap(
        context: Context,
        tone: WidgetTone,
        progress: Int,
        sizeDp: Int,
        /** 统一取色：强制明暗时返回固化色，否则返回系统色 */
        colorOf: (Int) -> Int,
    ): android.graphics.Bitmap {
        val size = (sizeDp * context.resources.displayMetrics.density).toInt().coerceIn(24, 220)
        val bmp = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(bmp)
        val state = colorOf(styleFor(tone).strong)
        val track = androidx.core.graphics.ColorUtils.setAlphaComponent(state, Math.round(255 * 0.12f))
        val stroke = size * 7f / 46f
        val pad = stroke / 2f + size * 0.01f
        val rect = android.graphics.RectF(pad, pad, size - pad, size - pad)
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            style = android.graphics.Paint.Style.STROKE
            strokeWidth = stroke
            strokeCap = android.graphics.Paint.Cap.ROUND
        }
        paint.color = track
        c.drawArc(rect, 165f, 300f, false, paint)
        paint.color = state
        val sweep = if (tone == WidgetTone.DONE) 359.9f else progress.coerceIn(0, 100) / 100f * 300f
        if (sweep > 0.5f) c.drawArc(rect, 165f, sweep, false, paint)
        return bmp
    }

    /**
     * WMO 天气代码 → 图标。
     *
     * Open-Meteo 用的是 WMO 4677 标准，代码分段如下：
     *   0               晴
     *   1, 2, 3         晴间多云 / 多云 / 阴
     *   45, 48          雾（用云图标）
     *   51~57           毛毛雨（用雨图标）
     *   61~67, 80~82    雨（含阵雨）
     *   71~77, 85, 86   雪
     *   95, 96, 99      雷雨
     *
     * 没有专门的雾/毛毛雨图标，各自归到最接近的一类，
     * 避免为极少数天气再画一套图形。
     */
    private fun weatherIconRes(code: Int): Int = when (code) {
        0 -> R.drawable.i_sun
        1, 2 -> R.drawable.i_cloud
        3, 45, 48 -> R.drawable.i_cloud
        in 51..57 -> R.drawable.i_rain
        in 61..67, in 80..82 -> R.drawable.i_rain
        in 71..77, 85, 86 -> R.drawable.i_snow
        95, 96, 99 -> R.drawable.i_storm
        else -> R.drawable.i_cloud
    }

    private fun ringIconFor(tone: WidgetTone): Int = when (tone) {
        WidgetTone.ACTIVE -> R.drawable.i_book_w
        WidgetTone.DONE -> R.drawable.i_check_w
        WidgetTone.SOON -> R.drawable.i_walk_w
        else -> R.drawable.i_assign_w
    }

    private val ROW_IDS = intArrayOf(R.id.today_row1, R.id.today_row2, R.id.today_row3, R.id.today_row4)
    private val PLAY_IDS = intArrayOf(R.id.row_play1, R.id.row_play2, R.id.row_play3, R.id.row_play4)
    private val TRI_IDS = intArrayOf(R.id.row_play_tri1, R.id.row_play_tri2, R.id.row_play_tri3, R.id.row_play_tri4)
    private val CHECK_IDS = intArrayOf(R.id.row_check1, R.id.row_check2, R.id.row_check3, R.id.row_check4)
    private val DOT_IDS = intArrayOf(R.id.row_dot1, R.id.row_dot2, R.id.row_dot3, R.id.row_dot4)
    private val TIME_IDS = intArrayOf(R.id.row_time1, R.id.row_time2, R.id.row_time3, R.id.row_time4)
    private val NAME_IDS = intArrayOf(R.id.row_name1, R.id.row_name2, R.id.row_name3, R.id.row_name4)
    private val DOT_COLORS = intArrayOf(R.color.w_dot0, R.color.w_dot1, R.color.w_dot2, R.color.w_dot3)

    private fun Context.color(id: Int): Int = ContextCompat.getColor(this, id)
    private fun dp(context: Context, v: Int): Float = v * context.resources.displayMetrics.density
}
