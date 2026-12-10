package com.adham.iptv.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.viewpager2.widget.ViewPager2
import com.adham.iptv.R
import com.adham.iptv.data.PlaybackTracker
import com.adham.iptv.data.WatchHistoryItem
import com.adham.iptv.databinding.FragmentContinueBinding
import com.adham.iptv.downloads.Downloads
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ContinueWatchingFragment : Fragment() {

    private var _b: FragmentContinueBinding? = null
    private val b get() = _b!!

    private val adapter = ContinueWatchingAdapter(::openItem, ::removeItem)
    private var pager: ViewPager2? = null
    private val pageCallback = object : ViewPager2.OnPageChangeCallback() {
        override fun onPageSelected(position: Int) {
            if (position == 5 && _b != null) load()
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _b = FragmentContinueBinding.inflate(inflater, container, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        b.list.layoutManager = LinearLayoutManager(requireContext())
        b.list.adapter = adapter
        pager = requireActivity().findViewById(R.id.pager)
        pager?.registerOnPageChangeCallback(pageCallback)
    }

    override fun onResume() {
        super.onResume()
        load()
    }

    override fun onDestroyView() {
        pager?.unregisterOnPageChangeCallback(pageCallback)
        pager = null
        _b = null
        super.onDestroyView()
    }

    private fun load() {
        viewLifecycleOwner.lifecycleScope.launch {
            val context = requireContext().applicationContext
            val history = withContext(Dispatchers.IO) {
                PlaybackTracker.getHistory(context).filter { item ->
                    !item.url.isNullOrBlank() ||
                        (item.path != null && Downloads.exists(context, item.path))
                }
            }
            if (_b == null) return@launch
            adapter.submit(history)
            b.emptyText.isVisible = history.isEmpty()
        }
    }

    private fun openItem(item: WatchHistoryItem) {
        val path = item.path
        if (!path.isNullOrBlank() && Downloads.exists(requireContext(), path)) {
            PlayerActivity.startLocal(
                requireContext(),
                item.title,
                path,
                image = item.image,
                mediaKey = item.key
            )
            return
        }
        val url = item.url
        if (!url.isNullOrBlank()) {
            PlayerActivity.startRemote(
                requireContext(),
                item.title,
                listOf(url),
                mediaKey = item.key,
                image = item.image,
                resumable = true
            )
        } else {
            Toast.makeText(requireContext(), "المحتوى غير متاح الآن", Toast.LENGTH_SHORT).show()
        }
    }

    private fun removeItem(item: WatchHistoryItem) {
        PlaybackTracker.clearPosition(requireContext(), item.key)
        load()
    }
}
