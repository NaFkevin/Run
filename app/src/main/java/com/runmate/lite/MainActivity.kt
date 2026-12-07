package com.runmate.lite

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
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
    private lateinit var tvKm: TextView
    private lateinit var tvPace: TextView
    private lateinit var tvSteps: TextView
    private lateinit var tvStatus: TextView
    private lateinit var tvFace: TextView
    private lateinit var tvOffset: TextView
    private lateinit var dotBeat: View

    private val ui = Handler(Looper.getMainLooper())
    private var beatOn = false
    private var started = false

    private val beatTask = object : Runnable {
        override fun run() {
            if (!started) return
            beatOn = !beatOn
            paintDot(beatOn)
            val period = if (Prefs.spm > 0) (60000.0 / Prefs.spm).toLong() else 429L
            ui.postDelayed(this, if (beatOn) 90L else (period - 90L).coerceAtLeast(90L))
        }
    }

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
        tvKm = findViewById(R.id.tvKm)
        tvPace = findViewById(R.id.tvPace)
        tvSteps = findViewById(R.id.tvSteps)
        tvStatus = findViewById(R.id.tvStatus)
        tvFace = findViewById(R.id.tvFace)
        tvOffset = findViewById(R.id.tvOffset)
        dotBeat = findViewById(R.id.dotBeat)

        loadIntoUi()

        findViewById<Button>(R.id.btnStart).setOnClickListener {
            saveFromUi()
            ensurePermissions()
            startTrip()
        }
        findViewById<Button>(R.id.btnStop).setOnClickListener { stopTrip() }
        findViewById<Button>(R.id.btnMockSetting).setOnClickListener { openMockLocationSettings() }
        findViewById<Button>(R.id.btnBattery).setOnClickListener { requestIgnoreBattery() }
        findViewById<Button>(R.id.btnSelf).setOnClickListener { selfCheck() }

        findViewById<Button>(R.id.btnUp).setOnClickListener { nudge(5.0, 0.0) }
        findViewById<Button>(R.id.btnDown).setOnClickListener { nudge(-5.0, 0.0) }
        findViewById<Button>(R.id.btnLeft).setOnClickListener { nudge(0.0, -5.0) }
        findViewById<Button>(R.id.btnRight).setOnClickListener { nudge(0.0, 5.0) }
        findViewById<Button>(R.id.btnResetOff).setOnClickListener {
            Prefs.offLatM = 0.0
            Prefs.offLonM = 0.0
            Prefs.save()
            showOffset()
        }
        tvOffset.setOnClickListener { editOffset() }
    }

    override fun onResume() {
        super.onResume()
        TripBus.listener = { info ->
            runOnUiThread { render(info) }
            Unit
        }
    }

    override fun onPause() {
        TripBus.listener = null
        super.onPause()
    }

    override fun onDestroy() {
        ui.removeCallbacks(beatTask)
        super.onDestroy()
    }

    // ---------- 渲染 ----------

    private fun render(info: TripInfo) {
        tvKm.text = String.format("%.2f", info.km)
        tvPace.text = info.paceText
        tvSteps.text = String.format(
            "步数 %d / 应有 %.0f（偏差 %+.0f%%）",
            info.steps, info.expectedSteps, info.stepBiasPct
        )
        if (info.finished) {
            started = false
            ui.removeCallbacks(beatTask)
            paintDot(false)
            tvStatus.text = String.format("已跑完 %.2f km，共 %d 步", info.km, info.steps)
        }
        if (info.needFace) {
            tvFace.visibility = View.VISIBLE
            tvFace.text = "该刷脸了：打开闪动完成人脸核验"
            tvFace.setTextColor(Color.parseColor("#FFDC2626"))
        } else {
            tvFace.visibility = View.GONE
        }
    }

    private fun paintDot(on: Boolean) {
        val color = if (on) "#FF22C55E" else "#FFD1D5DB"
        dotBeat.backgroundTintList = ColorStateList.valueOf(Color.parseColor(color))
    }

    private fun showOffset() {
        tvOffset.text = String.format("偏移 北 %.1f m / 东 %.1f m", Prefs.offLatM, Prefs.offLonM)
    }

    private fun nudge(dLat: Double, dLon: Double) {
        Prefs.offLatM += dLat
        Prefs.offLonM += dLon
        Prefs.save()
        showOffset()
    }

    /** 点数字直接输入偏移，跑偏几十米时一次到位 */
    private fun editOffset() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(56, 24, 56, 0)
        }
        val etN = EditText(this).apply {
            setText(String.format("%.1f", Prefs.offLatM))
            hint = "南北，向北为正（米）"
        }
        val etE = EditText(this).apply {
            setText(String.format("%.1f", Prefs.offLonM))
            hint = "东西，向东为正（米）"
        }
        box.addView(etN)
        box.addView(etE)
        AlertDialog.Builder(this)
            .setTitle("整体平移位置")
            .setMessage("蓝点整体偏到哪边，就往反方向填。例如整体偏东 20 m，东西填 -20。")
            .setView(box)
            .setPositiveButton("保存") { _, _ ->
                Prefs.offLatM = etN.text.toString().toDoubleOrNull() ?: Prefs.offLatM
                Prefs.offLonM = etE.text.toString().toDoubleOrNull() ?: Prefs.offLonM
                Prefs.save()
                showOffset()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    // ---------- 配置读写 ----------

    private fun loadIntoUi() {
        etLat.setText(String.format("%.7f", Prefs.lat0))
        etLon.setText(String.format("%.7f", Prefs.lon0))
        etSpeed.setText(Prefs.speedKmh.toString())
        etTarget.setText(Prefs.targetM.toInt().toString())
        etLane.setText(Prefs.lane.toString())
        etSpm.setText(Prefs.spm.toString())
        cbClockwise.isChecked = Prefs.clockwise
        cbNetwork.isChecked = Prefs.mockNetwork
        showOffset()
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
        val i = Intent(this, MockLocationService::class.java)
            .setAction(MockLocationService.ACTION_START)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(i) else startService(i)
        started = true
        tvStatus.text = "运行中…"
        tvFace.visibility = View.GONE
        ui.removeCallbacks(beatTask)
        ui.post(beatTask)
    }

    private fun stopTrip() {
        stopService(Intent(this, MockLocationService::class.java))
        started = false
        ui.removeCallbacks(beatTask)
        paintDot(false)
        tvStatus.text = "已停止"
        tvFace.visibility = View.GONE
    }

    // ---------- 设置跳转 ----------

    private fun openMockLocationSettings() {
        try {
            startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))
            Toast.makeText(this, "在「选择模拟位置信息应用」里选 RunMate Lite", Toast.LENGTH_LONG).show()
        } catch (_: Exception) {
            try {
                startActivity(Intent(Settings.ACTION_SETTINGS))
            } catch (_: Exception) {
            }
        }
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
                .setMessage("请在 设置 → 电池 → 应用耗电管理 中把本应用设为「无限制 / 允许后台运行」")
                .setPositiveButton("知道了", null)
                .show()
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
        val cur = try {
            Settings.Secure.getString(contentResolver, "mock_location") ?: "(空)"
        } catch (_: Exception) {
            "(读不到)"
        }
        val msg = buildString {
            appendLine("包名：$packageName")
            appendLine("模拟位置授权：$mockText")
            appendLine("定位权限：${if (fine) "已授予" else "未授予"}")
            appendLine("系统记录的模拟应用：$cur")
            appendLine("中心点：${String.format("%.7f", Prefs.lat0)}, ${String.format("%.7f", Prefs.lon0)}")
            appendLine("当前偏移：北 ${Prefs.offLatM} m / 东 ${Prefs.offLonM} m")
        }
        AlertDialog.Builder(this)
            .setTitle("自检结果")
            .setMessage(msg)
            .setPositiveButton("去开发者选项") { _, _ -> openMockLocationSettings() }
            .setNegativeButton("知道了", null)
            .show()
    }
}
