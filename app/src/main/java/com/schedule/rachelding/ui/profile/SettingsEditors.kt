package com.schedule.rachelding.ui.profile

import androidx.compose.foundation.background
import com.schedule.rachelding.ui.theme.cds.CdsRadius
import com.schedule.rachelding.ui.theme.cds.CdsType
import com.schedule.rachelding.ui.theme.cds.CdsSpace
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.runtime.saveable.rememberSaveable
import com.schedule.rachelding.data.local.AppSettings
import com.schedule.rachelding.ui.MainViewModel
import java.time.LocalDate
import com.schedule.rachelding.data.model.PeriodTime
import com.schedule.rachelding.ui.theme.*
import androidx.compose.foundation.layout.heightIn
import com.schedule.rachelding.ui.common.SyncSystemBarIcons
import com.schedule.rachelding.ui.common.AppAlertDialog

private val TIME_REGEX = Regex("""^([01]?\d|2[0-3]):([0-5]\d)$""")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ProfileEditors(editor: String?, settings: AppSettings, start: LocalDate, model: MainViewModel, dismiss: () -> Unit) {
    // ── 底栏排序与显示：全屏式弹窗，拖动手感与真实底栏同源 ──
    if (editor == "bottombar") {
        val cfg by model.bottomBar.collectAsStateWithLifecycle()
        Dialog(
            onDismissRequest = dismiss,
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        ) {
            SyncSystemBarIcons()
            Column(
                Modifier
                    .fillMaxWidth(0.94f)
                    .clip(RoundedCornerShape(CdsRadius.composer))
                    // ★ 深色适配：原来写死白底，深色模式下弹窗仍是纯白，
                    //   里面的 InkDark 文字（暗色下是浅色）就看不见了。
                    .background(com.schedule.rachelding.ui.theme.cds.CdsSurface.s2)
                    .padding(20.dp),
            ) {
                Text("底栏排序与显示", fontSize = CdsType.titleLg, fontWeight = FontWeight.Bold, color = InkDark)
                Spacer(Modifier.height(CdsSpace.xs))
                Text(
                    "长按拖动调整顺序，把入口拖出底栏即可隐藏",
                    fontSize = CdsType.bodySm, color = InkGray,
                )
                Spacer(Modifier.height(CdsSpace.lg))
                BottomBarEditor(
                    config = cfg,
                    onChange = { model.updateBottomBar(it) },
                )
                Spacer(Modifier.height(CdsSpace.lg))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = dismiss) { Text("完成", color = BrandGreen) }
                }
            }
        }
        return
    }


    // ── 自动闹钟：时间选择 ──
    if (editor == "alarmFirst" || editor == "alarmSecond") {
        val isFirst = editor == "alarmFirst"
        val initial = com.schedule.rachelding.notify.ClassAlarm.parseHhmm(
            if (isFirst) settings.alarmFirstTime else settings.alarmSecondTime
        ) ?: java.time.LocalTime.of(if (isFirst) 7 else 9, if (isFirst) 45 else 40)
        val picker = rememberTimePickerState(
            initialHour = initial.hour,
            initialMinute = initial.minute,
            is24Hour = true,
        )
        AppAlertDialog(
            onDismissRequest = dismiss,
            title = { Text(if (isFirst) "第一大节有课时" else "只有第二大节有课时") },
            text = {
                Column {
                    TimePicker(picker)
                    Spacer(Modifier.height(CdsSpace.sm))
                    Text(
                        if (isFirst) "当天第 1、2 小节（第一大节）有课，就在这个时间响铃"
                        else "第一大节没课、第 3、4 小节（第二大节）有课才用这个时间",
                        fontSize = CdsType.bodySm, color = InkMid,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val text = "%02d:%02d".format(picker.hour, picker.minute)
                    if (isFirst) model.setAlarmFirstTime(text) else model.setAlarmSecondTime(text)
                    dismiss()
                }) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = dismiss) { Text("取消") } },
            containerColor = CardWhite,
        )
    }
    if (editor == "date") {
        val picker = rememberDatePickerState(initialSelectedDateMillis = start.toEpochDay() * 86_400_000L)
        DatePickerDialog(onDismissRequest = dismiss, confirmButton = {
            TextButton(onClick = { picker.selectedDateMillis?.let { model.setTermStartEpochDay(it / 86_400_000L) }; dismiss() }) { Text("确定") }
        }, dismissButton = { TextButton(onClick = dismiss) { Text("取消") } }) {
            DatePicker(picker, title = { Text("第一周第一天", modifier = Modifier.padding(CdsSpace.lg), color = InkDark) })
        }
    }
    if (editor == "nickname") {
        var value by rememberSaveable { mutableStateOf(settings.nickname) }
        AppAlertDialog(onDismissRequest = dismiss, title = { Text("昵称") }, text = {
            Column {
                OutlinedTextField(
                    value, { if (it.length <= 20) value = it }, singleLine = true,
                    label = { Text("首页问候语显示的名字") },
                    placeholder = { Text("留空则用教务姓名") },
                    supportingText = { Text("${value.length}/20") },
                )
                Spacer(Modifier.height(CdsSpace.sm))
                Text("留空时依次回落到教务姓名、学号。", fontSize = CdsType.bodySm, color = InkMid)
            }
        }, confirmButton = {
            TextButton(onClick = { model.setNickname(value); dismiss() }) { Text("保存") }
        }, dismissButton = { TextButton(onClick = dismiss) { Text("取消") } }, containerColor = CardWhite)
    }
    if (editor == "weather") {
        var city by rememberSaveable { mutableStateOf(settings.weatherCity) }
        var lat by rememberSaveable { mutableStateOf(
            if (settings.weatherLat != 0.0) settings.weatherLat.toString() else ""
        ) }
        var lon by rememberSaveable { mutableStateOf(
            if (settings.weatherLon != 0.0) settings.weatherLon.toString() else ""
        ) }
        AppAlertDialog(onDismissRequest = dismiss, title = { Text("天气位置") }, text = {
            Column {
                Text(
                    "默认跟随设备定位。也可以手动填写城市和坐标，定位不可用时用这里的值。",
                    fontSize = CdsType.bodySm, color = InkMid,
                )
                Spacer(Modifier.height(CdsSpace.sm))
                OutlinedTextField(city, { city = it }, singleLine = true,
                    label = { Text("城市名（仅用于显示）") })
                Spacer(Modifier.height(CdsSpace.sm))
                Row(horizontalArrangement = Arrangement.spacedBy(CdsSpace.sm)) {
                    OutlinedTextField(lat, { lat = it }, singleLine = true,
                        label = { Text("纬度") }, modifier = Modifier.weight(1f),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                    OutlinedTextField(lon, { lon = it }, singleLine = true,
                        label = { Text("经度") }, modifier = Modifier.weight(1f),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                }
            }
        }, confirmButton = {
            TextButton(onClick = {
                val la = lat.toDoubleOrNull()
                val lo = lon.toDoubleOrNull()
                if (la != null && lo != null && la in -90.0..90.0 && lo in -180.0..180.0) {
                    model.setWeatherPlace(la, lo, city)
                    dismiss()
                } else if (la == null && lo == null) {
                    model.clearWeatherPlace()
                    dismiss()
                }
            }) { Text("保存") }
        }, dismissButton = {
            Row {
                TextButton(onClick = { model.clearWeatherPlace(); dismiss() }) { Text("跟随定位") }
                TextButton(onClick = dismiss) { Text("取消") }
            }
        }, containerColor = CardWhite)
    }
    if (editor == "periods") PeriodEditorDialog(settings.periodTimes(), dismiss) { model.setPeriodTimes(it); dismiss() }
    if (editor == "weeks") {
        var value by rememberSaveable { mutableStateOf(settings.termWeeks.toString()) }
        var error by remember { mutableStateOf(false) }
        AppAlertDialog(onDismissRequest = dismiss, title = { Text("学期周数") }, text = {
            OutlinedTextField(value, { value = it; error = false }, singleLine = true, label = { Text("4–30 周") }, isError = error,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), supportingText = { if (error) Text("请输入 4–30 的整数") })
        }, confirmButton = { TextButton(onClick = { val weeks = value.toIntOrNull(); if (weeks != null && weeks in 4..30) { model.setTermWeeks(weeks); dismiss() } else error = true }) { Text("保存") } },
            dismissButton = { TextButton(onClick = dismiss) { Text("取消") } }, containerColor = CardWhite)
    }
    if (editor == "theme") {
        AppAlertDialog(onDismissRequest = dismiss, title = { Text("外观") }, text = {
            Column {
                ThemeMode.entries.forEach { mode ->
                    Row(Modifier.fillMaxWidth().clickable { model.setThemeMode(mode); dismiss() }
                        .padding(vertical = CdsSpace.sm), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = ThemeMode.of(settings.themeMode) == mode,
                            onClick = { model.setThemeMode(mode); dismiss() })
                        Text(mode.label, fontSize = CdsType.title, color = InkDark)
                    }
                }
                Spacer(Modifier.height(CdsSpace.md))
                Text("风格", fontSize = CdsType.bodySm, color = InkDark)
                com.schedule.rachelding.ui.theme.StyleMode.entries.forEach { style ->
                    Row(Modifier.fillMaxWidth().clickable { model.setStyleMode(style); dismiss() }
                        .padding(vertical = CdsSpace.sm), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(
                            selected = com.schedule.rachelding.ui.theme.StyleMode.of(settings.styleMode) == style,
                            onClick = { model.setStyleMode(style); dismiss() },
                        )
                        Text(style.label, fontSize = CdsType.title, color = InkDark)
                    }
                }
            }
        }, confirmButton = { TextButton(onClick = dismiss) { Text("关闭") } }, containerColor = CardWhite)
    }
    if (editor == "widget") {
        // 小组件外观：只有深浅三档（透明度功能已按需求移除）。
        // 单独一个对话框，而不是并进「外观」——两者作用对象不同
        // （一个改 App，一个改桌面卡片），混在一起容易让人以为改一处全变。
        AppAlertDialog(
            onDismissRequest = dismiss,
            title = { Text("小组件外观") },
            text = {
                Column {
                    com.schedule.rachelding.widget.WidgetDarkMode.entries.forEach { mode ->
                        Row(
                            Modifier.fillMaxWidth()
                                .clickable { model.setWidgetDarkMode(mode) }
                                .padding(vertical = CdsSpace.sm),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = com.schedule.rachelding.widget
                                    .WidgetDarkMode.of(settings.widgetDarkMode) == mode,
                                onClick = { model.setWidgetDarkMode(mode) },
                            )
                            Column {
                                Text(mode.label, fontSize = CdsType.title, color = InkDark)
                                when (mode) {
                                    com.schedule.rachelding.widget.WidgetDarkMode.System ->
                                        Text("随系统夜间模式自动切换（默认）",
                                            fontSize = CdsType.caption, color = InkGray)
                                    com.schedule.rachelding.widget.WidgetDarkMode.Light ->
                                        Text("无论系统如何，始终用浅色卡片",
                                            fontSize = CdsType.caption, color = InkGray)
                                    com.schedule.rachelding.widget.WidgetDarkMode.Dark ->
                                        Text("无论系统如何，始终用深色卡片",
                                            fontSize = CdsType.caption, color = InkGray)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = dismiss) { Text("完成") } },
            containerColor = CardWhite,
        )
    }
    if (editor == "updateUrl") {
        var url by rememberSaveable { mutableStateOf(settings.updateManifestUrl) }
        AppAlertDialog(
            onDismissRequest = dismiss,
            title = { Text("更新源地址") },
            text = {
                Column {
                    OutlinedTextField(
                        url,
                        { url = it },
                        singleLine = false,
                        minLines = 3,
                        placeholder = { Text("https://example.com/schedr.json") },
                    )
                    Spacer(Modifier.height(CdsSpace.xs))
                    Text(
                        "填一个可匿名访问的 JSON：\n" +
                            "{\"version\":\"2.1.17\",\"url\":\"APK 直链\",\"notes\":\"更新说明\"}\n" +
                            "也支持 GitHub Releases API 的原始返回。",
                        fontSize = CdsType.caption,
                        color = InkGray,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    model.setUpdateManifestUrl(url.trim())
                    dismiss()
                }) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = dismiss) { Text("取消") } },
            containerColor = CardWhite,
        )
    }

    if (editor == "url") {
        var url by rememberSaveable { mutableStateOf(settings.baseUrl) }
        AppAlertDialog(onDismissRequest = dismiss, title = { Text("教务系统地址") }, text = {
            OutlinedTextField(url, { url = it }, singleLine = true, placeholder = { Text("https://jwxt.xxx.edu.cn") })
        }, confirmButton = { TextButton(onClick = { model.setBaseUrl(url.trim().removeSuffix("/")); dismiss() }) { Text("保存") } },
            dismissButton = { TextButton(onClick = dismiss) { Text("取消") } }, containerColor = CardWhite)
    }
}

@Composable
internal fun PeriodEditorDialog(
    initial: List<PeriodTime>,
    onDismiss: () -> Unit,
    onSave: (List<PeriodTime>) -> Unit,
) {
    val periods = remember { initial.sortedBy { it.period } }
    val starts = remember { periods.map { it.startText() }.toMutableStateList() }
    val ends = remember { periods.map { it.endText() }.toMutableStateList() }
    var error by remember { mutableStateOf<String?>(null) }

    AppAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("作息时间", fontWeight = FontWeight.SemiBold) },
        text = {
            Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                for (i in starts.indices) {
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("第${i + 1}节", fontSize = CdsType.body, color = InkMid, modifier = Modifier.width(44.dp))
                        OutlinedTextField(
                            value = starts[i],
                            onValueChange = { starts[i] = it },
                            singleLine = true,
                            modifier = Modifier.width(66.dp),
                            textStyle = MaterialTheme.typography.bodySmall,
                        )
                        Text("  –  ", fontSize = CdsType.body, color = InkGray)
                        OutlinedTextField(
                            value = ends[i],
                            onValueChange = { ends[i] = it },
                            singleLine = true,
                            modifier = Modifier.width(66.dp),
                            textStyle = MaterialTheme.typography.bodySmall,
                        )
                        // 少一节就删这一行；只剩一节时不给删
                        androidx.compose.material3.IconButton(
                            onClick = {
                                if (starts.size > 1) {
                                    starts.removeAt(i)
                                    ends.removeAt(i)
                                }
                            },
                            enabled = starts.size > 1,
                            modifier = Modifier.size(36.dp),
                        ) {
                            androidx.compose.material3.Icon(
                                com.schedule.rachelding.ui.theme.cds.CdsIcons.Delete,
                                contentDescription = "删除本节",
                                tint = if (starts.size > 1) InkGray else InkGray.copy(alpha = 0.28f),
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
                TextButton(onClick = {
                    // 新增的一节接在最后一节后面：+5 分钟开始，40 分钟长
                    val tail = ends.lastOrNull() ?: "08:40"
                    val parts = tail.split(":")
                    val startMin = (parts.getOrNull(0)?.toIntOrNull() ?: 8) * 60 +
                        (parts.getOrNull(1)?.toIntOrNull() ?: 40) + 5
                    val endMin = startMin + 40
                    starts.add("%02d:%02d".format((startMin / 60) % 24, startMin % 60))
                    ends.add("%02d:%02d".format((endMin / 60) % 24, endMin % 60))
                }) { Text("＋ 增加一节", fontSize = CdsType.body, color = BrandGreen) }
                error?.let {
                    Spacer(Modifier.height(CdsSpace.xs))
                    Text(it, fontSize = CdsType.bodySm, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val parsed = mutableListOf<PeriodTime>()
                for (i in starts.indices) {
                    val sm = TIME_REGEX.matchEntire(starts[i].trim())
                    val em = TIME_REGEX.matchEntire(ends[i].trim())
                    if (sm == null || em == null) {
                        error = "时间格式应为 HH:mm，如 08:00"
                        return@TextButton
                    }
                    parsed += PeriodTime(
                        period = i + 1,
                        startHour = sm.groupValues[1].toInt(),
                        startMinute = sm.groupValues[2].toInt(),
                        endHour = em.groupValues[1].toInt(),
                        endMinute = em.groupValues[2].toInt(),
                    )
                }
                onSave(parsed)
            }) { Text("保存", color = BrandGreen) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
        containerColor = CardWhite,
        shape = RoundedCornerShape(CdsRadius.composer),
    )
}
