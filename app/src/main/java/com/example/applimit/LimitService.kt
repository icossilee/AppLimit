package com.example.applimit

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.media.session.MediaSessionManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.view.accessibility.AccessibilityEvent
import android.widget.Toast

/** 포그라운드 앱을 감지해 사용 시간을 세고, 남은 시간을 알리며, 한도를 넘으면 멈추고 홈으로 보냅니다. */
class LimitService : AccessibilityService() {

    private val handler = Handler(Looper.getMainLooper())
    private var fgPkg: String? = null
    private var fgSince = 0L
    private val warned = mutableSetOf<String>()

    private val ticker = object : Runnable {
        override fun run() {
            val pkg = fgPkg ?: return
            flush()
            checkWarnings(pkg)
            if (!enforce(pkg)) handler.postDelayed(this, TICK_MS)
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg == fgPkg) return

        flush()
        handler.removeCallbacks(ticker)
        fgPkg = pkg
        fgSince = System.currentTimeMillis()

        if (!enforce(pkg) && LimitStore.getLimitMinutes(this, pkg) > 0) {
            handler.postDelayed(ticker, TICK_MS)
        }
    }

    override fun onInterrupt() {
        handler.removeCallbacks(ticker)
    }

    /** 마지막 기록 이후 경과 시간을 사용 시간에 더합니다. 화면이 꺼져 있으면 세지 않습니다. */
    private fun flush() {
        val pkg = fgPkg ?: return
        val now = System.currentTimeMillis()
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        if (pm.isInteractive && LimitStore.getLimitMinutes(this, pkg) > 0) {
            LimitStore.addUsedMillis(this, pkg, now - fgSince)
        }
        fgSince = now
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

        val key = "$pkg|${LimitStore.today()}|$threshold"
        if (warned.add(key)) {
            Toast.makeText(this, "사용 시간이 ${threshold}분 남았어요", Toast.LENGTH_LONG).show()
        }
    }

    /** 오늘 시간을 다 썼으면 재생을 멈추고 홈으로 보낸 뒤 true를 반환합니다. */
    private fun enforce(pkg: String): Boolean {
        val limitMs = LimitStore.getLimitMinutes(this, pkg) * 60_000L
        val exhausted = LimitStore.isExhausted(this, pkg) ||
            (limitMs > 0 && LimitStore.getUsedMillis(this, pkg) >= limitMs)
        if (!exhausted) return false

        LimitStore.markExhausted(this, pkg)
        Toast.makeText(this, "오늘 사용 시간을 다 썼어요", Toast.LENGTH_SHORT).show()
        pauseMedia(pkg)
        performGlobalAction(GLOBAL_ACTION_HOME)
        return true
    }

    /** 미니 플레이어나 백그라운드 재생도 멈춥니다. 알림 접근 권한이 있어야 동작합니다. */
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
        private const val TICK_MS = 5_000L
    }
}
