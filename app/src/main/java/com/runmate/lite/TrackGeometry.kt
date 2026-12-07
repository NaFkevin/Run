package com.runmate.lite

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 标准 400 m 跑道几何：直道 84.39 m × 2 + 弯道半径 36.5 m。
 *
 * 坐标系：x 向东、y 向北，原点在场地几何中心，单位米。
 * 场地长轴沿**南北**方向（两条直道在东、西两侧）——这是国内田径场的标准朝向，
 * 也是沈阳航空航天大学北区操场的实测朝向（OSM 内场 109.1 m × 69.5 m）。
 * 实测长轴偏 0.6°（北端略偏东），用 ROT_DEG 补偿。
 *
 * 顶点按逆时针顺序生成。
 */
class TrackGeometry(val lane: Int) {

    companion object {
        const val STRAIGHT = 84.39
        const val R0 = 36.5
        const val LANE_W = 1.22

        /** 长轴相对正北的偏角（度），负值表示顺时针偏。实测 -0.6° */
        const val ROT_DEG = -0.6
    }

    private val r: Double = R0 + LANE_W * (lane.coerceIn(1, 8) - 1)

    val xs: DoubleArray
    val ys: DoubleArray
    /** 累计弧长，长度 = 顶点数 + 1，末项 = 一圈长度 */
    val cum: DoubleArray
    val lap: Double

    init {
        val px = ArrayList<Double>(40)
        val py = ArrayList<Double>(40)
        val half = STRAIGHT / 2

        // 1) 东直道：(+r, -S/2) -> (+r, +S/2)
        for (i in 0 until 8) {
            val t = i / 7.0
            px.add(r)
            py.add(-half + STRAIGHT * t)
        }
        // 2) 北弯：圆心 (0, +S/2)，0° -> 180°
        for (i in 1..10) {
            val a = PI * (i / 10.0)
            px.add(r * cos(a))
            py.add(half + r * sin(a))
        }
        // 3) 西直道：(-r, +S/2) -> (-r, -S/2)
        for (i in 1 until 8) {
            val t = i / 7.0
            px.add(-r)
            py.add(half - STRAIGHT * t)
        }
        // 4) 南弯：圆心 (0, -S/2)，180° -> 360°
        for (i in 1..10) {
            val a = PI + PI * (i / 10.0)
            px.add(r * cos(a))
            py.add(-half + r * sin(a))
        }

        // 整体旋转到实际朝向
        val rot = Math.toRadians(ROT_DEG)
        val cr = cos(rot)
        val sr = sin(rot)
        xs = DoubleArray(px.size) { i -> px[i] * cr - py[i] * sr }
        ys = DoubleArray(py.size) { i -> px[i] * sr + py[i] * cr }

        val n = xs.size
        cum = DoubleArray(n + 1)
        for (i in 0 until n) {
            val j = (i + 1) % n
            cum[i + 1] = cum[i] + hypot(xs[j] - xs[i], ys[j] - ys[i])
        }
        lap = cum[n]
    }

    private fun wrap(s: Double): Double {
        var v = s % lap
        if (v < 0) v += lap
        return v
    }

    /** 该弧长处的段索引（0..n-1） */
    private fun segmentIndex(s: Double): Int {
        var lo = 0
        var hi = cum.size - 1
        while (lo < hi - 1) {
            val mid = (lo + hi) / 2
            if (cum[mid] <= s) lo = mid else hi = mid
        }
        return lo
    }

    /**
     * 采样：返回 [x, y, 单位切向 dx, 单位切向 dy, 航向角(度)]
     * 航向角 = atan2(东分量, 北分量)，与 android.location.Location.getBearing 一致。
     */
    fun sample(sIn: Double): DoubleArray {
        val s = wrap(sIn)
        val i = segmentIndex(s).coerceAtMost(xs.size - 1)
        val j = (i + 1) % xs.size
        val segLen = cum[i + 1] - cum[i]
        val t = if (segLen <= 1e-9) 0.0 else (s - cum[i]) / segLen
        val x = xs[i] + (xs[j] - xs[i]) * t
        val y = ys[i] + (ys[j] - ys[i]) * t
        var dx = xs[j] - xs[i]
        var dy = ys[j] - ys[i]
        val len = sqrt(dx * dx + dy * dy).coerceAtLeast(1e-9)
        dx /= len
        dy /= len
        val bearing = ((Math.toDegrees(atan2(dx, dy)) + 360.0) % 360.0)
        return doubleArrayOf(x, y, dx, dy, bearing)
    }
}
