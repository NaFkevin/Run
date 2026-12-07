package com.runmate.lite

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import kotlin.random.Random

/**
 * 步频节拍器：用震动打拍子，让使用者跟着摇手机。
 * 免 root 改不了传感器，所以步数必须由真实动作产生，这里只负责给节奏 + 记账。
 */
class CadenceTicker(ctx: Context, private val spm: Int) {

    private val handler = Handler(Looper.getMainLooper())
    private val vibrator = ctx.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
    private val periodMs: Long = if (spm <= 0) 429L else (60000.0 / spm).toLong()

    var steps: Int = 0
        private set
    private var running = false

    private val task = object : Runnable {
        override fun run() {
            if (!running) return
            pulse()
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

    private fun pulse() {
        runCatching {
            vibrator.vibrate(VibrationEffect.createOneShot(45, 190))
        }
    }
}
