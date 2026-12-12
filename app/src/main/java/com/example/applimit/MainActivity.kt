package com.example.applimit

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.drawable.Drawable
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

class MainActivity : Activity() {

    data class AppItem(val label: String, val pkg: String, val icon: Drawable, var limit: Int)

    private val allItems = mutableListOf<AppItem>()
    private val shownItems = mutableListOf<AppItem>()
    private lateinit var listAdapter: AppAdapter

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

        root.addView(Button(this).apply {
            text = "접근성 권한 켜기"
            setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        })

        root.addView(Button(this).apply {
            text = "알림 접근 켜기 (재생 정지용)"
            setOnClickListener { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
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

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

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

    /** 한도를 고르기만 하고, 저장은 저장 버튼에서 합니다. */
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
        val limited = allItems.filter { LimitStore.getLimitMinutes(this, it.pkg) > 0 }
        val warning =
            (if (isServiceEnabled()) "" else "⚠ 접근성 권한이 꺼져 있어 사용 시간이 기록되지 않습니다.\n\n") +
            (if (isNotificationAccessOn()) "" else "⚠ 알림 접근 권한이 꺼져 있어 한도 도달 시 재생이 멈추지 않습니다.\n\n")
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

    /** 알림 접근 권한(재생 정지용)이 켜져 있는지 확인합니다. */
    private fun isNotificationAccessOn(): Boolean {
        val enabled = Settings.Secure.getString(
            contentResolver, Settings.Secure.ENABLED_NOTIFICATION_LISTENERS
        ).orEmpty()
        return enabled.contains(packageName)
    }

    /** 접근성 서비스(LimitService)가 켜져 있는지 확인합니다. */
    private fun isServiceEnabled(): Boolean {
        val enabled = Settings.Secure.getString(
            contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ).orEmpty()
        return enabled.contains("$packageName/${LimitService::class.java.name}") ||
            enabled.contains("$packageName/.LimitService")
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
