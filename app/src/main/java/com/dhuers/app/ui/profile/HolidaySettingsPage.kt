package com.dhuers.app.ui.profile

import androidx.compose.foundation.layout.Column
import com.dhuers.app.ui.theme.cds.CdsIcons
import androidx.compose.material.icons.Icons
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.dhuers.app.data.local.AppSettings
import com.dhuers.app.data.local.HolidayRepo
import com.dhuers.app.ui.MainViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 节假日设置（独立页，从「课程表设置」点进来）。
 *
 * 两个总开关分开：
 *   · 法定节假日标注 —— 放假那几天在课表表头标红；
 *   · 调休标注 —— 补班日标「班」，不想要可以单独关掉。
 * 下面是整年清单，点任意一行单独取消 / 恢复那一天的标记。
 */
@Composable
internal fun HolidaySettingsPage(s: AppSettings, viewModel: MainViewModel) {
    val yearNow = java.time.LocalDate.now().year
    val ctx = LocalContext.current
    var holidays by remember(yearNow) {
        mutableStateOf(HolidayRepo.cached(ctx, yearNow).orEmpty())
    }
    var loading by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    val reload: (Boolean) -> Unit = { force ->
        if (!loading) {
            loading = true
            scope.launch {
                holidays = withContext(Dispatchers.IO) { HolidayRepo.load(ctx, yearNow, force) }
                loading = false
            }
        }
    }
    LaunchedEffect(yearNow) { if (holidays.isEmpty()) reload(false) }

    Column {
        SettingsSection {
            SettingsSwitchItem(
                title = "法定节假日标注",
                icon = CdsIcons.Event,
                subtitle = "元旦 / 春节 / 清明等放假日在课表标红",
                checked = s.holidayMark,
                onChange = viewModel::setHolidayMark,
                divider = true,
            )
            SettingsSwitchItem(
                title = "调休标注",
                icon = CdsIcons.Work,
                subtitle = "补班日（周末上课）标「班」",
                checked = s.holidayRestMark,
                onChange = viewModel::setHolidayRestMark,
                divider = true,
            )
            SettingsItem(
                "重新获取 $yearNow 年安排",
                CdsIcons.Refresh,
                subtitle = if (loading) "获取中…"
                else "${holidays.count { it.off }} 天假 · ${holidays.count { !it.off }} 天调休",
            ) { reload(true) }
        }

        if (holidays.isEmpty()) {
            SettingsHint("还没拿到节假日数据：联网点一次「重新获取」，之后离线也能用。")
        } else {
            SettingsSection("$yearNow 年") {
                holidays.forEachIndexed { i, h ->
                    val marked = h.date !in s.holidayHidden
                    SettingsItem(
                        if (h.off) h.name else "调休 · ${h.name}",
                        if (h.off) CdsIcons.Event else CdsIcons.Work,
                        subtitle = h.date,
                        value = if (marked) "标注中" else "已取消",
                        divider = i != holidays.lastIndex,
                    ) { viewModel.toggleHolidayHidden(h.date) }
                }
            }
            SettingsHint("点任意一行可单独取消 / 恢复它在课表上的标记；上面两个开关是整类开关。")
        }
    }
}
