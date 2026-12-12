package com.example.applimit

import android.accessibilityservice.AccessibilityService
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.view.accessibility.AccessibilityEvent
import android.widget.Toast

/** 포그라운드 앱을 감지해 사용 시간을 세고, 한도를 넘으면 홈으로 보냅니다. */
class LimitService : AccessibilityService() {

    private val handler = Handler(Looper.getMainLooper())
    private var fgPkg: String? = null
    private var fgSince = 0L

    private val ticker = object : Runnable {
        override fun run() {
            val pkg = fgPkg ?: return
            flush()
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

        if (LimitStore.getLimitMinutes(this, pkg) > 0 && !enforce(pkg)) {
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

    /** 한도를 넘었으면 홈으로 보내고 true를 반환합니다. */
    private fun enforce(pkg: String): Boolean {
        val limitMs = LimitStore.getLimitMinutes(this, pkg) * 60_000L
        if (limitMs <= 0 || LimitStore.getUsedMillis(this, pkg) < limitMs) return false
        Toast.makeText(this, "오늘 사용 시간을 다 썼어요", Toast.LENGTH_SHORT).show()
        performGlobalAction(GLOBAL_ACTION_HOME)
        return true
    }

    companion object {
        private const val TICK_MS = 5_000L
    }
}
