package com.example.applimit

import android.content.Context
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 앱별 하루 한도와 오늘 사용 시간을 저장합니다. 날짜가 바뀌면 사용 시간은 자동으로 0이 됩니다. */
object LimitStore {
    private const val PREFS = "limits"

    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun today(): String = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())

    /** 하루 한도(분). 0이면 제한 없음. */
    fun getLimitMinutes(c: Context, pkg: String): Int =
        prefs(c).getInt("limit_$pkg", 0)

    /** 5분 단위로 저장합니다. */
    fun setLimitMinutes(c: Context, pkg: String, minutes: Int) {
        prefs(c).edit().putInt("limit_$pkg", (minutes / 5) * 5).apply()
    }

    /** 오늘 사용한 밀리초. */
    fun getUsedMillis(c: Context, pkg: String): Long {
        val p = prefs(c)
        return if (p.getString("date_$pkg", "") == today()) p.getLong("used_$pkg", 0L) else 0L
    }

    fun addUsedMillis(c: Context, pkg: String, millis: Long) {
        val base = getUsedMillis(c, pkg)
        prefs(c).edit()
            .putString("date_$pkg", today())
            .putLong("used_$pkg", base + millis)
            .apply()
    }

    /** 오늘 시간을 모두 쓴 앱으로 표시합니다. 한도를 바꿔도 자정까지 유지됩니다. */
    fun markExhausted(c: Context, pkg: String) {
        prefs(c).edit().putString("exhausted_$pkg", today()).apply()
    }

    fun isExhausted(c: Context, pkg: String): Boolean =
        prefs(c).getString("exhausted_$pkg", "") == today()
}
