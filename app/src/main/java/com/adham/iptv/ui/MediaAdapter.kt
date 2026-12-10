package com.adham.iptv.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.adham.iptv.R
import com.adham.iptv.data.Kind
import com.adham.iptv.data.Media
import com.adham.iptv.databinding.ItemMediaBinding
import com.bumptech.glide.Glide

class MediaAdapter(
    private val isFavorite: (Media) -> Boolean,
    private val onClick: (Media) -> Unit,
    private val onToggleFavorite: (Media) -> Unit
) : RecyclerView.Adapter<MediaAdapter.VH>() {

    private var items: List<Media> = emptyList()

    fun submit(list: List<Media>) {
        items = list
        notifyDataSetChanged()
    }

    fun refreshFavoriteState(media: Media) {
        val index = items.indexOfFirst { it.kind == media.kind && it.id == media.id }
        if (index >= 0) notifyItemChanged(index)
    }

    class VH(val b: ItemMediaBinding) : RecyclerView.ViewHolder(b.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
        VH(ItemMediaBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = items[position]
        holder.b.title.text = item.name
        holder.b.subtitle.text = when (item.kind) {
            Kind.LIVE -> "قناة مباشرة"
            Kind.MOVIE -> if (item.rating.isNotEmpty()) "فيلم • ★ ${item.rating}" else "فيلم"
            Kind.SERIES -> if (item.rating.isNotEmpty()) "مسلسل • ★ ${item.rating}" else "مسلسل"
        }
        if (item.image.isNotEmpty()) {
            Glide.with(holder.b.thumb)
                .load(item.image)
                .centerCrop()
                .placeholder(R.color.surface2)
                .into(holder.b.thumb)
        } else {
            Glide.with(holder.b.thumb).clear(holder.b.thumb)
            holder.b.thumb.setImageDrawable(null)
        }
        holder.b.favBtn.setImageResource(
            if (isFavorite(item)) R.drawable.ic_star_filled else R.drawable.ic_star_outline
        )
        holder.b.root.setOnClickListener { onClick(item) }
        holder.b.favBtn.setOnClickListener { onToggleFavorite(item) }
    }
}
