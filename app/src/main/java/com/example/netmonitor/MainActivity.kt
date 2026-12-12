package com.example.netmonitor

import android.app.Activity
import android.app.AppOpsManager
import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.ConnectivityManager
import android.net.TrafficStats
import android.os.Bundle
import android.os.Process
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import kotlin.concurrent.thread
import kotlin.math.max

class MainActivity : Activity() {
    private val bg = Color.rgb(12, 18, 32)
    private val panel = Color.rgb(24, 34, 54)
    private val accent = Color.rgb(67, 210, 180)
    private val white = Color.WHITE
    private val muted = Color.rgb(165, 180, 202)

    private lateinit var wifiSpeed: TextView
    private lateinit var mobileSpeed: TextView
    private lateinit var totalSpeed: TextView
    private lateinit var wifiUsage: TextView
    private lateinit var mobileUsage: TextView
    private lateinit var status: TextView
    private lateinit var testResult: TextView
    private var lastTotalRx = TrafficStats.getTotalRxBytes()
    private var lastTotalTx = TrafficStats.getTotalTxBytes()
    private var lastMobileRx = TrafficStats.getMobileRxBytes()
    private var lastMobileTx = TrafficStats.getMobileTxBytes()
    private val executor = Executors.newSingleThreadExecutor()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = bg
        window.navigationBarColor = bg
        buildUi()
        refreshUsage()
        updateSpeeds()
    }

    private fun label(text: String, size: Float, color: Int = white, bold: Boolean = false): TextView =
        TextView(this).apply {
            this.text = text
            textSize = size
            setTextColor(color)
            if (bold) setTypeface(null, android.graphics.Typeface.BOLD)
            gravity = Gravity.CENTER
        }

    private fun card(title: String, value: TextView): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(18, 20, 18, 20)
            setBackgroundColor(panel)
            addView(label(title, 14f, muted))
            value.textSize = 23f
            value.setTextColor(white)
            value.setTypeface(null, android.graphics.Typeface.BOLD)
            value.gravity = Gravity.CENTER
            addView(value)
        }

    private fun buildUi() {
        val scroll = ScrollView(this).apply { setBackgroundColor(bg) }
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 24, 20, 28)
        }
        page.addView(label("NetMonitor", 29f, accent, true))
        page.addView(label("مراقبة استهلاك الإنترنت وسرعته", 14f, muted))
        page.addView(label("السرعة الآن", 18f, white, true).apply {
            setPadding(0, 28, 0, 12)
        })
        totalSpeed = label("↓ 0 KB/s     ↑ 0 KB/s", 22f, accent, true)
        page.addView(card("إجمالي سرعة الشبكة", totalSpeed))
        wifiSpeed = label("↓ 0 KB/s  |  ↑ 0 KB/s", 18f)
        page.addView(card("Wi-Fi", wifiSpeed).apply { (layoutParams as? LinearLayout.LayoutParams)?.topMargin = 12 })
        mobileSpeed = label("↓ 0 KB/s  |  ↑ 0 KB/s", 18f)
        page.addView(card("بيانات الهاتف", mobileSpeed).apply { (layoutParams as? LinearLayout.LayoutParams)?.topMargin = 12 })

        page.addView(label("استهلاك البيانات", 18f, white, true).apply { setPadding(0, 26, 0, 12) })
        wifiUsage = label("جارٍ القراءة…", 16f)
        page.addView(card("استهلاك Wi-Fi اليوم / هذا الشهر", wifiUsage))
        mobileUsage = label("جارٍ القراءة…", 16f)
        page.addView(card("استهلاك بيانات الهاتف اليوم / هذا الشهر", mobileUsage).apply {
            (layoutParams as? LinearLayout.LayoutParams)?.topMargin = 12
        })

        val permissionButton = Button(this).apply {
            text = "تفعيل صلاحية إحصاءات الاستخدام"
            setOnClickListener {
                try { startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
                catch (_: Exception) { Toast.makeText(this@MainActivity, "افتح إعدادات التطبيقات ثم وصول الاستخدام", Toast.LENGTH_LONG).show() }
            }
        }
        page.addView(permissionButton)
        page.addView(label("اختبار سرعة الإنترنت", 18f, white, true).apply { setPadding(0, 22, 0, 8) })
        val testButton = Button(this).apply {
            text = "ابدأ اختبار السرعة"
            setOnClickListener { runSpeedTest(this) }
        }
        page.addView(testButton)
        testResult = label("يقيس الاختبار Ping وDownload وUpload عبر خوادم Cloudflare.", 14f, muted)
        testResult.setPadding(0, 12, 0, 8)
        page.addView(testResult)
        status = label("تُحدّث السرعة كل ثانية. قد تختلف الإحصاءات حسب إصدار أندرويد والشركة المصنّعة.", 12f, muted)
        page.addView(status)
        scroll.addView(page)
        setContentView(scroll)
    }

    private fun updateSpeeds() {
        val handler = android.os.Handler(mainLooper)
        val task = object : Runnable {
            override fun run() {
                val tr = TrafficStats.getTotalRxBytes()
                val tt = TrafficStats.getTotalTxBytes()
                val mr = TrafficStats.getMobileRxBytes()
                val mt = TrafficStats.getMobileTxBytes()
                if (lastTotalRx >= 0 && lastMobileRx >= 0) {
                    val totalDown = max(0L, tr - lastTotalRx)
                    val totalUp = max(0L, tt - lastTotalTx)
                    val mobileDown = max(0L, mr - lastMobileRx)
                    val mobileUp = max(0L, mt - lastMobileTx)
                    val wifiDown = max(0L, totalDown - mobileDown)
                    val wifiUp = max(0L, totalUp - mobileUp)
                    totalSpeed.text = "↓ ${rate(totalDown)}   ↑ ${rate(totalUp)}"
                    wifiSpeed.text = "↓ ${rate(wifiDown)}   ↑ ${rate(wifiUp)}"
                    mobileSpeed.text = "↓ ${rate(mobileDown)}   ↑ ${rate(mobileUp)}"
                }
                lastTotalRx = tr; lastTotalTx = tt; lastMobileRx = mr; lastMobileTx = mt
                handler.postDelayed(this, 1000)
            }
        }
        handler.post(task)
    }

    private fun rate(bytes: Long): String =
        if (bytes >= 1024 * 1024) String.format("%.2f MB/s", bytes / 1048576.0)
        else String.format("%.1f KB/s", bytes / 1024.0)

    private fun human(bytes: Long): String =
        when {
            bytes >= 1024L * 1024 * 1024 -> String.format("%.2f GB", bytes / 1073741824.0)
            bytes >= 1024L * 1024 -> String.format("%.1f MB", bytes / 1048576.0)
            else -> String.format("%.1f KB", bytes / 1024.0)
        }

    private fun hasUsageAccess(): Boolean {
        val ops = getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        return try {
            val mode = if (android.os.Build.VERSION.SDK_INT >= 29)
                ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), packageName)
            else @Suppress("DEPRECATION") ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), packageName)
            mode == AppOpsManager.MODE_ALLOWED
        } catch (_: Exception) { false }
    }

    private fun readUsage(type: Int, start: Long, end: Long): Long {
        val manager = getSystemService(Context.NETWORK_STATS_SERVICE) as NetworkStatsManager
        var stats: NetworkStats? = null
        return try {
            stats = manager.querySummary(type, null, start, end)
            val bucket = NetworkStats.Bucket()
            var sum = 0L
            while (stats.hasNextBucket()) {
                stats.getNextBucket(bucket)
                sum += bucket.rxBytes + bucket.txBytes
            }
            sum
        } catch (_: SecurityException) { -1L }
        catch (_: Exception) { -1L }
        finally { stats?.close() }
    }

    private fun refreshUsage() {
        if (!hasUsageAccess()) {
            wifiUsage.text = "امنح التطبيق صلاحية إحصاءات الاستخدام"
            mobileUsage.text = "امنح التطبيق صلاحية إحصاءات الاستخدام"
            return
        }
        executor.execute {
            val now = System.currentTimeMillis()
            val day = java.util.Calendar.getInstance().apply {
                set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0)
                set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
            }.timeInMillis
            val month = java.util.Calendar.getInstance().apply {
                set(java.util.Calendar.DAY_OF_MONTH, 1); set(java.util.Calendar.HOUR_OF_DAY, 0)
                set(java.util.Calendar.MINUTE, 0); set(java.util.Calendar.SECOND, 0)
                set(java.util.Calendar.MILLISECOND, 0)
            }.timeInMillis
            val wd = readUsage(ConnectivityManager.TYPE_WIFI, day, now)
            val wm = readUsage(ConnectivityManager.TYPE_WIFI, month, now)
            val md = readUsage(ConnectivityManager.TYPE_MOBILE, day, now)
            val mm = readUsage(ConnectivityManager.TYPE_MOBILE, month, now)
            runOnUiThread {
                wifiUsage.text = if (wd >= 0 && wm >= 0) "اليوم: ${human(wd)}   |   الشهر: ${human(wm)}" else "تعذرت قراءة إحصاءات Wi-Fi على هذا الجهاز"
                mobileUsage.text = if (md >= 0 && mm >= 0) "اليوم: ${human(md)}   |   الشهر: ${human(mm)}" else "تعذرت قراءة إحصاءات الهاتف؛ تحقق من صلاحية الاستخدام"
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (::wifiUsage.isInitialized) refreshUsage()
    }

    private fun runSpeedTest(button: Button) {
        button.isEnabled = false
        testResult.text = "جارٍ قياس Ping وDownload وUpload…"
        thread {
            try {
                val pingTimes = mutableListOf<Long>()
                repeat(3) {
                    val start = System.nanoTime()
                    val c = URL("https://speed.cloudflare.com/__down?bytes=1").openConnection() as HttpURLConnection
                    c.connectTimeout = 10000; c.readTimeout = 10000
                    c.inputStream.use { it.readBytes() }; c.disconnect()
                    pingTimes.add((System.nanoTime() - start) / 1_000_000)
                }
                val ping = pingTimes.average().toLong()

                val downBytes = 10L * 1024 * 1024
                val ds = System.nanoTime()
                val dc = URL("https://speed.cloudflare.com/__down?bytes=$downBytes").openConnection() as HttpURLConnection
                dc.connectTimeout = 15000; dc.readTimeout = 30000
                var received = 0L
                dc.inputStream.use { input ->
                    val buffer = ByteArray(8192)
                    while (true) { val n = input.read(buffer); if (n < 0) break; received += n }
                }
                dc.disconnect()
                val downSeconds = (System.nanoTime() - ds) / 1_000_000_000.0
                val downMbps = received * 8.0 / downSeconds / 1_000_000.0

                val upBytes = ByteArray(2 * 1024 * 1024)
                val us = System.nanoTime()
                val uc = URL("https://speed.cloudflare.com/__up").openConnection() as HttpURLConnection
                uc.requestMethod = "POST"; uc.doOutput = true
                uc.connectTimeout = 15000; uc.readTimeout = 30000
                uc.setFixedLengthStreamingMode(upBytes.size)
                uc.setRequestProperty("Content-Type", "application/octet-stream")
                uc.outputStream.use { it.write(upBytes) }
                val code = uc.responseCode
                if (code !in 200..299) throw Exception("Upload HTTP $code")
                uc.inputStream.use { it.readBytes() }; uc.disconnect()
                val upSeconds = (System.nanoTime() - us) / 1_000_000_000.0
                val upMbps = upBytes.size * 8.0 / upSeconds / 1_000_000.0

                runOnUiThread {
                    testResult.text = String.format("Ping: %d ms\\nDownload: %.2f Mbps\\nUpload: %.2f Mbps", ping, downMbps, upMbps)
                    button.isEnabled = true
                }
            } catch (e: Exception) {
                runOnUiThread {
                    testResult.text = "فشل الاختبار: ${e.localizedMessage ?: "تحقق من الاتصال"}"
                    button.isEnabled = true
                }
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        executor.shutdownNow()
    }
}
