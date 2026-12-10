package com.adham.iptv.updates

import android.view.LayoutInflater
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.adham.iptv.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

object UpdatePrompter {

    private const val PREFS = "update_prefs"
    private const val KEY_LAST_CHECK = "last_check"
    private const val CHECK_INTERVAL_MS = 12 * 60 * 60 * 1000L

    fun checkAndPrompt(activity: AppCompatActivity, manual: Boolean) {
        val prefs = activity.getSharedPreferences(PREFS, 0)
        val lastCheck = prefs.getLong(KEY_LAST_CHECK, 0L)
        if (!manual && System.currentTimeMillis() - lastCheck < CHECK_INTERVAL_MS) return

        activity.lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { AppUpdater.check() }
            if (activity.isFinishing || activity.isDestroyed) return@launch

            when (result) {
                is AppUpdater.CheckResult.Available -> {
                    prefs.edit().putLong(KEY_LAST_CHECK, System.currentTimeMillis()).apply()
                    showUpdateDialog(activity, result.release)
                }

                AppUpdater.CheckResult.UpToDate -> {
                    prefs.edit().putLong(KEY_LAST_CHECK, System.currentTimeMillis()).apply()
                    if (manual) toast(activity, "أنت على أحدث إصدار")
                }

                is AppUpdater.CheckResult.Failed -> {
                    if (manual) toast(activity, result.message)
                }
            }
        }
    }

    private fun showUpdateDialog(activity: AppCompatActivity, release: AppUpdater.ReleaseInfo) {
        val notes = release.notes
            .lineSequence()
            .filter { it.isNotBlank() }
            .take(8)
            .joinToString("\n")
            .take(500)
        val message = buildString {
            append("الإصدار الجديد: ${release.version}")
            if (notes.isNotBlank()) {
                append("\n\n")
                append(notes)
            }
        }

        AlertDialog.Builder(activity)
            .setTitle("تحديث التطبيق")
            .setMessage(message)
            .setPositiveButton("تحديث الآن") { _, _ -> startUpdate(activity, release) }
            .setNegativeButton("لاحقاً", null)
            .show()
    }

    private fun startUpdate(activity: AppCompatActivity, release: AppUpdater.ReleaseInfo) {
        if (!AppUpdater.canInstall(activity)) {
            AlertDialog.Builder(activity)
                .setTitle("السماح بالتثبيت")
                .setMessage("فعّل «تثبيت التطبيقات غير المعروفة» لهذا التطبيق، ثم اضغط تحديث مرة أخرى.")
                .setPositiveButton("فتح الإعدادات") { _, _ ->
                    AppUpdater.openInstallPermission(activity)
                }
                .setNegativeButton("إلغاء", null)
                .show()
            return
        }

        val dialogView = LayoutInflater.from(activity)
            .inflate(R.layout.dialog_update_progress, null)
        val message = dialogView.findViewById<TextView>(R.id.updateMessage)
        val progress = dialogView.findViewById<android.widget.ProgressBar>(R.id.updateProgress)
        val percent = dialogView.findViewById<TextView>(R.id.updatePercent)

        val dialog = AlertDialog.Builder(activity)
            .setTitle("جارٍ التحديث")
            .setView(dialogView)
            .setCancelable(false)
            .create()
        dialog.show()

        activity.lifecycleScope.launch {
            try {
                val file = withContext(Dispatchers.IO) {
                    AppUpdater.download(activity, release) { value ->
                        activity.runOnUiThread {
                            progress.progress = value
                            percent.text = "$value%"
                            message.text = "جارٍ تنزيل التحديث ${release.version}…"
                        }
                    }
                }
                dialog.dismiss()
                if (!activity.isFinishing && !activity.isDestroyed) {
                    AppUpdater.install(activity, file)
                }
            } catch (e: Exception) {
                dialog.dismiss()
                if (!activity.isFinishing && !activity.isDestroyed) {
                    toast(activity, "تعذر تنزيل التحديث: ${e.message}")
                }
            }
        }
    }

    private fun toast(activity: AppCompatActivity, text: String) {
        Toast.makeText(activity, text, Toast.LENGTH_LONG).show()
    }
}
