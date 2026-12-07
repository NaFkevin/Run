package com.runmate.lite

import android.content.Context
import android.content.SharedPreferences

/**
 * 全局配置。跨 Activity / Service 共享，Service 启动时重新 init 保证拿最新值。
 */
object Prefs {
    private const val NAME = "runmate"
    private lateinit var sp: SharedPreferences

    var lat0: Double = 41.9263080
    var lon0: Double = 123.4019255
    var speedKmh: Double = 8.0
    var targetM: Double = 2020.0
    var lane: Int = 2
    var spm: Int = 140
    var clockwise: Boolean = true
    var mockNetwork: Boolean = false

    fun init(c: Context) {
        sp = c.applicationContext.getSharedPreferences(NAME, Context.MODE_PRIVATE)
        lat0 = sp.getFloat("lat0", 41.9263080f).toDouble()
        lon0 = sp.getFloat("lon0", 123.4019255f).toDouble()
        speedKmh = sp.getFloat("speedKmh", 8.0f).toDouble()
        targetM = sp.getFloat("targetM", 2020f).toDouble()
        lane = sp.getInt("lane", 2)
        spm = sp.getInt("spm", 140)
        clockwise = sp.getBoolean("clockwise", true)
        mockNetwork = sp.getBoolean("mockNetwork", false)
    }

    fun save() {
        if (!::sp.isInitialized) return
        sp.edit()
            .putFloat("lat0", lat0.toFloat())
            .putFloat("lon0", lon0.toFloat())
            .putFloat("speedKmh", speedKmh.toFloat())
            .putFloat("targetM", targetM.toFloat())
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
    val finished: Boolean
) {
    val km: Double get() = traveledM / 1000.0
    val paceSecPerKm: Double get() = if (speedMps > 0.1) 1000.0 / speedMps else 0.0
    val paceText: String get() {
        if (paceSecPerKm <= 0.0) return "--'--\""
        val m = (paceSecPerKm / 60).toInt()
        val s = (paceSecPerKm % 60).toInt()
        return String.format("%d'%02d\"", m, s)
    }
}
