package com.adham.iptv.ui

import android.os.Bundle
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.adham.iptv.R
import com.adham.iptv.data.Episode
import com.adham.iptv.data.FavoritesDb
import com.adham.iptv.data.Kind
import com.adham.iptv.data.Media
import com.adham.iptv.data.Prefs
import com.adham.iptv.data.Season
import com.adham.iptv.data.Xtream
import com.adham.iptv.databinding.ActivitySeriesDetailBinding
import com.adham.iptv.downloads.Downloads
import com.bumptech.glide.Glide
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SeriesDetailActivity : AppCompatActivity() {

    private lateinit var b: ActivitySeriesDetailBinding
    private lateinit var client: Xtream
    private lateinit var adapter: EpisodeAdapter

    private var seriesId = 0
    private var name = ""
    private var image = ""
    private var plot = ""
    private var seasons: List<Season> = emptyList()
    private var currentEpisodes: List<Episode> = emptyList()
    private var sizeJob: Job? = null
    private val favorites get() = FavoritesDb(this)
    private val favKey get() = "SERIES:$seriesId"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivitySeriesDetailBinding.inflate(layoutInflater)
        setContentView(b.root)

        seriesId = intent.getIntExtra("id", 0)
        name = intent.getStringExtra("name").orEmpty()
        image = intent.getStringExtra("image").orEmpty()
        plot = intent.getStringExtra("plot").orEmpty()
        client = Prefs(this).client()

        b.name.text = name
        b.plot.text = plot.ifEmpty { "جارٍ تحميل التفاصيل…" }
        if (image.isNotEmpty()) {
            Glide.with(this).load(image).centerCrop().into(b.cover)
        }
        b.seasonDownloadBtn.isEnabled = false

        adapter = EpisodeAdapter(
            onPlay = { episode ->
                PlayerActivity.startRemote(
                    this,
                    "$name • ${episode.title}",
                    listOf(client.episodeUrl(episode.id, episode.ext)),
                    mediaKey = "ep_${episode.id}",
                    image = image,
                    resumable = true
                )
            },
            onDownload = { episode -> download(episode) }
        )
        b.episodes.layoutManager = LinearLayoutManager(this)
        b.episodes.adapter = adapter

        b.seasonSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(
                parent: AdapterView<*>?,
                view: View?,
                position: Int,
                id: Long
            ) {
                val episodes = seasons.getOrNull(position)?.episodes.orEmpty()
                currentEpisodes = episodes
                adapter.submit(episodes)
                loadSizes(episodes)
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }

        b.seasonDownloadBtn.setOnClickListener { downloadSeason() }
        updateFavIcon()
        b.favBtn.setOnClickListener { toggleFavorite() }

        load()
    }

    private fun toggleFavorite() {
        val media = Media(seriesId, name, image, "", "", Kind.SERIES, "", plot)
        val nowFavorite = favorites.toggle(media)
        updateFavIcon()
        Toast.makeText(
            this,
            if (nowFavorite) "تمت الإضافة للمفضلة" else "تمت الإزالة من المفضلة",
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun updateFavIcon() {
        b.favBtn.setImageResource(
            if (favorites.isFavorite(favKey)) R.drawable.ic_star_filled
            else R.drawable.ic_star_outline
        )
    }

    private fun load() {
        lifecycleScope.launch {
            try {
                val loaded = withContext(Dispatchers.IO) { client.seasons(seriesId) }
                seasons = loaded
                b.loading.isVisible = false
                if (plot.isEmpty()) b.plot.text = ""
                if (loaded.isEmpty()) {
                    b.plot.text = "لا توجد حلقات متاحة لهذا المسلسل."
                    return@launch
                }
                val names = loaded.map { "الموسم ${it.number}" }
                b.seasonSpinner.adapter = ArrayAdapter(
                    this@SeriesDetailActivity,
                    android.R.layout.simple_spinner_item,
                    names
                ).also {
                    it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
                }
                val first = loaded.first().episodes
                currentEpisodes = first
                adapter.submit(first)
                b.seasonDownloadBtn.isEnabled = first.isNotEmpty()
                loadSizes(first)
            } catch (e: Exception) {
                b.loading.isVisible = false
                b.plot.text = "تعذر تحميل الحلقات: ${e.message}"
            }
        }
    }

    private fun loadSizes(episodes: List<Episode>) {
        sizeJob?.cancel()
        if (episodes.isEmpty()) return
        sizeJob = lifecycleScope.launch {
            episodes.chunked(3).forEach { group ->
                val sizes = withContext(Dispatchers.IO) {
                    group.map { it.id to client.episodeSize(it.id, it.ext) }
                }
                sizes.forEach { (id, size) -> adapter.setSize(id, size) }
            }
        }
    }

    private fun download(episode: Episode) {
        val title = "$name - S${episode.season}E${episode.number} ${episode.title}"
        val result = Downloads.enqueue(
            this,
            "ep_${episode.id}",
            title,
            client.episodeUrl(episode.id, episode.ext),
            episode.ext,
            image,
            "episode"
        )
        Toast.makeText(this, result.message, Toast.LENGTH_SHORT).show()
    }

    private fun downloadSeason() {
        val episodes = currentEpisodes
        if (episodes.isEmpty()) return
        var added = 0
        for (episode in episodes) {
            val title = "$name - S${episode.season}E${episode.number} ${episode.title}"
            val result = Downloads.enqueue(
                this,
                "ep_${episode.id}",
                title,
                client.episodeUrl(episode.id, episode.ext),
                episode.ext,
                image,
                "episode"
            )
            if (result.added) added++
        }
        val message = if (added > 0) {
            "تمت إضافة $added حلقة إلى التحميلات"
        } else {
            "كل حلقات الموسم موجودة بالفعل في التحميلات"
        }
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    override fun onDestroy() {
        sizeJob?.cancel()
        super.onDestroy()
    }
}
