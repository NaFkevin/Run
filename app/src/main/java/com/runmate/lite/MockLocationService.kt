package com.runmate.lite

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.Criteria
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import kotlin.random.Random

/**
 * 前台服务：1 Hz 把 RouteEngine 算出的坐标写进系统模拟位置。
 *
 * 只用 LocationManager 的 test provider —— 这是免 root 唯一合法的定位注入通道。
 * 全程不申请联网权限，不 hook 任何进程。
 */
class MockLocationService : Service() {

    companion object {
        private const val TAG = "RunMateLite"
        private const val CH_ID = "runmate_trip"
        private const val NOTIF_ID = 1001
        const val ACTION_START = "com.runmate.lite.START"
    }

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var lm: LocationManager
    private var engine: RouteEngine? = null
    private var ticker: CadenceTicker? = null
    private var cam: CamWatcher? = null
    private var wl: PowerManager.WakeLock? = null
    private var startMs = 0L
    private var lastMs = 0L
    private var running = false
    private var gpsAdded = false
    private var netAdded = false
    /** 刷脸提示的有效期（elapsedRealtime），0 表示无 */
    private var faceUntil = 0L

    private val loop = object : Runnable {
        override fun run() {
            if (!running) return
            val now = SystemClock.elapsedRealtime()
            val dt = ((now - lastMs).coerceAtLeast(1L)) / 1000.0
            lastMs = now
            val t = (now - startMs) / 1000.0

            val e = engine
            if (e != null) {
                e.step(t, dt)
                if (!e.dropThisFrame) {
                    push(e.lat, e.lon, e.speedMps, e.bearing)
                }
                val tk = ticker
                notifyProgress(e, tk, t)
                if (e.finished) {
                    finishTrip()
                    return
                }
            }
            handler.postDelayed(this, (1000 + Random.nextInt(-120, 121)).toLong())
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Prefs.init(this)
        startForegroundCompat()
        if (running) return START_NOT_STICKY

        lm = getSystemService(Context.LOCATION_SERVICE) as LocationManager

        val geo = TrackGeometry(Prefs.lane)
        engine = RouteEngine(
            geo = geo,
            baseKmh = Prefs.speedKmh,
            targetM = Prefs.targetM,
            clockwise = Prefs.clockwise,
            lat0 = Prefs.lat0,
            lon0 = Prefs.lon0
        )

        if (!addProviders()) {
            TripBus.listener?.invoke(TripInfo(0.0, 0.0, 0, 0.0, false, true))
            stopSelf()
            return START_NOT_STICKY
        }

        ticker = CadenceTicker(Prefs.spm).also { it.start() }
        cam = CamWatcher(this) {
            faceUntil = SystemClock.elapsedRealtime() + 20_000
        }.also { it.start() }

        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "runmate:trip").also {
            it.setReferenceCounted(false)
            runCatching { it.acquire(60 * 60 * 1000L) }
        }

        startMs = SystemClock.elapsedRealtime()
        lastMs = startMs
        running = true
        handler.postDelayed(loop, 200)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        teardown()
        super.onDestroy()
    }

    // ---------- 定位 provider ----------

    private fun addProviders(): Boolean {
        var ok = false
        ok = try {
            lm.addTestProvider(
                LocationManager.GPS_PROVIDER,
                false, false, false, false,
                true, true, true,
                Criteria.POWER_LOW,
                Criteria.ACCURACY_FINE            )
            lm.setTestProviderEnabled(LocationManager.GPS_PROVIDER, true)
            gpsAdded = true
            true
        } catch (e: SecurityException) {
            Log.e(TAG, "addTestProvider(gps) 失败：未选为模拟位置应用", e)
            false
        } catch (e: Exception) {
            Log.e(TAG, "addTestProvider(gps) 异常", e)
            false
        }

        if (Prefs.mockNetwork) {
            try {
                lm.addTestProvider(
                    LocationManager.NETWORK_PROVIDER,
                    false, false, false, false,
                    true, true, true,
                    Criteria.POWER_LOW,
                    Criteria.ACCURACY_COARSE
                )
                lm.setTestProviderEnabled(LocationManager.NETWORK_PROVIDER, true)
                netAdded = true
            } catch (e: Exception) {
                Log.w(TAG, "addTestProvider(network) 失败，忽略", e)
            }
        }
        return ok
    }

