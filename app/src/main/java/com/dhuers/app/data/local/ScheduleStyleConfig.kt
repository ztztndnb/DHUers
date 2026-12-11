package com.dhuers.app.data.local

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
enum class CardSurfaceStyle {
    SHADOW,
    BORDER,
    FLAT,
}

@Serializable
enum class CardBottomStyle {
    FROSTED,
    INLINE,
}

@Serializable
enum class GridLineStyle {
    SOLID,
    DASHED,
    NONE,
}

/**
 * 课程表样式配置。
 *
 * 所有字段默认值均严格对齐 v1.0.2 既有表现，确保老用户升级后零视觉跳变；
 * 序列化为单个 JSON 写入 DataStore，天然纳入 BackupManager 整包备份。
 */
@Serializable
data class ScheduleStyleConfig(
    val paletteId: String = DEFAULT_PALETTE_ID,
    val courseColors: Map<String, String> = emptyMap(),
    val cardCornerDp: Int = 10,
    val cardAlpha: Float = 1.0f,
    val cardSurface: CardSurfaceStyle = CardSurfaceStyle.SHADOW,
    val fontScale: Float = 1.0f,
    val showTeacher: Boolean = true,
    val showPlace: Boolean = true,
    val bottomBarStyle: CardBottomStyle = CardBottomStyle.FROSTED,
    val rowHeightDp: Int = 64,
    val gridLineStyle: GridLineStyle = GridLineStyle.SOLID,
    val showTimeAxis: Boolean = true,
    val showNowLine: Boolean = true,
    val showNonCurrentWeek: Boolean = false,
) {
    fun sanitized(): ScheduleStyleConfig {
        val safePalette = paletteId.takeIf { it in ScheduleStyleCodec.VALID_PALETTE_IDS } ?: DEFAULT_PALETTE_ID
        val safeColors = buildMap {
            courseColors.forEach { (rawName, rawHex) ->
                val name = rawName.trim()
                val hex = ScheduleStyleCodec.normalizeHexColor(rawHex)
                if (name.isNotEmpty() && hex != null) {
                    put(name, hex)
                }
            }
        }
        return copy(
            paletteId = safePalette,
            courseColors = safeColors,
            cardCornerDp = cardCornerDp.coerceIn(MIN_CORNER_DP, MAX_CORNER_DP),
            cardAlpha = cardAlpha.coerceIn(MIN_CARD_ALPHA, MAX_CARD_ALPHA),
            fontScale = fontScale.coerceIn(MIN_FONT_SCALE, MAX_FONT_SCALE),
            rowHeightDp = rowHeightDp.coerceIn(MIN_ROW_HEIGHT_DP, MAX_ROW_HEIGHT_DP),
        )
    }

    fun isDefault(): Boolean = sanitized() == ScheduleStyleConfig()

    fun withCourseColor(courseName: String, hex: String?): ScheduleStyleConfig {
        val key = courseName.trim()
        if (key.isEmpty()) return this
        val next = courseColors.toMutableMap()
        val normalized = ScheduleStyleCodec.normalizeHexColor(hex)
        if (normalized == null) {
            next.remove(key)
        } else {
            next[key] = normalized
        }
        return copy(courseColors = next).sanitized()
    }

    companion object {
        const val DEFAULT_PALETTE_ID = "default"
        const val MIN_CORNER_DP = 0
        const val MAX_CORNER_DP = 16
        const val MIN_CARD_ALPHA = 0.60f
        const val MAX_CARD_ALPHA = 1.00f
        const val MIN_FONT_SCALE = 0.85f
        const val MAX_FONT_SCALE = 1.15f
        const val MIN_ROW_HEIGHT_DP = 48
        const val MAX_ROW_HEIGHT_DP = 84
    }
}

object ScheduleStyleCodec {
    val VALID_PALETTE_IDS: Set<String> = setOf(
        "default",
        "macaron",
        "morandi",
        "vivid",
        "ocean",
        "warm",
    )

    private val hexRegex = Regex("^#[0-9A-Fa-f]{6}$")
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun normalizeHexColor(raw: String?): String? {
        val trimmed = raw?.trim().orEmpty()
        return if (hexRegex.matches(trimmed)) trimmed.uppercase() else null
    }

    fun encode(config: ScheduleStyleConfig): String =
        json.encodeToString(ScheduleStyleConfig.serializer(), config.sanitized())

    fun decode(raw: String?): ScheduleStyleConfig {
        if (raw.isNullOrBlank()) return ScheduleStyleConfig()
        return runCatching {
            json.decodeFromString(ScheduleStyleConfig.serializer(), raw).sanitized()
        }.getOrDefault(ScheduleStyleConfig())
    }
}
