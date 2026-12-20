package com.trademind.ai

import android.app.*
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit

class CaptureOverlayService : Service() {
    private lateinit var wm: WindowManager
    private var bubble: TextView? = null
    private var panel: LinearLayout? = null
    private var expanded = false
    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var worker: HandlerThread? = null
    private var handler: Handler? = null
    private var lastSent = 0L
    private var busy = false
    private var signal = "WAIT"
    private var confidence = 0
    private var reason = "Waiting for chart analysis"
    private val client = OkHttpClient.Builder()
        .callTimeout(20, TimeUnit.SECONDS).build()
    private val endpoint = "http://127.0.0.1:8765/analyze"

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        startForeground(77, notification("Screen analysis active — tap Stop to end"))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val code = intent?.getIntExtra("resultCode", Activity.RESULT_CANCELED) ?: Activity.RESULT_CANCELED
        val data = if (Build.VERSION.SDK_INT >= 33)
            intent?.getParcelableExtra("resultData", Intent::class.java)
        else @Suppress("DEPRECATION") (intent?.getParcelableExtra("resultData") as? Intent)

        if (code != Activity.RESULT_OK || data == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        try {
            beginProjection(code, data)
            showOverlay()
        } catch (e: Exception) {
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun beginProjection(code: Int, data: Intent) {
        val mgr = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        projection = mgr.getMediaProjection(code, data)
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        windowManager.defaultDisplay.getRealMetrics(metrics)
        val width = metrics.widthPixels.coerceAtMost(1440)
        val height = metrics.heightPixels.coerceAtMost(3200)
        val density = metrics.densityDpi
        worker = HandlerThread("TradeMindCapture").also { it.start() }
        handler = Handler(worker!!.looper)
        reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
        reader!!.setOnImageAvailableListener({ r ->
            val now = System.currentTimeMillis()
            if (now - lastSent < 12000 || busy) {
                r.acquireLatestImage()?.close()
                return@setOnImageAvailableListener
            }
            val img = r.acquireLatestImage() ?: return@setOnImageAvailableListener
            try {
                busy = true
                lastSent = now
                val plane = img.planes[0]
                val buffer = plane.buffer
                val pixelStride = plane.pixelStride
                val rowStride = plane.rowStride
                val rowPadding = rowStride - pixelStride * width
                val bmp = android.graphics.Bitmap.createBitmap(
                    width + rowPadding / pixelStride, height, android.graphics.Bitmap.Config.ARGB_8888
                )
                bmp.copyPixelsFromBuffer(buffer)
                val cropped = android.graphics.Bitmap.createBitmap(bmp, 0, 0, width, height)
                val stream = ByteArrayOutputStream()
                cropped.compress(android.graphics.Bitmap.CompressFormat.JPEG, 65, stream)
                bmp.recycle(); cropped.recycle()
                sendFrame(stream.toByteArray())
            } catch (_: Exception) {
                busy = false
            } finally {
                img.close()
            }
        }, handler)
        projection?.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() { stopSelf() }
        }, handler)
        virtualDisplay = projection?.createVirtualDisplay(
            "TradeMindScreenCapture", width, height, density,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader!!.surface, null, handler
        )
    }

    private fun sendFrame(bytes: ByteArray) {
        Thread {
            try {
                val body = MultipartBody.Builder().setType(MultipartBody.FORM)
                    .addFormDataPart("asset", "Unknown — identify only if visible")
                    .addFormDataPart("timeframe", "Unknown — identify only if visible")
                    .addFormDataPart("image", "screen.jpg",
                        bytes.toRequestBody("image/jpeg".toMediaType()))
                    .build()
                val req = Request.Builder().url(endpoint).post(body).build()
                client.newCall(req).execute().use { res ->
                    val obj = JSONObject(res.body?.string() ?: "{}")
                    signal = obj.optString("signal", "WAIT")
                    confidence = obj.optInt("confidence_score", 0)
                    reason = obj.optString("reason", "No explanation")
                    handler?.post { updatePanel() }
                }
            } catch (_: Exception) {
                signal = "WAIT"; confidence = 0; reason = "Termux backend unavailable"
                handler?.post { updatePanel() }
            } finally { busy = false }
        }.start()
    }

