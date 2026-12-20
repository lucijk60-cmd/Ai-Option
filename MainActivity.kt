package com.trademind.ai

import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {
    private val captureRequest = 501
    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 48, 40, 32)
        }
        val title = TextView(this).apply {
            text = "TradeMind AI\n\nSignal-only chart assistant"
            textSize = 22f
        }
        status = TextView(this).apply {
            text = "\nStatus: stopped\n\nStart only when a chart is visible. Screen frames are sent to your local Termux Gemini service."
            textSize = 15f
        }
        val overlay = Button(this).apply {
            text = "1. Grant floating overlay permission"
            setOnClickListener {
                if (!Settings.canDrawOverlays(this@MainActivity)) {
                    val i = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:$packageName"))
                    startActivity(i)
                } else toast("Overlay permission already granted")
            }
        }
        val start = Button(this).apply {
            text = "2. Start Assistant + allow screen capture"
            setOnClickListener { startCaptureFlow() }
        }
        val stop = Button(this).apply {
            text = "Stop Assistant"
            setOnClickListener {
                stopService(Intent(this@MainActivity, CaptureOverlayService::class.java))
                status.text = "Status: stopped. Capture and overlay requested to stop."
            }
        }
        box.addView(title); box.addView(status); box.addView(overlay)
        box.addView(start); box.addView(stop)
        setContentView(box)
    }

    private fun startCaptureFlow() {
        if (!Settings.canDrawOverlays(this)) {
            toast("First grant Display over other apps permission.")
            return
        }
        val mgr = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        startActivityForResult(mgr.createScreenCaptureIntent(), captureRequest)
    }

    @Deprecated("Deprecated in Android API; result is still supported for this starter")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == captureRequest) {
            if (resultCode == Activity.RESULT_OK && data != null) {
                val service = Intent(this, CaptureOverlayService::class.java).apply {
                    putExtra("resultCode", resultCode)
                    putExtra("resultData", data)
                }
                startForegroundService(service)
                status.text = "Status: starting. Android screen-capture indicator will remain visible."
            } else {
                status.text = "Screen capture permission denied. Assistant not started."
            }
        }
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()
}
