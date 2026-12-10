package com.dhuers.app.data.local

import android.content.Context
import org.json.JSONObject
import java.io.File

/**
 * 电费查询的本地配置。密码过 Android Keystore 加密，token 明文（只是会话凭证，70 天过期）。
 * 层级 id 全部存服务端返回的 value，不能存房间号文本——见 PowerApi 注释。
 */
object PowerStore {

    data class Config(
        val account: String = "",
        val passwordEnc: String = "",
        val campusId: String = "",
        val campusName: String = "",
        val buildingId: String = "",
        val buildingName: String = "",
        val floorId: String = "",
        val floorName: String = "",
        val roomId: String = "",
        val roomName: String = "",
        val token: String = "",
        val tokenAt: Long = 0L,
        /** 空调宿舍标识，形如「东苑_东苑10号楼_501」 */
        val airUser: String = "",
        /** 空调宿舍 id，形如「DY-1000-0501」 */
        val airId: String = "",
        val airMoney: String = "",
        val battery: String = "",
        val deviceName: String = "",
        val deviceCode: String = "",
        val meterAt: Long = 0L,
    ) {
        val bound: Boolean get() = campusId.isNotBlank() && buildingId.isNotBlank() &&
            floorId.isNotBlank() && roomId.isNotBlank()

        val ready: Boolean get() = account.isNotBlank() && passwordEnc.isNotBlank() && bound

        val airBound: Boolean get() = airId.isNotBlank() && airUser.isNotBlank()

        val place: String get() = listOf(buildingName, roomName)
            .filter { it.isNotBlank() }
            .joinToString(" ")
    }

    private fun file(context: Context) = File(context.filesDir, "power.json")

    fun load(context: Context): Config {
        val f = file(context)
        if (!f.exists()) return Config()
        return runCatching {
            val o = JSONObject(f.readText())
            Config(
                account = o.optString("account"),
                passwordEnc = o.optString("passwordEnc"),
                campusId = o.optString("campusId"),
                campusName = o.optString("campusName"),
                buildingId = o.optString("buildingId"),
                buildingName = o.optString("buildingName"),
                floorId = o.optString("floorId"),
                floorName = o.optString("floorName"),
                roomId = o.optString("roomId"),
                roomName = o.optString("roomName"),
                token = o.optString("token"),
                tokenAt = o.optLong("tokenAt", 0L),
                airUser = o.optString("airUser"),
                airId = o.optString("airId"),
                airMoney = o.optString("airMoney"),
                battery = o.optString("battery"),
                deviceName = o.optString("deviceName"),
                deviceCode = o.optString("deviceCode"),
                meterAt = o.optLong("meterAt", 0L),
            )
        }.getOrDefault(Config())
    }

    fun save(context: Context, config: Config) {
        val o = JSONObject()
            .put("account", config.account)
            .put("passwordEnc", config.passwordEnc)
            .put("campusId", config.campusId)
            .put("campusName", config.campusName)
            .put("buildingId", config.buildingId)
            .put("buildingName", config.buildingName)
            .put("floorId", config.floorId)
            .put("floorName", config.floorName)
            .put("roomId", config.roomId)
            .put("roomName", config.roomName)
            .put("token", config.token)
            .put("tokenAt", config.tokenAt)
            .put("airUser", config.airUser)
            .put("airId", config.airId)
            .put("airMoney", config.airMoney)
            .put("battery", config.battery)
            .put("deviceName", config.deviceName)
            .put("deviceCode", config.deviceCode)
            .put("meterAt", config.meterAt)
        file(context).writeText(o.toString())
    }

    fun clear(context: Context) {
        runCatching { file(context).delete() }
    }
}
