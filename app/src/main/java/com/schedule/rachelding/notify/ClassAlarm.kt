package com.schedule.rachelding.notify

import android.app.AlarmManager
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import com.schedule.rachelding.data.local.AppSettings
import com.schedule.rachelding.data.local.ScheduleCache
import com.schedule.rachelding.data.local.SettingsStore
import com.schedule.rachelding.data.local.mergedCourses
import com.schedule.rachelding.data.model.CourseBlock
import com.schedule.rachelding.data.model.PeriodTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/**
 * 自动上课闹钟。
 *
 * 规则（用户可配）：
 * 口径按「大节」算，不是小节：
 *   · 第一大节 = 第 1、2 小节
 *   · 第二大节 = 第 3、4 小节
 *
 *   · 当天第一大节有课                        → 用「第一大节时间」（默认 07:45）
 *   · 第一大节没课、第二大节有课              → 用「第二大节时间」（默认 09:40）
 *   · 前两大节都没课                          → 不设闹钟
 *
 * 为什么用 AlarmManager 的闹钟而不是普通通知：
 * 用户明确要的是「闹钟」，要能在免打扰下响铃、要全屏提醒，
 * 所以走 setAlarmClock()，这是系统里优先级最高的一类闹钟，
 * 会显示闹钟图标并绕过勿扰。
 *
 * 只设「今天」这一次，响过之后由下一个触发点重新排，
 * 避免重复闹钟在课程调整后仍按旧时间响。
 */
object ClassAlarm {

    /** 闹钟 PendingIntent 的请求码，固定值保证覆盖更新而不是叠加 */
    private const val REQ_CODE = 0x1A2B

    private const val ACTION_FIRE = "com.schedule.rachelding.CLASS_ALARM_FIRE"

    /**
     * 旧版统一标签，**只用于兼容清理**。
     *
     * ★ 自动闹钟的 message 已经改成课程名（见 [autoMessage]），
     *   不再是这个固定串。但升级前建的那些记录还叫「上课提醒」，
     *   必须继续算作本 App 的，否则升级后一条都清不掉 ——
     *   时钟列表里会同时躺着「上课提醒 07:45」和「高数 12/01 07:45」两条。
     */
    private const val LABEL = "上课提醒"
    /** 用户在闹钟列表弹窗里手动加的，与自动那条分开管理 */
    private const val MANUAL_LABEL = "手动闹钟"

    /** SharedPreferences 里记录「本 App 写过的所有 message」的键。 */
    private const val OWNED_KEY = "owned_labels"

    /** 闹钟算出后的结果，用于设置页回显。 */
    data class Plan(
        /** 触发时间；null 表示未来 7 天内不需要设 */
        val triggerAt: LocalDateTime?,
        /** 用的哪一档：1=第一大节 2=第二大节 0=无 */
        val stage: Int,
        /** 给用户看的说明 */
        val note: String,
        /** 写进系统时钟的闹钟名（课程名）；null 表示不建 */
        val title: String? = null,
    )

    /**
     * 算出下一次该响的闹钟。
     *
     * ★ 不能只看今天。下午打开 App 时今天的课早结束了，
     *   只看今天就会判定「不设」，导致明早没闹钟 —— 这正是之前的 bug。
     *
     * 正确做法：从今天开始往后找，最多看 7 天，
     * 每天按「第一大节有课 → 第一档 / 只有第二大节有课 → 第二档」判定，
     * 且算出的时间点必须还没到，第一个满足的就是答案。
     *
     * @param courses 全部课程（会用 dayOfWeek + weeks 过滤）
     * @param week 今天所在的教学周；**传 0 表示周次未知，此时忽略 weeks 过滤**
     * @param periods 作息时间表
     */
    fun plan(
        settings: AppSettings,
        courses: List<CourseBlock>,
        week: Int,
        periods: List<PeriodTime>,
        today: LocalDate = LocalDate.now(),
        now: LocalDateTime = LocalDateTime.now(),
        /** 用户主动删掉闹钟的日期；这些天不再排 */
        skippedDates: Set<LocalDate> = emptySet(),
        /** 用户关掉的星期几（「以后每周一都不设」）；这些星期几永远不排 */
        skippedDows: Set<java.time.DayOfWeek> = emptySet(),
    ): Plan {
        if (!settings.autoAlarmEnabled) {
            return Plan(null, 0, "自动闹钟已关闭")
        }
        if (courses.isEmpty()) {
            return Plan(null, 0, "课表为空，暂不设闹钟")
        }

        // week <= 0 表示学期起始日还没设，无法判断周次。
        // 这时不能按 weeks 过滤 —— 否则所有课都被当成「本周没课」，
        // 结果永远是「7 天都没课」（实测就是这个原因导致闹钟设不上）。
        // 退化成「只看星期几」，宁可多设也不要漏设。
        val weekUnknown = week <= 0

        // 往后最多找 7 天
        for (offset in 0..7) {
            val day = today.plusDays(offset.toLong())
            val dow = day.dayOfWeek.value          // 1=周一 … 7=周日
            // ★ 周次按「周一为界」推进：今天可能是周日，往后第 1 天就跨周了。
            //   用 offset/7 会把跨周的日子仍算在本周，单双周判断全错
            //   （12/9 属于第 15 周单周、金属材料有课，却被当成第 14 周没有课）。
            val w = week + ((offset + today.dayOfWeek.value - 1) / 7)

            val dayCourses = courses.filter {
                it.dayOfWeek == dow && (weekUnknown || it.coversWeek(w))
            }
            if (dayCourses.isEmpty()) continue

            // 大节口径：第 1、2 小节算第一大节，第 3、4 小节算第二大节。
            // 以前是拿「第 1 节 / 第 2 节」当两档，等于把两个小节当成两个大节，
            // 一门 3-4 节的课会被误判成「第二大节」，而 1-2 节的课才吃第一档。
            val hasMajor1 = dayCourses.any { it.startPeriod <= 2 && it.endPeriod >= 1 }
            val hasMajor2 = dayCourses.any { it.startPeriod <= 4 && it.endPeriod >= 3 }
            val stage = when {
                hasMajor1 -> 1
                hasMajor2 -> 2
                else -> 0
            }
            if (stage == 0) continue   // 前两大节都没课，这天不设

            val hhmm = if (stage == 1) settings.alarmFirstTime else settings.alarmSecondTime
            val time = parseHhmm(hhmm) ?: return Plan(null, 0, "时间格式不对：$hhmm")
            val at = LocalDateTime.of(day, time)

            // 时间已过就继续找下一天
            if (!at.isAfter(now)) continue

            // ★ 用户在闹钟列表里删掉了这天 → 跳过，继续找下一天。
            //   不跳的话下次 reschedule 会把它重新建出来，用户删了又出现。
            if (skippedDates.contains(day)) {
                android.util.Log.d("ClassAlarm", "skip $day (removed by user)")
                continue
            }

            // ★ 用户点了「以后每周X都不设」→ 这个星期几整列跳过。
            //   比按日期记更符合「删了就别回来」的预期：
            //   10 个星期里有 10 个周一，逐个删要删 10 次，关一次就够。
            if (day.dayOfWeek in skippedDows) {
                android.util.Log.d("ClassAlarm", "skip $day (weekday off by user)")
                continue
            }

            val label = if (stage == 1) "第一大节" else "第二大节"
            val dayText = when (offset) {
                0 -> "今天"
                1 -> "明天"
                2 -> "后天"
                else -> "${day.monthValue}月${day.dayOfMonth}日"
            }
            val majorRange = if (stage == 1) 1..2 else 3..4
            val courseName = dayCourses.firstOrNull {
                it.startPeriod <= majorRange.last && it.endPeriod >= majorRange.first
            }?.name.orEmpty()
            return Plan(
                at, stage,
                "${dayText}${label}有课${if (courseName.isBlank()) "" else "（$courseName）"}，闹钟已设为 $hhmm",
                // 时钟列表里显示的名字：课程名
                autoMessage(courseName),
            )
        }

        return Plan(null, 0, "最近 7 天前两大节都没课，不设闹钟")
    }

    /**
     * 系统时钟里显示的闹钟名：课程名。
     *
     * ★ 为什么不带日期
     *
     *   带日期是为了让用户分辨「删掉的周一又出现」其实是周二那条。
     *   但现在删除是按星期几永久关闭的（见 [plan] 的 skippedDows），
     *   删掉就真的不再出现，不需要再用日期做视觉区分；
     *   而时钟列表里「高数」比「高数 12/01」干净得多。
     *
     *   名字可变意味着没法再用固定标签清理，识别走 [ownedLabels] 登记表。
     */
    fun autoMessage(courseName: String): String = courseName.trim().ifBlank { "上课" }

