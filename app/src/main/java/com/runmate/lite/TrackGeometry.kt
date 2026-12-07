package com.runmate.lite

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 标准 400 m 跑道几何：直道 84.39 m × 2 + 弯道半径 36.5 m。
 * 顶点按顺时针顺序生成（x 向东、y 向北，单位 m，原点在场地中心）。
 */
class TrackGeometry(val lane: Int) {

    companion object {
        const val STRAIGHT = 84.39
        const val R0 = 36.5
        const val LANE_W = 1.22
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

        // 1) 下直道：(-S/2,-r) -> (+S/2,-r)，8 个点
        for (i in 0 until 8) {
            val t = i / 7.0
            px.add(-STRAIGHT / 2 + STRAIGHT * t)
            py.add(-r)
        }
        // 2) 右弯：圆心 (S/2,0)，-90° -> +90°，10 个点（含两端）
        for (i in 1..10) {
            val a = -Math.PI / 2 + Math.PI * (i / 10.0)
            px.add(STRAIGHT / 2 + r * cos(a))
            py.add(r * sin(a))
        }
        // 3) 上直道：(+S/2,+r) -> (-S/2,+r)，中间 7 个点
        for (i in 1 until 8) {
            val t = i / 7.0
            px.add(STRAIGHT / 2 - STRAIGHT * t)
            py.add(r)
        }
        // 4) 左弯：圆心 (-S/2,0)，+90° -> +270°，10 个点
        for (i in 1..10) {
            val a = Math.PI / 2 + Math.PI * (i / 10.0)
            px.add(-STRAIGHT / 2 + r * cos(a))
            py.add(r * sin(a))
        }

        xs = px.toDoubleArray()
        ys = py.toDoubleArray()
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
        val bearing = ((Math.toDegrees(atan2(dx, dy)) + 360.0) % 360.0).toFloat()
        return doubleArrayOf(x, y, dx, dy, bearing.toDouble())
    }
}
