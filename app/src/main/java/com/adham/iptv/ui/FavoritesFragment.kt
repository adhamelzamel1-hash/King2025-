package com.adham.iptv.ui

import android.content.Intent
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
import com.adham.iptv.data.FavoritesDb
import com.adham.iptv.data.Kind
import com.adham.iptv.data.Media
import com.adham.iptv.data.Prefs
import com.adham.iptv.databinding.FragmentFavoritesBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class FavoritesFragment : Fragment() {

    private var _b: FragmentFavoritesBinding? = null
    private val b get() = _b!!

    private val favoriteKeys = HashSet<String>()
    private lateinit var adapter: MediaAdapter
    private var pager: ViewPager2? = null
    private val pageCallback = object : ViewPager2.OnPageChangeCallback() {
        override fun onPageSelected(position: Int) {
            if (position == 4 && _b != null) load()
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _b = FragmentFavoritesBinding.inflate(inflater, container, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        adapter = MediaAdapter(
            isFavorite = { favoriteKeys.contains(FavoritesDb.key(it)) },
            onClick = { openMedia(it) },
            onToggleFavorite = { toggle(it) }
        )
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
            val items = withContext(Dispatchers.IO) {
                FavoritesDb(requireContext()).all()
            }
            if (_b == null) return@launch
            favoriteKeys.clear()
            items.forEach { favoriteKeys.add(FavoritesDb.key(it)) }
            adapter.submit(items)
            b.emptyText.isVisible = items.isEmpty()
        }
    }

    private fun toggle(media: Media) {
        val nowFavorite = FavoritesDb(requireContext()).toggle(media)
        if (nowFavorite) favoriteKeys.add(FavoritesDb.key(media))
        else favoriteKeys.remove(FavoritesDb.key(media))
        Toast.makeText(
            requireContext(),
            if (nowFavorite) "تمت الإضافة للمفضلة" else "تمت الإزالة من المفضلة",
            Toast.LENGTH_SHORT
        ).show()
        load()
    }

    private fun openMedia(media: Media) {
        when (media.kind) {
            Kind.LIVE -> PlayerActivity.startRemote(
                requireContext(),
                media.name,
                listOf(
                    Prefs(requireContext()).client().liveUrl(media.id, "m3u8"),
                    Prefs(requireContext()).client().liveUrl(media.id, "ts")
                )
            )

            Kind.MOVIE -> startActivity(
                Intent(requireContext(), MovieDetailActivity::class.java).apply {
                    putExtra("id", media.id)
                    putExtra("name", media.name)
                    putExtra("image", media.image)
                    putExtra("ext", media.ext)
                }
            )

            Kind.SERIES -> startActivity(
                Intent(requireContext(), SeriesDetailActivity::class.java).apply {
                    putExtra("id", media.id)
                    putExtra("name", media.name)
                    putExtra("image", media.image)
                    putExtra("plot", media.plot)
                }
            )
        }
    }
}
