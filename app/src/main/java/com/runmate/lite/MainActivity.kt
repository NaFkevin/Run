package com.runmate.lite

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    private lateinit var etLat: EditText
    private lateinit var etLon: EditText
    private lateinit var etSpeed: EditText
    private lateinit var etTarget: EditText
    private lateinit var etLane: EditText
    private lateinit var etSpm: EditText
    private lateinit var cbClockwise: CheckBox
    private lateinit var cbNetwork: CheckBox
    private lateinit var tvStatus: TextView
    private lateinit var tvSteps: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        Prefs.init(this)

        etLat = findViewById(R.id.etLat)
        etLon = findViewById(R.id.etLon)
        etSpeed = findViewById(R.id.etSpeed)
        etTarget = findViewById(R.id.etTarget)
        etLane = findViewById(R.id.etLane)
        etSpm = findViewById(R.id.etSpm)
        cbClockwise = findViewById(R.id.cbClockwise)
        cbNetwork = findViewById(R.id.cbNetwork)
        tvStatus = findViewById(R.id.tvStatus)
        tvSteps = findViewById(R.id.tvSteps)

        loadIntoUi()

        findViewById<Button>(R.id.btnStart).setOnClickListener {
            saveFromUi()
            ensurePermissions()
            startTrip()
        }
        findViewById<Button>(R.id.btnStop).setOnClickListener {
            stopService(Intent(this, MockLocationService::class.java))
            tvStatus.text = "已停止"
        }
        findViewById<Button>(R.id.btnMockSetting).setOnClickListener {
            openMockLocationSettings()
        }
        findViewById<Button>(R.id.btnBattery).setOnClickListener {
            requestIgnoreBattery()
        }
        findViewById<Button>(R.id.btnSelf).setOnClickListener {
            selfCheck()
        }
    }

    override fun onResume() {
        super.onResume()
        TripBus.listener = { info ->
            runOnUiThread {
                if (info.finished && !info.running) {
                    tvStatus.text = String.format("已结束：%.2f km · 步数 %d", info.km, info.steps)
                } else {
                    tvStatus.text = String.format(
                        "已跑 %.2f km · 配速 %s", info.km, info.paceText
                    )
                }
                val diff = if (info.expectedSteps > 1) {
                    (info.steps - info.expectedSteps) / info.expectedSteps * 100.0
                } else 0.0
                tvSteps.text = String.format(
                    "步数 %d / 应有 %.0f（偏差 %+.0f%%）", info.steps, info.expectedSteps, diff
                )
            }
            Unit
        }
    }

    override fun onPause() {
        TripBus.listener = null
        super.onPause()
    }

    // ---------- 配置读写 ----------

    private fun loadIntoUi() {
        etLat.setText(Prefs.lat0.toString())
        etLon.setText(Prefs.lon0.toString())
        etSpeed.setText(Prefs.speedKmh.toString())
        etTarget.setText(Prefs.targetM.toInt().toString())
        etLane.setText(Prefs.lane.toString())
        etSpm.setText(Prefs.spm.toString())
        cbClockwise.isChecked = Prefs.clockwise
        cbNetwork.isChecked = Prefs.mockNetwork
    }

    private fun saveFromUi() {
        Prefs.lat0 = etLat.text.toString().toDoubleOrNull() ?: Prefs.lat0
        Prefs.lon0 = etLon.text.toString().toDoubleOrNull() ?: Prefs.lon0
        Prefs.speedKmh = (etSpeed.text.toString().toDoubleOrNull() ?: Prefs.speedKmh).coerceIn(4.0, 12.0)
        Prefs.targetM = (etTarget.text.toString().toDoubleOrNull() ?: Prefs.targetM).coerceIn(400.0, 10000.0)
        Prefs.lane = (etLane.text.toString().toIntOrNull() ?: Prefs.lane).coerceIn(1, 8)
        Prefs.spm = (etSpm.text.toString().toIntOrNull() ?: Prefs.spm).coerceIn(100, 200)
        Prefs.clockwise = cbClockwise.isChecked
        Prefs.mockNetwork = cbNetwork.isChecked
        Prefs.save()
    }

    // ---------- 权限 ----------

    private fun ensurePermissions() {
        val need = ArrayList<String>()
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            need.add(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            need.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (need.isNotEmpty()) {
            requestPermissions(need.toTypedArray(), 1001)
        }
    }

    // ---------- 服务 ----------

    private fun startTrip() {
        val i = Intent(this, MockLocationService::class.java).setAction(MockLocationService.ACTION_START)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(i) else startService(i)
        tvStatus.text = "运行中…"

        // 给服务 3 秒把 provider 起来，起不来基本就是没被选为模拟位置应用
        tvStatus.postDelayed({
            if (tvStatus.text == "运行中…") {
                tvStatus.text = "运行中（若位置不动，点上面第 ① 步把本应用设为模拟位置应用）"
            }
        }, 3000)
    }

    private fun openMockLocationSettings() {
        val candidates = listOf(
            Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS,
            "android.settings.APPLICATION_DEVELOPMENT_SETTINGS"
        )
        for (a in candidates) {
            try {
                startActivity(Intent(a))
                Toast.makeText(this, "在『选择模拟位置信息应用』里选 RunMate Lite", Toast.LENGTH_LONG).show()
                return
            } catch (_: Exception) {
            }
        }
        try {
            startActivity(Intent(Settings.ACTION_SETTINGS))
        } catch (_: Exception) {
        }
    }

    // ---------- 自检 ----------

    @Suppress("DEPRECATION")
    private fun selfCheck() {
        val am = getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            am.unsafeCheckOpNoThrow("android:mock_location", Process.myUid(), packageName)
        } else {
            am.checkOpNoThrow("android:mock_location", Process.myUid(), packageName)
        }
        val mockText = when (mode) {
            AppOpsManager.MODE_ALLOWED -> "已授权（可以用了）"
            AppOpsManager.MODE_ERRORED -> "被拒绝"
            AppOpsManager.MODE_IGNORED -> "被忽略"
            else -> "未设置（默认拒绝）"
        }
        val fine = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        val dev = Settings.Global.getInt(
            contentResolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0
        ) == 1
        val cur = try {
            Settings.Secure.getString(contentResolver, "mock_location") ?: "(空)"
        } catch (_: Exception) {
            "(读不到)"
        }
        val msg = buildString {
            appendLine("包名：$packageName")
            appendLine("模拟位置授权：$mockText")
            appendLine("定位权限：${if (fine) "已授予" else "未授予"}")
            appendLine("开发者选项：${if (dev) "已开启" else "已关闭（不影响）"}")
            appendLine("系统记录的模拟应用：$cur")
            appendLine()
            append("若上面是「未设置」，说明系统还没把这个包放进授权范围。")
        }
        AlertDialog.Builder(this)
            .setTitle("自检结果")
            .setMessage(msg)
            .setPositiveButton("去开发者选项") { _, _ -> openMockLocationSettings() }
            .setNegativeButton("知道了", null)
            .show()
    }

    private fun requestIgnoreBattery() {
        try {
            val pm = getSystemService(POWER_SERVICE) as PowerManager
            if (pm.isIgnoringBatteryOptimizations(packageName)) {
                Toast.makeText(this, "已在白名单内", Toast.LENGTH_SHORT).show()
                return
            }
            startActivity(
                Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
                    .setData(Uri.parse("package:$packageName"))
            )
        } catch (e: Exception) {
            AlertDialog.Builder(this)
                .setMessage("请在 设置 → 电池 → 应用耗电管理 中把本应用设为『无限制 / 允许后台运行』")
                .setPositiveButton("知道了", null)
                .show()
        }
    }
}
