package com.runmate.lite

import android.content.Context
import android.hardware.camera2.CameraManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock

/**
 * 刷脸提醒（已取消震动）。
 *
 * 不需要 CAMERA 权限：CameraManager.registerAvailabilityCallback 会在"其他应用独占相机"
 * 时回调 onCameraUnavailable，正好对应刷脸那一刻。触发后只通知界面与通知栏。
 */
class CamWatcher(ctx: Context, private val onFaceNeeded: () -> Unit) {

    private val cm = ctx.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private var lastFire = 0L
    private var registered = false

    private val cb = object : CameraManager.AvailabilityCallback() {
        override fun onCameraUnavailable(cameraId: String) = fire()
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
        runCatching { onFaceNeeded() }
    }
}
