package com.adham.iptv.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.adham.iptv.BuildConfig
import com.adham.iptv.data.Prefs
import com.adham.iptv.databinding.ActivitySettingsBinding
import com.adham.iptv.downloads.DownloadService
import com.adham.iptv.downloads.Downloads
import com.adham.iptv.updates.UpdatePrompter

class SettingsActivity : AppCompatActivity() {

    private lateinit var b: ActivitySettingsBinding

    private val folderPicker = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        val flags =
            Intent.FLAG_GRANT_READ_URI_PERMISSION or
            Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        runCatching {
            contentResolver.takePersistableUriPermission(uri, flags)
        }.onSuccess {
            Prefs(this).downloadFolder = uri.toString()
            toast("تم حفظ المجلد للتحميلات الجديدة")
            updateFolder()
        }.onFailure {
            toast("تعذر حفظ صلاحية المجلد، جرّب مجلدًا آخر")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(b.root)

        b.toolbar.setNavigationOnClickListener { finish() }
        b.chooseFolderButton.setOnClickListener {
            folderPicker.launch(Prefs(this).downloadFolder?.let(Uri::parse))
        }
        b.wifiOnlySwitch.isChecked = Prefs(this).downloadWifiOnly
        b.wifiOnlySwitch.setOnCheckedChangeListener { _, isChecked ->
            Prefs(this).downloadWifiOnly = isChecked
            DownloadService.start(this)
            toast(if (isChecked) "التحميل مفعل عبر Wi-Fi فقط" else "التحميل متاح عبر أي اتصال")
        }
        b.currentVersion.text = "الإصدار الحالي: ${BuildConfig.VERSION_NAME}"
        b.checkUpdatesButton.setOnClickListener {
            UpdatePrompter.checkAndPrompt(this, manual = true)
        }
        updateFolder()
    }

    private fun updateFolder() {
        b.downloadFolder.text = "المجلد: ${Downloads.folderLabel(this)}"
        b.chooseFolderButton.text =
            if (Prefs(this).downloadFolder == null) "اختيار مجلد" else "تغيير المجلد"
    }

    private fun toast(text: String) {
        Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
    }
}
