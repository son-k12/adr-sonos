package os.son.trinhduyetweb

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.net.http.SslError
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.webkit.*
import android.widget.*
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.UUID
import kotlin.concurrent.thread

// ============================================================================
// 1. PERSISTENT SETTINGS & DATA MODELS (All 12 Sections Saved Locally)
// ============================================================================

data class TabState(
    val id: String = UUID.randomUUID().toString(),
    var title: String = "Trang chủ",
    var url: String = "",
    var isPrivate: Boolean = false,
    var fontScale: Int = 100,
    var readerMode: Boolean = false,
    var hideDistractions: Boolean = false,
    var desktopMode: Boolean = false,
    var blockedCount: Int = 0
)

class SonOsConfigStore(context: Context) {
    private val prefs = context.getSharedPreferences("sonos_browser_prefs", Context.MODE_PRIVATE)

    var restoreTabsOnLaunch: Boolean
        get() = prefs.getBoolean("restore_tabs", true)
        set(v) = prefs.edit().putBoolean("restore_tabs", v).apply()

    var appearanceMode: Int // 0: System, 1: Light, 2: Dark
        get() = prefs.getInt("appearance_mode", 0)
        set(v) = prefs.edit().putInt("appearance_mode", v).apply()

    var toolbarBottom: Boolean
        get() = prefs.getBoolean("toolbar_bottom", true)
        set(v) = prefs.edit().putBoolean("toolbar_bottom", v).apply()

    var searchEngine: String
        get() = prefs.getString("search_engine", "google") ?: "google"
        set(v) = prefs.edit().putString("search_engine", v).apply()

    var httpsFirst: Boolean
        get() = prefs.getBoolean("https_first", true)
        set(v) = prefs.edit().putBoolean("https_first", v).apply()

    var blockAutoRedirects: Boolean
        get() = prefs.getBoolean("block_redirects", true)
        set(v) = prefs.edit().putBoolean("block_redirects", v).apply()

    var blockPopups: Boolean
        get() = prefs.getBoolean("block_popups", true)
        set(v) = prefs.edit().putBoolean("block_popups", v).apply()

    var phishingProtection: Boolean
        get() = prefs.getBoolean("phishing_protection", true)
        set(v) = prefs.edit().putBoolean("phishing_protection", v).apply()

    var adBlockEnabled: Boolean
        get() = prefs.getBoolean("adblock_enabled", true)
        set(v) = prefs.edit().putBoolean("adblock_enabled", v).apply()

    var blockTrackers: Boolean
        get() = prefs.getBoolean("block_trackers", true)
        set(v) = prefs.edit().putBoolean("block_trackers", v).apply()

    var adBlockExceptions: MutableSet<String>
        get() = prefs.getStringSet("adblock_exceptions", emptySet())?.toMutableSet() ?: mutableSetOf()
        set(v) = prefs.edit().putStringSet("adblock_exceptions", v).apply()

    var trustedRedirectDomains: MutableSet<String>
        get() = prefs.getStringSet("trusted_redirects", emptySet())?.toMutableSet() ?: mutableSetOf()
        set(v) = prefs.edit().putStringSet("trusted_redirects", v).apply()

    var smartAppLinkEnabled: Boolean
        get() = prefs.getBoolean("smart_app_link", true)
        set(v) = prefs.edit().putBoolean("smart_app_link", v).apply()

    var speedLevel: String
        get() = prefs.getString("speed_level", "high") ?: "high"
        set(v) = prefs.edit().putString("speed_level", v).apply()

    var customDnsUrl: String
        get() = prefs.getString("custom_dns", "https://cloudflare-dns.com/dns-query") ?: "https://cloudflare-dns.com/dns-query"
        set(v) = prefs.edit().putString("custom_dns", v).apply()

    var preserveMediaQuality: Boolean
        get() = prefs.getBoolean("preserve_media_quality", true)
        set(v) = prefs.edit().putBoolean("preserve_media_quality", v).apply()

    fun getSmartAppPreference(appId: String): String =
        prefs.getString("smart_pref_$appId", "ask") ?: "ask"

    fun setSmartAppPreference(appId: String, pref: String) =
        prefs.edit().putString("smart_pref_$appId", pref).apply()

    fun saveTabs(tabs: List<TabState>) {
        val arr = JSONArray()
        tabs.filter { !it.isPrivate }.forEach { t ->
            arr.put(JSONObject().apply {
                put("id", t.id)
                put("title", t.title)
                put("url", t.url)
                put("fontScale", t.fontScale)
                put("desktopMode", t.desktopMode)
            })
        }
        prefs.edit().putString("saved_tabs", arr.toString()).apply()
    }

