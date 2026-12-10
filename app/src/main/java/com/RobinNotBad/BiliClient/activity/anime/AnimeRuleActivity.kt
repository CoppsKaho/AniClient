package com.RobinNotBad.BiliClient.activity.anime

import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.BaseActivity
import com.RobinNotBad.BiliClient.model.KazumiRule
import com.RobinNotBad.BiliClient.util.KazumiRuleStore
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.MsgUtil

/**
 * 番剧源管理：从剪贴板导入 Kazumi 规则 JSON（单条或数组），长按删除已导入规则。
 */
class AnimeRuleActivity : BaseActivity() {

    private lateinit var recycler: RecyclerView
    private lateinit var statusTip: TextView
    private var adapter: RuleAdapter? = null
    private val rules = ArrayList<KazumiRule>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        asyncInflate(R.layout.activity_anime_rules) { _, _ ->
            recycler = findViewById(R.id.recyclerView)
            statusTip = findViewById(R.id.statusTip)
            recycler.layoutManager = LinearLayoutManager(this)
            adapter = RuleAdapter(rules)
            recycler.adapter = adapter
            findViewById<TextView>(R.id.btn_import).setOnClickListener { importFromClipboard() }
            refresh()
        }
    }

    private fun refresh() {
        rules.clear()
        rules.addAll(KazumiRuleStore.load())
        adapter?.notifyDataSetChanged()
        if (rules.isEmpty()) {
            statusTip.text = getString(R.string.anime_rule_empty) + "\n" + getString(R.string.anime_rule_import_hint)
            statusTip.visibility = View.VISIBLE
        } else {
            statusTip.text = "共 ${rules.size} 个规则，长按可删除"
            statusTip.visibility = View.VISIBLE
        }
    }

    private fun importFromClipboard() {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = cm.primaryClip
        val text = clip?.getItemAt(0)?.text?.toString()
        if (text.isNullOrBlank()) {
            MsgUtil.showMsg(getString(R.string.anime_rule_import_hint))
            return
        }
        try {
            val count = KazumiRuleStore.import(text)
            MsgUtil.showMsg(getString(R.string.anime_rule_import_ok, count))
            refresh()
        } catch (e: Exception) {
            Logu.e("AnimeRule", "导入失败：" + e.message)
            MsgUtil.showMsg(getString(R.string.anime_rule_import_fail, e.message ?: ""))
        }
    }

    private inner class RuleAdapter(private val data: List<KazumiRule>) :
        RecyclerView.Adapter<RuleAdapter.Holder>() {

        inner class Holder(view: View) : RecyclerView.ViewHolder(view) {
            val title: TextView = view.findViewById(R.id.text_row_title)
            val subtitle: TextView = view.findViewById(R.id.text_row_subtitle)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
            Holder(LayoutInflater.from(parent.context).inflate(R.layout.cell_anime_row, parent, false))

        override fun getItemCount(): Int = data.size

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val rule = data[position]
            holder.title.text = rule.name
            holder.subtitle.text = "v${rule.version}  ${rule.baseURL}"
            holder.itemView.setOnLongClickListener {
                KazumiRuleStore.remove(rule.name)
                refresh()
                true
            }
        }
    }
}
