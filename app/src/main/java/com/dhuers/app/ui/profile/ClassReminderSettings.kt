package com.dhuers.app.ui.profile

import androidx.compose.foundation.background
import com.dhuers.app.ui.theme.cds.CdsIcons
import com.dhuers.app.ui.theme.cds.CdsRadius
import com.dhuers.app.ui.theme.cds.CdsType
import com.dhuers.app.ui.theme.cds.CdsSpace
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dhuers.app.ui.MainViewModel
import com.dhuers.app.ui.theme.BrandGreen
import com.dhuers.app.ui.theme.CardWhite
import com.dhuers.app.ui.theme.InkMid

/**
 * 上课提醒设置。
 *
 * ★ 从首页整段搬到「我的 → 课程表设置」。
 *
 *   首页要放的是「今天要干什么」，提醒属于一年点两次的配置项，
 *   压在时间轴最下面只会让首屏多滚一屏。搬走之后两页各归其位：
 *   首页管当下，课程表设置管规则。
 *
 * 依赖全部来自同一个 ViewModel，所以搬家只是换了个调用点，
 * 开关状态与后台服务的联动完全没动。
 */
@Composable
internal fun ClassReminderSettings(viewModel: MainViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val s = state.settings
    // 通知权限被拒时开关会亮着但不响，这里给一句实话
    val ctx = LocalContext.current
    val notificationsOff = rememberNotificationsBlocked(ctx)

    SettingsSection("上课提醒") {
        SettingsSwitchItem(
            "开启上课提醒",
            CdsIcons.NotificationsActive,
            "课前与上课时通过通知提醒",
            s.classReminderEnabled,
            viewModel::setClassReminderEnabled,
            divider = s.classReminderEnabled,
        )
        if (s.classReminderEnabled) {
            SettingsSwitchItem(
                "课前提醒",
                CdsIcons.AccessTime,
                "提前 ${s.classReminderAdvanceMinutes} 分钟提醒",
                s.classReminderBefore,
                viewModel::setClassReminderBefore,
                divider = true,
            )
            SettingsSwitchItem(
                "上课提醒",
                CdsIcons.NotificationsActive,
                "上课时刻提醒",
                s.classReminderOnStart,
                viewModel::setClassReminderOnStart,
                divider = true,
            )
            SettingsSwitchItem(
                "下课提醒",
                CdsIcons.AccessTime,
                "下课时提醒",
                s.classReminderOnEnd,
                viewModel::setClassReminderOnEnd,
                divider = true,
            )
            SettingsValue("提前时间", "${s.classReminderAdvanceMinutes} 分钟", InkMid)
            Row(
                Modifier.fillMaxWidth().padding(horizontal = CdsSpace.lg, vertical = CdsSpace.xs),
                horizontalArrangement = Arrangement.spacedBy(CdsSpace.sm),
            ) {
                listOf(5, 10, 15, 30).forEach { m ->
                    AdvanceChip(
                        text = "$m 分钟",
                        selected = s.classReminderAdvanceMinutes == m,
                        onClick = { viewModel.setClassReminderAdvance(m) },
                    )
                }
            }
            SettingsHint("提醒通过通知栏常驻显示：课前自动高亮并振动，上课中显示进度与剩余分钟。无需精确闹钟权限。")
            if (notificationsOff) {
                SettingsHint("系统通知权限当前是关闭的，开到这里也不会弹出提醒，需要到系统设置里允许通知。", error = true)
            }
        }
    }
}

/** 通知权限是否被关掉（仅用于提示，不拦开关） */
@Composable
private fun rememberNotificationsBlocked(ctx: android.content.Context): Boolean {
    if (android.os.Build.VERSION.SDK_INT < 33) return false
    return androidx.compose.runtime.remember(ctx) {
        val nm = ctx.getSystemService(android.app.NotificationManager::class.java)
        nm?.areNotificationsEnabled()?.not() ?: false
    }
}

/**
 * 提前时间胶囊。
 *
 * ★ 深色模式修正：原来选中态用 `background(InkDark)` + `color(White)`，
 *   而 InkDark 在深色模式下是近白色（#EFEFF2），
 *   于是「白底白字」完全读不出来。浅色模式刚好反过来才碰巧正确。
 *
 *   现在改用品牌色做主色：选中 = 深蓝底白字（明暗都成立），
 *   未选中 = 卡片色 + 次级文字。这也是 CDS 的 fill-brand 用法。
 */
@Composable
private fun AdvanceChip(text: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(CdsRadius.xl))
            .background(if (selected) BrandGreen else CardWhite)
            .then(
                if (selected) Modifier
                else Modifier.border(
                    0.5.dp,
                    com.dhuers.app.ui.theme.cds.CdsBorder.hairline,
                    RoundedCornerShape(CdsRadius.xl),
                )
            )
            .clickable(onClick = onClick)
            .padding(horizontal = CdsSpace.md, vertical = CdsSpace.sm),
    ) {
        Text(
            text,
            fontSize = CdsType.bodySm,
            color = if (selected) Color.White else InkMid,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        )
    }
}