    fun loadTabs(): MutableList<TabState> {
        if (!restoreTabsOnLaunch) return mutableListOf(TabState())
        val raw = prefs.getString("saved_tabs", null) ?: return mutableListOf(TabState())
        return try {
            val arr = JSONArray(raw)
            val list = mutableListOf<TabState>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                list.add(TabState(
                    id = o.optString("id", UUID.randomUUID().toString()),
                    title = o.optString("title", "Trang chủ"),
                    url = o.optString("url", ""),
                    fontScale = o.optInt("fontScale", 100),
                    desktopMode = o.optBoolean("desktopMode", false)
                ))
            }
            if (list.isEmpty()) mutableListOf(TabState()) else list
        } catch (_: Exception) {
            mutableListOf(TabState())
        }
    }

    fun addHistory(title: String, url: String) {
        val current = getHistory().toMutableList()
        current.add(0, title to url)
        val arr = JSONArray()
        current.take(60).forEach { (t, u) ->
            arr.put(JSONObject().apply { put("title", t); put("url", u) })
        }
        prefs.edit().putString("history_json", arr.toString()).apply()
    }

    fun getHistory(): List<Pair<String, String>> {
        val raw = prefs.getString("history_json", "[]") ?: "[]"
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).map {
                val o = arr.getJSONObject(it)
                o.getString("title") to o.getString("url")
            }
        } catch (_: Exception) { emptyList() }
    }

    fun clearHistory() = prefs.edit().remove("history_json").apply()
}

// ============================================================================
// 2. ADBLOCK PRO & SECURITY CORE & SMART APP LINK & REAL VPN CHECK
// ============================================================================

object SonOsSecurityEngine {
    private val adDomains = setOf(
        "doubleclick.net", "googlesyndication.com", "googleadservices.com",
        "adnxs.com", "taboola.com", "outbrain.com", "pubmatic.com",
        "criteo.com", "adsafeprotected.com", "scorecardresearch.com",
        "moatads.com", "adservice.google.com", "hotjar.com", "mixpanel.com"
    )

    private val phishingPatterns = listOf(
        "login-verify-account-secure", "update-banking-auth-now", "apple-id-locked-verify"
    )

    fun isAdOrTracker(url: String, blockTrackers: Boolean): Boolean {
        val lower = url.lowercase()
        if (adDomains.any { lower.contains(it) }) return true
        if (blockTrackers && (lower.contains("analytics") || lower.contains("pixel.") || lower.contains("telemetry"))) return true
        return false
    }

    fun emptyBlockedResponse(): WebResourceResponse =
        WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))

    fun upgradeHttps(input: String, httpsFirst: Boolean): String {
        val trimmed = input.trim()
        if (!httpsFirst) return trimmed
        return if (trimmed.startsWith("http://")) "https://" + trimmed.removePrefix("http://") else trimmed
    }

    fun isPhishing(url: String): Boolean {
        val host = Uri.parse(url).host?.lowercase() ?: return false
        return phishingPatterns.any { host.contains(it) }
    }

    fun isSuspiciousRedirect(fromHost: String?, targetUrl: String, trusted: Set<String>): Boolean {
        val targetHost = Uri.parse(targetUrl).host?.lowercase() ?: return false
        if (fromHost.isNullOrEmpty() || fromHost.equals(targetHost, ignoreCase = true)) return false
        if (trusted.any { targetHost.endsWith(it.lowercase()) }) return false
        return listOf("click.", "redirect.", "track.", "doubleclick", "adservice").any { targetHost.contains(it) }
    }

    fun buildSearchUrl(query: String, engine: String): String {
        val q = URLEncoder.encode(query.trim(), "UTF-8")
        return when (engine) {
            "duckduckgo" -> "https://duckduckgo.com/?q=$q"
            "bing" -> "https://www.bing.com/search?q=$q"
            "brave" -> "https://search.brave.com/search?q=$q"
            else -> "https://www.google.com/search?q=$q"
        }
    }

    fun detectSmartApp(url: String): Pair<String, String>? {
        val host = Uri.parse(url).host?.lowercase() ?: return null
        return when {
            host.contains("youtube.com") || host.contains("youtu.be") -> "youtube" to "YouTube"
            host.contains("facebook.com") || host.contains("fb.watch") -> "facebook" to "Facebook"
            host.contains("tiktok.com") -> "tiktok" to "TikTok"
            host.contains("maps.google.com") -> "gmaps" to "Google Maps"
            else -> null
        }
    }

    fun isSystemVpnActive(context: Context): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val active = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(active) ?: return false
        return !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
    }

    fun fetchRealPublicIp(callback: (String) -> Unit) {
        thread {
            val result = try {
                val conn = URL("https://ipapi.co/json/").openConnection() as HttpURLConnection
                conn.connectTimeout = 4000
                conn.readTimeout = 4000
                val body = conn.inputStream.bufferedReader().readText()
                val json = JSONObject(body)
                "IP: ${json.optString("ip")} · ${json.optString("country_name")} (${json.optString("org")})"
            } catch (_: Exception) {
                "Không thể truy vấn IP công cộng (kiểm tra mạng)"
            }
            callback(result)
        }
    }
}

// ============================================================================
// 3. MAIN BROWSER ACTIVITY (Safari-Inspired UI + Aa Menu + 12 Settings)
// ============================================================================

class MainActivity : AppCompatActivity() {

    private lateinit var store: SonOsConfigStore
    private lateinit var tabs: MutableList<TabState>
    private var activeTabIndex = 0

    private lateinit var rootLayout: LinearLayout
    private lateinit var toolbarContainer: LinearLayout
    private lateinit var contentContainer: FrameLayout
    private lateinit var webView: WebView
    private lateinit var startPageView: ScrollView
    private lateinit var urlInput: EditText
    private lateinit var tabCountBtn: Button
    private lateinit var securityIcon: TextView

    private val currentTab: TabState get() = tabs[activeTabIndex.coerceIn(tabs.indices)]

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = SonOsConfigStore(this)
        applyAppearance()
        tabs = store.loadTabs()