    /**
     * 一条「未来闹钟」的预测条目，供设置页的闹钟列表弹窗使用。
     *
     * 与 [Plan] 的区别：[Plan] 是「下一个要设的」，一次只有一条；
     * 这个是「未来 N 天每天会设什么」，一次给一串，用来给用户看和改。
     */
    data class Upcoming(
        /** 这一条对应的日期 */
        val date: LocalDate,
        /** 触发时刻；null 表示这天不设 */
        val at: LocalDateTime?,
        /** 1=第一大节 2=第二大节 0=不设 */
        val stage: Int,
        /** 那天命中那一大节里的第一门课名（用于展示「因为哪门课才设」） */
        val courseName: String,
        /** 命中课为 null 时说明原因：「周六没课」「本周已停课」等 */
        val note: String,
        /** 是否被停课/调课规则剔除了早课 */
        val suspended: Boolean = false,
        /** 用户在弹窗里手动加的，不是自动算出来的 */
        val manual: Boolean = false,
    )

    /**
     * 列出未来 [days] 天每天的闹钟预测。
     *
     * 与 [plan] 共用同一套判据（第一大节有课用 alarmFirstTime、
     * 只有第二大节有课用 alarmSecondTime），所以这里显示的
     * 和实际会设的完全一致，不会出现「列表说没有、结果设了」。
     */
    fun upcoming(
        settings: AppSettings,
        courses: List<CourseBlock>,
        week: Int,
        days: Int = 7,
        today: LocalDate = LocalDate.now(),
        now: LocalDateTime = LocalDateTime.now(),
    ): List<Upcoming> {
        val out = ArrayList<Upcoming>(days)
        val weekUnknown = week <= 0
        for (offset in 0 until days) {
            val day = today.plusDays(offset.toLong())
            val dow = day.dayOfWeek.value
            val w = week + ((offset + today.dayOfWeek.value - 1) / 7)
            val dayCourses = courses.filter {
                it.dayOfWeek == dow && (weekUnknown || it.coversWeek(w))
            }
            if (dayCourses.isEmpty()) {
                out += Upcoming(day, null, 0, "", if (dow >= 6) "周末没课" else "这天没课")
                continue
            }
            // 跟 plan() 保持同一套大节口径
            val hasMajor1 = dayCourses.any { it.startPeriod <= 2 && it.endPeriod >= 1 }
            val hasMajor2 = dayCourses.any { it.startPeriod <= 4 && it.endPeriod >= 3 }
            val stage = when {
                hasMajor1 -> 1
                hasMajor2 -> 2
                else -> 0
            }
            val majorRange = if (stage == 1) 1..2 else 3..4
            val name = dayCourses.firstOrNull {
                it.startPeriod <= majorRange.last && it.endPeriod >= majorRange.first
            }?.name.orEmpty()
            if (stage == 0) {
                out += Upcoming(day, null, 0, name, "前两大节都没课")
                continue
            }
            val hhmm = if (stage == 1) settings.alarmFirstTime else settings.alarmSecondTime
            val time = parseHhmm(hhmm)
            if (time == null) {
                out += Upcoming(day, null, 0, name, "时间格式不对：$hhmm")
                continue
            }
            val at = LocalDateTime.of(day, time)
            // 已经过去的时刻：这条今天不会响了
            if (!at.isAfter(now)) {
                out += Upcoming(day, null, 0, name, "该时刻已过")
                continue
            }
            out += Upcoming(day, at, stage, name, "")
        }
        return out
    }

    /**
     * 用户手动加一条闹钟（弹窗里的「＋ 加一条」）。
     *
     * 与自动闹钟的区别：自动那条由 reschedule 每次重算并覆盖，
     * 手动这条直接写进系统时钟、打成独立的 [MANUAL_LABEL] 标签，
     * 这样 reschedule 的 purgeOwnAlarms() 不会把它清掉。
     */
    fun addManual(context: Context, at: LocalDateTime, note: String = ""): Boolean =
        createClockAlarm(context, at, MANUAL_LABEL)

    /** 删掉所有手动加的闹钟（弹窗里逐条删除时按时间匹配）。 */
    fun removeManualAt(context: Context, at: LocalDateTime): Boolean {
        ctxCacheDir = context.applicationContext.cacheDir
        return deleteByClockTime(context, MANUAL_LABEL, at)
    }

    /**
     * 按「时 + 分」删掉某条闹钟，不依赖 alarmtime 精确值。
     *
     * ★ 为什么不能用精确 alarmtime 匹配：
     *   SET_ALARM 不传日期，时钟 App 会自行决定日期（见 createClockAlarm 里的说明）。
     *   于是「用户以为的 11/28 21:30」在库里是「11/27 21:30」，
     *   两者时间戳相差一天，精确匹配永远删不掉 —— 这就是「删除不管用」的原因。
     *
     *   时钟数据库有独立的 hour / minutes 字段，直接按它筛最稳：
     *   同一时分只留一条（purgeOwnAlarms 保证过），所以不会误删别的。
     */
    private fun deleteByClockTime(context: Context, label: String, at: LocalDateTime): Boolean {
        ctxCacheDir = context.applicationContext.cacheDir
        val safe = label.replace("'", "").replace("$", "").replace("`", "")
        val before = countAlarms("message=\"$safe\"")
        runContentDelete("message=\"$safe\" AND hour=${at.hour} AND minutes=${at.minute}")
        val after = countAlarms("message=\"$safe\"")
        return after < before
    }

    /**
     * 删掉自动闹钟里「特定时刻」的那一条。
     *
     * 用于弹窗里点某一天的删除：那条是 reschedule 建的，标签是 [LABEL]。
     * 删完必须清掉 last_signature，否则下次 reschedule 看到签名一致
     * 会以为「已经建过」而跳过重建 —— 但用户明明是主动删的，
     * 这里要让它下次能正常重建（用户删的是「今天这条」，不是永久关闭自动闹钟）。
     */
    fun removeAutoAt(context: Context, at: LocalDateTime): Boolean {
        ctxCacheDir = context.applicationContext.cacheDir
        // 名字现在是课程名，按 message 精确删已经不成立，改成读全表按钟点筛
        val hit = ownClockRows(context).filter { it.hour == at.hour && it.minutes == at.minute }
        val removed = deleteClockRows(hit.map { it.id }) > 0
        if (removed) resetClockAlarmSignature(context)
        return removed
    }

    /**
     * 删掉「某一天」的自动闹钟。
     *
     * 自动闹钟可能只有一条（最近那天），也可能跨天有多条。
     * 这里按日期匹配 alarmtime 落在该日的记录，全部删掉。
     *
     * ★ 不用 hour/minutes 匹配：同一天可能有两档（07:45 和 09:40），
     *   按日期删才能一天一次删干净。
     */
    fun removeAutoForDate(context: Context, date: java.time.LocalDate): Boolean {
        ctxCacheDir = context.applicationContext.cacheDir
        val z = java.time.ZoneId.systemDefault()
        val dayStart = date.atStartOfDay(z).toInstant().toEpochMilli()
        val dayEnd = date.plusDays(1).atStartOfDay(z).toInstant().toEpochMilli()
        val hit = ownClockRows(context).filter { it.alarmtime in dayStart until dayEnd }
        val removed = deleteClockRows(hit.map { it.id }) > 0
        if (removed) resetClockAlarmSignature(context)
        return removed
    }

    /** 清空全部手动闹钟。 */
    fun clearManual(context: Context) {
        ctxCacheDir = context.applicationContext.cacheDir
        runContentDelete("message=\"$MANUAL_LABEL\"")
    }

    /**
     * 数一下满足条件的时钟记录条数。
     *
     * ★ 同样走脚本文件：where 里含双引号（SQL 字符串），
     *   直接 Runtime.exec 会多一层转义，实测容易变成字面反斜杠。
     */
    private fun countAlarms(where: String): Int = runCatching {
        val dir = ctxCacheDir ?: return@runCatching 0
        val script = java.io.File(dir, "alarm_count.sh")
        // 外层单引号（理由同 runContentDelete：where 内含双引号字符串）
        script.writeText(
            "content query --uri content://com.android.deskclock/alarm " +
                "--where '" + where + "'\n",
        )
        script.setExecutable(true, false)
        val proc = Runtime.getRuntime().exec(arrayOf("su", "-c", "sh " + script.absolutePath))
        proc.waitFor(6, java.util.concurrent.TimeUnit.SECONDS)
        val out = proc.inputStream.bufferedReader().readText()
        // content 的每行以 "Row: N " 开头，数行数即可（比正则抠数字稳）
        out.lineSequence().count { it.trimStart().startsWith("Row:") }
    }.getOrDefault(0)

