package com.adham.iptv.ui

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.adham.iptv.data.DState
import com.adham.iptv.data.DownloadDb
import com.adham.iptv.data.DownloadTask
import com.adham.iptv.data.PlaybackTracker
import com.adham.iptv.databinding.FragmentDownloadsBinding
import com.adham.iptv.downloads.Downloads
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

class DownloadsFragment : Fragment() {

    private var _b: FragmentDownloadsBinding? = null
    private val b get() = _b!!

    private val adapter = DownloadAdapter(
        ::onPrimary,
        ::onDelete,
        ::onOpenExternal,
        ::onOpenLocation
    )
    private var pollJob: Job? = null
    private val lastSnapshot = HashMap<Long, Pair<Long, Long>>()
    private val averageSamples = HashMap<Long, Pair<Long, Long>>()
    private val speeds = HashMap<Long, Long>()
    private var lastTasks: List<DownloadTask> = emptyList()
    private var lastSpeeds: Map<Long, Long> = emptyMap()

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _b = FragmentDownloadsBinding.inflate(inflater, container, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        b.list.layoutManager = LinearLayoutManager(requireContext())
        b.list.adapter = adapter
        updateStorageInfo()
    }

    private fun updateStorageInfo() {
        if (_b == null) return
        runCatching {
            val stat = android.os.StatFs(Downloads.storagePath(requireContext()))
            val available = stat.availableBytes
            val total = stat.totalBytes
            val used = (total - available).coerceAtLeast(0L)
            val percent = if (total > 0) ((used * 100) / total).toInt() else 0

            val freeGb = String.format(Locale.US, "%.1f GB", available / 1073741824.0)
            val totalGb = String.format(Locale.US, "%.1f GB", total / 1073741824.0)
            b.storageDetails.text = "متبقي $freeGb حرة من إجمالي $totalGb"
            b.storageProgress.progress = percent
        }
    }

    override fun onStart() {
        super.onStart()
        updateStorageInfo()
        pollJob?.cancel()
        pollJob = viewLifecycleOwner.lifecycleScope.launch {
            while (isActive) {
                refresh()
                delay(800)
            }
        }
    }

    override fun onStop() {
        pollJob?.cancel()
        super.onStop()
    }

    override fun onDestroyView() {
        pollJob?.cancel()
        _b = null
        super.onDestroyView()
    }

    private suspend fun refresh() {
        val context = requireContext().applicationContext
        val result = withContext(Dispatchers.IO) {
            val tasks = DownloadDb(context).all()
            val positions = tasks.filter { it.state == DState.COMPLETED }.associate { task ->
                task.id to (
                    PlaybackTracker.getPosition(context, task.key).takeIf { it > 0 }
                        ?: PlaybackTracker.getPosition(context, task.path)
                    )
            }
            tasks to positions
        }
        if (_b == null) return
        val tasks = result.first
        val positions = result.second
        val now = android.os.SystemClock.elapsedRealtime()
        for (task in tasks) {
            val prev = lastSnapshot[task.id]
            if (task.state == DState.DOWNLOADING) {
                if (prev != null && now > prev.second) {
                    val delta = task.done - prev.first
                    if (delta >= 0) {
                        val sample = averageSamples[task.id]
                        val bytes = (sample?.first ?: 0L) + delta
                        val elapsed = (sample?.second ?: 0L) + (now - prev.second)
                        averageSamples[task.id] = bytes to elapsed
                        speeds[task.id] = if (elapsed > 0) bytes * 1000 / elapsed else 0L
                    } else {
                        averageSamples[task.id] = 0L to 0L
                        speeds[task.id] = 0L
                    }
                } else {
                    averageSamples[task.id] = 0L to 0L
                    speeds[task.id] = 0L
                }
                lastSnapshot[task.id] = task.done to now
            } else {
                speeds.remove(task.id)
                averageSamples.remove(task.id)
                lastSnapshot.remove(task.id)
            }
        }
        if (tasks != lastTasks || speeds != lastSpeeds) {
            adapter.submit(tasks, speeds, positions)
            lastTasks = tasks
            lastSpeeds = speeds.toMap()
        }
        b.emptyText.isVisible = tasks.isEmpty()
    }

    private fun onPrimary(task: DownloadTask) {
        when (task.state) {
            DState.DOWNLOADING, DState.QUEUED -> {
                Downloads.pause(requireContext(), task)
                toast("تم إيقاف التحميل مؤقتاً")
            }

            DState.PAUSED -> {
                Downloads.resume(requireContext(), task)
                toast("تم استئناف التحميل")
            }

            DState.COMPLETED -> {
                if (Downloads.exists(requireContext(), task.path)) {
                    PlayerActivity.startLocal(
                        requireContext(),
                        task.title,
                        task.path,
                        image = task.image,
                        mediaKey = task.key
                    )
                } else {
                    toast("الملف غير موجود على الجهاز")
                }
            }
        }
    }

    private fun onOpenLocation(task: DownloadTask) {
        if (!Downloads.openLocation(requireContext(), task.path)) {
            toast("اختر مجلدًا مشتركًا من إعدادات التحميلات لفتح مكان الملف")
        }
    }

    private fun onOpenExternal(task: DownloadTask) {
        if (!Downloads.exists(requireContext(), task.path)) {
            toast("الملف غير موجود على الجهاز")
            return
        }
        val uri = Downloads.externalUri(requireContext(), task.path)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, Downloads.mimeType(task.path))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching { startActivity(Intent.createChooser(intent, "فتح بواسطة")) }
            .onFailure { toast("لا يوجد مشغّل خارجي متاح لهذا الملف") }
    }

    private fun onDelete(task: DownloadTask) {
        AlertDialog.Builder(requireContext())
            .setTitle("حذف الملف")
            .setMessage("هل تريد حذف \"${task.title}\" من التحميلات؟")
            .setPositiveButton("حذف") { _, _ ->
                Downloads.delete(requireContext(), task)
                toast("تم الحذف")
            }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun toast(text: String) {
        Toast.makeText(requireContext(), text, Toast.LENGTH_SHORT).show()
    }
}
