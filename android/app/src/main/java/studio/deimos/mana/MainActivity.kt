package studio.deimos.mana

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var logView: TextView
    private lateinit var statusView: TextView

    private val refreshLogs = object : Runnable {
        override fun run() {
            statusView.text = if (ManaWorkerService.isRunning.get()) "Status: Running" else "Status: Stopped"
            logView.text = ManaWorkerService.logs.take(40).joinToString("\n")
            handler.postDelayed(this, 2000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val prefs = getSharedPreferences("mana_prefs", MODE_PRIVATE)
        val pad = (16 * resources.displayMetrics.density).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }

        val title = TextView(this).apply {
            text = "Mana@Home Android Worker (strict-1)"
            textSize = 20f
        }
        statusView = TextView(this).apply {
            text = "Status: Stopped"
        }

        val coordInput = EditText(this).apply {
            hint = "Coordinator URL"
            setText(prefs.getString("coordinator", "https://mana.deimos.studio"))
        }
        val nameInput = EditText(this).apply {
            hint = "Host name"
            setText(prefs.getString("name", "android-${Build.MODEL.replace(" ", "-")}"))
        }
        val tokenInput = EditText(this).apply {
            hint = "Worker token (mana_worker_...)"
            setText(prefs.getString("token", ""))
        }
        val jobsInput = EditText(this).apply {
            hint = "CPU threads (1-8)"
            setText(prefs.getInt("jobs", 2).toString())
        }
        val chargingCheck = CheckBox(this).apply {
            text = "Run only while charging"
            isChecked = prefs.getBoolean("charging_only", true)
        }
        val wifiCheck = CheckBox(this).apply {
            text = "Run only on unmetered Wi-Fi"
            isChecked = prefs.getBoolean("wifi_only", true)
        }

        val startBtn = Button(this).apply {
            text = "Start Worker Service"
            setOnClickListener {
                val coord = coordInput.text.toString().trim().ifEmpty { "https://mana.deimos.studio" }
                val name = nameInput.text.toString().trim().ifEmpty { "android-worker" }
                val token = tokenInput.text.toString().trim()
                val jobs = jobsInput.text.toString().toIntOrNull()?.coerceIn(1, 8) ?: 2
                prefs.edit()
                    .putString("coordinator", coord)
                    .putString("name", name)
                    .putString("token", token)
                    .putInt("jobs", jobs)
                    .putBoolean("charging_only", chargingCheck.isChecked)
                    .putBoolean("wifi_only", wifiCheck.isChecked)
                    .apply()
                val intent = Intent(this@MainActivity, ManaWorkerService::class.java).apply {
                    action = ManaWorkerService.ACTION_START
                    putExtra(ManaWorkerService.EXTRA_COORDINATOR, coord)
                    putExtra(ManaWorkerService.EXTRA_NAME, name)
                    putExtra(ManaWorkerService.EXTRA_TOKEN, token)
                    putExtra(ManaWorkerService.EXTRA_JOBS, jobs)
                    putExtra(ManaWorkerService.EXTRA_CHARGING_ONLY, chargingCheck.isChecked)
                    putExtra(ManaWorkerService.EXTRA_WIFI_ONLY, wifiCheck.isChecked)
                }
                ContextCompat.startForegroundService(this@MainActivity, intent)
            }
        }
        val stopBtn = Button(this).apply {
            text = "Stop Worker Service"
            setOnClickListener {
                val intent = Intent(this@MainActivity, ManaWorkerService::class.java).apply {
                    action = ManaWorkerService.ACTION_STOP
                }
                startService(intent)
            }
        }

        logView = TextView(this).apply {
            textSize = 12f
        }
        val scroll = ScrollView(this).apply {
            addView(logView)
        }

        root.addView(title)
        root.addView(statusView)
        root.addView(coordInput)
        root.addView(nameInput)
        root.addView(tokenInput)
        root.addView(jobsInput)
        root.addView(chargingCheck)
        root.addView(wifiCheck)
        root.addView(startBtn)
        root.addView(stopBtn)
        root.addView(scroll)
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        handler.post(refreshLogs)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(refreshLogs)
    }
}
