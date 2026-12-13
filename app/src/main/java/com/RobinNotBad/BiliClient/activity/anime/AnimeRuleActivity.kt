package com.RobinNotBad.BiliClient.activity.anime

import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.util.Base64
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.BaseActivity
import com.RobinNotBad.BiliClient.activity.file.FileBrowserActivity
import com.RobinNotBad.BiliClient.api.AnimeNet
import com.RobinNotBad.BiliClient.model.AnimekoRule
import com.RobinNotBad.BiliClient.model.KazumiRule
import com.RobinNotBad.BiliClient.util.AnimekoRuleStore
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.KazumiRuleStore
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.MsgUtil
import java.io.File

/**
 * 番剧源管理。
 *
 * 三种导入方式（对应 Kazumi 的导入交互）：
 * ① 输入框输入 JSON  ② 从网络导入（http/https / kazumi:// 链接）  ③ 从本地文件导入
 * 另外保留「从剪贴板导入」这个快捷入口；已导入规则长按删除。
 */
class AnimeRuleActivity : BaseActivity() {

    private lateinit var recycler: RecyclerView
    private lateinit var statusTip: TextView
    private lateinit var editJson: EditText
    private lateinit var editUrl: EditText
    private var adapter: RuleAdapter? = null
    private val rules = ArrayList<RuleRow>()

