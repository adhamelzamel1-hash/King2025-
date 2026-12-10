package com.adham.iptv.ui

import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.adham.iptv.R
import com.adham.iptv.data.FavoritesDb
import com.adham.iptv.data.Kind
import com.adham.iptv.data.Media
import com.adham.iptv.data.Prefs
import com.adham.iptv.data.Xtream
import com.adham.iptv.databinding.ActivityMovieDetailBinding
import com.adham.iptv.downloads.Downloads
import com.bumptech.glide.Glide
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MovieDetailActivity : AppCompatActivity() {

    private lateinit var b: ActivityMovieDetailBinding
    private lateinit var client: Xtream

    private var movieId = 0
    private var name = ""
    private var image = ""
    private var ext = "mp4"
    private var plot = ""
    private val favorites get() = FavoritesDb(this)
    private val favKey get() = "MOVIE:$movieId"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityMovieDetailBinding.inflate(layoutInflater)
        setContentView(b.root)

        movieId = intent.getIntExtra("id", 0)
        name = intent.getStringExtra("name").orEmpty()
        image = intent.getStringExtra("image").orEmpty()
        ext = intent.getStringExtra("ext").orEmpty().ifEmpty { "mp4" }
        client = Prefs(this).client()

        b.name.text = name
        b.meta.text = "فيلم"
        b.plot.text = "جارٍ تحميل التفاصيل…"
        if (image.isNotEmpty()) {
            Glide.with(this).load(image).centerCrop().into(b.poster)
        }
        b.loading.isVisible = true

        lifecycleScope.launch {
            try {
                val details = withContext(Dispatchers.IO) { client.vodDetails(movieId) }
                plot = details.first
                b.plot.text = plot.ifEmpty { "لا يوجد وصف لهذا الفيلم." }
                if (details.second.isNotEmpty()) ext = details.second
            } catch (_: Exception) {
                b.plot.text = "لا يوجد وصف لهذا الفيلم."
            } finally {
                b.loading.isVisible = false
            }
        }

        b.playBtn.setOnClickListener {
            PlayerActivity.startRemote(
                this,
                name,
                listOf(client.movieUrl(movieId, ext)),
                mediaKey = "movie_$movieId",
                image = image,
                resumable = true
            )
        }
        b.downloadBtn.setOnClickListener {
            val result = Downloads.enqueue(
                this,
                "movie_$movieId",
                name,
                client.movieUrl(movieId, ext),
                ext,
                image,
                "movie"
            )
            Toast.makeText(this, result.message, Toast.LENGTH_SHORT).show()
        }
        updateFavIcon()
        b.favBtn.setOnClickListener { toggleFavorite() }
    }

    private fun toggleFavorite() {
        val media = Media(movieId, name, image, "", ext, Kind.MOVIE, "", plot)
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
}