        buildSafariLayout()
        configureWebView()
        handleIncomingIntent(intent)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (webView.visibility == View.VISIBLE && webView.canGoBack()) {
                    webView.goBack()
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        val data = intent?.dataString
        if (!data.isNullOrBlank()) {
            navigateTo(data)
        } else {
            renderActiveTab()
        }
    }

    private fun applyAppearance() {
        when (store.appearanceMode) {
            1 -> AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_NO)
            2 -> AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES)
            else -> AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM)
        }
    }

    private fun buildSafariLayout() {
        rootLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }

        contentContainer = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }

        webView = WebView(this).apply {
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            visibility = View.GONE
        }

        startPageView = buildStartPage()
        contentContainer.addView(webView)
        contentContainer.addView(startPageView)

        toolbarContainer = buildToolbar()

        if (store.toolbarBottom) {
            rootLayout.addView(contentContainer)
            rootLayout.addView(toolbarContainer)
        } else {
            rootLayout.addView(toolbarContainer)
            rootLayout.addView(contentContainer)
        }
        setContentView(rootLayout)
    }

    private fun buildToolbar(): LinearLayout {
        val dp = resources.displayMetrics.density
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((12 * dp).toInt(), (8 * dp).toInt(), (12 * dp).toInt(), (10 * dp).toInt())
            setBackgroundColor(Color.parseColor("#1A8E8E93"))

            val addrRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }

            val aaBtn = Button(context).apply {
                text = "Aa"
                textSize = 13f
                isAllCaps = false
                setOnClickListener { showAaMenuDialog() }
            }

            securityIcon = TextView(context).apply {
                text = "🔒"
                setPadding(8, 0, 8, 0)
            }

            urlInput = EditText(context).apply {
                hint = "Tìm Google hoặc nhập URL"
                setSingleLine(true)
                imeOptions = EditorInfo.IME_ACTION_GO
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                setOnEditorActionListener { _, actionId, event ->
                    if (actionId == EditorInfo.IME_ACTION_GO || (event?.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN)) {
                        navigateTo(text.toString())
                        true
package os.son.trinhduyetweb

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.net.http.SslError
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.webkit.*
import android.widget.*
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.UUID
import kotlin.concurrent.thread

// ============================================================================
// 1. PERSISTENT SETTINGS & DATA MODELS (All 12 Sections Saved Locally)
// ============================================================================

data class TabState(
    val id: String = UUID.randomUUID().toString(),
    var title: String = "Trang chủ",
    var url: String = "",
    var isPrivate: Boolean = false,
    var fontScale: Int = 100,
    var readerMode: Boolean = false,
    var hideDistractions: Boolean = false,
    var desktopMode: Boolean = false,
    var blockedCount: Int = 0
)

class SonOsConfigStore(context: Context) {
    private val prefs = context.getSharedPreferences("sonos_browser_prefs", Context.MODE_PRIVATE)

    var restoreTabsOnLaunch: Boolean
        get() = prefs.getBoolean("restore_tabs", true)
        set(v) = prefs.edit().putBoolean("restore_tabs", v).apply()

    var appearanceMode: Int // 0: System, 1: Light, 2: Dark
        get() = prefs.getInt("appearance_mode", 0)
        set(v) = prefs.edit().putInt("appearance_mode", v).apply()

    var toolbarBottom: Boolean
        get() = prefs.getBoolean("toolbar_bottom", true)
        set(v) = prefs.edit().putBoolean("toolbar_bottom", v).apply()

    var searchEngine: String
        get() = prefs.getString("search_engine", "google") ?: "google"
        set(v) = prefs.edit().putString("search_engine", v).apply()

    var httpsFirst: Boolean
        get() = prefs.getBoolean("https_first", true)
        set(v) = prefs.edit().putBoolean("https_first", v).apply()

    var blockAutoRedirects: Boolean
        get() = prefs.getBoolean("block_redirects", true)
        set(v) = prefs.edit().putBoolean("block_redirects", v).apply()

    var blockPopups: Boolean
        get() = prefs.getBoolean("block_popups", true)
        set(v) = prefs.edit().putBoolean("block_popups", v).apply()

    var phishingProtection: Boolean
        get() = prefs.getBoolean("phishing_protection", true)
        set(v) = prefs.edit().putBoolean("phishing_protection", v).apply()

    var adBlockEnabled: Boolean
        get() = prefs.getBoolean("adblock_enabled", true)
        set(v) = prefs.edit().putBoolean("adblock_enabled", v).apply()

    var blockTrackers: Boolean
        get() = prefs.getBoolean("block_trackers", true)
        set(v) = prefs.edit().putBoolean("block_trackers", v).apply()

    var adBlockExceptions: MutableSet<String>
        get() = prefs.getStringSet("adblock_exceptions", emptySet())?.toMutableSet() ?: mutableSetOf()
        set(v) = prefs.edit().putStringSet("adblock_exceptions", v).apply()

    var trustedRedirectDomains: MutableSet<String>
        get() = prefs.getStringSet("trusted_redirects", emptySet())?.toMutableSet() ?: mutableSetOf()
        set(v) = prefs.edit().putStringSet("trusted_redirects", v).apply()

    var smartAppLinkEnabled: Boolean
        get() = prefs.getBoolean("smart_app_link", true)
        set(v) = prefs.edit().putBoolean("smart_app_link", v).apply()

    var speedLevel: String
        get() = prefs.getString("speed_level", "high") ?: "high"
        set(v) = prefs.edit().putString("speed_level", v).apply()

    var customDnsUrl: String
        get() = prefs.getString("custom_dns", "https://cloudflare-dns.com/dns-query") ?: "https://cloudflare-dns.com/dns-query"
        set(v) = prefs.edit().putString("custom_dns", v).apply()

    var preserveMediaQuality: Boolean
        get() = prefs.getBoolean("preserve_media_quality", true)
        set(v) = prefs.edit().putBoolean("preserve_media_quality", v).apply()

    fun getSmartAppPreference(appId: String): String =
        prefs.getString("smart_pref_$appId", "ask") ?: "ask"

    fun setSmartAppPreference(appId: String, pref: String) =
        prefs.edit().putString("smart_pref_$appId", pref).apply()

    fun saveTabs(tabs: List<TabState>) {
        val arr = JSONArray()
        tabs.filter { !it.isPrivate }.forEach { t ->
            arr.put(JSONObject().apply {
                put("id", t.id)
                put("title", t.title)
                put("url", t.url)
                put("fontScale", t.fontScale)
                put("desktopMode", t.desktopMode)
            })
        }
        prefs.edit().putString("saved_tabs", arr.toString()).apply()
    }

    fun loadTabs(): MutableList<TabState> {
        if (!restoreTabsOnLaunch) return mutableListOf(TabState())
        val raw = prefs.getString("saved_tabs", null) ?: return mutableListOf(TabState())
        return try {
            val arr = JSONArray(raw)
            val list = mutableListOf<TabState>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                list.add(TabState(
                    id = o.optString("id", UUID.randomUUID().toString()),
                    title = o.optString("title", "Trang chủ"),
                    url = o.optString("url", ""),
                    fontScale = o.optInt("fontScale", 100),
                    desktopMode = o.optBoolean("desktopMode", false)
                ))
            }
            if (list.isEmpty()) mutableListOf(TabState()) else list
        } catch (_: Exception) {
            mutableListOf(TabState())
        }
    }

    fun addHistory(title: String, url: String) {
        val current = getHistory().toMutableList()
        current.add(0, title to url)
        val arr = JSONArray()
        current.take(60).forEach { (t, u) ->
            arr.put(JSONObject().apply { put("title", t); put("url", u) })
        }
        prefs.edit().putString("history_json", arr.toString()).apply()
    }

    fun getHistory(): List<Pair<String, String>> {
        val raw = prefs.getString("history_json", "[]") ?: "[]"
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).map {
                val o = arr.getJSONObject(it)
                o.getString("title") to o.getString("url")
            }
        } catch (_: Exception) { emptyList() }
    }

    fun clearHistory() = prefs.edit().remove("history_json").apply()
}

