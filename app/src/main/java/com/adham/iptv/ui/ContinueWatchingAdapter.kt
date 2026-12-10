package com.adham.iptv.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.adham.iptv.data.PlaybackTracker
import com.adham.iptv.data.WatchHistoryItem
import com.adham.iptv.databinding.ItemContinueBinding

class ContinueWatchingAdapter(
    private val onClick: (WatchHistoryItem) -> Unit,
    private val onRemove: (WatchHistoryItem) -> Unit
) : RecyclerView.Adapter<ContinueWatchingAdapter.VH>() {

    private var items: List<WatchHistoryItem> = emptyList()

    fun submit(list: List<WatchHistoryItem>) {
        items = list
        notifyDataSetChanged()
    }

    class VH(val b: ItemContinueBinding) : RecyclerView.ViewHolder(b.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
        VH(ItemContinueBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = items[position]
        val percent = if (item.durationMs > 0) {
            ((item.positionMs * 100) / item.durationMs).toInt().coerceIn(0, 100)
        } else {
            0
        }

        holder.b.title.text = item.title
        holder.b.subtitle.text = if (item.durationMs > 0) {
            "${PlaybackTracker.formatTime(item.positionMs)} / ${PlaybackTracker.formatTime(item.durationMs)} • $percent%"
        } else {
            "شوهد حتى ${PlaybackTracker.formatTime(item.positionMs)}"
        }
        holder.b.progress.progress = percent

        holder.b.root.setOnClickListener { onClick(item) }
        holder.b.removeBtn.setOnClickListener { onRemove(item) }
    }
}
