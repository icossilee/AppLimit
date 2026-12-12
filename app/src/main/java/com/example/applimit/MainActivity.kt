package com.example.applimit

import android.app.Activity
import android.app.AlertDialog
import android.app.AppOpsManager
import android.content.Intent
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    data class AppItem(val label: String, val pkg: String, val icon: Drawable, var limit: Int)

    private val allItems = mutableListOf<AppItem>()
    private val shownItems = mutableListOf<AppItem>()
    private lateinit var listAdapter: AppAdapter
    private lateinit var checklist: LinearLayout

    private companion object {
        const val STEP_MIN = 5
        const val MAX_MIN = 720
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }

        checklist = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(checklist)

        root.addView(Button(this).apply {
            text = "사용 시간 감시 시작"
            setOnClickListener { startMonitor() }
        })

        val search = EditText(this).apply {
            hint = "앱 이름으로 검색"
            isSingleLine = true
        }
        root.addView(search)

        val list = ListView(this)
        root.addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        val bottom = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        bottom.addView(
            Button(this).apply {
                text = "현황 보기"
                setOnClickListener { showStatus() }
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        bottom.addView(
            Button(this).apply {
                text = "저장"
                setOnClickListener { confirmSave() }
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        root.addView(bottom)

        setContentView(root)

        loadApps()
        listAdapter = AppAdapter()
        list.adapter = listAdapter
        list.setOnItemClickListener { _, _, position, _ -> pickLimit(shownItems[position]) }

        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                applyFilter(s?.toString().orEmpty())
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        applyFilter("")
    }

    override fun onResume() {
        super.onResume()
        refreshChecklist()
        if (hasUsageAccess() && Settings.canDrawOverlays(this)) startMonitor()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    /** 설정해야 할 권한을 체크리스트로 보여 줍니다. 누르면 해당 설정 화면이 바로 열립니다. */
    private fun refreshChecklist() {
        checklist.removeAllViews()
        addCheckRow("1. 사용 정보 접근", hasUsageAccess()) {
            startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
        }
        addCheckRow("2. 다른 앱 위에 표시", Settings.canDrawOverlays(this)) {
            startActivity(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
            )
        }
        addCheckRow("3. 알림 접근 (재생 정지용)", isNotificationAccessOn()) {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
    }

    private fun addCheckRow(title: String, done: Boolean, onOpen: () -> Unit) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(6), 0, dp(6))
        }
        row.addView(
            TextView(this).apply {
                text = (if (done) "✅ " else "⬜ ") + title
                textSize = 15f
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        row.addView(Button(this).apply {
            text = if (done) "확인" else "열기"
            setOnClickListener { onOpen() }
        })
        checklist.addView(row)
    }

    private fun startMonitor() {
        if (!hasUsageAccess() || !Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "1, 2번 권한을 먼저 켜 주세요", Toast.LENGTH_SHORT).show()
            return
        }
        startForegroundService(Intent(this, LimitService::class.java))
    }

    /** 사용 정보 접근 권한이 켜져 있는지 확인합니다. */
    private fun hasUsageAccess(): Boolean {
        val appOps = getSystemService(APP_OPS_SERVICE) as AppOpsManager
        val mode = appOps.checkOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS, android.os.Process.myUid(), packageName
        )
        return mode == AppOpsManager.MODE_ALLOWED
    }

    /** 알림 접근 권한(재생 정지용)이 켜져 있는지 확인합니다. */
    private fun isNotificationAccessOn(): Boolean {
        val enabled = Settings.Secure.getString(
            contentResolver, Settings.Secure.ENABLED_NOTIFICATION_LISTENERS
        ).orEmpty()
        return enabled.contains(packageName)
    }

    /** 저장된 설정으로 앱 목록을 만듭니다. */
    private fun loadApps() {
        val pm = packageManager
        allItems.clear()
        pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .distinctBy { it.activityInfo.packageName }
            .filter { it.activityInfo.packageName != packageName }
            .forEach { ri ->
                val pkg = ri.activityInfo.packageName
                allItems.add(
                    AppItem(
                        label = ri.loadLabel(pm).toString(),
                        pkg = pkg,
                        icon = ri.loadIcon(pm),
                        limit = LimitStore.getLimitMinutes(this, pkg)
                    )
                )
            }
        allItems.sortBy { it.label }
    }

    private fun applyFilter(query: String) {
        val q = query.trim()
        shownItems.clear()
        shownItems.addAll(allItems.filter { it.label.contains(q, ignoreCase = true) })
        listAdapter.notifyDataSetChanged()
    }

    /** 분을 "00시간 00분" 형식으로 바꿉니다. */
    private fun formatTime(minutes: Int): String =
        String.format("%02d시간 %02d분", minutes / 60, minutes % 60)

    /** 한도 표시용. 0이면 제한 없음. */
    private fun formatLimit(minutes: Int): String =
        if (minutes == 0) "제한 없음" else formatTime(minutes)

    /** − / + 버튼으로 5분씩 고릅니다. 저장은 저장 버튼에서 합니다. */
    private fun pickLimit(item: AppItem) {
        var minutes = item.limit

        val valueText = TextView(this).apply {
            textSize = 28f
            gravity = Gravity.CENTER
            text = formatLimit(minutes)
        }
        val minusButton = Button(this).apply {
            text = "−"
            textSize = 24f
            setOnClickListener {
                minutes = (minutes - STEP_MIN).coerceAtLeast(0)
                valueText.text = formatLimit(minutes)
            }
        }
        val plusButton = Button(this).apply {
            text = "+"
            textSize = 24f
            setOnClickListener {
                minutes = (minutes + STEP_MIN).coerceAtMost(MAX_MIN)
                valueText.text = formatLimit(minutes)
            }
        }

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
            addView(minusButton, LinearLayout.LayoutParams(dp(64), dp(64)))
            addView(valueText, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(plusButton, LinearLayout.LayoutParams(dp(64), dp(64)))
        }

        AlertDialog.Builder(this)
            .setTitle(item.label)
            .setView(content)
            .setPositiveButton("완료") { _, _ ->
                item.limit = minutes
                listAdapter.notifyDataSetChanged()
            }
            .setNegativeButton("취소", null)
            .show()
    }

    /** 선택한 설정을 보여 주고 확인을 받은 뒤 저장합니다. */
    private fun confirmSave() {
        val selected = allItems.filter { it.limit > 0 }
        val body = if (selected.isEmpty()) {
            "설정된 앱이 없습니다.\n확인하면 모든 앱의 제한이 해제됩니다."
        } else {
            selected.joinToString("\n") { "${it.label}  ·  하루 ${formatLimit(it.limit)}" }
        }

        AlertDialog.Builder(this)
            .setTitle("이렇게 저장할까요?")
            .setMessage(body)
            .setPositiveButton("확인") { _, _ ->
                allItems.forEach { LimitStore.setLimitMinutes(this, it.pkg, it.limit) }
                AlertDialog.Builder(this)
                    .setMessage("저장되었습니다")
                    .setPositiveButton("확인", null)
                    .show()
            }
            .setNegativeButton("취소", null)
            .show()
    }

    /** 저장된 설정과 오늘 남은 시간을 팝업으로 보여 줍니다. */
    private fun showStatus() {
        val missing = buildList {
            if (!hasUsageAccess()) add("사용 정보 접근")
            if (!Settings.canDrawOverlays(this@MainActivity)) add("다른 앱 위에 표시")
            if (!isNotificationAccessOn()) add("알림 접근(재생 정지)")
        }
        val warning = if (missing.isEmpty()) "" else "⚠ 꺼진 권한: ${missing.joinToString(", ")}\n\n"

        val limited = allItems.filter { LimitStore.getLimitMinutes(this, it.pkg) > 0 }
        val body = warning + if (limited.isEmpty()) {
            "설정된 앱이 없습니다."
        } else {
            limited.joinToString("\n\n") { item ->
                val limit = LimitStore.getLimitMinutes(this, item.pkg)
                val usedMinutes = (LimitStore.getUsedMillis(this, item.pkg) / 60_000L).toInt()
                val remain = (limit - usedMinutes).coerceAtLeast(0)
                "${item.label}\n한도 ${formatTime(limit)}  ·  남은 시간 ${formatTime(remain)}"
            }
        }

        AlertDialog.Builder(this)
            .setTitle("설정 현황")
            .setMessage(body)
            .setPositiveButton("닫기", null)
            .show()
    }

    private inner class AppAdapter : BaseAdapter() {
        override fun getCount(): Int = shownItems.size
        override fun getItem(position: Int): AppItem = shownItems[position]
        override fun getItemId(position: Int): Long = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val item = shownItems[position]

            val row = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(12), 0, dp(12))
            }

            row.addView(
                ImageView(this@MainActivity).apply { setImageDrawable(item.icon) },
                LinearLayout.LayoutParams(dp(48), dp(48)).apply { rightMargin = dp(16) }
            )

            val texts = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL }
            texts.addView(TextView(this@MainActivity).apply {
                text = item.label
                textSize = 16f
            })
            texts.addView(TextView(this@MainActivity).apply {
                text = if (item.limit == 0) "제한 없음" else "하루 " + formatTime(item.limit)
                textSize = 13f
            })
            row.addView(texts)

            return row
        }
    }
}
