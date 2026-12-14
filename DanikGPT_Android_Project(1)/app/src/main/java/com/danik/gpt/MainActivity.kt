package com.danik.gpt

import android.app.Activity
import android.os.Bundle
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebResourceRequest
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import android.graphics.Color
import android.graphics.Typeface
import android.content.Context
import android.view.Gravity
import android.view.inputmethod.InputMethodManager
import android.content.Intent
import android.net.Uri

class MainActivity : Activity() {
    private lateinit var root: LinearLayout
    private var webView: WebView? = null
    private val prefs by lazy { getSharedPreferences("danik_gpt", Context.MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        showHome()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun showHome() {
        webView?.destroy()
        webView = null

        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(17, 17, 20))
            setPadding(dp(24), dp(28), dp(24), dp(24))
            gravity = Gravity.CENTER_HORIZONTAL
        }

        val logo = TextView(this).apply {
            text = "☁"
            textSize = 48f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.rgb(210, 25, 50))
            typeface = Typeface.DEFAULT_BOLD
        }
        root.addView(logo, LinearLayout.LayoutParams(dp(82), dp(82)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            bottomMargin = dp(18)
        })

        val title = TextView(this).apply {
            text = "Danik GPT"
            textSize = 30f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        }
        root.addView(title)

        val subtitle = TextView(this).apply {
            text = "Твой личный ИИ-помощник"
            textSize = 15f
            setTextColor(Color.LTGRAY)
            gravity = Gravity.CENTER
        }
        root.addView(subtitle, LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = dp(8)
            bottomMargin = dp(28)
        })

        val info = TextView(this).apply {
            text = "Подключи свой сервер Open WebUI, чтобы начать общаться с нейросетью."
            textSize = 14f
            setTextColor(Color.rgb(210, 210, 215))
            gravity = Gravity.CENTER
        }
        root.addView(info, LinearLayout.LayoutParams(-1, -2).apply {
            bottomMargin = dp(18)
        })

        val address = EditText(this).apply {
            hint = "https://твой-сервер.example"
            setSingleLine(true)
            textSize = 15f
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            setBackgroundColor(Color.rgb(39, 39, 44))
            setText(prefs.getString("server_url", "") ?: "")
        }
        root.addView(address, LinearLayout.LayoutParams(-1, dp(52)).apply {
            bottomMargin = dp(12)
        })

        val connect = Button(this).apply {
            text = "Подключиться"
            isAllCaps = false
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.rgb(210, 25, 50))
            setOnClickListener {
                var url = address.text.toString().trim()
                if (url.isBlank()) {
                    Toast.makeText(this@MainActivity, "Сначала введи адрес своего сервера", Toast.LENGTH_LONG).show()
                    return@setOnClickListener
                }
                if (!url.startsWith("http://") && !url.startsWith("https://")) url = "https://$url"
                prefs.edit().putString("server_url", url).apply()
                (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager)
                    .hideSoftInputFromWindow(address.windowToken, 0)
                openServer(url)
            }
        }
        root.addView(connect, LinearLayout.LayoutParams(-1, dp(52)))

        val hint = TextView(this).apply {
            text = "Пример: адрес Open WebUI на компьютере или публичная ссылка туннеля. Компьютер должен быть включён."
            textSize = 12f
            setTextColor(Color.GRAY)
            gravity = Gravity.CENTER
        }
        root.addView(hint, LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = dp(18)
        })

        setContentView(root)
    }

    private fun openServer(url: String) {
        val wv = WebView(this)
        webView = wv
        wv.settings.javaScriptEnabled = true
        wv.settings.domStorageEnabled = true
        wv.settings.loadsImagesAutomatically = true
        wv.webChromeClient = WebChromeClient()
        wv.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val target = request.url
                return if (target.scheme == "http" || target.scheme == "https") {
                    false
                } else {
                    try { startActivity(Intent(Intent.ACTION_VIEW, target)) } catch (_: Exception) {}
                    true
                }
            }
        }
        setContentView(wv)
        wv.loadUrl(url)
    }

    override fun onBackPressed() {
        val wv = webView
        if (wv != null && wv.canGoBack()) {
            wv.goBack()
        } else {
            showHome()
        }
    }

    override fun onDestroy() {
        webView?.destroy()
        super.onDestroy()
    }
}
