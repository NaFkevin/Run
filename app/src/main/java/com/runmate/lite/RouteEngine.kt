package com.runmate.lite

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * 轨迹引擎：给定经过的时间，输出 WGS-84 坐标、速度、航向。
 *
 * 设计目标是"不像机器"：
 *  - 横向漂移让每圈不重合（真人每圈差 2-6 m）
 *  - 速度三段式：起步加速 / 巡航带 4% 慢漂移 / 收尾降速
 *  - 位置叠加平滑随机游走噪声，不是白噪声
 *  - 每约 400 m 故意漏一帧，模拟 GPS 丢点
 */
class RouteEngine(
    private val geo: TrackGeometry,
    private val baseKmh: Double,
    private val targetM: Double,
    private val clockwise: Boolean,
    private val lat0: Double,
    private val lon0: Double
) {

    companion object {
        private const val WARMUP_SEC = 18.0
        private const val COOLDOWN_SEC = 30.0
        private const val M_PER_DEG_LAT = 111320.0
    }

    private val baseMps = baseKmh / 3.6

    /** 已跑距离（沿跑道的弧长，m） */
    var traveled: Double = 0.0
        private set

    var finished: Boolean = false
        private set

    /** 本帧是否应丢点（不写入系统） */
    var dropThisFrame: Boolean = false
        private set

    private val startOffset = Random.nextDouble(-8.0, 26.0)
    private var walk = 0.0
    private var jx = 0.0
    private var jy = 0.0
    private var nextDropAt = Random.nextDouble(380.0, 425.0)

    var lat: Double = lat0
        private set
    var lon: Double = lon0
        private set
    var speedMps: Double = 0.0
        private set
    var bearing: Double = 0.0
        private set

    private fun smoothstep(x: Double): Double {
        val t = x.coerceIn(0.0, 1.0)
        return t * t * (3 - 2 * t)
    }

    private fun speedAt(tSec: Double): Double {
        if (tSec < WARMUP_SEC) return baseMps * smoothstep(tSec / WARMUP_SEC)
        val remain = targetM - traveled
        val remainSec = if (baseMps > 0.01) remain / baseMps else 0.0
        if (remainSec < COOLDOWN_SEC) {
            val k = (remainSec / COOLDOWN_SEC).coerceIn(0.0, 1.0)
            return baseMps * (0.81 + 0.19 * k)
        }
        // 4% 慢漂移，周期 37 s
        return baseMps * (1.0 + 0.04 * sin(2 * PI * tSec / 37.0))
    }

    /** 横向漂移：多周期正弦叠加 + 平滑游走，范围约 ±0.9 m */
    private fun laneOffset(tSec: Double): Double {
        walk = 0.86 * walk + 0.14 * Random.nextDouble(-1.0, 1.0) * 0.35
        return 0.35 * sin(2 * PI * tSec / 137.0) +
            0.18 * sin(2 * PI * tSec / 53.0 + 1.7) +
            walk
    }

    private fun updateJitter() {
        jx = 0.82 * jx + 0.18 * Random.nextDouble(-1.0, 1.0) * 0.30
        jy = 0.82 * jy + 0.18 * Random.nextDouble(-1.0, 1.0) * 0.30
    }

    /** 推进一帧，dtSec 为距上一帧的秒数 */
    fun step(tSec: Double, dtSec: Double) {
        if (finished) return

        speedMps = speedAt(tSec)
        traveled += speedMps * dtSec
        if (traveled >= targetM) {
            traveled = targetM
            finished = true
        }

        // 丢点判定
        dropThisFrame = false
        if (traveled >= nextDropAt) {
            dropThisFrame = true
            nextDropAt += Random.nextDouble(380.0, 425.0)
        }

        val s = startOffset + if (clockwise) -traveled else traveled
        // sample 返回 [x, y, tx, ty, bearingDeg]
        val p = geo.sample(s)
        val offset = laneOffset(tSec)
        updateJitter()

        // 法向量 = 切向 (tx, ty) 逆时针旋转 90° -> (-ty, tx)
        val nx = -p[3]
        val ny = p[2]
        val x = p[0] + nx * offset + jx
        val y = p[1] + ny * offset + jy

        lat = lat0 + (Prefs.offLatM + y) / M_PER_DEG_LAT
        lon = lon0 + (Prefs.offLonM + x) / (M_PER_DEG_LAT * cos(Math.toRadians(lat0)))
        // 几何按逆时针生成；顺时针跑时航向要转 180°
        bearing = if (clockwise) (p[4] + 180.0) % 360.0 else p[4]
    }

    fun laps(): Double = if (geo.lap <= 0.0) 0.0 else traveled / geo.lap
}
