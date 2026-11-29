package com.lives.drops

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

private val KEYS = arrayOf("k1", "k2", "t1", "t2")
private val LABELS = arrayOf("Kick 1", "Kick 2", "Twitch 1", "Twitch 2")

class MainActivity : Activity() {
    private val fields = ArrayList<EditText>()

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val p = getSharedPreferences("lives", MODE_PRIVATE)
        val pad = (16 * resources.displayMetrics.density).toInt()
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(pad, pad, pad, pad)

        col.addView(TextView(this).apply { text = "Lives Drops"; textSize = 24f })

        for (i in KEYS.indices) {
            col.addView(TextView(this).apply { text = LABELS[i]; textSize = 16f; setPadding(0, pad / 2, 0, 0) })
            val e = EditText(this)
            e.setSingleLine(true)
            e.hint = "nome do canal ou link"
            e.setText(p.getString(KEYS[i], ""))
            fields.add(e)
            col.addView(e)
        }

        fun btn(t: String, f: () -> Unit) = Button(this).apply { text = t; setOnClickListener { f() } }
        col.addView(btn("1) Entrar na Twitch") { login("https://www.twitch.tv/login") })
        col.addView(btn("2) Entrar na Kick") { login("https://kick.com/") })
        col.addView(btn("3) Iniciar lives flutuantes") { start() })
        col.addView(btn("Parar tudo") { stopService(Intent(this, OverlayService::class.java)) })

        setContentView(ScrollView(this).apply { addView(col) })

        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 1)
        }
    }

    private fun login(url: String) {
        startActivity(Intent(this, LoginActivity::class.java).putExtra("u", url))
    }

    private fun start() {
        val ed = getSharedPreferences("lives", MODE_PRIVATE).edit()
        for (i in KEYS.indices) ed.putString(KEYS[i], fields[i].text.toString().trim())
        ed.apply()

        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Permita \"Exibir sobre outros apps\" e volte aqui", Toast.LENGTH_LONG).show()
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            return
        }
        stopService(Intent(this, OverlayService::class.java))
        startForegroundService(Intent(this, OverlayService::class.java))
        finish()
    }
}

class LoginActivity : Activity() {
    private lateinit var w: WebView

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        w = WebView(this)
        w.settings.javaScriptEnabled = true
        w.settings.domStorageEnabled = true
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(w, true)
        w.webViewClient = WebViewClient()
        setContentView(w)
        w.loadUrl(intent.getStringExtra("u") ?: "https://kick.com/")
    }

    override fun onPause() {
        CookieManager.getInstance().flush()
        super.onPause()
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (w.canGoBack()) w.goBack() else super.onBackPressed()
    }
}

class OverlayService : Service() {
    private lateinit var wm: WindowManager
    private lateinit var root: LinearLayout
    private lateinit var lp: WindowManager.LayoutParams
    private lateinit var title: TextView
    private lateinit var close: TextView
    private val webs = ArrayList<WebView>()
    private var wake: PowerManager.WakeLock? = null
    private var size = 1
    private var added = false

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onBind(i: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("lives", "Lives", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(
            this, 0, Intent(this, OverlayService::class.java).setAction("STOP"), PendingIntent.FLAG_IMMUTABLE
        )
        val n = Notification.Builder(this, "lives")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("Lives rodando")
            .setContentText("Toque em Parar para encerrar")
            .addAction(android.R.drawable.ic_delete, "Parar", stop)
            .build()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(1, n)
        }
        wake = (getSystemService(POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "lives:wl").also { it.acquire() }
        build()
    }

    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int {
        if (i?.action == "STOP") stopSelf()
        return START_NOT_STICKY
    }

    private fun label(t: String, onClick: (() -> Unit)?) = TextView(this).apply {
        text = t
        setTextColor(Color.WHITE)
        textSize = 13f
        setPadding(dp(10), dp(8), dp(10), dp(8))
        if (onClick != null) setOnClickListener { onClick() }
    }

    private fun build() {
        val p = getSharedPreferences("lives", MODE_PRIVATE)
        wm = getSystemService(WINDOW_SERVICE) as WindowManager

        root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Color.BLACK)

        val bar = LinearLayout(this)
        bar.orientation = LinearLayout.HORIZONTAL
        bar.gravity = Gravity.CENTER_VERTICAL
        bar.setBackgroundColor(0xFF222222.toInt())
        title = label("", null)
        bar.addView(title, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        bar.addView(label("TAM") { size = (size + 1) % 3; applySize() })
        close = label("X") { stopSelf() }
        bar.addView(close)
        root.addView(bar)

        lp = WindowManager.LayoutParams(
            0, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.TOP or Gravity.START
        lp.x = dp(8)
        lp.y = dp(120)

        var sx = 0
        var sy = 0
        var tx = 0f
        var ty = 0f
        bar.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { sx = lp.x; sy = lp.y; tx = e.rawX; ty = e.rawY }
                MotionEvent.ACTION_MOVE -> {
                    lp.x = sx + (e.rawX - tx).toInt()
                    lp.y = sy + (e.rawY - ty).toInt()
                    wm.updateViewLayout(root, lp)
                }
            }
            true
        }

        for (row in 0..1) {
            val h = LinearLayout(this)
            h.orientation = LinearLayout.HORIZONTAL
            for (c in 0..1) {
                val i = row * 2 + c
                val ch = (p.getString(KEYS[i], "") ?: "").trim().trimEnd('/')
                    .substringBefore('?').substringAfterLast('/')
                val w = web(ch, i < 2)
                webs.add(w)
                h.addView(w)
            }
            root.addView(h)
        }

        applySize()
        wm.addView(root, lp)
        added = true
    }

    private fun web(ch: String, kick: Boolean): WebView {
        val w = WebView(this)
        w.setBackgroundColor(Color.BLACK)
        w.settings.javaScriptEnabled = true
        w.settings.domStorageEnabled = true
        w.settings.mediaPlaybackRequiresUserGesture = false
        CookieManager.getInstance().setAcceptThirdPartyCookies(w, true)
        w.webViewClient = WebViewClient()
        if (ch.isNotEmpty()) {
            if (kick) {
                w.loadUrl("https://player.kick.com/$ch?autoplay=true&muted=true")
            } else {
                val h = "<body style='margin:0;background:#000'><iframe " +
                    "src='https://player.twitch.tv/?channel=$ch&parent=localhost&muted=true&autoplay=true' " +
                    "style='position:fixed;inset:0;width:100%;height:100%;border:0' " +
                    "allow='autoplay;fullscreen'></iframe></body>"
                w.loadDataWithBaseURL("https://localhost/", h, "text/html", "utf-8", null)
            }
        }
        return w
    }

    private fun applySize() {
        val sw = resources.displayMetrics.widthPixels
        val cw = when (size) {
            0 -> dp(56)
            1 -> (sw * 0.30).toInt()
            else -> (sw * 0.45).toInt()
        }
        val chh = cw * 9 / 16
        webs.forEach { it.layoutParams = LinearLayout.LayoutParams(cw, chh) }
        close.visibility = if (size == 0) View.GONE else View.VISIBLE
        title.text = if (size == 0) "::" else "Lives (arraste aqui)"
        lp.width = cw * 2
        if (added) {
            root.requestLayout()
            wm.updateViewLayout(root, lp)
        }
    }

    override fun onDestroy() {
        try { if (added) wm.removeView(root) } catch (e: Exception) { }
        webs.forEach { it.destroy() }
        webs.clear()
        wake?.let { if (it.isHeld) it.release() }
        super.onDestroy()
    }
}