    /**
     * 读取系统时钟里当前所有「本 App 建的」闹钟，供弹窗展示真实状态。
     *
     * @return 触发时间列表（已按时间排序）
     */
    fun listInstalled(context: Context): List<Pair<LocalDateTime, String>> {
        ctxCacheDir = context.applicationContext.cacheDir
        val z = java.time.ZoneId.systemDefault()
        // 按 label 分别查，再做一次全量兜底。
        //
        // ★ 为什么不再用一条查询 + 正则抠 message/alarmtime：
        //   时钟 App 的字段顺序在 query 结果里不保证稳定（实测同一条记录，
        //   带 --projection 时是「message=… , alarmtime=…」，不带时
        //   hour/minutes 会插在中间）。正则一旦对不上就整条漏掉，
        //   表现就是「加进去了但列表不显示」。
        //
        //   所以改成：先按 where 精确筛（provider 端过滤，可靠），
        //   再在结果里单独捞 alarmtime 数字——它一定是 key=数字 的形式。
        fun query(label: String): List<Pair<LocalDateTime, String>> = runCatching {
            // ★ 用脚本文件而不是 Runtime.exec(arrayOf("su","-c",cmd))。
            //
            //   这条 where 需要「SQL 字符串用双引号」——
            //   SQLite 里 message='手动闹钟' 的单引号写法在 content 命令里
            //   会被当成标识符，直接报 no such column: 手动闹钟（实测）。
            //   正确写法是 message="手动闹钟"。
            //
            //   但 Kotlin 字符串要包双引号、shell 又要再解析一次，
            //   两层转义极易写错。写进脚本文件后只剩一层 shell 解析：
            //       content query ... --where "message=\"手动闹钟\""
            //   由 sh 解析时 \" 变成 "，交给 content 的是 message="手动闹钟"。
            val script = java.io.File(ctxCacheDir ?: return@runCatching emptyList(), "alarm_q_$label.sh")
            // 外层单引号 + 内部双引号（SQL 字符串），与 runContentDelete 同款
            script.writeText(
                "content query --uri content://com.android.deskclock/alarm " +
                    "--where 'message=\"$label\"' --projection alarmtime:message\n",
            )
            script.setExecutable(true, false)
            val proc = Runtime.getRuntime().exec(arrayOf("su", "-c", "sh " + script.absolutePath))
            proc.waitFor(8, java.util.concurrent.TimeUnit.SECONDS)
            val out = proc.inputStream.bufferedReader().readText()
            Regex("alarmtime=(\\d+)").findAll(out).mapNotNull { m ->
                val ms = m.groupValues[1].toLongOrNull() ?: return@mapNotNull null
                if (ms <= 0L) return@mapNotNull null
                java.time.Instant.ofEpochMilli(ms).atZone(z).toLocalDateTime() to label
            }.toList()
        }.getOrDefault(emptyList())

        // 自动闹钟：名字现在是课程名，按登记表认领
        val auto = ownClockRows(context).map {
            java.time.Instant.ofEpochMilli(it.alarmtime).atZone(z).toLocalDateTime() to it.message
        }
        // 手动闹钟：标签固定，仍按 message 精确查
        return (auto + query(MANUAL_LABEL)).sortedBy { it.first }
    }

    /**
     * 应用算出来的计划：设或取消闹钟。
     *
     * ★ 只保留**一套**响铃来源：系统时钟 App 里那条。
     *
     *   之前的做法是「AlarmManager.setAlarmClock + 时钟 App 各建一条」，
     *   同一个时间点有两个东西同时要响：
     *     · AlarmManager 那条：不显示在时钟列表里，用户完全看不见；
     *     · 时钟 App 那条：列表里可见、可手动开关、可改时间。
     *   后果是状态对不上 —— 用户在 App 里关掉开关，
     *   AlarmManager 那条取消了，但时钟里那条还在，到点照样响。
     *
     *   现在反过来：以时钟 App 那条为准（它才是用户能看见、能操作的事实），
     *   AlarmManager 只在**时钟那条建失败时**才作为兜底，
     *   保证「建不出来也不至于完全不响」。
     *
     * @return 是否成功安排了响铃
     */
    fun apply(context: Context, settings: AppSettings, plan: Plan): Boolean {
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
        val pi = fireIntent(context)

        // 计划为空：两套都撤掉
        //
        // ★ 这里原来只撤了 AlarmManager 那条（am.cancel），
        //   但主路径建的闹钟在**时钟 App 的数据库**里，am.cancel 管不到它。
        //   于是出现主人遇到的问题：
        //     明天停课 → plan.triggerAt == null → 只撤了自己那条
        //     → 时钟里 07:45「上课提醒」那条一直留着，到点照响。
        //
        //   必须同时 purgeOwnAlarms(context)，按登记表删掉本 App 建的时钟闹钟。
        //   标签匹配只删「message == LABEL」的记录，用户自己手动加的不动。
        if (plan.triggerAt == null) {
            if (am != null) runCatching { am.cancel(pi) }
            purgeOwnAlarms(context)
            resetClockAlarmSignature(context)
            return false
        }

        val at = plan.triggerAt

        // ① 主路径：交给系统时钟建一条可见的闹钟
        //   ★ 名字用课程名，不是固定标签 —— 见 autoMessage 的说明
        val clockOk = createClockAlarm(
            context, at, plan.title ?: autoMessage(""),
        )
        if (clockOk) {
            // 时钟那条已经能响，撤掉可能残留的 AlarmManager 兜底，
            // 避免两套同时触发
            if (am != null) runCatching { am.cancel(pi) }
            return true
        }

        // ② 兜底：时钟 App 建不出来（无 root / ROM 不收 SET_ALARM）时，
        //    退回 AlarmManager，至少保证能响。这条不会出现在时钟列表里。
        if (am == null) return false

        val millis = at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val canExact = if (Build.VERSION.SDK_INT >= 31) am.canScheduleExactAlarms() else true
        val showIntent = PendingIntent.getActivity(
            context,
            REQ_CODE,
            context.packageManager.getLaunchIntentForPackage(context.packageName),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        android.util.Log.d("ClassAlarm", "clock alarm failed, falling back to AlarmManager")
        return runCatching {
            if (canExact) {
                am.setAlarmClock(AlarmManager.AlarmClockInfo(millis, showIntent), pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, pi)
            }
            true
        }.getOrElse {
            runCatching {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, pi)
                true
            }.getOrDefault(false)
        }
    }

    /**
     * 用 root 往时钟数据库里精确插一条带日期的一次性闹钟。
     *
     * 为什么需要它：`SET_ALARM` 不传日期，时钟 App 会把闹钟排到「下一个该时刻」，
     * 于是「提前铺未来一周」这件事通过 Intent 做不到 —— 每条都会落到同一个下一次。
     * 只有直接 INSERT 才能把 alarmtime 钉在指定那一天。
     *
     * 代价：字段由我们填，时钟界面可能显示成「仅在 X月X日响一次」，
     * 但闹钟存在、能响、时间准确。
     */
    private fun insertViaRootContent(
        context: Context,
        at: LocalDateTime,
        label: String,
    ): Boolean {
        ctxCacheDir = context.applicationContext.cacheDir
        val dir = ctxCacheDir ?: return false
        val millis = at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val safe = label.replace("'", " ").replace("\"", " ").trim().ifBlank { "上课" }
        val script = java.io.File(dir, "alarm_insert.sh")
        script.writeText(
            "content insert --uri content://com.android.deskclock/alarm" +
                " --bind message:s:'" + safe + "'" +
                " --bind hour:i:" + at.hour +
                " --bind minutes:i:" + at.minute +
                " --bind alarmtime:l:" + millis +
                " --bind enabled:i:1" +
                " --bind daysofweek:i:0" +
                " --bind vibrate:i:1" +
                " --bind closeonce:i:0\n",
        )
        script.setExecutable(true, false)
        return runCatching {
            val proc = Runtime.getRuntime().exec(arrayOf("su", "-c", "sh " + script.absolutePath))
            proc.waitFor(8, java.util.concurrent.TimeUnit.SECONDS)
            val out = proc.inputStream.bufferedReader().readText()
            val bad = proc.exitValue() != 0 || out.contains("Exception") || out.contains("Error")
            !bad
        }.getOrDefault(false)
    }

