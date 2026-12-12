package com.example.applimit

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.media.session.MediaSessionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

/**
 * 앱 전환을 2초마다 확인해 사용 시간을 세고, 남은 시간을 알리며,
 * 한도를 다 쓰면 재생을 멈추고 화면을 가립니다. 접근성 권한은 필요 없습니다.
 */
class LimitService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var usageManager: UsageStatsManager
    private lateinit var windowManager: WindowManager

    private var running = false
    private var lastQuery = 0L
    private var fgPkg: String? = null
    private var fgSince = 0L

    private var overlay: LinearLayout? = null
    private var overlayPkg: String? = null
    private val warned = mutableSetOf<String>()
    private val mediaPaused = mutableSetOf<String>()

    private val poller = object : Runnable {
        override fun run() {
            poll()
            handler.postDelayed(this, POLL_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        usageManager = getSystemService(USAGE_STATS_SERVICE) as UsageStatsManager
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL_ID, "사용 시간 감시", NotificationManager.IMPORTANCE_LOW))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startInForeground()
        if (!running) {
            running = true
            lastQuery = System.currentTimeMillis() - 60_000L
            handler.post(poller)
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        hideOverlay()
        running = false
        super.onDestroy()
    }

    private fun startInForeground() {
        val notification = Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("앱 시간 제한 실행 중")
            .setContentText("설정한 사용 시간을 확인하고 있어요")
            .setSmallIcon(R.mipmap.ic_launcher)
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTI_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTI_ID, notification)
        }
    }

    /** 마지막 확인 이후의 앱 전환을 읽어 사용 시간을 갱신합니다. */
    private fun poll() {
        val now = System.currentTimeMillis()
        val events = usageManager.queryEvents(lastQuery, now)
        lastQuery = now

        val event = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            when (event.eventType) {
                UsageEvents.Event.MOVE_TO_FOREGROUND -> {
                    flushTo(event.timeStamp)
                    fgPkg = event.packageName
                    fgSince = event.timeStamp
                }
                UsageEvents.Event.MOVE_TO_BACKGROUND -> {
                    if (event.packageName == fgPkg) {
                        flushTo(event.timeStamp)
                        fgPkg = null
                    }
                }
            }
        }
        flushTo(now)

        val pkg = fgPkg
        if (pkg == null) {
            hideOverlay()
            return
        }
        checkWarnings(pkg)
        if (isExhausted(pkg)) blockApp(pkg) else hideOverlay()
    }

    /** 현재 앱을 fgSince부터 t까지 사용한 것으로 기록합니다. 화면이 꺼져 있으면 세지 않습니다. */
    private fun flushTo(t: Long) {
        val pkg = fgPkg ?: return
        if (t <= fgSince) return
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        if (pm.isInteractive && LimitStore.getLimitMinutes(this, pkg) > 0) {
            LimitStore.addUsedMillis(this, pkg, t - fgSince)
        }
        fgSince = t
    }

    private fun isExhausted(pkg: String): Boolean {
        if (LimitStore.isExhausted(this, pkg)) return true
        val limitMs = LimitStore.getLimitMinutes(this, pkg) * 60_000L
        return limitMs > 0 && LimitStore.getUsedMillis(this, pkg) >= limitMs
    }

    /** 남은 시간이 5분, 3분 이하가 되면 한 번씩 알립니다. */
    private fun checkWarnings(pkg: String) {
        val limitMs = LimitStore.getLimitMinutes(this, pkg) * 60_000L
        if (limitMs <= 0) return
        val remainMs = limitMs - LimitStore.getUsedMillis(this, pkg)
        val threshold = when {
            remainMs <= 0L -> null
            remainMs <= 3 * 60_000L -> 3
            remainMs <= 5 * 60_000L -> 5
            else -> null
        } ?: return

        if (warned.add("$pkg|${LimitStore.today()}|$threshold")) {
            Toast.makeText(this, "사용 시간이 ${threshold}분 남았어요", Toast.LENGTH_LONG).show()
        }
    }

    /** 한도를 다 쓴 앱이 열려 있으면 재생을 멈추고 화면을 가립니다. */
    private fun blockApp(pkg: String) {
        if (overlay != null && overlayPkg == pkg) return
        LimitStore.markExhausted(this, pkg)
        if (mediaPaused.add("$pkg|${LimitStore.today()}")) pauseMedia(pkg)
        showOverlay(pkg)
    }

    private fun showOverlay(pkg: String) {
        hideOverlay()
        if (!Settings.canDrawOverlays(this)) return

        val view = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#202124"))
            setPadding(64, 64, 64, 64)
            addView(TextView(this@LimitService).apply {
                text = "오늘 사용 시간을 다 썼어요"
                textSize = 22f
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
            })
            addView(TextView(this@LimitService).apply {
                text = "내일 다시 사용할 수 있어요"
                textSize = 16f
                setTextColor(Color.LTGRAY)
                gravity = Gravity.CENTER
                setPadding(0, 24, 0, 48)
            })
            addView(Button(this@LimitService).apply {
                text = "홈으로"
                setOnClickListener { goHome() }
            })
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )
        windowManager.addView(view, params)
        overlay = view
        overlayPkg = pkg
    }

    private fun hideOverlay() {
        overlay?.let {
            try {
                windowManager.removeView(it)
            } catch (e: IllegalArgumentException) {
                // 이미 제거된 화면이면 무시합니다.
            }
        }
        overlay = null
        overlayPkg = null
    }

    private fun goHome() {
        startActivity(
            Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_HOME)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    /** 재생 중인 앱을 멈춥니다. 알림 접근 권한이 있어야 동작합니다. */
    private fun pauseMedia(pkg: String) {
        try {
            val manager = getSystemService(MEDIA_SESSION_SERVICE) as MediaSessionManager
            val listener = ComponentName(this, LimitNotificationListener::class.java)
            manager.getActiveSessions(listener)
                .filter { it.packageName == pkg }
                .forEach { it.transportControls?.pause() }
        } catch (e: SecurityException) {
            // 알림 접근 권한이 없으면 재생 정지는 건너뜁니다.
        }
    }

    companion object {
        private const val POLL_MS = 2_000L
        private const val NOTI_ID = 1
        private const val CHANNEL_ID = "monitor"
    }
}
