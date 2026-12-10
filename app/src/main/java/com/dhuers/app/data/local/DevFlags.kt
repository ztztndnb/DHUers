package com.dhuers.app.data.local

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * 隐藏开关（开发者模式）。
 *
 * 为什么不用 DataStore：这里只有两个布尔，而且要在「设置页长按 → 输密码」这种
 * 一次性交互里立刻生效。SharedPreferences 足够，读出来之后转成 Compose 的
 * mutableStateOf，界面才能在没有 Flow 的情况下重组。
 *
 * 口令放在 [PASSWORD]，改这里即可；不要把它写进 README 或更新说明里 ——
 * 它的作用是「别让普通用户误触」，不是安全边界。
 */
object DevFlagsState {

    /** 开发者模式口令 */
    const val PASSWORD = "RachelDing"

    private const val KEY_DEV = "devMode"
    private const val KEY_HOME = "showHome"

    private var prefs: SharedPreferences? = null

    var devMode by mutableStateOf(false)
        private set

    /** 「回家」日历：默认隐藏，开发者模式里手动打开 */
    var showHome by mutableStateOf(false)
        private set

    fun init(context: Context) {
        if (prefs != null) return
        val sp = context.applicationContext.getSharedPreferences("dev_flags", Context.MODE_PRIVATE)
        prefs = sp
        devMode = sp.getBoolean(KEY_DEV, false)
        showHome = sp.getBoolean(KEY_HOME, false)
    }

    /** 口令正确则打开开发者模式 */
    fun unlock(password: String): Boolean {
        if (password.trim() != PASSWORD) return false
        devMode = true
        prefs?.edit()?.putBoolean(KEY_DEV, true)?.apply()
        return true
    }

    fun updateShowHome(enabled: Boolean) {
        showHome = enabled
        prefs?.edit()?.putBoolean(KEY_HOME, enabled)?.apply()
    }

    /** 关掉开发者模式，顺手把隐藏功能一起收回去 */
    fun lock() {
        devMode = false
        showHome = false
        prefs?.edit()?.putBoolean(KEY_DEV, false)?.putBoolean(KEY_HOME, false)?.apply()
    }
}
