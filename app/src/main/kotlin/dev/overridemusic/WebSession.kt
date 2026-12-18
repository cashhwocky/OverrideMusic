package dev.overridemusic

import android.annotation.SuppressLint
import android.net.Uri
import android.os.Bundle
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import java.net.HttpURLConnection

/** Revived authentication, using only Android's WebView cookie store. */
internal object WebSession {
    const val origin = "https://music.youtube.com"
    private val sessionKey = Regex("(?:^|;\\s*)(?:SAPISID|__Secure-3PAPISID)=[^;]+")
    fun cookies(): String? = CookieManager.getInstance().getCookie(origin)?.takeIf(sessionKey::containsMatchIn)

    fun update(connection: HttpURLConnection) {
        if (connection.url.host != "music.youtube.com" || cookies() == null) return
        connection.headerFields.forEach { (key, values) ->
            if (key.equals("Set-Cookie", true)) values.forEach {
                CookieManager.getInstance().setCookie(origin, it)
            }
        }
    }

    fun clear() {
        Account.reset()
        WebStorage.getInstance().deleteAllData()
        CookieManager.getInstance().apply {
            removeAllCookies(null)
            flush()
        }
    }
}

class LoginActivity : ComponentActivity() {
    private lateinit var web: WebView
    private var completed = false

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        title = "YouTube Music sign-in"
        val jar = CookieManager.getInstance()
        jar.setAcceptCookie(true)
        web = WebView(this)
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            saveFormData = false
        }
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val host = request.url.host.orEmpty()
                return request.url.scheme != "https" || listOf("google.com", "youtube.com").none {
                    host == it || host.endsWith(".$it")
                }
            }
            override fun onPageFinished(view: WebView, url: String) {
                val u = Uri.parse(url)
                if (!completed && u.scheme == "https" && u.host == "music.youtube.com" && WebSession.cookies() != null) {
                    completed = true
                    jar.flush()
                    Account.reset()
                    setResult(RESULT_OK)
                    finish()
                }
            }
        }
        ViewCompat.setOnApplyWindowInsetsListener(web) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        setContentView(web)
        onBackPressedDispatcher.addCallback(this) {
            if (web.canGoBack()) web.goBack() else finish()
        }
        if (savedInstanceState == null || web.restoreState(savedInstanceState) == null) {
            web.loadUrl("https://accounts.google.com/ServiceLogin?ltmpl=music&service=youtube&passive=true&continue=https%3A%2F%2Fmusic.youtube.com%2F")
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        web.saveState(outState)
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        web.stopLoading()
        (web.parent as? android.view.ViewGroup)?.removeView(web)
        web.destroy()
        if (isFinishing && !completed) WebSession.clear()
        super.onDestroy()
    }
}
