package com.example.applimit

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView

class MainActivity : Activity() {

    data class AppItem(val label: String, val pkg: String, var limit: Int) {
        override fun toString(): String =
            if (limit == 0) "$label  (제한 없음)" else "$label  (하루 ${limit}분)"
    }

    private lateinit var adapter: ArrayAdapter<AppItem>

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 32, 32, 32)
        }

        root.addView(Button(this).apply {
            text = "1. 접근성 권한 켜기"
            setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        })

        root.addView(TextView(this).apply {
            text = "2. 앱을 누르면 하루 사용 시간을 정합니다. 0분은 제한 없음이고, 5분 단위입니다."
            setPadding(0, 24, 0, 24)
        })

        val list = ListView(this)
        root.addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)

        val pm = packageManager
        val items = pm.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0
        )
            .map { ri ->
                val pkg = ri.activityInfo.packageName
                AppItem(ri.loadLabel(pm).toString(), pkg, LimitStore.getLimitMinutes(this, pkg))
            }
            .distinctBy { it.pkg }
            .filter { it.pkg != packageName }
            .sortedBy { it.label }

        adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, items)
        list.adapter = adapter
        list.setOnItemClickListener { _, _, position, _ -> pickLimit(adapter.getItem(position)!!) }
    }

    private fun pickLimit(item: AppItem) {
        val options = (0..180 step 5).toList()
        val labels = options.map { if (it == 0) "제한 없음" else "${it}분" }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle(item.label)
            .setItems(labels) { _, which ->
                item.limit = options[which]
                LimitStore.setLimitMinutes(this, item.pkg, item.limit)
                adapter.notifyDataSetChanged()
            }
            .show()
    }
}