// ============================================================================
// 2. ADBLOCK PRO & SECURITY CORE & SMART APP LINK & REAL VPN CHECK
// ============================================================================

object SonOsSecurityEngine {
    private val adDomains = setOf(
        "doubleclick.net", "googlesyndication.com", "googleadservices.com",
        "adnxs.com", "taboola.com", "outbrain.com", "pubmatic.com",
        "criteo.com", "adsafeprotected.com", "scorecardresearch.com",
        "moatads.com", "adservice.google.com", "hotjar.com", "mixpanel.com"
    )

    private val phishingPatterns = listOf(
        "login-verify-account-secure", "update-banking-auth-now", "apple-id-locked-verify"
    )

    fun isAdOrTracker(url: String, blockTrackers: Boolean): Boolean {
        val lower = url.lowercase()
        if (adDomains.any { lower.contains(it) }) return true
        if (blockTrackers && (lower.contains("analytics") || lower.contains("pixel.") || lower.contains("telemetry"))) return true
        return false

= "\nLịch sử gần đây"
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
        }
        container.addView(histLabel)
        store.getHistory().take(6).forEach { (t, u) ->
    }

    fun emptyBlockedResponse(): WebResourceResponse =
        WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))

    fun upgradeHttps(input: String, httpsFirst: Boolean): String {
        val trimmed = input.trim()
        if (!httpsFirst) return trimmed
        return if (trimmed.startsWith("http://")) "https://" + trimmed.removePrefix("http://") else trimmed
    }

    fun isPhishing(url: String): Boolean {
        val host = Uri.parse(url).host?.lowercase() ?: return false
        return phishingPatterns.any { host.contains(it) }
    }

    fun isSuspiciousRedirect(fromHost: String?, targetUrl: String, trusted: Set<String>): Boolean {
        val targetHost = Uri.parse(targetUrl).host?.lowercase() ?: return false
        if (fromHost.isNullOrEmpty() || fromHost.equals(targetHost, ignoreCase = true)) return false
        if (trusted.any { targetHost.endsWith(it.lowercase()) }) return false
        return listOf("click.", "redirect.", "track.", "doubleclick", "adservice").any { targetHost.contains(it) }
    }

    fun buildSearchUrl(query: String, engine: String): String {
        val q = URLEncoder.encode(query.trim(), "UTF-8")
        return when (engine) {
            "duckduckgo" -> "https://duckduckgo.com/?q=$q"
            "bing" -> "https://www.bing.com/search?q=$q"
            "brave" -> "https://search.brave.com/search?q=$q"
            else -> "https://www.google.com/search?q=$q"
        }
    }

    fun detectSmartApp(url: String): Pair<String, String>? {
        val host = Uri.parse(url).host?.lowercase() ?: return null
        return when {
            host.contains("youtube.com") || host.contains("youtu.be") -> "youtube" to "YouTube"
            host.contains("facebook.com") || host.contains("fb.watch") -> "facebook" to "Facebook"
            host.contains("tiktok.com") -> "tiktok" to "TikTok"
            host.contains("maps.google.com") -> "gmaps" to "Google Maps"
            else -> null
        }
    }

    fun isSystemVpnActive(context: Context): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val active = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(active) ?: return false
        return !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
    }

    fun fetchRealPublicIp(callback: (String) -> Unit) {
        thread {
            val result = try {
                val conn = URL("https://ipapi.co/json/").openConnection() as HttpURLConnection
                conn.connectTimeout = 4000
                conn.readTimeout = 4000
                val body = conn.inputStream.bufferedReader().readText()
                val json = JSONObject(body)
                "IP: ${json.optString("ip")} · ${json.optString("country_name")} (${json.optString("org")})"
            } catch (_: Exception) {
                "Không thể truy vấn IP công cộng (kiểm tra mạng)"
            }
            callback(result)
        }
    }
}

