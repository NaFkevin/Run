package com.runmate.lite

import android.os.Handler
import android.os.Looper
import kotlin.random.Random

/**
 * 步频记账器。已按需求取消震动：只按节奏推进计数器，界面用闪烁圆点给节奏。
 */
class CadenceTicker(private val spm: Int) {

    private val handler = Handler(Looper.getMainLooper())
    private val periodMs: Long = if (spm <= 0) 429L else (60000.0 / spm).toLong()

    var steps: Int = 0
        private set

    private var running = false

    private val task = object : Runnable {
        override fun run() {
            if (!running) return
            steps++
            handler.postDelayed(this, periodMs + Random.nextInt(-6, 7))
        }
    }

    fun start() {
        if (running) return
        running = true
        steps = 0
        handler.postDelayed(task, periodMs)
    }

    fun stop() {
        running = false
        handler.removeCallbacks(task)
    }

    fun expectedSteps(elapsedSec: Double): Double = elapsedSec * spm / 60.0
}
