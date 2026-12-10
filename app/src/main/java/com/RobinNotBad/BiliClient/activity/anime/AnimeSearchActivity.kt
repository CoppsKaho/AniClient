package com.RobinNotBad.BiliClient.activity.anime

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.InstanceActivity
import com.RobinNotBad.BiliClient.adapter.AnimeCardAdapter
import com.RobinNotBad.BiliClient.api.BgmApi
import com.RobinNotBad.BiliClient.model.BgmSubject
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.MsgUtil

/**
 * 番剧搜索页：关键词走 bgm.tv 搜索，结果列表点进详情页。
 */
class AnimeSearchActivity : InstanceActivity() {

    private lateinit var edit: EditText
    private lateinit var recycler: RecyclerView
    private lateinit var emptyTip: TextView
    private var adapter: AnimeCardAdapter? = null
    private val list = ArrayList<BgmSubject>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        asyncInflate(R.layout.activity_anime_search) { _, _ ->
            edit = findViewById(R.id.edit_search)
            recycler = findViewById(R.id.recyclerView)
            emptyTip = findViewById(R.id.emptyTip)

            recycler.layoutManager = LinearLayoutManager(this)
            adapter = AnimeCardAdapter(this, list) { subject -> openDetail(subject) }
            recycler.adapter = adapter

            findViewById<TextView>(R.id.btn_search).setOnClickListener { doSearch() }
            edit.setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                    doSearch()
                    true
                } else false
            }
        }
    }

    private fun openDetail(subject: BgmSubject) {
        val intent = Intent(this, AnimeDetailActivity::class.java)
        intent.putExtra("subjectId", subject.id)
        intent.putExtra("title", subject.displayName)
        startActivity(intent)
    }

    private fun doSearch() {
        val keyword = edit.text?.toString()?.trim().orEmpty()
        if (keyword.isEmpty()) return
        emptyTip.visibility = View.GONE
        CenterThreadPool.run {
            try {
                val page = BgmApi.search(keyword)
                runOnUiThread {
                    list.clear()
                    list.addAll(page.items)
                    adapter?.notifyDataSetChanged()
                    if (list.isEmpty()) {
                        emptyTip.text = getString(R.string.anime_search_empty)
                        emptyTip.visibility = View.VISIBLE
                    }
                }
            } catch (e: Exception) {
                Logu.e("AnimeSearch", "搜索失败：" + e.message)
                runOnUiThread { MsgUtil.showMsg(getString(R.string.anime_search_failed)) }
            }
        }
    }
}