// ============================================================================
// 3. MAIN BROWSER ACTIVITY (Safari-Inspired UI + Aa Menu + 12 Settings)
// ============================================================================

class MainActivity : AppCompatActivity() {

    private lateinit var store: SonOsConfigStore
    private lateinit var tabs: MutableList<TabState>
    private var activeTabIndex = 0

    private lateinit var rootLayout: LinearLayout
    private lateinit var toolbarContainer: LinearLayout
    private lateinit var contentContainer: FrameLayout
    private lateinit var webView: WebView
    private lateinit var startPageView: ScrollView
    private lateinit var urlInput: EditText
    private lateinit var tabCountBtn: Button
    private lateinit var securityIcon: TextView

    private val currentTab: TabState get() = tabs[activeTabIndex.coerceIn(tabs.indices)]

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = SonOsConfigStore(this)
        applyAppearance()
        tabs = store.loadTabs()

        buildSafariLayout()
        configureWebView()
        handleIncomingIntent(intent)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (webView.visibility == View.VISIBLE && webView.canGoBack()) {
                    webView.goBack()
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        val data = intent?.dataString
        if (!data.isNullOrBlank()) {
            navigateTo(data)
        } else {
            renderActiveTab()
        }
    }

    private fun applyAppearance() {
        when (store.appearanceMode) {
            1 -> AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_NO)
            2 -> AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES)
            else -> AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM)
        }
    }

    private fun buildSafariLayout() {
        rootLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }

        contentContainer = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }

        webView = WebView(this).apply {
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            visibility = View.GONE
        }

        startPageView = buildStartPage()
        contentContainer.addView(webView)
        contentContainer.addView(startPageView)

        toolbarContainer = buildToolbar()

        if (store.toolbarBottom) {
            rootLayout.addView(contentContainer)
            rootLayout.addView(toolbarContainer)
        } else {
            rootLayout.addView(toolbarContainer)
            rootLayout.addView(contentContainer)
        }
        setContentView(rootLayout)
    }

    private fun buildToolbar(): LinearLayout {
        val dp = resources.displayMetrics.density
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((12 * dp).toInt(), (8 * dp).toInt(), (12 * dp).toInt(), (10 * dp).toInt())
            setBackgroundColor(Color.parseColor("#1A8E8E93"))

            val addrRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }

            val aaBtn = Button(context).apply {
                text = "Aa"
                textSize = 13f
                isAllCaps = false
                setOnClickListener { showAaMenuDialog() }
            }

            securityIcon = TextView(context).apply {
                text = "🔒"
                setPadding(8, 0, 8, 0)
            }

            urlInput = EditText(context).apply {
                hint = "Tìm Google hoặc nhập URL"
                setSingleLine(true)
                imeOptions = EditorInfo.IME_ACTION_GO
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                setOnEditorActionListener { _, actionId, event ->
                    if (actionId == EditorInfo.IME_ACTION_GO || (event?.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN)) {
                        navigateTo(text.toString())
                        true
                    } else false
                }
            }

            val reloadBtn = Button(context).apply {
                text = "↻"
                setOnClickListener { if (currentTab.url.isNotEmpty()) webView.reload() else renderActiveTab() }
            }

            addrRow.addView(aaBtn)
            addrRow.addView(securityIcon)
            addrRow.addView(urlInput)
            addrRow.addView(reloadBtn)

            val navRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
            }
            val backBtn = Button(context).apply { text = "‹"; setOnClickListener { if (webView.canGoBack()) webView.goBack() } }
            val fwdBtn = Button(context).apply { text = "›"; setOnClickListener { if (webView.canGoForward()) webView.goForward() } }
            val homeBtn = Button(context).apply { text = "⌂"; setOnClickListener { currentTab.url = ""; renderActiveTab() } }
            val settingsBtn = Button(context).apply { text = "⚙"; setOnClickListener { showSettingsDialog() } }
            tabCountBtn = Button(context).apply { text = "[${tabs.size}]"; setOnClickListener { showTabSwitcherDialog() } }

            listOf(backBtn, fwdBtn, homeBtn, settingsBtn, tabCountBtn).forEach {
                it.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                navRow.addView(it)
            }

            addView(addrRow)
            addView(navRow)
        }
    }

    private fun buildStartPage(): ScrollView {
        val dp = resources.displayMetrics.density
        val scroll = ScrollView(this)
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((20 * dp).toInt(), (28 * dp).toInt(), (20 * dp).toInt(), (24 * dp).toInt())
        }

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val logo = ImageView(this).apply {
            setImageResource(R.mipmap.ic_launcher)
            val sz = (64 * dp).toInt()
            layoutParams = LinearLayout.LayoutParams(sz, sz)
            scaleType = ImageView.ScaleType.CENTER_CROP
        }
        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((14 * dp).toInt(), 0, 0, 0)
            addView(TextView(context).apply {
                text = "SonOs Browser"
                textSize = 22f
                setTypeface(null, Typeface.BOLD)
            })
            addView(TextView(context).apply {
                text = "v0.0.1 · Os.Son.trinhduyetweb.0.0.1"
                textSize = 12f
            })
        }
        headerRow.addView(logo)
        headerRow.addView(titleCol)
        container.addView(headerRow)

        val favLabel = TextView(this).apply {
            text = "\nTrang yêu thích"
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
        }
        container.addView(favLabel)

        val quickSites = listOf(
            "Google" to "https://www.google.com",
            "Wikipedia" to "https://vi.wikipedia.org",
            "YouTube" to "https://www.youtube.com",
            "GitHub" to "https://github.com",
            "VnExpress" to "https://vnexpress.net"
        )
        quickSites.forEach { (name, link) ->
            container.addView(Button(this).apply {
                text = "$name — $link"
                isAllCaps = false
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                setOnClickListener { navigateTo(link) }
            })
        }

        val histLabel = TextView(this).apply {
            text = "\nLịch sử gần đây"
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
        }
        container.addView(histLabel)
        store.getHistory().take(6).forEach { (t, u) ->
            container.addView(Button(this).apply {
                text = "$t\n$u"
                isAllCaps = false
                gravity = Gravity.START
                setOnClickListener { navigateTo(u) }
            })
        }

        scroll.addView(container)
        return scroll
    }

    private fun configureWebView() {
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            useWideViewPort = true
            loadWithOverviewMode = true
            cacheMode = if (store.speedLevel == "high") WebSettings.LOAD_DEFAULT else WebSettings.LOAD_CACHE_ELSE_NETWORK
            setSupportMultipleWindows(!store.blockPopups)
        }

        webView.setDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
            val req = DownloadManager.Request(Uri.parse(url)).apply {
                setMimeType(mimeType)
                addRequestHeader("User-Agent", userAgent)
                setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                val fileName = URLUtil.guessFileName(url, contentDisposition, mimeType)
                setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
            }
            val dm = getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            dm.enqueue(req)
            Toast.makeText(this, "Đang tải tệp xuống thư mục Downloads", Toast.LENGTH_SHORT).show()
        }

        webView.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                val reqUrl = request?.url?.toString() ?: return null
                val host = Uri.parse(currentTab.url).host ?: ""
                val exempt = store.adBlockExceptions.any { host.endsWith(it, true) }
                if (store.adBlockEnabled && !exempt && SonOsSecurityEngine.isAdOrTracker(reqUrl, store.blockTrackers)) {
                    currentTab.blockedCount++
                    return SonOsSecurityEngine.emptyBlockedResponse()
                }
                return super.shouldInterceptRequest(view, request)
            }

            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val target = request?.url?.toString() ?: return false
                if (store.phishingProtection && SonOsSecurityEngine.isPhishing(target)) {
                    AlertDialog.Builder(this@MainActivity)
                        .setTitle("Cảnh báo Phishing")
                        .setMessage("Security Core đã chặn trang web có dấu hiệu lừa đảo: $target")
                        .setPositiveButton("Đóng", null).show()
                    return true
                }

                val currentHost = Uri.parse(currentTab.url).host
                if (store.blockAutoRedirects && SonOsSecurityEngine.isSuspiciousRedirect(currentHost, target, store.trustedRedirectDomains)) {
                    AlertDialog.Builder(this@MainActivity)
                        .setTitle("Chặn tự động chuyển hướng")
                        .setMessage("Website đang cố chuyển hướng tới $target")
                        .setNegativeButton("Chặn", null)
                        .setPositiveButton("Tin cậy & Mở") { _, _ ->
                            Uri.parse(target).host?.let { h ->
                                val set = store.trustedRedirectDomains
                                set.add(h)
                                store.trustedRedirectDomains = set
                            }
                            navigateTo(target)
                        }.show()
                    return true
                }

                if (store.smartAppLinkEnabled) {
                    val matched = SonOsSecurityEngine.detectSmartApp(target)
                    if (matched != null) {
                        val (appId, appName) = matched
                        when (store.getSmartAppPreference(appId)) {
                            "always_app" -> { openExternalApp(target); return true }
                            "always_sonos" -> return false
                            else -> {
                                AlertDialog.Builder(this@MainActivity)
                                    .setTitle("Mở bằng $appName?")
                                    .setMessage("Phát hiện liên kết $appName: $target")
                                    .setPositiveButton("Luôn mở bằng $appName") { _, _ ->
                                        store.setSmartAppPreference(appId, "always_app")
                                        openExternalApp(target)
                                    }
                                    .setNeutralButton("Luôn mở bằng SonOs") { _, _ ->
                                        store.setSmartAppPreference(appId, "always_sonos")
                                        view?.loadUrl(target)
                                    }
                                    .setNegativeButton("Chỉ lần này (SonOs)") { _, _ -> view?.loadUrl(target) }
                                    .show()
                                return true
                            }
                        }
                    }
                }
                return false
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                val finalUrl = url ?: return
                currentTab.url = finalUrl
                currentTab.title = view?.title ?: finalUrl
                urlInput.setText(finalUrl)
                securityIcon.text = if (finalUrl.startsWith("https://")) "🔒" else "⚠️"
                if (!currentTab.isPrivate) {
                    store.addHistory(currentTab.title, finalUrl)
                    store.saveTabs(tabs)
                }
                if (currentTab.hideDistractions) {
                    view?.evaluateJavascript("document.querySelectorAll('.ad-banner,.cookie-banner,[class*=\"popup\"],aside').forEach(e=>e.remove());", null)
                }
                if (currentTab.readerMode) {
                    view?.evaluateJavascript("document.body.style.maxWidth='680px';document.body.style.margin='24px auto';document.body.style.lineHeight='1.7';", null)
                }
            }

            override fun onReceivedSslError(view: WebView?, handler: SslErrorHandler?, error: SslError?) {
                handler?.cancel()
                AlertDialog.Builder(this@MainActivity)
                    .setTitle("Lỗi chứng chỉ SSL/TLS")
                    .setMessage("Kết nối bảo mật tới website không hợp lệ. SonOs đã chặn để bảo vệ bạn.")
                    .setPositiveButton("Đóng", null).show()
            }

            override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
                if (request?.isForMainFrame == true) {
                    val desc = error?.description?.toString() ?: "Lỗi kết nối mạng"
                    val label = if (desc.contains("ERR_NAME_NOT_RESOLVED")) "Lỗi DNS: Không tìm thấy máy chủ" else "Lỗi kết nối: $desc"
                    Toast.makeText(this@MainActivity, label, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun openExternalApp(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: Exception) {
            Toast.makeText(this, "Không tìm thấy ứng dụng tương ứng trên máy", Toast.LENGTH_SHORT).show()
        }
    }

    private fun navigateTo(raw: String) {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) {
            currentTab.url = ""
            renderActiveTab()
            return
        }
        val target = if (!trimmed.contains(" ") && (trimmed.contains(".") || trimmed.startsWith("http"))) {
            val withScheme = if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) trimmed else "https://$trimmed"
            SonOsSecurityEngine.upgradeHttps(withScheme, store.httpsFirst)
        } else {
            SonOsSecurityEngine.buildSearchUrl(trimmed, store.searchEngine)
        }
        currentTab.url = target
        renderActiveTab()
    }

    private fun renderActiveTab() {
        tabCountBtn.text = "[${tabs.size}]"
        CookieManager.getInstance().setAcceptCookie(!currentTab.isPrivate)
        webView.settings.textZoom = currentTab.fontScale
        webView.settings.userAgentString = if (currentTab.desktopMode) {
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
        } else null

        if (currentTab.url.isEmpty()) {
            webView.visibility = View.GONE
            startPageView.visibility = View.VISIBLE
            urlInput.setText("")
        } else {
            startPageView.visibility = View.GONE
            webView.visibility = View.VISIBLE
            urlInput.setText(currentTab.url)
            webView.loadUrl(currentTab.url)
        }
    }

    private fun showAaMenuDialog() {
        val options = arrayOf(
            "Tăng cỡ chữ (+15%) · Hiện tại: ${currentTab.fontScale}%",
            "Giảm cỡ chữ (-15%)",
            "Chế độ đọc (Reader Mode): ${if (currentTab.readerMode) "BẬT" else "TẮT"}",
            "Ẩn thành phần gây mất tập trung: ${if (currentTab.hideDistractions) "BẬT" else "TẮT"}",
            "Chế độ Máy tính / Tablet: ${if (currentTab.desktopMode) "BẬT" else "TẮT"}",
            "Thông tin bảo mật & AdBlock (${currentTab.blockedCount} đã chặn)"
        )
        AlertDialog.Builder(this)
            .setTitle("Tùy chọn trang (Aa)")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> { currentTab.fontScale = (currentTab.fontScale + 15).coerceAtMost(180); renderActiveTab() }
                    1 -> { currentTab.fontScale = (currentTab.fontScale - 15).coerceAtLeast(70); renderActiveTab() }
                    2 -> { currentTab.readerMode = !currentTab.readerMode; webView.reload() }
                    3 -> { currentTab.hideDistractions = !currentTab.hideDistractions; webView.reload() }
                    4 -> { currentTab.desktopMode = !currentTab.desktopMode; renderActiveTab() }
                    5 -> AlertDialog.Builder(this)
                        .setTitle("Bảo mật trang web")
                        .setMessage("URL: ${currentTab.url.ifEmpty { "Trang chủ SonOs" }}\nHTTPS-First: ${store.httpsFirst}\nAdBlock Pro đã chặn: ${currentTab.blockedCount} yêu cầu")
                        .setPositiveButton("Đóng", null).show()
                }
            }.show()
    }

    private fun showTabSwitcherDialog() {
        val items = tabs.mapIndexed { idx, t ->
            val tag = if (t.isPrivate) " [Ẩn danh]" else ""
            val mark = if (idx == activeTabIndex) "● " else ""
            "$mark${t.title}$tag"
        }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle("Quản lý Tab (${tabs.size})")
            .setItems(items) { _, idx -> activeTabIndex = idx; renderActiveTab() }
            .setPositiveButton("+ Tab mới") { _, _ ->
                tabs.add(TabState())
                activeTabIndex = tabs.lastIndex
                renderActiveTab()
            }
            .setNeutralButton("+ Ẩn danh") { _, _ ->
                tabs.add(TabState(title = "Tab ẩn danh", isPrivate = true))
                activeTabIndex = tabs.lastIndex
                renderActiveTab()
            }
            .setNegativeButton("Đóng Tab hiện tại") { _, _ ->
                if (tabs.size > 1) {
                    tabs.removeAt(activeTabIndex)
                    activeTabIndex = (activeTabIndex - 1).coerceAtLeast(0)
                } else {
                    tabs[0] = TabState()
                }
                renderActiveTab()
            }.show()
    }

    private fun showSettingsDialog() {
        val sections = arrayOf(
            "1. General (Khôi phục tab)",
            "2. Appearance (Sáng/Tối & Thanh địa chỉ)",
            "3. Search Engine (${store.searchEngine})",
            "4. Privacy & Security (HTTPS/Redirect/Phishing)",
            "5. AdBlock Pro (${if (store.adBlockEnabled) "Bật" else "Tắt"})",
            "6. VPN & IP Protection (Kiểm tra IP thật)",
            "7. Smart App Link (${if (store.smartAppLinkEnabled) "Bật" else "Tắt"})",
            "8. Download Manager",
            "9. Network & Speed (${store.speedLevel})",
            "10. Default Applications",
            "11. Data Management (Xóa dữ liệu)",
            "12. About SonOs (v0.0.1)"
        )
        AlertDialog.Builder(this)
            .setTitle("Cài đặt SonOs Browser")
            .setItems(sections) { _, i ->
                when (i) {
                    0 -> { store.restoreTabsOnLaunch = !store.restoreTabsOnLaunch; toast("Khôi phục tab: ${store.restoreTabsOnLaunch}") }
                    1 -> {
                        store.appearanceMode = (store.appearanceMode + 1) % 3
                        store.toolbarBottom = !store.toolbarBottom
                        applyAppearance(); recreate()
                    }
                    2 -> {
                        val engines = arrayOf("google", "duckduckgo", "bing", "brave")
                        AlertDialog.Builder(this).setTitle("Search Engine").setItems(engines) { _, e ->
                            store.searchEngine = engines[e]; toast("Tìm kiếm: ${engines[e]}")
                        }.show()
                    }
                    3 -> {
                        store.httpsFirst = !store.httpsFirst
                        store.blockAutoRedirects = !store.blockAutoRedirects
                        toast("HTTPS-First & Redirect Guard: ${store.httpsFirst}")
                    }
                    4 -> { store.adBlockEnabled = !store.adBlockEnabled; toast("AdBlock Pro: ${store.adBlockEnabled}") }
                    5 -> {
                        val vpnOn = SonOsSecurityEngine.isSystemVpnActive(this)
                        SonOsSecurityEngine.fetchRealPublicIp { ipText ->
                            runOnUiThread {
                                AlertDialog.Builder(this)
                                    .setTitle("VPN & IP Protection")
                                    .setMessage("VPN hệ thống: ${if (vpnOn) "ĐANG KẾT NỐI" else "CHƯA KẾT NỐI"}\n$ipText\n\nSonOs chỉ báo đổi IP khi VPN hệ thống được xác nhận đang chạy.")
                                    .setPositiveButton("Mở cài đặt VPN") { _, _ -> startActivity(Intent(Settings.ACTION_VPN_SETTINGS)) }
                                    .setNegativeButton("Đóng", null).show()
                            }
                        }
                    }
                    6 -> { store.smartAppLinkEnabled = !store.smartAppLinkEnabled; toast("Smart App Link: ${store.smartAppLinkEnabled}") }
                    7 -> startActivity(Intent(DownloadManager.ACTION_VIEW_DOWNLOADS))
                    8 -> { store.preserveMediaQuality = true; toast("Speed Engine: Giữ nguyên chất lượng ảnh & video gốc") }
                    9 -> startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))
                    10 -> {
                        store.clearHistory()
                        webView.clearCache(true)
                        CookieManager.getInstance().removeAllCookies(null)
                        toast("Đã xóa toàn bộ lịch sử, cookie và cache")
                    }
                    11 -> AlertDialog.Builder(this)
                        .setTitle("About SonOs Browser")
                        .setIcon(R.mipmap.ic_launcher)
                        .setMessage("Product: SonOs Browser\nPackage ID: Os.Son.trinhduyetweb.0.0.1\nAndroid App ID: $packageName\nVersion: 0.0.1")
                        .setPositiveButton("Đóng", null).show()
                }
            }.show()
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
}