    private fun showOverlay() {
        bubble = TextView(this).apply {
            text = "AI"
            textSize = 14f
            setTextColor(0xffffffff.toInt())
            gravity = Gravity.CENTER
            setBackgroundColor(0xff344054.toInt())
            setOnClickListener { togglePanel() }
        }
        val bubbleParams = WindowManager.LayoutParams(
            58, 58, overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.RIGHT or Gravity.CENTER_VERTICAL; x = 8; y = 0 }
        wm.addView(bubble, bubbleParams)
        makeDraggable(bubble!!, bubbleParams)
    }

    private fun togglePanel() {
        if (expanded) {
            panel?.let { try { wm.removeView(it) } catch (_: Exception) {} }
            panel = null; expanded = false
            return
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(12, 12, 12, 12)
            setBackgroundColor(0xee151923.toInt())
        }
        val head = TextView(this).apply {
            text = "TradeMind AI  •  $signal"
            textSize = 15f; setTextColor(0xffffffff.toInt())
        }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val buy = TextView(this).apply {
            text = "BUY"; gravity = Gravity.CENTER; textSize = 14f
            setTextColor(0xffffffff.toInt()); setBackgroundColor(0xff16834a.toInt())
            setPadding(18, 18, 18, 18)
        }
        val sell = TextView(this).apply {
            text = "SELL"; gravity = Gravity.CENTER; textSize = 14f
            setTextColor(0xffffffff.toInt()); setBackgroundColor(0xffb42318.toInt())
            setPadding(18, 18, 18, 18)
        }
        row.addView(buy, LinearLayout.LayoutParams(0, 58, 1f))
        row.addView(sell, LinearLayout.LayoutParams(0, 58, 1f))
        val detail = TextView(this).apply {
            text = "WAIT • 0/100\nWaiting for first analysis"
            textSize = 12f; setTextColor(0xfff2f4f7.toInt()); setPadding(4, 10, 4, 4)
        }
        val close = TextView(this).apply {
            text = "Hide panel"; setTextColor(0xff98a2b3.toInt()); setPadding(4, 12, 4, 4)
            setOnClickListener { togglePanel() }
        }
        root.addView(head); root.addView(row); root.addView(detail); root.addView(close)
        val params = WindowManager.LayoutParams(
            260, WindowManager.LayoutParams.WRAP_CONTENT, overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.RIGHT or Gravity.CENTER_VERTICAL; x = 70 }
        wm.addView(root, params)
        panel = root; expanded = true
        updatePanel()
    }

    private fun updatePanel() {
        val p = panel ?: return
        val head = p.getChildAt(0) as? TextView
        val detail = p.getChildAt(2) as? TextView
        head?.text = "TradeMind AI  •  $signal"
        detail?.text = "$signal • $confidence/100\n$reason\nSignal only — no trade execution"
    }

    private fun makeDraggable(view: TextView, params: WindowManager.LayoutParams) {
        var downX = 0f; var downY = 0f; var startX = 0; var startY = 0
        view.setOnTouchListener { v, ev ->
            when (ev.action) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    downX = ev.rawX; downY = ev.rawY; startX = params.x; startY = params.y; true
                }
                android.view.MotionEvent.ACTION_MOVE -> {
                    params.x = startX + (downX - ev.rawX).toInt()
                    params.y = startY + (ev.rawY - downY).toInt()
                    wm.updateViewLayout(view, params); true
                }
                android.view.MotionEvent.ACTION_UP -> {
                    if (kotlin.math.abs(ev.rawX - downX) < 8 && kotlin.math.abs(ev.rawY - downY) < 8) {
                        view.performClick()
                    }
                    true
                }
                else -> false
            }
        }
    }

    private fun overlayType() =
        if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE

    private fun notification(text: String): Notification {
        val channelId = "trademind_capture"
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(channelId, "TradeMind capture", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
        val stop = Intent(this, StopReceiver::class.java)
        val pending = PendingIntent.getBroadcast(this, 9, stop,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, channelId)
            .setContentTitle("TradeMind AI")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .addAction(Notification.Action.Builder(null, "Stop", pending).build())
            .build()
    }

    override fun onDestroy() {
        try { panel?.let { wm.removeView(it) } } catch (_: Exception) {}
        try { bubble?.let { wm.removeView(it) } } catch (_: Exception) {}
        try { virtualDisplay?.release() } catch (_: Exception) {}
        try { reader?.close() } catch (_: Exception) {}
        try { projection?.stop() } catch (_: Exception) {}
        try { worker?.quitSafely() } catch (_: Exception) {}
        super.onDestroy()
    }
    override fun onBind(intent: Intent?): IBinder? = null
}
