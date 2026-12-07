package com.schedule.rachelding.data

import com.schedule.rachelding.BuildConfig

/**
 * 构建形态开关。
 *
 * 公开构建（默认）：后台保持登录只保留 UI，点击弹提示，不产生任何行为。
 * 私有构建：`./gradlew assembleRelease -PprivateBuild=true` → 功能完整可用。
 *
 * 用构建参数而不是改代码，是为了让公开版与自用版共用同一份源码，
 * 不产生分支分叉，也就不存在合并冲突。
 */
object PublicBuild {
    /** true = 仅展示（公开版）；false = 功能可用（私有构建）。 */
    val HEARTBEAT_UI_ONLY: Boolean get() = !BuildConfig.PRIVATE_BUILD
}
