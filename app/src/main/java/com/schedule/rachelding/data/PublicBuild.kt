package com.schedule.rachelding.data

/**
 * 公开版的构建开关。
 *
 * 「后台保持登录」在公开版里只保留 UI：开关点得动、齿轮点得开，
 * 但一律弹提示，不写设置、不排任务、不启动前台服务。
 * 私有版把 [HEARTBEAT_UI_ONLY] 改 false 即可恢复全部行为。
 */
object PublicBuild {
    const val HEARTBEAT_UI_ONLY = true
}
