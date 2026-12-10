package com.adham.iptv.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import androidx.viewpager2.adapter.FragmentStateAdapter
import com.adham.iptv.R
import com.adham.iptv.data.CatalogCache
import com.adham.iptv.data.Kind
import com.adham.iptv.data.Prefs
import com.adham.iptv.databinding.ActivityMainBinding
import com.adham.iptv.updates.UpdatePrompter
import com.google.android.material.tabs.TabLayoutMediator

class MainActivity : AppCompatActivity() {

    private lateinit var b: ActivityMainBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityMainBinding.inflate(layoutInflater)
        setContentView(b.root)

        b.toolbar.inflateMenu(R.menu.main_menu)
        b.toolbar.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.action_logout -> {
                    logout()
                    true
                }

                R.id.action_settings -> {
                    startActivity(Intent(this, SettingsActivity::class.java))
                    true
                }

                R.id.action_refresh -> {
                    CatalogCache.clear(this)
                    recreate()
                    true
                }

                else -> false
            }
        }

        b.pager.adapter = TabsAdapter(this)
        val titles = listOf("مباشر", "أفلام", "مسلسلات", "التحميلات", "المفضلة", "متابعة")
        TabLayoutMediator(b.tabs, b.pager) { tab, position -> tab.text = titles[position] }.attach()

        if (intent.getIntExtra("tab", -1) == 3) b.pager.setCurrentItem(3, false)
        requestNotificationPermission()
        UpdatePrompter.checkAndPrompt(this, manual = false)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getIntExtra("tab", -1) == 3) b.pager.setCurrentItem(3, false)
    }

    private fun logout() {
        Prefs(this).clear()
        startActivity(Intent(this, LoginActivity::class.java))
        finish()
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                100
            )
        }
    }

    private class TabsAdapter(activity: FragmentActivity) : FragmentStateAdapter(activity) {
        override fun getItemCount(): Int = 6

        override fun createFragment(position: Int): Fragment = when (position) {
            0 -> MediaListFragment.newInstance(Kind.LIVE)
            1 -> MediaListFragment.newInstance(Kind.MOVIE)
            2 -> MediaListFragment.newInstance(Kind.SERIES)
            3 -> DownloadsFragment()
            4 -> FavoritesFragment()
            else -> ContinueWatchingFragment()
        }
    }
}
