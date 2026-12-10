package com.adham.iptv.ui

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.viewpager2.widget.ViewPager2
import com.adham.iptv.R
import com.adham.iptv.data.CatalogCache
import com.adham.iptv.data.Category
import com.adham.iptv.data.FavoritesDb
import com.adham.iptv.data.Genres
import com.adham.iptv.data.Kind
import com.adham.iptv.data.Media
import com.adham.iptv.data.MovieGenres
import com.adham.iptv.data.Prefs
import com.adham.iptv.data.Xtream
import com.adham.iptv.databinding.FragmentMediaListBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MediaListFragment : Fragment() {

    companion object {
        private const val ARG_KIND = "kind"

        fun newInstance(kind: Kind) = MediaListFragment().apply {
            arguments = Bundle().apply { putString(ARG_KIND, kind.name) }
        }
    }

    private var _b: FragmentMediaListBinding? = null
    private val b get() = _b!!

    private lateinit var kind: Kind
    private lateinit var client: Xtream
    private val favoriteKeys = HashSet<String>()
    private val adapter = MediaAdapter(
        isFavorite = { favoriteKeys.contains(FavoritesDb.key(it)) },
        onClick = { openMedia(it) },
        onToggleFavorite = { toggleFavorite(it) }
    )
    private var allItems: List<Media> = emptyList()
    private var categories: List<Category> = emptyList()
    private var selectedCategory = ""
    private var genres: List<String> = emptyList()
    private var selectedGenre = ""
    private var updatingGenres = false
    private var itemGenres: Map<Int, Set<String>> = emptyMap()
    private var loadJob: Job? = null
    private var filterJob: Job? = null
    private var genresJob: Job? = null
    private var loadStarted = false
    private var pager: ViewPager2? = null
    private val pageCallback = object : ViewPager2.OnPageChangeCallback() {
        override fun onPageSelected(position: Int) {
            val index = when (kind) {
                Kind.LIVE -> 0
                Kind.MOVIE -> 1
                Kind.SERIES -> 2
            }
            if (position == index && _b != null) loadFavoriteKeys()
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _b = FragmentMediaListBinding.inflate(inflater, container, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        kind = Kind.valueOf(requireArguments().getString(ARG_KIND) ?: Kind.LIVE.name)
        val prefs = Prefs(requireContext())
        if (!prefs.isLoggedIn) return
        client = prefs.client()

        b.list.layoutManager = LinearLayoutManager(requireContext())
        b.list.adapter = adapter
        b.searchEdit.doAfterTextChanged { applyFilter(250) }
        b.categorySpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(
                parent: AdapterView<*>?,
                view: View?,
                position: Int,
                id: Long
            ) {
                selectedCategory = if (position <= 0) "" else categories.getOrNull(position - 1)?.id.orEmpty()
                selectedGenre = ""
                setupGenres()
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
        b.genreSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(
                parent: AdapterView<*>?,
                view: View?,
                position: Int,
                id: Long
            ) {
                if (updatingGenres) return
                selectedGenre = if (position <= 0) "" else genres.getOrNull(position - 1).orEmpty()
                applyFilter()
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
        b.genreSpinner.isVisible = false
        loadFavoriteKeys()
        pager = requireActivity().findViewById(R.id.pager)
        pager?.registerOnPageChangeCallback(pageCallback)
    }

    private fun loadFavoriteKeys() {
        viewLifecycleOwner.lifecycleScope.launch {
            val keys = withContext(Dispatchers.IO) {
                runCatching { FavoritesDb(requireContext()).allKeys() }.getOrDefault(emptySet())
            }
            favoriteKeys.clear()
            favoriteKeys.addAll(keys)
            adapter.notifyDataSetChanged()
        }
    }

    private fun toggleFavorite(media: Media) {
        val nowFavorite = FavoritesDb(requireContext()).toggle(media)
        val key = FavoritesDb.key(media)
        if (nowFavorite) favoriteKeys.add(key) else favoriteKeys.remove(key)
        adapter.refreshFavoriteState(media)
        Toast.makeText(
            requireContext(),
            if (nowFavorite) "تمت الإضافة للمفضلة" else "تمت الإزالة من المفضلة",
            Toast.LENGTH_SHORT
        ).show()
    }

    override fun onResume() {
        super.onResume()
        loadFavoriteKeys()
        if (!loadStarted) {
            loadStarted = true
            load()
        }
    }

    override fun onDestroyView() {
        pager?.unregisterOnPageChangeCallback(pageCallback)
        pager = null
        loadJob?.cancel()
        filterJob?.cancel()
        genresJob?.cancel()
        loadStarted = false
        _b = null
        super.onDestroyView()
    }

    private fun load() {
        loadJob?.cancel()
        b.loading.isVisible = true
        b.emptyText.text = "جارٍ تحميل القائمة… أول مرة قد تأخذ دقيقة"
        b.emptyText.isVisible = true
        loadJob = viewLifecycleOwner.lifecycleScope.launch {
            try {
                val ctx = requireContext().applicationContext
                val cached = withContext(Dispatchers.IO) {
                    val list = CatalogCache.read(ctx, kind) ?: return@withContext null
                    if (kind == Kind.MOVIE) MovieGenres.merge(ctx, list) else list
                }
                if (cached != null && CatalogCache.isFresh(requireContext(), kind)) {
                    allItems = cached
                    applyFilter()
                    b.loading.isVisible = false
                    categories = withContext(Dispatchers.IO) {
                        runCatching { client.categories(kind) }.getOrDefault(emptyList())
                    }
                    setupCategories()
                    setupGenres()
                    return@launch
                }

                val loaded = withContext(Dispatchers.IO) {
                    val items = client.items(kind).sortedBy { it.name.lowercase() }
                    val merged = if (kind == Kind.MOVIE) MovieGenres.merge(ctx, items) else items
                    CatalogCache.write(ctx, kind, merged)
                    merged
                }
                allItems = loaded
                applyFilter()
                b.loading.isVisible = false
                val cats = withContext(Dispatchers.IO) { client.categories(kind) }
                categories = cats
                setupCategories()
                setupGenres()
            } catch (e: Exception) {
                if (_b != null) {
                    b.emptyText.text = "تعذر التحميل: ${e.message}\nاضغط لإعادة المحاولة"
                    b.emptyText.isVisible = true
                    b.emptyText.setOnClickListener { load() }
                }
            } finally {
                if (_b != null) {
                    b.loading.isVisible = false
                    if (allItems.isNotEmpty()) b.emptyText.isVisible = false
                }
            }
        }
    }

    private fun setupCategories() {
        if (_b == null) return
        val names = ArrayList<String>(categories.size + 1)
        names.add("كل الأقسام")
        categories.forEach { names.add(it.name) }
        b.categorySpinner.adapter = ArrayAdapter(
            requireContext(),
            android.R.layout.simple_spinner_item,
            names
        ).also {
            it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }
    }

    private fun setupGenres() {
        if (_b == null) return
        if (kind == Kind.LIVE) {
            b.genreSpinner.isVisible = false
            genres = emptyList()
            itemGenres = emptyMap()
            selectedGenre = ""
            applyFilter()
            return
        }

        filterJob?.cancel()
        genresJob?.cancel()
        val category = selectedCategory
        val source = allItems
        b.genreSpinner.isVisible = false
        genresJob = viewLifecycleOwner.lifecycleScope.launch {
            val result = withContext(Dispatchers.Default) {
                val scoped = if (category.isEmpty()) source
                else source.filter { it.categoryId == category }
                val genreMap = HashMap<Int, Set<String>>(scoped.size)
                val counts = HashMap<String, Int>()
                for (media in scoped) {
                    val labels = media.genres().mapNotNull { Genres.label(it) }.toSet()
                    genreMap[media.id] = labels
                    for (label in labels) counts[label] = (counts[label] ?: 0) + 1
                }
                val labels = counts.entries
                    .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
                    .map { it.key }
                genreMap to labels
            }
            if (_b == null) return@launch
            itemGenres = result.first
            genres = result.second
            val names = ArrayList<String>(genres.size + 1)
            names.add("كل الأنواع")
            names.addAll(genres)
            updatingGenres = true
            b.genreSpinner.adapter = ArrayAdapter(
                requireContext(),
                android.R.layout.simple_spinner_item,
                names
            ).also {
                it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
            }
            val index = genres.indexOfFirst { it.equals(selectedGenre, ignoreCase = true) }
            if (index >= 0) {
                selectedGenre = genres[index]
                b.genreSpinner.setSelection(index + 1)
            } else {
                selectedGenre = ""
            }
            b.genreSpinner.isVisible = genres.isNotEmpty()
            updatingGenres = false
            applyFilter()
        }
    }

    private fun applyFilter(delayMs: Long = 0L) {
        if (_b == null) return
        filterJob?.cancel()
        val query = b.searchEdit.text?.toString()?.trim().orEmpty()
        val category = selectedCategory
        val genre = selectedGenre
        val source = allItems
        val genresById = itemGenres
        filterJob = viewLifecycleOwner.lifecycleScope.launch {
            if (delayMs > 0) delay(delayMs)
            val filtered = withContext(Dispatchers.Default) {
                source.filter { media ->
                    (category.isEmpty() || media.categoryId == category) &&
                        (genre.isEmpty() || genresById[media.id]?.contains(genre) == true) &&
                        (query.isEmpty() || media.name.contains(query, ignoreCase = true))
                }
            }
            if (_b == null) return@launch
            adapter.submit(filtered)
            b.emptyText.isVisible = filtered.isEmpty() && !b.loading.isVisible
        }
    }

    private fun openMedia(media: Media) {
        when (media.kind) {
            Kind.LIVE -> PlayerActivity.startRemote(
                requireContext(),
                media.name,
                listOf(client.liveUrl(media.id, "m3u8"), client.liveUrl(media.id, "ts"))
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