    /**
     * 一次铺满未来 [days] 天：把每个「有课的早上」各写一条，多余的清掉。
     *
     * 与 [apply] 的区别：
     *   · apply 只设「最近那一条」，响过之后靠下一次 reschedule 补，中间有空窗；
     *   · 这里把一整周都排上，手机重启、App 被杀、某天没重排都不会漏。
     *
     * 与「每周固定（daysofweek）」的区别：
     *   课表按周次不同，第 5 周的周二和第 17 周的周二可能不是同一门课、
     *   甚至没课。写死星期会在没课的那周照响，所以这里逐日算，每条钉死日期。
     */
    fun applyRange(
        context: Context,
        settings: AppSettings,
        courses: List<CourseBlock>,
        week: Int,
        periods: List<PeriodTime>,
        skippedDates: Set<LocalDate> = emptySet(),
        skippedDows: Set<java.time.DayOfWeek> = emptySet(),
        days: Int = 7,
        now: LocalDateTime = LocalDateTime.now(),
    ): Boolean {
        ctxCacheDir = context.applicationContext.cacheDir
        val weekUnknown = week <= 0
        val targets = ArrayList<Pair<LocalDateTime, String>>(days)

        for (offset in 0 until days) {
            val day = now.toLocalDate().plusDays(offset.toLong())
            if (skippedDates.contains(day)) continue
            if (day.dayOfWeek in skippedDows) continue
            val dow = day.dayOfWeek.value
            val w = week + ((offset + now.toLocalDate().dayOfWeek.value - 1) / 7)
            val dayCourses = courses.filter {
                it.dayOfWeek == dow && (weekUnknown || it.coversWeek(w))
            }
            if (dayCourses.isEmpty()) continue

            val hasMajor1 = dayCourses.any { it.startPeriod <= 2 && it.endPeriod >= 1 }
            val hasMajor2 = dayCourses.any { it.startPeriod <= 4 && it.endPeriod >= 3 }
            val stage = when {
                hasMajor1 -> 1
                hasMajor2 -> 2
                else -> 0
            }
            if (stage == 0) continue
            val hhmm = if (stage == 1) settings.alarmFirstTime else settings.alarmSecondTime
            val time = parseHhmm(hhmm) ?: continue
            val at = LocalDateTime.of(day, time)
            if (!at.isAfter(now)) continue
            val majorRange = if (stage == 1) 1..2 else 3..4
            val name = dayCourses.firstOrNull {
                it.startPeriod <= majorRange.last && it.endPeriod >= majorRange.first
            }?.name.orEmpty()
            targets += at to autoMessage(name)
        }

        // 现有自动闹钟：按毫秒比对，不在目标里的删掉
        val existing = ownClockRows(context)
        val keepMs = targets.map { it.first.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli() }
        val stale = existing.filter { row ->
            keepMs.none { kotlin.math.abs(it - row.alarmtime) < 60_000L }
        }
        // ★ 先补、后删：插入失败时不能把现有的闹钟清光，
        //   否则用户第二天就是没闹钟可响。

        // 缺的补上：优先让时钟 App 自己建（界面完整），
        // 但只有「今天/明天」这种最近一条能靠它（它不认日期）；
        // 其余用 root 直插，保证日期准确。
        var anyOk = false
        var okCount = 0
        val built = ArrayList<LocalDateTime>()
        for ((at, name) in targets) {
            val ms = at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            val exists = existing.any { kotlin.math.abs(it.alarmtime - ms) < 60_000L }
            if (exists) {
                anyOk = true
                okCount++
                built += at
                continue
            }
            val isNearest = targets.first().first == at
            val ok = if (isNearest) {
                createClockAlarm(context, at, name)
            } else {
                insertViaRootContent(context, at, name)
            }
            if (ok) {
                anyOk = true
                okCount++
                built += at
            }
        }

        // 最后清理多余条目（不在目标日期里的旧闹钟）
        if (stale.isNotEmpty()) deleteClockRows(stale.map { it.id })

        // 记一条说明，设置页能看到这次铺了什么
        // ★ 只报「真正写进时钟」的条数。
        //   这台 ROM 的时钟 provider 不接受插入（连 root 都 NPE），
        //   能落地的只有最近那一条，剩下的写「未成功」比骗人强。
        val note = if (targets.isEmpty()) {
            "未来 ${days} 天前两大节都没课，不设闹钟"
        } else if (okCount == 0) {
            "这次一条都没写进时钟（系统闹钟权限被拒），请到设置里检查权限"
        } else {
            val head = "已写入 $okCount/${targets.size} 条：" +
                built.joinToString("、") { at ->
                    "${at.monthValue}/${at.dayOfMonth} " +
                        "%02d".format(at.hour) + ":" + "%02d".format(at.minute)
                }
            if (okCount < targets.size) {
                head + "（其余 ${targets.size - okCount} 条被系统拒绝：这台手机的时钟只接受" +
                    "「下一次」的闹钟，不接受指定日期。建议开启「每日重排」保证不漏。）"
            } else head
        }
        context.getSharedPreferences("class_alarm_state", Context.MODE_PRIVATE)
            .edit().putString("pending_note", note).apply()
        return anyOk
    }