    private val filePickerLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val uri = result.data?.data
        if (result.resultCode != RESULT_OK || uri == null) return@registerForActivityResult
        val target = uri
        CenterThreadPool.run {
            try {
                val text = readTextFromUri(target)
                doImport(text, "文件")
            } catch (e: Exception) {
                Logu.e("AnimeRule", "读取规则文件失败：" + e.message)
                runOnUiThread { MsgUtil.showMsg(getString(R.string.anime_import_file_failed, e.message ?: "")) }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        asyncInflate(R.layout.activity_anime_rules) { _, _ ->
            recycler = findViewById(R.id.recyclerView)
            statusTip = findViewById(R.id.statusTip)
            editJson = findViewById(R.id.edit_json)
            editUrl = findViewById(R.id.edit_url)
            recycler.layoutManager = LinearLayoutManager(this)
            adapter = RuleAdapter(rules)
            recycler.adapter = adapter

            findViewById<TextView>(R.id.btn_import_json).setOnClickListener { importFromJsonBox() }
            findViewById<TextView>(R.id.btn_import_url).setOnClickListener { importFromUrl() }
            findViewById<TextView>(R.id.btn_import_file).setOnClickListener { pickFile() }
            findViewById<TextView>(R.id.btn_import_clip).setOnClickListener { importFromClipboard() }
            refresh()
        }
    }

    // ------------------------------------------------------------- 三种导入方式

    /** ① 输入框里的 JSON 直接导入。 */
    private fun importFromJsonBox() {
        val text = editJson.text?.toString()?.trim().orEmpty()
        if (text.isEmpty()) {
            MsgUtil.showMsg(getString(R.string.anime_rule_import_hint))
            return
        }
        doImport(text, "输入框")
        editJson.setText("")
    }

    /** ② 从网络导入：支持 http(s) 直链与 kazumi:// 分享链接。 */
    private fun importFromUrl() {
        val raw = editUrl.text?.toString()?.trim().orEmpty()
        if (raw.isEmpty()) {
            MsgUtil.showMsg(getString(R.string.anime_import_url_empty))
            return
        }
        setTip("正在下载规则…")
        CenterThreadPool.run {
            try {
                val text = fetchRuleText(raw)
                doImport(text, "网络")
                editUrl.setText("")
            } catch (e: Exception) {
                Logu.e("AnimeRule", "网络导入失败：" + e.message)
                runOnUiThread {
                    setTip(null)
                    MsgUtil.showMsg(getString(R.string.anime_import_url_failed, e.message ?: ""))
                }
            }
        }
    }

    /** ③ 从本地文件导入（走内置文件浏览器，手表上没有 DocumentsUI 也能用）。 */
    private fun pickFile() {
        try {
            filePickerLauncher.launch(FileBrowserActivity.pickRule(this))
        } catch (e: Exception) {
            Logu.e("AnimeRule", "打开文件选择器失败：" + e.message)
            MsgUtil.showMsg(getString(R.string.anime_import_file_failed, e.message ?: ""))
        }
    }

    /** 从剪贴板导入（保留的快捷入口）。 */
    private fun importFromClipboard() {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val text = cm.primaryClip?.getItemAt(0)?.text?.toString()
        if (text.isNullOrBlank()) {
            MsgUtil.showMsg(getString(R.string.anime_rule_import_hint))
            return
        }
        doImport(text, "剪贴板")
    }

    // ------------------------------------------------------------- 工具

    /**
     * 统一导入入口：先按 Kazumi 规则解析，不成立再按 Animeko 数据源解析，
     * 两种格式的字段名没有重叠，自动判别不会误伤。
     */
    private fun doImport(text: String, label: String) {
        try {
            val count = try {
                KazumiRuleStore.import(text)
            } catch (e: Exception) {
                AnimekoRuleStore.import(text)
            }
            runOnUiThread {
                setTip(null)
                MsgUtil.showMsg(getString(R.string.anime_rule_import_ok, count))
                refresh()
            }
        } catch (e: Exception) {
            Logu.e("AnimeRule", "导入失败（$label）：" + e.message)
            runOnUiThread {
                setTip(null)
                MsgUtil.showMsg(getString(R.string.anime_rule_import_fail, e.message ?: ""))
            }
        }
    }

    /**
     * 按链接取规则文本：
     * - `http(s)://…` 直接下载；
     * - `kazumi://https://…` / `kazumi://import/https://…` → 取出 http 地址下载；
     * - `kazumi://<base64>` → 解出 JSON 文本本身。
     */
    private fun fetchRuleText(raw: String): String {
        if (!raw.startsWith("kazumi://", ignoreCase = true)) {
            return AnimeNet.get(raw)
        }
        val rest = raw.substring("kazumi://".length).trim()
        val url = rest.removePrefix("import/")
        if (url.startsWith("http://", true) || url.startsWith("https://", true)) {
            return AnimeNet.get(url)
        }
        val decoded = try {
            String(Base64.decode(rest, Base64.NO_WRAP), Charsets.UTF_8)
        } catch (e: Exception) {
            ""
        }
        val trimmed = decoded.trimStart()
        if (trimmed.startsWith("{") || trimmed.startsWith("[")) return decoded
        throw IllegalArgumentException("无法识别的 kazumi:// 链接")
    }

    private fun readTextFromUri(uri: Uri): String {
        if (uri.scheme == "file") {
            val path = uri.path ?: throw IllegalArgumentException("无效文件路径")
            return File(path).readText(Charsets.UTF_8)
        }
        return contentResolver.openInputStream(uri)?.use { input ->
            input.bufferedReader(Charsets.UTF_8).readText()
        } ?: throw IllegalArgumentException("无法读取文件")
    }

    private fun setTip(text: String?) {
        if (::statusTip.isInitialized) {
            statusTip.text = text ?: ""
            statusTip.visibility = if (text.isNullOrEmpty()) View.GONE else View.VISIBLE
        }
    }

    private fun refresh() {
        rules.clear()
        KazumiRuleStore.load().forEach { rules.add(RuleRow.Kazumi(it)) }
        AnimekoRuleStore.load().forEach { rules.add(RuleRow.Animeko(it)) }
        adapter?.notifyDataSetChanged()
        if (rules.isEmpty()) {
            statusTip.text = getString(R.string.anime_rule_empty)
            statusTip.visibility = View.VISIBLE
        } else {
            statusTip.text = "共 ${rules.size} 个番剧源（Kazumi ${rules.count { it is RuleRow.Kazumi }} · Animeko ${rules.count { it is RuleRow.Animeko }}），长按可删除"
            statusTip.visibility = View.VISIBLE
        }
    }

    /** 列表行：Kazumi 规则或 Animeko 源。 */
    private sealed class RuleRow {
        abstract val title: String
        abstract val subtitle: String
        abstract fun remove()

        data class Kazumi(val rule: KazumiRule) : RuleRow() {
            override val title: String get() = rule.name
            override val subtitle: String get() = "Kazumi · v${rule.version}  ${rule.baseURL}"
            override fun remove() = KazumiRuleStore.remove(rule.name)
        }

        data class Animeko(val rule: AnimekoRule) : RuleRow() {
            override val title: String get() = rule.name
            override val subtitle: String get() = "Animeko · 优先级 ${rule.tier}"
            override fun remove() = AnimekoRuleStore.remove(rule.name)
        }
    }

    private inner class RuleAdapter(private val data: List<RuleRow>) :
        RecyclerView.Adapter<RuleAdapter.Holder>() {

        inner class Holder(view: View) : RecyclerView.ViewHolder(view) {
            val title: TextView = view.findViewById(R.id.text_row_title)
            val subtitle: TextView = view.findViewById(R.id.text_row_subtitle)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
            Holder(LayoutInflater.from(parent.context).inflate(R.layout.cell_anime_row, parent, false))

        override fun getItemCount(): Int = data.size

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val row = data[position]
            holder.title.text = row.title
            holder.subtitle.text = row.subtitle
            holder.itemView.setOnLongClickListener {
                row.remove()
                refresh()
                true
            }
        }
    }
}
