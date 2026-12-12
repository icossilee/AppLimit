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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }

        root.addView(Button(this).apply {
            text = "1. 접근성 권한 켜기"
            setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        })

        val search = EditText(this).apply {
            hint = "앱 이름으로 검색"
            isSingleLine = true
        }
        root.addView(search)

        val list = ListView(this)
        root.addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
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

    /** 분을 "00시간 00분" 형식으로 바꿉니다. 0이면 제한 없음. */
    private fun formatLimit(minutes: Int): String =
        if (minutes == 0) "제한 없음"
        else String.format("%02d시간 %02d분", minutes / 60, minutes % 60)

    private fun pickLimit(item: AppItem) {
        val options = (0..180 step 5).toList()
        val labels = options.map { formatLimit(it) }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle(item.label)
            .setItems(labels) { _, which ->
                item.limit = options[which]
                LimitStore.setLimitMinutes(this, item.pkg, item.limit)
                listAdapter.notifyDataSetChanged()
            }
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
                text = if (item.limit == 0) "제한 없음" else "하루 " + formatLimit(item.limit)
                textSize = 13f
            })
            row.addView(texts)

            return row
        }
    }
}
