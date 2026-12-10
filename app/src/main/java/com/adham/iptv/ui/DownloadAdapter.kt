package com.adham.iptv.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView
import com.adham.iptv.data.DState
import com.adham.iptv.data.DownloadTask
import com.adham.iptv.data.PlaybackTracker
import com.adham.iptv.databinding.ItemDownloadBinding
import java.util.Locale

class DownloadAdapter(
    private val onPrimary: (DownloadTask) -> Unit,
    private val onDelete: (DownloadTask) -> Unit,
    private val onOpenExternal: (DownloadTask) -> Unit,
    private val onOpenLocation: (DownloadTask) -> Unit
) : RecyclerView.Adapter<DownloadAdapter.VH>() {

    private var items: List<DownloadTask> = emptyList()
    private var speeds: Map<Long, Long> = emptyMap()
    private var positions: Map<Long, Long> = emptyMap()

    fun submit(
        list: List<DownloadTask>,
        speedMap: Map<Long, Long> = emptyMap(),
        positionMap: Map<Long, Long> = emptyMap()
    ) {
        items = list
        speeds = speedMap
        positions = positionMap
        notifyDataSetChanged()
    }

    class VH(val b: ItemDownloadBinding) : RecyclerView.ViewHolder(b.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
        VH(ItemDownloadBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: VH, position: Int) {
        val task = items[position]
        val percent = if (task.total > 0) ((task.done * 100) / task.total).toInt() else 0
        val speedBps = speeds[task.id] ?: 0L
        val speed = speedText(speedBps)
        val speedSuffix = if (speed.isNotEmpty()) " • متوسط $speed" else ""
        val remaining = (task.total - task.done).coerceAtLeast(0L)
        val etaSuffix = if (
            task.state == DState.DOWNLOADING && remaining > 0 && speedBps > 0
        ) {
            " • متبقي ${etaText(remaining, speedBps)}"
        } else {
            ""
        }
        val savedPos = if (task.state == DState.COMPLETED) positions[task.id] ?: 0L else 0L

        holder.b.title.text = task.title
        holder.b.status.text = when (task.state) {
            DState.DOWNLOADING -> when {
                task.error.isNotEmpty() -> task.error
                task.total > 0 -> "$percent% • ${mb(task.done)} / ${mb(task.total)}$speedSuffix$etaSuffix"
                else -> "جارٍ التحميل • ${mb(task.done)}$speedSuffix"
            }

            DState.QUEUED -> "في الانتظار — سيُحمَّل تلقائياً بعد الملف الحالي"
            DState.PAUSED -> "متوقف مؤقتاً • ${mb(task.done)}"
            DState.COMPLETED -> if (savedPos > 0) {
                "مكتمل • ${mb(task.done)} • شوهد حتى ${PlaybackTracker.formatTime(savedPos)}"
            } else {
                "مكتمل • ${mb(task.done)}"
            }
            else -> task.state
        }
        holder.b.actionBtn.text = when (task.state) {
            DState.DOWNLOADING, DState.QUEUED -> "إيقاف مؤقت"
            DState.PAUSED -> "متابعة"
            DState.COMPLETED -> if (savedPos > 0) "استئناف" else "تشغيل"
            else -> "متابعة"
        }
        holder.b.progress.isVisible = task.state != DState.COMPLETED
        holder.b.progress.isIndeterminate = task.state == DState.DOWNLOADING && task.total <= 0
        holder.b.progress.progress = percent

        holder.b.locationBtn.isVisible = task.state == DState.COMPLETED
        holder.b.locationBtn.setOnClickListener { onOpenLocation(task) }
        holder.b.actionBtn.setOnClickListener { onPrimary(task) }
        holder.b.openExternalBtn.isVisible = task.state == DState.COMPLETED
        holder.b.openExternalBtn.setOnClickListener { onOpenExternal(task) }
        holder.b.deleteBtn.setOnClickListener { onDelete(task) }
        holder.itemView.setOnClickListener {
            if (task.state == DState.COMPLETED) {
                onPrimary(task)
            }
        }
    }

    private fun etaText(bytes: Long, bytesPerSecond: Long): String {
        val seconds = ((bytes * 1000L) / bytesPerSecond).coerceAtLeast(1L)
        return when {
            seconds >= 3600 -> "${seconds / 3600} س ${(seconds % 3600) / 60} د"
            seconds >= 60 -> "${seconds / 60} د ${seconds % 60} ث"
            else -> "$seconds ث"
        }
    }

    private fun mb(bytes: Long): String = String.format(Locale.US, "%.1f MB", bytes / 1048576.0)

    private fun speedText(bps: Long): String = when {
        bps >= 1048576 -> String.format(Locale.US, "%.1f MB/s", bps / 1048576.0)
        bps >= 1024 -> String.format(Locale.US, "%.0f KB/s", bps / 1024.0)
        bps > 0 -> "$bps B/s"
        else -> ""
    }
}
