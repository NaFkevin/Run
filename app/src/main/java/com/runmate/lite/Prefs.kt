package com.runmate.lite

import android.content.Context
import android.content.SharedPreferences

/**
 * 全局配置。跨 Activity / Service 共享，Service 启动时重新 init 保证拿最新值。
 *
 * 中心点取自 OSM 场地四角节点（way 1004353567）算出的几何中心：
 *   北区田径场内场足球场 109.1 m × 69.5 m，中心 = 41.9263196, 123.4019289
 * 若蓝点仍偏出跑道，用界面上的方向键按米微调 offLatM / offLonM。
 */
object Prefs {
    private const val NAME = "runmate"
    private lateinit var sp: SharedPreferences

    var lat0: Double = 41.9263196
    var lon0: Double = 123.4019289
    var offLatM: Double = 0.0
    var offLonM: Double = 0.0
    var speedKmh: Double = 8.0
    var targetM: Double = 2020.0
    var lane: Int = 2
    var spm: Int = 140
    var clockwise: Boolean = true
    var mockNetwork: Boolean = false

    fun init(c: Context) {
        sp = c.applicationContext.getSharedPreferences(NAME, Context.MODE_PRIVATE)
        lat0 = getD("lat0", 41.9263196)
        lon0 = getD("lon0", 123.4019289)
        offLatM = getD("offLatM", 0.0)
        offLonM = getD("offLonM", 0.0)
        speedKmh = getD("speedKmh", 8.0)
        targetM = getD("targetM", 2020.0)
        lane = sp.getInt("lane", 2)
        spm = sp.getInt("spm", 140)
        clockwise = sp.getBoolean("clockwise", true)
        mockNetwork = sp.getBoolean("mockNetwork", false)
    }

    private fun getD(key: String, def: Double): Double {
        val bits = sp.getLong("${key}_bits", java.lang.Double.doubleToRawLongBits(def))
        return java.lang.Double.longBitsToDouble(bits)
    }

    fun save() {
        if (!::sp.isInitialized) return
        sp.edit()
            .putLong("lat0_bits", java.lang.Double.doubleToRawLongBits(lat0))
            .putLong("lon0_bits", java.lang.Double.doubleToRawLongBits(lon0))
            .putLong("offLatM_bits", java.lang.Double.doubleToRawLongBits(offLatM))
            .putLong("offLonM_bits", java.lang.Double.doubleToRawLongBits(offLonM))
            .putLong("speedKmh_bits", java.lang.Double.doubleToRawLongBits(speedKmh))
            .putLong("targetM_bits", java.lang.Double.doubleToRawLongBits(targetM))
            .putInt("lane", lane)
            .putInt("spm", spm)
            .putBoolean("clockwise", clockwise)
            .putBoolean("mockNetwork", mockNetwork)
            .apply()
    }
}

/** 服务 → 界面 的单进程事件总线，避免引入 androidx。 */
object TripBus {
    var listener: ((TripInfo) -> Unit)? = null
}

data class TripInfo(
    val traveledM: Double,
    val speedMps: Double,
    val steps: Int,
    val expectedSteps: Double,
    val running: Boolean,
    val finished: Boolean,
    val needFace: Boolean = false
) {
    val km: Double get() = traveledM / 1000.0
    val paceSecPerKm: Double get() = if (speedMps > 0.1) 1000.0 / speedMps else 0.0
    val paceText: String get() {
        if (paceSecPerKm <= 0.0) return "--'--\""
        val m = (paceSecPerKm / 60).toInt()
        val s = (paceSecPerKm % 60).toInt()
        return String.format("%d'%02d\"", m, s)
    }
    /** 步数偏差（%），正数表示步多于应有 */
    val stepBiasPct: Double get() =
        if (expectedSteps > 1.0) (steps - expectedSteps) / expectedSteps * 100.0 else 0.0
}