    /**
     * 在系统时钟里创建一条真闹钟（会出现在时钟 App 的闹钟列表里）。
     *
     * ★ 荣耀/华为 ROM 的坑（实测）：
     *   标准 android.intent.action.SET_ALARM 虽然在 Manifest 里声明了，
     *   但 HandleSetAlarm 实际只处理自己的私有 action：
     *     com.hihonor.deskclock.android.intent.action.SET_ALARM
     *   用标准 action 会「看似成功、startActivity 不报错，
     *   但闹钟根本不会被创建」—— 这正是之前一直失败的原因。
     *
     * 所以按机型依次尝试：
     *   ① 荣耀私有 action（HONOR / HUAWEI）
     *   ② 标准 action（其他 ROM）
     *
     * ★ 后台执行：本方法最终走 `su -c am start`，命令由 shell（uid 2000）发起，
     *   不受 App 后台启动 Activity 的限制，所以 App 在后台也能建闹钟。
     *   普通身份（非 root）时 startActivity 会被系统静默丢弃，
     *   因此调用时机由 [reschedule] 统一掌握：App 启动、设置变更、开机、响过之后。
     *
     * 去重：SharedPreferences 记住上次时间和文案，相同就跳过，
     *       避免每次 reschedule 都堆一条闹钟。
     */
    fun createClockAlarm(context: Context, at: LocalDateTime, label: String): Boolean {
        val hour = at.hour
        val minute = at.minute

        // 清理脚本的落地目录（App 私有缓存，su 有权限读）
        ctxCacheDir = context.applicationContext.cacheDir

        val sp = context.getSharedPreferences("class_alarm_state", Context.MODE_PRIVATE)
        // 签名带上日期：跨天时同一钟点也要重建一次，
        // 否则第二天 07:45 会因为「签名相同」被跳过
        //
        // ★ 签名 key 必须按 label 分开。
        //   原来所有 label 共用一个 last_signature —— 用户加手动闹钟时，
        //   签名与自动那条不同就不会命中，看似没问题；但反过来更糟：
        //   手动那条建成功后会把 last_signature 覆盖成手动签名，
        //   下次自动闹钟重排时签名对不上 → 又被重建一次 → 列表里出现重复。
        //   分开存之后两边互不干扰。
        val sigKey = if (label == MANUAL_LABEL) "last_signature_manual" else "last_signature"
        val signature = "${at.toLocalDate()}|${hour}:${minute}|${label}"
        if (sp.getString(sigKey, "") == signature) {
            // ★ 光看签名不够：签名只是「我以为建过」，
            //   而闹钟可能被用户手动删了、被系统清了、或上次建的时候其实失败了。
            //   签名与真实状态一旦错位，就再也不重建 —— 之前踩过这个坑：
            //   数据库里有签名，时钟里却一条都没有，重启多少次都不回来。
            //
            //   所以这里必须回查时钟，真的存在才算建过。
            val exists = alarmExists(context, hour, minute, label)
            android.util.Log.d("ClassAlarm", "dedupe check ${hour}:${minute} [$label] exists=$exists")
            if (exists) {
                return true
            }
            android.util.Log.d(
                "ClassAlarm",
                "signature matches but alarm missing ($hour:$minute), rebuilding",
            )
        }

        // ★ 建新的之前清旧闹钟 —— 但**只对自动那条**。
        //
        //   为什么自动的要清：`am start SET_ALARM` 每执行一次就在时钟里追加一条，
        //   **不会覆盖**。用户把 07:45 改成 07:50 之后，时钟里会同时有两条，
        //   到点两个都响。所以自动闹钟每次重建前要把同标签的旧的全清掉。
        //
        //   ★ 手动闹钟绝对不能清。
        //     用户手动加的是「一堆各自独立的闹钟」，加第二条不该影响第一条。
        //     原来这里不分 label 一律清，于是「加明天7点」把「周一6点」删掉了 ——
        //     主人实际踩到的就是这个。
        if (label != MANUAL_LABEL) {
            // 先登记，再清：清的时候要靠登记表认出「哪些是本 App 写过的」
            rememberOwnedLabel(context, label)
            purgeOwnAlarms(context)
        }

        // ★ 顺序很关键：必须先用 am 交给时钟 App 自己建，provider 只做兜底。
        //
        // 实测（荣耀 Magic 系列，2026-11）：
        //   provider 直插虽然能写进数据库，但字段是「我们填什么就是什么」，
        //   时钟 App 自己的 HandleSetAlarm 不会参与补全，导致：
        //     closeonce/deleteafteruse 缺省被当成「仅一次且响完自动关」，
        //     界面显示成「仅在 X月X日关闭」，开关看起来是灰的；
        //     alert 用的是硬编码铃声，不是用户设置的铃声；
        //     也不会进系统的 Next alarm 头部提示。
        //   而走 am start 让时钟 App 自己处理，上面这些全部由它填对，
        //   建出来的记录和用户手动加的一模一样（closeonce=0、alert=系统铃声）。
        //
        // 所以 provider 只在 am 失败时用（例如个别 ROM 没暴露 SET_ALARM）。

        // ① 首选：root 执行 am，让时钟 App 自己建闹钟
        var providerError = ""
        onProviderFail = { msg -> providerError = msg }
        if (insertViaRootAm(context, at, label)) {
            sp.edit().putString(sigKey, signature).remove("last_error").apply()
            onProviderFail = null
            return true
        }
        onProviderFail = null

        // ② 兜底：直接插 provider（不需要 root）
        //    这条路字段不全，界面上可能显示「仅在某日关闭」，
        //    但至少闹钟存在且会响，比什么都没有强。
        if (insertViaProvider(context, at, label)) {
            sp.edit()
                .putString(sigKey, signature)
                .putString("last_error", "root 不可用，已直接写入时钟数据库（界面可能显示为仅一次）")
                .apply()
            return true
        }

        // ③ 最后：setAlarmClock（不需要 root，但时钟列表里看不到）
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
        if (am != null) {
            val millis = at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            val showIntent = PendingIntent.getActivity(
                context, 0x2A1B,
                context.packageManager.getLaunchIntentForPackage(context.packageName),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val ok = runCatching {
                am.setAlarmClock(AlarmManager.AlarmClockInfo(millis, showIntent), fireIntent(context))
                true
            }.getOrDefault(false)
            if (ok) {
                sp.edit().putString(sigKey, signature).apply()
                sp.edit().putString("last_error", "root 不可用，已改用系统级唤醒（时钟列表里看不到）").apply()
                return true
            }
        }

        // ③ 全都失败：记下原因
        sp.edit().putString("last_error", providerError).apply()
        return false
    }

    /**
     * 直接向时钟 App 的 ContentProvider 插一条闹钟（不需要 root 的路径）。
     *
     * 实测在荣耀上会抛 SecurityException —— AlarmProvider 有系统级保护，
     * 普通 uid 一律被拒。保留这个实现是为了在放开权限的 ROM（或授予了
     * WRITE_SECURE_SETTINGS 的设备）上还能自动成功，省掉一次 su 调用。
     *
     * 失败时把每个 authority 的失败原因汇总进 [onProviderFail]，
     * 由 [createClockAlarm] 写进 last_error 供设置页展示。
     */
    @SuppressLint("MissingPermission")
    private fun insertViaProvider(
        context: Context,
        at: LocalDateTime,
        label: String,
    ): Boolean {
        val millis = at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

        val values = android.content.ContentValues().apply {
            put("hour", at.hour)
            put("minutes", at.minute)
            put("enabled", 1)
            put("vibrate", 1)
            put("message", label)
            put("daysofweek", 0)          // 0 = 只响一次
            put("alarmtime", millis)
            put("deleteafteruse", 1)      // 响完自动删
            // alert 是必填，不填会 NullPointerException。
            // 用系统默认闹铃（content://settings/system/alarm_alert），
            // 和 am 建出来的记录一致；硬编码某个媒体 id 在不同机型上会失效。
            put("alert", "content://settings/system/alarm_alert")
        }

        // 各 ROM 的 provider authority 不同，逐个探测
        val uris = listOf(
            "content://com.android.deskclock/alarm",     // AOSP / 荣耀实测可用
            "content://com.hihonor.deskclock/alarm",     // 荣耀备用
            "content://com.huawei.deskclock/alarm",      // 华为
            "content://com.android.deskclock/alarms",
        )

        val errors = mutableListOf<String>()
        for (u in uris) {
            val r = runCatching {
                context.contentResolver.insert(android.net.Uri.parse(u), values)
            }
            if (r.isSuccess && r.getOrNull() != null) {
                return true
            }
            val e = r.exceptionOrNull()
            if (e != null) {
                errors += "${u.substringAfter("//").substringBefore("/")}: ${e.javaClass.simpleName}"
            } else {
                errors += "${u.substringAfter("//").substringBefore("/")}: 返回 null"
            }
        }
        onProviderFail?.invoke(errors.joinToString("; "))
        return false
    }

    /**
     * 通过 root 执行 am 命令，在系统时钟里创建闹钟。
     *
     * ★ 为什么必须用 root：
     *   荣耀时钟的 HandleSetAlarm 和 AlarmProvider 都加了系统级保护，
     *   第三方 App（普通 uid）调用一律 SecurityException。
     *   实测三条路全被拒：
     *     ContentProvider insert      → SecurityException
     *     荣耀私有 action SET_ALARM    → SecurityException
     *     标准 SET_ALARM              → SecurityException
     *
     *   但 shell 身份（uid 2000）有系统豁免，`am start` 一定成功。
     *   所以这里用 root 执行 am 命令，效果等同于手动执行。
     *
     * ★ 实测可用的命令：
     *   am start -a com.hihonor.deskclock.android.intent.action.SET_ALARM \
     *     --ei android.intent.extra.alarm.HOUR 7 \
     *     --ei android.intent.extra.alarm.MINUTES 45 \
     *     --es android.intent.extra.alarm.MESSAGE 上课提醒 \
     *     --ez android.intent.extra.alarm.SKIP_UI true
     */
    private fun insertViaRootAm(context: Context, at: LocalDateTime, label: String): Boolean {
        // 转义：label 里可能有空格或中文；整串交给 su -c 由 shell 解析，用单引号包裹最稳
        val safeLabel = label.replace("'", "").replace("$", "").replace("`", "")
        val cmd = buildString {
            append("am start -a com.hihonor.deskclock.android.intent.action.SET_ALARM")
            append(" --ei android.intent.extra.alarm.HOUR ${at.hour}")
            append(" --ei android.intent.extra.alarm.MINUTES ${at.minute}")
            append(" --es android.intent.extra.alarm.MESSAGE '$safeLabel'")
            append(" --ez android.intent.extra.alarm.SKIP_UI true")
        }

        return runCatching {
            // ★ 先探 root 是否真的可用（KernelSU 对未授权 App 会静默成功）。
            //   放在 am 之前，避免白跑一次无效命令。
            val uidProbe = runCatching {
                val p0 = Runtime.getRuntime().exec(arrayOf("su", "-c", "id -u"))
                p0.waitFor(5, java.util.concurrent.TimeUnit.SECONDS)
                p0.inputStream.bufferedReader().readText().trim()
            }.getOrDefault("")
            if (uidProbe != "0") {
                val shown = if (uidProbe.isBlank()) "空" else uidProbe
                onProviderFail?.invoke(
                    "root 未授权给本应用（su 返回 '$shown'）。" +
                        "请在 KernelSU / Magisk 管理器里给 DHUers 开启 root 权限后重试。",
                )
                return false
            }

            val proc = Runtime.getRuntime().exec(arrayOf("su", "-c", cmd))
            // 等命令结束，最多 8 秒
            val finished = proc.waitFor(8, java.util.concurrent.TimeUnit.SECONDS)
            if (!finished) {
                proc.destroy()
                onProviderFail?.invoke("su am 超时")
                return false
            }
            val exit = proc.exitValue()
            // ★ 必须把两个流都读完再判断。
            //   am 会往 stdout 打 "Starting: Intent {...}"，缓冲区没读空时
            //   su 进程可能还卡在 write 上，这时拿到的 exitValue 和实际结果不一致。
            //   实测漏读会让后续 content 查询拿不到刚落库的记录。
            val out = runCatching {
                proc.inputStream.bufferedReader().readText()
            }.getOrDefault("")
            val err = runCatching {
                proc.errorStream.bufferedReader().readText()
            }.getOrDefault("")
            android.util.Log.d("ClassAlarm", "su am exit=$exit out=${out.take(120)} err=${err.take(120)}")
            if (exit != 0) {
                onProviderFail?.invoke("su am exit=$exit ${err.take(150)}")
                return false
            }

            // 再确认一次：闹钟是否真的进了时钟。
            // 这里是普通函数（非 suspend），不能用 delay()，
            // 直接用 Thread.sleep 让时钟进程有时间落库。
            // 实测落库有延迟（时钟 App 要处理 Intent 再写 provider），
            // 600ms 经常不够，给到 1.2s。
            Thread.sleep(1200)

            // ★ 关键修补：am 建出来的记录 closeonce=1。
            //
            // 实测（荣耀 Magic，2026-11）：
            //   closeonce=1 时荣耀时钟把这条闹钟当作「仅在 X月X日关闭」的一次性日程，
            //   闹钟列表里开关画成灰色（checked=false），
            //   文案显示「上课提醒，仅在 11月25日关闭」，
            //   虽然有「N 小时后响铃」的提示、到点也会响，但对用户就是个坏信号。
            //
            //   把 closeonce 改成 0 之后，同一份数据立刻变成正常闹钟：
            //     开关变蓝（checked=true）、文案变「上课提醒 | 只响一次」。
            //
            // 所以 am 成功后再补一条 content update，把这条记录修正成普通闹钟。
            fixCloseOnce(at, label)

            // ★ 验证失败不算失败。
            //   am start 已经 exit=0，说明时钟 App 收下了这条 SET_ALARM；
            //   后面的 content 查询只是"再确认一次"，它失败的原因可能是
            //   provider 还没落库、或者查询命令本身在个别 ROM 上不可用。
            //   把验证结果直接当返回值，会把已经建好的闹钟判成失败，
            //   然后回落到 provider 再插一条，导致重复闹钟。
            verifyAlarmExists(context, at)
            true
        }.onFailure { e ->
            onProviderFail?.invoke("su 不可用：${e.javaClass.simpleName}")
        }.getOrDefault(false)
    }

    /**
     * 清理「已经响过」的本 App 闹钟。
     *
     * 需求：响过一次的闹钟不该一直躺在时钟列表里占地方。
     *
     * 判定：只删**触发时间早于当前**的记录（alarmtime < now）。
     *   - 未来还要响的那条保留（比如明天 07:45）；
     *   - 用户手动建的闹钟标签不同，不会被碰。
     *
     * 由 ClassAlarmReceiver 在闹钟触发后调用一次，
     * 也在每次重建闹钟前顺手清一遍，避免历史残留越积越多。
     */
    fun purgeFiredAlarms(context: Context) {
        ctxCacheDir = context.applicationContext.cacheDir
        val now = System.currentTimeMillis()
        // 先用登记表锁定「本 App 建的」，再用 alarmtime 锁定「已经响过」
        deleteClockRows(
            ownClockRows(context).filter { it.alarmtime in 1 until now }.map { it.id },
        )
    }

    /**
     * 时钟里是否真的存在「这个名字、这个钟点」的本 App 闹钟。
     *
     * 用于修复「签名说有、实际没有」的错位。
     * 改成读全表后在本地比对：message 现在是课程名，带中文和空格，
     * 继续拼 where 只会把转义问题再引回来。
     */
    private fun alarmExists(context: Context, hour: Int, minute: Int, message: String): Boolean =
        readClockRows().any {
            it.hour == hour && it.minutes == minute && it.message == message
        }

    /** 一条时钟记录，只取本 App 关心的字段。 */
    private data class ClockRow(
        val id: Long,
        val hour: Int,
        val minutes: Int,
        val alarmtime: Long,
        val message: String,
    )

    /**
     * 本 App 写过的全部闹钟文本。
     *
     * ★ 为什么不能再靠一个固定标签
     *
     *   message 现在是课程名，每门课都不一样，
     *   没法再用 `message="上课提醒"` 一条 where 全部命中。
     *   所以建的时候把用过的文本记进 SharedPreferences，
     *   清理时按登记表认领，换课程名之后旧那条也照样删得掉。
     */
    private fun ownedLabels(context: Context): Set<String> {
        val sp = context.getSharedPreferences("class_alarm_state", Context.MODE_PRIVATE)
        val saved = sp.getStringSet(OWNED_KEY, null)?.toSet() ?: emptySet()
        // 旧版统一标签永远算本 App 的：升级后第一次 reschedule 就能把历史记录迁掉
        return saved + LABEL
    }

    /** 记住一条新用过的文本，供以后清理。 */
    private fun rememberOwnedLabel(context: Context, message: String) {
        if (message.isBlank() || message == MANUAL_LABEL) return
        val sp = context.getSharedPreferences("class_alarm_state", Context.MODE_PRIVATE)
        val cur = sp.getStringSet(OWNED_KEY, null)?.toMutableSet() ?: mutableSetOf()
        if (cur.add(message)) sp.edit().putStringSet(OWNED_KEY, cur).apply()
    }

    /**
     * 读时钟全表，一次 su。
     *
     * ★ 只查一次、其余全在本地算，好处有两个：
     *   ① message 里有中文和空格，where 拼 quote 容易翻车（踩过好几次）；
     *   ② 一次查询可以同时支撑「去重校验 / 清理 / 按日期删」三种判断，
     *      不像原来每种判断各起一条 su，单次 0.5–2 秒。
     */
    private fun readClockRows(): List<ClockRow> = runCatching {
        val dir = ctxCacheDir ?: return@runCatching emptyList()
        val script = java.io.File(dir, "alarm_all.sh")
        script.writeText("content query --uri content://com.android.deskclock/alarm\n")
        script.setExecutable(true, false)
        val proc = Runtime.getRuntime().exec(arrayOf("su", "-c", "sh " + script.absolutePath))
        proc.waitFor(8, java.util.concurrent.TimeUnit.SECONDS)
        val out = proc.inputStream.bufferedReader().readText()
        out.lineSequence().mapNotNull { parseClockRow(it) }.toList()
    }.getOrDefault(emptyList())

    /** 解析 `content query` 的一行。字段顺序在不同 ROM 上不保证，全部按 key=value 抠。 */
    private fun parseClockRow(line: String): ClockRow? {
        val t = line.trim()
        if (!t.startsWith("Row:")) return null
        val id = Regex("""(?:^|\s)_id=(\d+)""").find(t)?.groupValues?.get(1)?.toLongOrNull()
            ?: return null
        val hour = Regex("""(?:^|[,\s])hour=(\d+)""").find(t)?.groupValues?.get(1)?.toIntOrNull()
            ?: return null
        val minutes = Regex("""(?:^|[,\s])minutes=(\d+)""").find(t)?.groupValues?.get(1)?.toIntOrNull()
            ?: return null
        val at = Regex("""\balarmtime=(-?\d+)""").find(t)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
        // message 可能含空格和中文，取到下一个 key= 之前为止
        val message = Regex("""\bmessage=(.*?)(?=,\s*[A-Za-z_]+=|$)""")
            .find(t)?.groupValues?.get(1)?.trim().orEmpty()
        return ClockRow(id, hour, minutes, at, message)
    }

    /**
     * 按 _id 逐条删。
     *
     * ★ 用 id 删而不是用 where 删：条件变成纯数字 `_id=3`，
     *   彻底绕开中文引号、空格、两层 shell 解析那一整类问题。
     *   全部 id 写进同一个脚本、一次 su 执行完。
     */
    private fun deleteClockRows(ids: Collection<Long>): Int {
        if (ids.isEmpty()) return 0
        val dir = ctxCacheDir ?: return 0
        return runCatching {
            val script = java.io.File(dir, "alarm_del_ids.sh")
            val sb = StringBuilder()
            ids.forEach {
                sb.append("content delete --uri content://com.android.deskclock/alarm --where '_id=")
                    .append(it).append("'\n")
            }
            script.writeText(sb.toString())
            script.setExecutable(true, false)
            val proc = Runtime.getRuntime().exec(arrayOf("su", "-c", "sh " + script.absolutePath))
            proc.waitFor(10, java.util.concurrent.TimeUnit.SECONDS)
            proc.inputStream.bufferedReader().readText()
            ids.size
        }.getOrDefault(0)
    }

    /** 时钟里「本 App 建的那些」自动闹钟（不含手动闹钟）。 */
    private fun ownClockRows(context: Context): List<ClockRow> {
        val owned = ownedLabels(context)
        return readClockRows().filter { it.message in owned }
    }

    /** 删掉本 App 建的全部自动闹钟。手动闹钟标签不同，不会被碰。 */
    private fun purgeOwnAlarms(context: Context) {
        deleteClockRows(ownClockRows(context).map { it.id })
    }

    /**
     * 执行一条 content delete。
     *
     * ★ 为什么写脚本文件而不是直接 su -c "…"：
     *
     *   `content --where` 的条件里必须带引号（`message='上课提醒' AND …`），
     *   而这整条命令又要交给 `su -c`。两层引号 + Runtime.exec 的参数拼接，
     *   实测转义几乎必然出错：命令 exit=0 但一条都没删掉，
     *   表现为「改了闹钟时间，旧的还在」。
     *
     *   改成先把命令写进一个临时脚本，再 `su -c 'sh 脚本路径'`，
     *   引号只出现在脚本内部一层，shell 解析结果稳定。
     */
    private fun runContentDelete(where: String) {
        val script = java.io.File(
            ctxCacheDir ?: return,
            "alarm_purge.sh",
        )
        runCatching {
            // ★ 外层必须用**单引号**包 where，不能双引号。
            //
            //   实测（荣耀时钟 provider）：
            //     --where "message="手动闹钟""   → shell 把内层双引号吃掉，
            //                                     变成 message=手动闹钟，
            //                                     SQLite 当成列名 → 报错 → 一条都没删
            //     --where 'message="手动闹钟"'   → 正确，能删掉
            //
            //   因为 SQL 里字符串要用双引号（单引号会被当标识符），
            //   而 shell 里要保护这层双引号，所以外层只能是单引号。
            script.writeText(
                "content delete --uri content://com.android.deskclock/alarm " +
                    "--where '" + where + "'\n",
            )
            script.setExecutable(true, false)
        }.onFailure { return }

        runCatching {
            val proc = Runtime.getRuntime().exec(
                arrayOf("su", "-c", "sh " + script.absolutePath),
            )
            proc.waitFor(8, java.util.concurrent.TimeUnit.SECONDS)
            val out = proc.inputStream.bufferedReader().readText()
            val err = proc.errorStream.bufferedReader().readText()
            android.util.Log.d(
                "ClassAlarm",
                "purge where=[$where] out=${out.take(100)} err=${err.take(100)}",
            )
        }
    }

    /** 临时脚本存放目录（App 私有缓存，su 可读）。 */
    private var ctxCacheDir: java.io.File? = null

    /**
     * 把刚建出来的闹钟的 closeonce 修成 0，让它变成正常的「只响一次」闹钟。
     *
     * 为什么需要这一步（实测依据）：
     *   am start 交给荣耀时钟自己建，数据库里 closeonce 仍然是 1。
     *   closeonce=1 → 列表里开关灰、文案「仅在 X月X日关闭」；
     *   closeonce=0 → 开关蓝、文案「只响一次」。
     *   两者都会被正常触发响铃，差别只在这条记录的展示语义，
     *   但用户看到灰开关会以为闹钟没开，所以必须修。
     *
     * 用 id 精确定位：先查出该小时/分钟那条的 _id，再按 id update，
     * 避免 where 条件误伤其它闹钟。
     */
    private fun fixCloseOnce(at: LocalDateTime, label: String) {
        // 函数名沿用 fixCloseOnce，但现在同时修 closeonce 与 isautodelete。
        // where 条件必须整体加引号：content 命令按空格切参数，
        // 不加引号会把 "AND" 和 "minutes=45" 当成多余的未知参数，
        // 直接打印 usage 并退出，于是永远查不到 _id。
        // where 里带上 message，避免「同一钟点有别人建的闹钟」时改错条。
        // label 已在 createClockAlarm 里 sanitize 过，这里再兜一次。
        val safe = label.replace("'", "").replace("$", "").replace("`", "")
        val idCmd = "content query --uri content://com.android.deskclock/alarm " +
            "--where 'hour=${at.hour} AND minutes=${at.minute} AND message=\"$safe\"'"
        // 重试 3 次：时钟 App 刚收完 SET_ALARM 时，provider 里可能还没这条记录，
        // 一次查不到就放弃会让 closeonce 永远修不上。
        val id = (1..3).firstNotNullOfOrNull { attempt ->
            runCatching {
                val proc = Runtime.getRuntime().exec(arrayOf("su", "-c", idCmd))
                proc.waitFor(6, java.util.concurrent.TimeUnit.SECONDS)
                val out = proc.inputStream.bufferedReader().readText()
                Regex("""_id=(\d+)""").find(out)?.groupValues?.get(1)
            }.getOrNull().also { if (it == null && attempt < 3) Thread.sleep(500) }
        } ?: return

        // ★ 一次 update 同时修两个字段：
        //
        //   closeonce=0     → 让荣耀时钟把它当「正常闹钟」，而不是
        //                     「仅在 X月X日关闭」的一次性日程（开关变蓝）。
        //   isautodelete=1  → 响完之后时钟 App 自己把这条删掉。
        //
        //   第二条是主人提出的思路，实测确认字段名与取值：
        //     荣耀时钟 provider 里字段叫 isautodelete（对应设置项
        //     「响铃后自动删除」），默认 0、置 1 生效。
        //
        //   为什么这条很关键：原来 plan 为空（明天没课）时只撤了
        //   AlarmManager，时钟 App 里那条会一直留着 ——
        //   主人遇到的「明天没课了，7:45 的闹钟还在」就是这个。
        //   现在再加上"响完自删"，等于双保险：
        //     · 正常响过 → 时钟自己删
        //     · 没响但计划变了 → apply() 里 purgeOwnAlarms() 删
        // ★★ 最关键的修正：alarmtime
        //
        //   SET_ALARM 只传了 HOUR / MINUTES，**没有传日期**。
        //   荣耀时钟收到后按自己的规则排：「从当前时刻往后找最近的那个 hh:mm」。
        //
        //   于是出现主人遇到的现象：
        //     周五 11:16 排「周一 07:45 的课」→ 时钟把 07:45 排到了
        //     明天周六（因为今天 07:45 已过，而时钟不知道要等到周一）。
        //       · App 自己记录 last_signature = 2026-11-30|7:45（周一，正确）
        //       · 时钟数据库里却是 2026-11-28 07:45（周六，错误）
        //     → 周六被闹钟叫醒，而周六根本没课。
        //
        //   修法：创建后立刻把 alarmtime 改成「目标 LocalDateTime」的精确时间戳。
        //   实测 provider 允许写 alarmtime（long），写完时钟 App 按新值触发。
        val targetMs = at.atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        val updCmd = "content update --uri content://com.android.deskclock/alarm/$id " +
            "--bind closeonce:i:0 --bind isautodelete:i:1 --bind alarmtime:l:$targetMs"
        runCatching {
            val proc = Runtime.getRuntime().exec(arrayOf("su", "-c", updCmd))
            proc.waitFor(6, java.util.concurrent.TimeUnit.SECONDS)
            val out = proc.inputStream.bufferedReader().readText()
            android.util.Log.d(
                "ClassAlarm",
                "fixFields id=$id target=$at(${targetMs}) out=${out.take(80)}",
            )
        }
    }

    /**
     * 用 root 查时钟 provider，确认目标时间的闹钟确实存在。
     *
     * ★ 命令必须整体作为一个字符串交给 su -c。
     *   Runtime.exec("su","-c",cmd) 这种分开传参的形式，su 只会执行第一个参数，
     *   或者把整串当单个 token 传下去，导致含空格的 where 条件解析失败。
     *   实测：分开传时 verify 永远返回 false，于是 am 明明成功却被当成失败，
     *   last_error 被写成「su 不可用」，闹钟其实早就建好了。
     */
    private fun verifyAlarmExists(context: Context, at: LocalDateTime): Boolean {
        // where 条件必须整体加引号（实测：不加会打印 usage 直接失败）。
        // 外面这层是 shell，所以用单引号包住，里面的 AND 才不会被切开。
        val cmd = "content query --uri content://com.android.deskclock/alarm " +
            "--where 'hour=${at.hour} AND minutes=${at.minute}'"
        return runCatching {
            val proc = Runtime.getRuntime().exec(arrayOf("su", "-c", cmd))
            proc.waitFor(6, java.util.concurrent.TimeUnit.SECONDS)
            val out = proc.inputStream.bufferedReader().readText()
            out.contains("Row:")
        }.getOrDefault(false)
    }

    /** provider 写入失败时回调，便于 UI 展示原因。 */
    var onProviderFail: ((String) -> Unit)? = null

    /** 记录待建闹钟的完整时间与文案，供前台补建时读取。 */
    fun rememberPending(context: Context, at: LocalDateTime, label: String) {
        context.getSharedPreferences("class_alarm_state", Context.MODE_PRIVATE)
            .edit()
            .putString("pending_at", at.toString())
            .putString("pending_label", label)
            .apply()
    }

    /** 闹钟关掉或时间变化时，清掉去重记录，允许下次重新创建。 */
    fun resetClockAlarmSignature(context: Context) {
        context.getSharedPreferences("class_alarm_state", Context.MODE_PRIVATE)
            .edit().remove("last_signature").apply()
    }

    /**
     * root 是否可用。
     *
     * ★ 为什么要探
     *
     *   建课堂闹钟必须走 `su -c am start`（荣耀时钟的 provider 和 SET_ALARM
     *   都对第三方 uid 抛 SecurityException，只有 shell 身份有豁免）。
     *   没有 root 时开关照样能打开，但闹钟一条也建不出来 ——
     *   用户以为设好了，第二天不响。所以打开开关前先探一次，探不到就明确告知。
     *
     *   判据与 [insertViaRootAm] 内部一致：`su -c id -u` 返回 "0"。
     *   KernelSU 对未授权应用会静默成功但返回非 0，所以只看返回值。
     */
    fun hasRoot(): Boolean = runCatching {
        val p = Runtime.getRuntime().exec(arrayOf("su", "-c", "id -u"))
        val done = p.waitFor(5, java.util.concurrent.TimeUnit.SECONDS)
        if (!done) {
            p.destroy()
            return@runCatching false
        }
        p.inputStream.bufferedReader().readText().trim() == "0"
    }.getOrDefault(false)

    /** 是否已获得精确闹钟权限（Android 12+ 需要用户在设置里单独开）。 */
    fun canScheduleExact(context: Context): Boolean {
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return false
        return if (Build.VERSION.SDK_INT >= 31) am.canScheduleExactAlarms() else true
    }

    /**
     * 跳转到「闹钟和提醒」权限设置页。
     *
     * Android 12+ 的 SCHEDULE_EXACT_ALARM 不是运行时权限，
     * 只能引导用户去系统设置里手动开，代码无法直接申请。
     */
    fun openExactAlarmSettings(context: Context) {
        if (Build.VERSION.SDK_INT < 31) return
        val intents = listOf(
            Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)
                .setData(Uri.parse("package:${context.packageName}")),
            Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM),
            Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                .setData(Uri.parse("package:${context.packageName}")),
        )
        for (i in intents) {
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (runCatching { context.startActivity(i) }.isSuccess) return
        }
    }

    /** 取消已设的闹钟。 */
    /**
     * 关闭自动上课闹钟：把自己建的东西全部清掉。
     *
     * ★ 要清两处，少一处就会留残骸（实测踩过）：
     *   ① AlarmManager 里的唤醒 —— 不取消的话到点还会触发广播；
     *   ② **时钟 App 里的那条闹钟** —— 它是独立数据，
     *      AlarmManager 取消跟它毫无关系。之前只做了 ①，
     *      所以用户关掉开关后，时钟列表里那个 07:45 一直在，
     *      到点照样响，开关等于白关。
     *
     * 另外把去重签名一起清掉，下次打开才会重新建。
     */
    fun cancel(context: Context) {
        ctxCacheDir = context.applicationContext.cacheDir

        // ① 取消 AlarmManager 唤醒（我们自己的兜底闹钟）
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
        if (am != null) {
            runCatching { am.cancel(fireIntent(context)) }
        }

        // ② 删掉时钟 App 里由本 App 建的全部闹钟（按登记表识别）
        purgeOwnAlarms(context)

        // ③ 清去重签名与待建记录
        resetClockAlarmSignature(context)
        context.getSharedPreferences("class_alarm_state", Context.MODE_PRIVATE)
            .edit()
            .remove("pending_at")
            .remove("pending_label")
            .apply()
    }

    private fun fireIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context,
        REQ_CODE,
        Intent(context, ClassAlarmReceiver::class.java).setAction(ACTION_FIRE),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    /**
     * 重新排程：读设置 + 课表，算今天的闹钟，应用，并存回说明文字。
     *
     * 调用时机：
     *   · App 启动
     *   · 设置项变化（开关 / 时间）
     *   · 课表同步完成
     *   · 闹钟响过之后（排下一次）
     */
    suspend fun reschedule(context: Context, store: SettingsStore) {
        val ctx = context.applicationContext
        val settings = store.flow.first()
        if (!settings.autoAlarmEnabled) {
            cancel(ctx)
            store.setAlarmTodayNote("")
            return
        }
        // 课表缓存：filesDir/schedule_cache.json
        // ★ 用 mergedCourses 而不是 cached.courses：
        // 手动添加的课程不在教务缓存里，只看 cached 的话手动课永远排不上闹钟。
        val cached = runCatching { ScheduleCache(ctx).load() }.getOrNull()
        // ★ 只在「课表为空」这个判断上用 mergedCourses，
        //   真正的排课列表在下面按周取，必须走 EffectiveCourses 才能剔除停课。
        val mergedAll = mergedCourses(cached, settings)
        if (mergedAll.isEmpty()) {
            cancel(ctx)
            store.setAlarmTodayNote("课表为空，暂不设闹钟")
            return
        }
        // 当前周由学期起始日推算（复用 TermCalculator，与课表页口径一致）
        // ★ termStartEpochDay 为 0 说明用户还没在「学期设置」里定第一周第一天。
        //   这时无法算周次，传 0 让 plan() 忽略 weeks 过滤，
        //   否则所有课都会被当成「本周没课」，闹钟永远设不上。
        val week = if (settings.termStartEpochDay <= 0L) 0 else {
            runCatching {
                com.schedule.rachelding.data.TermCalculator.weekOf(
                    LocalDate.ofEpochDay(settings.termStartEpochDay),
                )
            }.getOrDefault(0).coerceIn(0, settings.termWeeks)
        }
        // ★ 关键：闹钟要按「本周真正要上的课」排，必须套停课 / 调课规则。
        //   原来直接用 mergedCourses，于是停掉的课照样会设闹钟、照样响。
        //   周次沿用上面算好的 week（0 表示无法确定，EffectiveCourses 内部会跳过周过滤）。
        val effective = com.schedule.rachelding.data.local.EffectiveCourses.forWeek(
            ctx, settings, week,
        )
        // 用户主动删掉的日子 / 关掉的星期几不再排（本地记录，不影响停课/通知）
        val alarmState = runCatching {
            com.schedule.rachelding.data.local.AlarmListStore(ctx).prune()
        }.getOrNull() ?: com.schedule.rachelding.data.local.AlarmListStore.State()
        val plan = plan(
            settings = settings,
            courses = effective,
            week = week,
            periods = settings.periodTimes(),
            skippedDates = alarmState.skipped,
            skippedDows = alarmState.skippedDows,
        )
        // ★ 按天排：只设「最近一个有课的早上」那一条，响过之后重排下一天。
        //   试过「一次铺满一周」：这台机器的时钟 provider 不接受插入（连 root 都 NPE），
        //   只有最近一条能落地，剩下的会失败，反而让人以为排了多天。
        //   回到最朴素的路径：一次一条，靠每次重排续上。
        apply(ctx, settings, plan)
        // 记录待建闹钟，供用户打开设置页（前台）时补建
        plan.triggerAt?.let { rememberPending(ctx, it, "上课提醒") }
        // 写入失败时把原因也显示出来，便于排查
        val err = ctx.getSharedPreferences("class_alarm_state", Context.MODE_PRIVATE)
            .getString("last_error", "").orEmpty()
        val pendingNote = ctx.getSharedPreferences("class_alarm_state", Context.MODE_PRIVATE)
            .getString("pending_note", "").orEmpty()
        val baseNote = pendingNote.ifBlank { plan.note }
        store.setAlarmTodayNote(
            if (err.isBlank()) baseNote else "$baseNote\n（写入时钟失败：$err）"
        )
        // 记录精确闹钟权限状态，设置页据此决定要不要显示「去开启」按钮
        store.setAlarmExactOk(canScheduleExact(ctx))
    }

    /** 后台线程调用版，供广播接收器等非协程环境使用。 */
    fun rescheduleBlocking(context: Context, store: SettingsStore) {
        runBlocking { runCatching { reschedule(context, store) } }
    }

    /** 在协程作用域里异步调用，不阻塞调用方。 */
    fun rescheduleAsync(context: Context, store: SettingsStore) {
        CoroutineScope(Dispatchers.IO).launch {
            runCatching { reschedule(context, store) }
        }
    }

    fun parseHhmm(text: String): LocalTime? = runCatching {
        val parts = text.trim().split(":")
        if (parts.size != 2) return@runCatching null
        LocalTime.of(parts[0].toInt(), parts[1].toInt())
    }.getOrNull()
}

/**
 * 闹钟到点后的接收器。
 *
 * 响铃交给系统闹钟 UI（setAlarmClock 自带），这里只负责：
 *   · 排下一次（明天）的闹钟
 */
class ClassAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        // 只在闹钟触发、开机、时间变更时重排；其余忽略
        if (action !in setOf(
                "com.schedule.rachelding.CLASS_ALARM_FIRE",
                Intent.ACTION_BOOT_COMPLETED,
                Intent.ACTION_TIME_CHANGED,
                Intent.ACTION_TIMEZONE_CHANGED,
                Intent.ACTION_DATE_CHANGED,
            )
        ) return
        // 闹钟刚响过：先把这条已经响完的记录清掉，再排下一次。
        // 不然时钟列表会越积越多（每天一条）。
        if (action == "com.schedule.rachelding.CLASS_ALARM_FIRE") {
            ClassAlarm.purgeFiredAlarms(context)
        }
        val app = context.applicationContext as? com.schedule.rachelding.TimetableApp ?: return
        ClassAlarm.rescheduleAsync(context, app.container.settings)
    }
}
