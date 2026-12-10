package com.RobinNotBad.BiliClient.adapter

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.model.BgmSubject
import com.RobinNotBad.BiliClient.util.FollowStore
import com.RobinNotBad.BiliClient.util.GlideUtil

/**
 * 番剧卡片适配器（bgm.tv 条目）。
 *
 * 卡片复用工程既有的列表样式（封面 + 标题 + 副信息），点击回调交给页面决定跳转。
 * 追番状态从 [FollowStore] 读，没追过不显示。
 */
class AnimeCardAdapter(
    private val context: Context,
    private val list: MutableList<BgmSubject>,
    private val onClick: (BgmSubject) -> Unit,
) : RecyclerView.Adapter<AnimeCardAdapter.Holder>() {

    class Holder(view: View) : RecyclerView.ViewHolder(view) {
        val cover: ImageView = view.findViewById(R.id.img_cover)
        val title: TextView = view.findViewById(R.id.text_title)
        val meta: TextView = view.findViewById(R.id.text_meta)
        val status: TextView = view.findViewById(R.id.text_status)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
        Holder(LayoutInflater.from(context).inflate(R.layout.cell_anime_card, parent, false))

    override fun getItemCount(): Int = list.size

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val item = list[position]
        holder.title.text = item.displayName

        val metaParts = ArrayList<String>()
        if (item.score > 0) metaParts.add("${item.score}分")
        if (item.rank in 1..9999) metaParts.add("No.${item.rank}")
        if (item.date.isNotBlank()) metaParts.add(item.date)
        holder.meta.text = metaParts.joinToString(" · ")

        val status = FollowStore.statusOf(item.id)
        if (status > 0) {
            holder.status.visibility = View.VISIBLE
            holder.status.text = statusLabel(status)
        } else {
            holder.status.visibility = View.GONE
        }

        GlideUtil.request(holder.cover, item.cover, R.mipmap.placeholder)
        holder.itemView.setOnClickListener { onClick(item) }
    }

    private fun statusLabel(status: Int): String = when (status) {
        1 -> "想看"
        2 -> "在看"
        3 -> "看过"
        4 -> "搁置"
        5 -> "抛弃"
        else -> ""
    }
}
