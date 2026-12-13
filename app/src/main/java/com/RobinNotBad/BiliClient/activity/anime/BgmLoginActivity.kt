package com.RobinNotBad.BiliClient.activity.anime

import android.annotation.SuppressLint
import android.os.Build
import android.os.Bundle
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.BaseActivity
import com.RobinNotBad.BiliClient.api.BgmApi
import com.RobinNotBad.BiliClient.util.BgmAccount
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.MsgUtil

/**
 * Bangumi 网页登录：整页 WebView 打开 bgm.tv 登录页，登录成功后抓 Cookie 存进 [BgmAccount]。
 *
 * 为什么用 Cookie 而不是 OAuth：OAuth 要在 bgm.tv 注册第三方应用拿 client_id / secret，
 * 这个 App 拿不到；而旧版 API（收藏读写、用户资料）认 `chii_auth` Cookie，登录页能开就能用。
 *
 * 复用 `activity_captcha_webview` 布局（三个缩放按钮 + 动态挂载 WebView 的容器），
 * 与 B 站登录页 [com.RobinNotBad.BiliClient.activity.settings.login.BrowserLoginActivity] 同构。
 *
 * 注意：登录页在 bgm.tv 主站，**没有做反代**，网络打不开 bgm.tv 时会停在登录页；
 * 拿到 Cookie 之后的接口（用户资料、收藏）走反代，不再依赖主站。
 */
class BgmLoginActivity : BaseActivity() {

    companion object {
        private const val LOGIN_URL = "https://bgm.tv/login"
        private const val COOKIE_DOMAIN_URL = "https://bgm.tv/"
        private const val ZOOM_STEP = 25
        private const val ZOOM_MIN = 50
        private const val ZOOM_MAX = 300
        private const val ZOOM_DEFAULT = 100

        /** 从页面里找当前登录用户的 uid：优先顶栏头像链接，其次全文第一个 /user/数字。 */
        private const val UID_JS = """
            (function(){
              var a = document.querySelector('.idBadgerNeue a[href^="/user/"], #badgeUserPanel a[href^="/user/"]');
              if (a) return a.getAttribute('href');
              var m = document.body.innerHTML.match(/href="\/user\/(\d+)"/);
              return m ? m[1] : '';
            })();
        """
    }

    private var webView: WebView? = null
    private var currentZoom = ZOOM_DEFAULT
    private var loginHandled = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!isWebViewAvailable()) {
            MsgUtil.showMsgLong(getString(R.string.anime_login_unavailable))
            finish()
            return
        }
        setContentView(R.layout.activity_captcha_webview)
        setPageName(getString(R.string.anime_login_page))
        initZoomControls()
        initWebView()
    }

    private fun isWebViewAvailable(): Boolean = try {
        WebView(this).destroy()
        true
    } catch (t: Throwable) {
        Logu.w("BgmLogin", "WebView 不可用：${t.javaClass.simpleName}: ${t.message}")
        false
    }

    private fun initZoomControls() {
        findViewById<Button>(R.id.btnZoomIn).setOnClickListener { zoomBy(ZOOM_STEP) }
        findViewById<Button>(R.id.btnZoomOut).setOnClickListener { zoomBy(-ZOOM_STEP) }
        findViewById<Button>(R.id.btnZoomReset).setOnClickListener { setZoom(ZOOM_DEFAULT) }
    }

    private fun zoomBy(delta: Int) = setZoom((currentZoom + delta).coerceIn(ZOOM_MIN, ZOOM_MAX))

    private fun setZoom(value: Int) {
        currentZoom = value
        webView?.evaluateJavascript(
            "(function(){var m=document.querySelector('meta[name=\"viewport\"]');if(!m){m=document.createElement('meta');m.name='viewport';document.head.appendChild(m);}m.setAttribute('content','width=device-width, initial-scale=${currentZoom / 100.0}, maximum-scale=${ZOOM_MAX / 100.0}, user-scalable=yes');})();",
            null
        )
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun initWebView() {
        val container = findViewById<ViewGroup>(R.id.webViewContainer)
        val created = try {
            WebView(this)
        } catch (t: Throwable) {
            Logu.e("BgmLogin", "WebView 创建失败", t)
            MsgUtil.showMsgLong(getString(R.string.anime_login_unavailable))
            finish()
            return
        }
        created.layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        container.addView(created)
        webView = created

        val settings = created.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.allowUniversalAccessFromFileURLs = false
        settings.allowFileAccessFromFileURLs = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        }
        settings.cacheMode = WebSettings.LOAD_NO_CACHE
        settings.setSupportZoom(true)
        settings.builtInZoomControls = true
        settings.displayZoomControls = false
        settings.userAgentString =
            "Mozilla/5.0 (Linux; Android 10; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/148.0.0.0 Mobile Safari/537.36"

        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            cookieManager.setAcceptThirdPartyCookies(created, true)
        }

        created.webViewClient = LoginWebViewClient()

        // 打开前先清掉上次残留的 bgm Cookie，避免一进来就自动登录成功（用户可能想换号）
        clearBgmCookies {
            runOnUiThread {
                if (!isFinishing && webView != null) created.loadUrl(LOGIN_URL)
            }
        }
    }

    private fun clearBgmCookies(onCleared: (() -> Unit)? = null) {
        val cookieManager = CookieManager.getInstance()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            cookieManager.removeAllCookies {
                cookieManager.flush()
                onCleared?.invoke()
            }
        } else {
            @Suppress("DEPRECATION")
            cookieManager.removeAllCookie()
            onCleared?.invoke()
        }
    }

    /** 登录后：拿 Cookie → 用 JS 取 uid → 拉用户资料 → 落库 → 关页。 */
    private fun tryCompleteLogin(view: WebView?) {
        if (loginHandled) return
        val cookie = CookieManager.getInstance().getCookie(COOKIE_DOMAIN_URL)
        if (cookie.isNullOrBlank() || !cookie.contains("chii_auth=")) return

        loginHandled = true
        view?.evaluateJavascript(UID_JS) { raw ->
            val uid = raw?.trim()?.trim('"')?.toLongOrNull() ?: 0L
            if (uid <= 0L) {
                loginHandled = false
                MsgUtil.showMsg(getString(R.string.anime_login_fail))
                return@evaluateJavascript
            }
            finishLogin(uid, cookie)
        }
    }

    private fun finishLogin(uid: Long, cookie: String) {
        CenterThreadPool.run {
            val user = try {
                BgmApi.user(uid)
            } catch (e: Exception) {
                Logu.w("BgmLogin", "拉取 Bangumi 用户资料失败：${e.message}")
                null
            }
            runOnUiThread {
                BgmAccount.save(uid, cookie, user)
                MsgUtil.showMsgLong(getString(R.string.anime_login_success))
                setResult(RESULT_OK)
                finish()
            }
        }
    }

    private inner class LoginWebViewClient : WebViewClient() {
        override fun shouldOverrideUrlLoading(
            view: WebView?,
            request: WebResourceRequest?
        ): Boolean {
            val scheme = request?.url?.scheme?.lowercase() ?: return false
            return scheme != "https" && scheme != "http"
        }

        override fun onPageFinished(view: WebView?, url: String?) {
            super.onPageFinished(view, url)
            tryCompleteLogin(view)
        }
    }

    override fun onDestroy() {
        webView?.let {
            it.stopLoading()
            it.destroy()
            webView = null
        }
        super.onDestroy()
    }
}