    private fun push(lat: Double, lon: Double, speedMps: Double, bearing: Double) {
        val now = System.currentTimeMillis()
        val elapsedNanos = SystemClock.elapsedRealtimeNanos()
        val loc = Location(LocationManager.GPS_PROVIDER).apply {
            latitude = lat
            longitude = lon
            altitude = 45.0 + Random.nextDouble(-0.6, 0.6)
            accuracy = 4.0f + Random.nextDouble(0.0, 3.0).toFloat()
            this.speed = speedMps.toFloat()
            this.bearing = bearing.toFloat()
            time = now
            this.elapsedRealtimeNanos = elapsedNanos
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                verticalAccuracyMeters = 1.2f
                speedAccuracyMetersPerSecond = 0.35f
                bearingAccuracyDegrees = 6.0f
            }
        }
        try {
            if (gpsAdded) lm.setTestProviderLocation(LocationManager.GPS_PROVIDER, loc)
            if (netAdded) {
                val n = Location(loc)
                n.provider = LocationManager.NETWORK_PROVIDER
                lm.setTestProviderLocation(LocationManager.NETWORK_PROVIDER, n)
            }
        } catch (e: Exception) {
            Log.e(TAG, "setTestProviderLocation 失败", e)
        }
    }

    // ---------- 通知 ----------

    private fun startForegroundCompat() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(CH_ID, "跑步状态", NotificationManager.IMPORTANCE_LOW)
            ch.setShowBadge(false)
            nm.createNotificationChannel(ch)
        }
        val n = buildNotification("准备中…")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        } else {
            startForeground(NOTIF_ID, n)
        }
    }

    @Suppress("DEPRECATION")
    private fun newBuilder(): Notification.Builder =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CH_ID)
        } else {
            Notification.Builder(this)
        }

    private fun buildNotification(text: String): Notification {
        val pi = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return newBuilder()
            .setContentTitle("RunMate Lite")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_menu_directions)
            .setContentIntent(pi)
            .setOngoing(true)
            .build()
    }

    private fun notifyProgress(e: RouteEngine, tk: CadenceTicker?, tSec: Double) {
        val needFace = faceUntil > 0 && SystemClock.elapsedRealtime() < faceUntil
        val info = TripInfo(
            traveledM = e.traveled,
            speedMps = e.speedMps,
            steps = tk?.steps ?: 0,
            expectedSteps = tk?.expectedSteps(tSec) ?: 0.0,
            running = true,
            finished = e.finished,
            needFace = needFace
        )
        TripBus.listener?.invoke(info)
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val text = if (needFace) {
            "现在该刷脸了"
        } else {
            String.format("%.2f km · %s · 步 %d", info.km, info.paceText, info.steps)
        }
        nm.notify(NOTIF_ID, buildNotification(text))
    }

    // ---------- 收尾 ----------

    private fun finishTrip() {
        teardown()
        TripBus.listener?.invoke(
            TripInfo(engine?.traveled ?: 0.0, 0.0, ticker?.steps ?: 0, 0.0, false, true)
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION") stopForeground(true)
        }
        stopSelf()
    }

    private fun teardown() {
        running = false
        handler.removeCallbacks(loop)
        ticker?.stop()
        ticker = null
        cam?.stop()
        cam = null
        if (!this::lm.isInitialized) {
            runCatching { wl?.release() }
            wl = null
            return
        }
        try {
            if (gpsAdded) {
                lm.setTestProviderEnabled(LocationManager.GPS_PROVIDER, false)
                lm.removeTestProvider(LocationManager.GPS_PROVIDER)
                gpsAdded = false
            }
            if (netAdded) {
                lm.setTestProviderEnabled(LocationManager.NETWORK_PROVIDER, false)
                lm.removeTestProvider(LocationManager.NETWORK_PROVIDER)
                netAdded = false
            }
        } catch (e: Exception) {
            Log.w(TAG, "清理 provider 失败", e)
        }
        runCatching { wl?.release() }
        wl = null
    }
}
