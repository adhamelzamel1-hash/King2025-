package com.adham.iptv.ui

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.adham.iptv.data.Prefs
import com.adham.iptv.data.Xtream
import com.adham.iptv.databinding.ActivityLoginBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class LoginActivity : AppCompatActivity() {

    private lateinit var b: ActivityLoginBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityLoginBinding.inflate(layoutInflater)
        setContentView(b.root)

        val prefs = Prefs(this)
        if (prefs.isLoggedIn) {
            openMain()
            return
        }
        b.serverEdit.setText(prefs.server)
        b.userEdit.setText(prefs.username)
        b.loginBtn.setOnClickListener { doLogin() }
    }

    private fun doLogin() {
        val serverRaw = b.serverEdit.text?.toString()?.trim().orEmpty()
        val user = b.userEdit.text?.toString()?.trim().orEmpty()
        val pass = b.passEdit.text?.toString().orEmpty()

        var valid = true
        if (serverRaw.isEmpty()) {
            b.serverLayout.error = "أدخل عنوان السيرفر"
            valid = false
        } else {
            b.serverLayout.error = null
        }
        if (user.isEmpty()) {
            b.userLayout.error = "أدخل اسم المستخدم"
            valid = false
        } else {
            b.userLayout.error = null
        }
        if (pass.isEmpty()) {
            b.passLayout.error = "أدخل كلمة المرور"
            valid = false
        } else {
            b.passLayout.error = null
        }
        if (!valid) return

        val server = Xtream.normalize(serverRaw)
        b.loginBtn.isEnabled = false
        b.loginProgress.isVisible = true
        b.loginError.isVisible = false
        lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) { Xtream(server, user, pass).login() }
                Prefs(this@LoginActivity).apply {
                    this.server = server
                    username = user
                    password = pass
                    loggedOut = false
                }
                openMain()
            } catch (e: Exception) {
                b.loginError.text = e.message ?: "تعذر تسجيل الدخول"
                b.loginError.isVisible = true
            } finally {
                b.loginBtn.isEnabled = true
                b.loginProgress.isVisible = false
            }
        }
    }

    private fun openMain() {
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }
}
