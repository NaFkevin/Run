package com.runmate.lite

import android.content.Context
import android.hardware.camera2.CameraManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator

/**
 * 刷脸提醒。
 *
 * 不需要 CAMERA 权限：CameraManager.registerAvailabilityCallback 会在"其他应用占用相机"
 * 时回调 onCameraUnavailable，正好对应刷脸那一刻。触发后震动三长，提醒本人去刷脸。
 */
class CamWatcher(private val ctx: Context) {

    private val cm = ctx.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private val vibrator = ctx.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
    private var lastFire = 0L
    private var registered = false

    private val cb = object : CameraManager.AvailabilityCallback() {
        override fun onCameraUnavailable(cameraId: String) = fire()
        override fun onCameraOpened(cameraId: String) = fire()
    }

    fun start() {
        if (registered) return
        runCatching {
            cm.registerAvailabilityCallback(cb, Handler(Looper.getMainLooper()))
            registered = true
        }
    }

    fun stop() {
        if (!registered) return
        runCatching { cm.unregisterAvailabilityCallback(cb) }
        registered = false
    }

    private fun fire() {
        val now = SystemClock.elapsedRealtime()
        if (now - lastFire < 8000) return
        lastFire = now
        runCatching {
            vibrator.vibrate(
                VibrationEffect.createWaveform(longArrayOf(0, 400, 150, 400, 150, 700), -1)
            )
        }
    }
}
