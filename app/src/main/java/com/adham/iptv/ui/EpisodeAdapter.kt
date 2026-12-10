package com.adham.iptv.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.adham.iptv.data.Episode
import com.adham.iptv.databinding.ItemEpisodeBinding
import java.util.Locale

class EpisodeAdapter(
    private val onPlay: (Episode) -> Unit,
    private val onDownload: (Episode) -> Unit
) : RecyclerView.Adapter<EpisodeAdapter.VH>() {

    private val items = ArrayList<Episode>()
    private val sizes = HashMap<Int, Long>()

    fun submit(list: List<Episode>) {
        items.clear()
        items.addAll(list)
        notifyDataSetChanged()
    }

    fun setSize(episodeId: Int, bytes: Long) {
        sizes[episodeId] = bytes
        val index = items.indexOfFirst { it.id == episodeId }
        if (index >= 0) notifyItemChanged(index)
    }

    class VH(val b: ItemEpisodeBinding) : RecyclerView.ViewHolder(b.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
        VH(ItemEpisodeBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: VH, position: Int) {
        val episode = items[position]
        holder.b.title.text = "${episode.number}. ${episode.title}"
        val subtitle = StringBuilder()
        subtitle.append("الموسم ").append(episode.season)
            .append(" • ").append(episode.ext.uppercase())
        when (val size = sizes[episode.id]) {
            null -> subtitle.append(" • جارٍ حساب الحجم…")
            -1L -> Unit
            else -> subtitle.append(" • ").append(formatSize(size))
        }
        holder.b.subtitle.text = subtitle.toString()
        holder.b.playBtn.setOnClickListener { onPlay(episode) }
        holder.b.dlBtn.setOnClickListener { onDownload(episode) }
    }

    private fun formatSize(bytes: Long): String = if (bytes >= 1024L * 1024L * 1024L) {
        String.format(Locale.US, "%.2f GB", bytes / 1073741824.0)
    } else {
        String.format(Locale.US, "%.0f MB", bytes / 1048576.0)
    }
}
