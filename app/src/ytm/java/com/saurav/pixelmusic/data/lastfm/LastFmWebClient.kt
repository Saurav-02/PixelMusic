package com.saurav.pixelmusic.data.lastfm

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import com.saurav.pixelmusic.presentation.viewmodel.LastFmTrack
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import timber.log.Timber
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

@Singleton
class LastFmWebClient @Inject constructor(
    @ApplicationContext private val context: Context,
    private val sessionStore: LastFmWebSessionStore
) {
    class LoginException(message: String) : Exception(message)
    class SessionExpiredException(
        message: String = "Your Last.fm session has expired. Please log in again in Settings."
    ) : Exception(message)

    class ParseException(message: String) : Exception(message)

    private data class LoginPageResponse(
        val url: String,
        val code: Int,
        val html: String,
        val setCookies: List<String>
    )

    companion object {
        private const val BASE_URL = "https://www.last.fm"
        private const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
        private const val PLACEHOLDER_IMAGE_HASH = "2a96cbd8b46e442fc41c2b86b821562f"
        private const val AUTO_RELOGIN_COOLDOWN_MS = 60_000L
        private const val MAX_CONSECUTIVE_AUTO_RELOGIN_FAILURES = 2
    }

    private fun buildClient(cookieMap: MutableMap<String, String>? = null): OkHttpClient {
        val cookieJar = object : CookieJar {
            override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
                if (!url.host.endsWith("last.fm", ignoreCase = true)) return
                val updates = buildMap {
                    cookies.forEach { cookie ->
                        put(cookie.name, cookie.value)
                    }
                }
                if (cookieMap != null) {
                    cookieMap.putAll(updates)
                } else {
                    sessionStore.updateCookies(updates)
                }
            }

            override fun loadForRequest(url: HttpUrl): List<Cookie> {
                if (!url.host.endsWith("last.fm", ignoreCase = true)) return emptyList()
                val source = cookieMap ?: sessionStore.getCookies()
                return source.mapNotNull { (name, value) ->
                    runCatching {
                        Cookie.Builder()
                            .domain("last.fm")
                            .path("/")
                            .name(name)
                            .value(value)
                            .secure()
                            .build()
                    }.getOrNull()
                }
            }
        }

        return OkHttpClient.Builder()
            .cookieJar(cookieJar)
            .followRedirects(true)
            .followSslRedirects(true)
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .build()
    }

    private val authenticatedClient: OkHttpClient by lazy { buildClient() }
    // Limit concurrent HTML scrapes so bursty mix refreshes don't trip Last.fm's WAF "Client Challenge"
    private val scrapeThrottle = Semaphore(permits = 2)
    private val autoReloginMutex = Mutex()
    @Volatile
    private var lastAutoReloginAttemptMs: Long = 0L
    @Volatile
    private var consecutiveAutoReloginFailures: Int = 0

    suspend fun login(
        usernameOrEmail: String,
        password: String,
        saveCredentialsForAutoRelogin: Boolean = false
    ): Result<String> {
        val cleanLogin = usernameOrEmail.trim()
        if (cleanLogin.isBlank() || password.isBlank()) {
            return Result.failure(LoginException("Enter both your Last.fm username/email and password."))
        }

        val webViewResult = withTimeoutOrNull(35_000L) {
            loginViaWebView(cleanLogin, password)
        } ?: return Result.failure(LoginException("Last.fm login timed out. Please try again."))

        return webViewResult.mapCatching { (cookies, detectedUrl) ->
            val tempClient = buildClient(cookies.toMutableMap())
            val canonicalUsername = Regex("/user/([^/?#]+)").find(detectedUrl)?.groupValues?.getOrNull(1)
                ?.takeIf { it.isNotBlank() && it != "_" }
                ?.let { decodeSegment(it) }
                ?: fetchCanonicalUsername(tempClient)
                ?: cleanLogin.takeIf { !it.contains("@") }
                ?: throw LoginException("Logged in, but could not determine your Last.fm username.")

            sessionStore.saveSession(canonicalUsername, cookies)
            consecutiveAutoReloginFailures = 0
            lastAutoReloginAttemptMs = 0L
            if (saveCredentialsForAutoRelogin) {
                sessionStore.setAutoReloginEnabled(true)
                sessionStore.saveCredentials(cleanLogin, password)
            }
            canonicalUsername
        }
    }

    suspend fun tryAutoRelogin(force: Boolean = false): Result<String> = autoReloginMutex.withLock {
        if (sessionStore.hasSession()) {
            return@withLock Result.success(sessionStore.getUsername())
        }
        val (savedLoginId, savedPassword) = sessionStore.getSavedCredentials()
            ?: return@withLock Result.failure(SessionExpiredException())

        val now = System.currentTimeMillis()
        if (!force) {
            if (consecutiveAutoReloginFailures >= MAX_CONSECUTIVE_AUTO_RELOGIN_FAILURES) {
                return@withLock Result.failure(SessionExpiredException())
            }
            if (now - lastAutoReloginAttemptMs < AUTO_RELOGIN_COOLDOWN_MS) {
                return@withLock Result.failure(SessionExpiredException())
            }
        }

        lastAutoReloginAttemptMs = now
        val result = login(savedLoginId, savedPassword, saveCredentialsForAutoRelogin = false)
        result.onFailure { err ->
            val msg = err.message.orEmpty()
            if (msg.contains("Invalid", ignoreCase = true) || msg.contains("incorrect", ignoreCase = true)) {
                consecutiveAutoReloginFailures = MAX_CONSECUTIVE_AUTO_RELOGIN_FAILURES
            } else {
                consecutiveAutoReloginFailures++
            }
            Timber.w(err, "Last.fm silent auto re-login failed (attempt=$consecutiveAutoReloginFailures)")
        }
        result
    }

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun loginViaWebView(
        usernameOrEmail: String,
        password: String
    ): Result<Pair<Map<String, String>, String>> = withContext(Dispatchers.Main) {
        suspendCancellableCoroutine { cont ->
            val cookieManager = CookieManager.getInstance()
            cookieManager.setAcceptCookie(true)
            // Clear only Last.fm's sessionid so we don't disturb YouTube cookies
            cookieManager.setCookie(BASE_URL, "sessionid=; Max-Age=0; Path=/; Domain=.last.fm")
            cookieManager.setCookie(BASE_URL, "sessionid=; Max-Age=0; Path=/")
            cookieManager.flush()

            val webView = WebView(context).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.userAgentString = USER_AGENT
            }
            cookieManager.setAcceptThirdPartyCookies(webView, true)

            var finished = false
            var formSubmitted = false
            var pollJob: Job? = null

            fun cleanup() {
                pollJob?.cancel()
                runCatching {
                    webView.stopLoading()
                    webView.destroy()
                }
            }

            fun finishSuccess(cookies: Map<String, String>, url: String) {
                if (finished) return
                finished = true
                cleanup()
                if (cont.isActive) cont.resume(Result.success(cookies to url))
            }

            fun finishFailure(message: String) {
                if (finished) return
                finished = true
                cleanup()
                if (cont.isActive) cont.resume(Result.failure(LoginException(message)))
            }

            fun readLastFmCookies(): Map<String, String> {
                val raw = cookieManager.getCookie(BASE_URL).orEmpty()
                if (raw.isBlank()) return emptyMap()
                return buildMap {
                    raw.split(";").forEach { part ->
                        val idx = part.indexOf('=')
                        if (idx > 0) {
                            val k = part.substring(0, idx).trim()
                            val v = part.substring(idx + 1).trim()
                            if (k.isNotBlank() && v.isNotBlank()) {
                                put(k, v)
                            }
                        }
                    }
                }
            }

            cont.invokeOnCancellation {
                finished = true
                cleanup()
            }

            pollJob = CoroutineScope(Dispatchers.Main).launch {
                while (isActive && !finished) {
                    delay(500L)
                    val cookies = readLastFmCookies()
                    val currentUrl = webView.url.orEmpty()
                    if (!cookies["sessionid"].isNullOrBlank() && !currentUrl.contains("/login", ignoreCase = true)) {
                        cookieManager.flush()
                        finishSuccess(cookies, currentUrl)
                        break
                    }
                }
            }

            webView.webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    if (finished || view == null) return
                    val currentUrl = url.orEmpty()
                    val cookies = readLastFmCookies()
                    if (!cookies["sessionid"].isNullOrBlank() && !currentUrl.contains("/login", ignoreCase = true)) {
                        cookieManager.flush()
                        finishSuccess(cookies, currentUrl)
                        return
                    }

                    val quotedUser = JSONObject.quote(usernameOrEmail)
                    val quotedPass = JSONObject.quote(password)

                    val js = """
                        (function() {
                            if (document.title === 'Client Challenge') return 'CHALLENGE';
                            var errEl = document.querySelector('.alert-danger, .alert-error, .has-error .help-block');
                            if (errEl && errEl.innerText && errEl.innerText.trim().length > 0) {
                                return 'ERROR:' + errEl.innerText.trim();
                            }
                            var userEl = document.querySelector('input[name="username_or_email"]');
                            var passEl = document.querySelector('input[name="password"]');
                            if (userEl && passEl) {
                                if (!${formSubmitted}) {
                                    userEl.value = $quotedUser;
                                    userEl.dispatchEvent(new Event('input', { bubbles: true }));
                                    passEl.value = $quotedPass;
                                    passEl.dispatchEvent(new Event('input', { bubbles: true }));
                                    var form = userEl.closest('form') || document.querySelector('form[action*="/login"]');
                                    var btn = form ? form.querySelector('button[type="submit"], input[type="submit"]') : null;
                                    if (btn) { btn.click(); return 'SUBMITTED'; }
                                    if (form) { form.submit(); return 'SUBMITTED'; }
                                }
                                return 'FORM_PRESENT';
                            }
                            return 'OTHER:' + document.title;
                        })();
                    """.trimIndent()

                    view.evaluateJavascript(js) { rawResult ->
                        if (finished) return@evaluateJavascript
                        val res = rawResult?.trim('"').orEmpty()
                        when {
                            res == "SUBMITTED" -> {
                                formSubmitted = true
                            }
                            res.startsWith("ERROR:") -> {
                                val errMsg = res.removePrefix("ERROR:").trim()
                                    .ifBlank { "Invalid Last.fm username/email or password." }
                                finishFailure(errMsg)
                            }
                            res == "FORM_PRESENT" && formSubmitted -> {
                                finishFailure("Invalid Last.fm username/email or password.")
                            }
                        }
                    }
                }

                override fun onReceivedError(
                    view: WebView?,
                    request: WebResourceRequest?,
                    error: WebResourceError?
                ) {
                    if (request?.isForMainFrame == true && !finished) {
                        finishFailure("Could not load Last.fm login page: ${error?.description ?: "network error"}")
                    }
                }
            }

            webView.loadUrl("$BASE_URL/login")
        }
    }

    private fun extractUsername(url: String, doc: Document): String? {
        val urlMatch = Regex("/user/([^/?#]+)").find(url)?.groupValues?.getOrNull(1)
        if (!urlMatch.isNullOrBlank() && urlMatch != "_") {
            return decodeSegment(urlMatch)
        }
        val profileHref = doc.selectFirst(
            "a.auth-dropdown-menu-item[href^=/user/], " +
                "a[data-analytics-action=UserProfile][href^=/user/], " +
                ".masthead-nav-control--profile[href^=/user/], " +
                ".auth-avatar-desktop[href^=/user/]"
        )?.attr("href")
        if (!profileHref.isNullOrBlank()) {
            val hrefMatch = Regex("/user/([^/?#]+)").find(profileHref)?.groupValues?.getOrNull(1)
            if (!hrefMatch.isNullOrBlank() && hrefMatch != "_") {
                return decodeSegment(hrefMatch)
            }
        }
        val bodyUser = doc.body().attr("data-user").trim()
        if (bodyUser.isNotBlank()) return bodyUser
        return null
    }

    private fun fetchCanonicalUsername(client: OkHttpClient): String? {
        return runCatching {
            val req = Request.Builder()
                .url("$BASE_URL/user/_")
                .header("User-Agent", USER_AGENT)
                .header("Accept-Language", "en-US,en;q=0.9")
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                val html = resp.body.string()
                val doc = Jsoup.parse(html, resp.request.url.toString())
                extractUsername(resp.request.url.toString(), doc)
            }
        }.getOrNull()
    }

    suspend fun authorizeScrobbleToken(authUrl: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            if (!sessionStore.hasSession()) {
                tryAutoRelogin().getOrElse { throw SessionExpiredException() }
            }
            val getReq = Request.Builder()
                .url(authUrl)
                .header("User-Agent", USER_AGENT)
                .header("Accept-Language", "en-US,en;q=0.9")
                .get()
                .build()

            var (pageUrl, html) = authenticatedClient.newCall(getReq).execute().use { resp ->
                resp.request.url.toString() to resp.body.string()
            }
            if (pageUrl.contains("/login", ignoreCase = true)) {
                val reloginOk = tryAutoRelogin().isSuccess
                if (reloginOk) {
                    val retry = authenticatedClient.newCall(getReq).execute().use { resp ->
                        resp.request.url.toString() to resp.body.string()
                    }
                    pageUrl = retry.first
                    html = retry.second
                }
                if (pageUrl.contains("/login", ignoreCase = true)) {
                    sessionStore.markSessionExpired()
                    throw SessionExpiredException()
                }
            }

            val doc = Jsoup.parse(html, pageUrl)
            val form = doc.select("form").firstOrNull { f ->
                f.selectFirst("button[name=confirm], input[name=confirm]") != null ||
                    f.attr("action").contains("/api/auth", ignoreCase = true)
            } ?: return@runCatching

            val formBuilder = FormBody.Builder()
            form.select("input[name]").forEach { input ->
                val name = input.attr("name")
                val value = input.attr("value")
                if (name.isNotBlank()) {
                    formBuilder.add(name, value)
                }
            }
            val confirmBtn = form.selectFirst("button[name=confirm], input[name=confirm]")
            if (confirmBtn != null) {
                val btnValue = confirmBtn.attr("value").ifBlank { "1" }
                formBuilder.add("confirm", btnValue)
            }

            val actionAttr = form.attr("action").trim()
            val postUrl = when {
                actionAttr.startsWith("http") -> actionAttr
                actionAttr.startsWith("/") -> "$BASE_URL$actionAttr"
                else -> pageUrl
            }

            val postReq = Request.Builder()
                .url(postUrl)
                .header("User-Agent", USER_AGENT)
                .header("Referer", pageUrl)
                .header("Origin", BASE_URL)
                .header("Accept-Language", "en-US,en;q=0.9")
                .post(formBuilder.build())
                .build()

            authenticatedClient.newCall(postReq).execute().close()
        }
    }

    fun logout() {
        sessionStore.clear()
    }

    private fun mapPeriodToDatePreset(period: String): String = when (period.lowercase()) {
        "7day" -> "LAST_7_DAYS"
        "1month" -> "LAST_30_DAYS"
        "3month" -> "LAST_90_DAYS"
        "6month" -> "LAST_180_DAYS"
        "12month" -> "LAST_365_DAYS"
        else -> "ALL"
    }

    private suspend fun fetchDocument(url: String, requireAuth: Boolean): Document {
        if (requireAuth && !sessionStore.hasSession()) {
            tryAutoRelogin().getOrElse { throw SessionExpiredException() }
        }

        val req = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .header("Accept-Language", "en-US,en;q=0.9")
            .header("Sec-Fetch-Dest", "document")
            .header("Sec-Fetch-Mode", "navigate")
            .header("Sec-Fetch-Site", "same-origin")
            .header("Upgrade-Insecure-Requests", "1")
            .get()
            .build()

        var (finalUrl, code, html) = scrapeThrottle.withPermit {
            delay(120L)
            authenticatedClient.newCall(req).execute().use { resp ->
                Triple(resp.request.url.toString(), resp.code, resp.body.string())
            }
        }

        if (requireAuth && (code == 401 || finalUrl.contains("/login", ignoreCase = true))) {
            if (tryAutoRelogin().isSuccess) {
                val retry = scrapeThrottle.withPermit {
                    delay(120L)
                    authenticatedClient.newCall(req).execute().use { resp ->
                        Triple(resp.request.url.toString(), resp.code, resp.body.string())
                    }
                }
                finalUrl = retry.first
                code = retry.second
                html = retry.third
            }
        }

        if (code == 403) {
            throw ParseException("Last.fm temporarily blocked the web request (HTTP 403).")
        }

        if (requireAuth && (code == 401 || finalUrl.contains("/login", ignoreCase = true))) {
            throw ParseException("Last.fm web session was redirected to login.")
        }

        if (code == 404) {
            return Jsoup.parse("", finalUrl)
        }

        if (code >= 400) {
            throw ParseException("Last.fm returned HTTP $code while loading page.")
        }

        val doc = Jsoup.parse(html, finalUrl)

        if (doc.title().equals("Client Challenge", ignoreCase = true)) {
            throw ParseException("Last.fm requested a security check while loading this page.")
        }

        return doc
    }

    suspend fun getRecentTracks(username: String, limit: Int = 50, page: Int = 1): Result<List<LastFmTrack>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val user = username.trim()
                val doc = fetchDocument("$BASE_URL/user/${encodeSegment(user)}/library?page=$page", requireAuth = false)
                parseChartlistTracks(doc, fallbackArtist = null, contextLabel = "recent tracks").take(limit)
            }
        }

    suspend fun getTopTracks(
        username: String,
        period: String = "overall",
        limit: Int = 50,
        page: Int = 1
    ): Result<List<LastFmTrack>> = withContext(Dispatchers.IO) {
        runCatching {
            val user = username.trim()
            val preset = mapPeriodToDatePreset(period)
            val doc = fetchDocument(
                "$BASE_URL/user/${encodeSegment(user)}/library/tracks?date_preset=$preset&page=$page",
                requireAuth = false
            )
            parseChartlistTracks(doc, fallbackArtist = null, contextLabel = "top tracks").take(limit)
        }
    }

    suspend fun getTopArtists(
        username: String,
        period: String = "overall",
        limit: Int = 30,
        page: Int = 1
    ): Result<List<String>> = withContext(Dispatchers.IO) {
        runCatching {
            val user = username.trim()
            val preset = mapPeriodToDatePreset(period)
            val doc = fetchDocument(
                "$BASE_URL/user/${encodeSegment(user)}/library/artists?date_preset=$preset&page=$page",
                requireAuth = false
            )
            parseChartlistNames(doc, contextLabel = "top artists").take(limit)
        }
    }

    suspend fun getTopTags(username: String, limit: Int = 15): Result<List<String>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val user = username.trim()
                val doc = fetchDocument("$BASE_URL/user/${encodeSegment(user)}/tags", requireAuth = false)
                val tags = doc.select(
                    ".tags-list a[href^=/tag/], .tag-list a[href^=/tag/], .user-tags a[href^=/tag/], main a[href^=/tag/]"
                ).mapNotNull { el ->
                    el.text().trim().takeIf { it.isNotBlank() }
                }.distinct()
                tags.take(limit)
            }
        }

    suspend fun getLovedTracks(username: String, limit: Int = 50, page: Int = 1): Result<List<LastFmTrack>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val user = username.trim()
                val doc = fetchDocument("$BASE_URL/user/${encodeSegment(user)}/loved?page=$page", requireAuth = false)
                parseChartlistTracks(doc, fallbackArtist = null, contextLabel = "loved tracks").take(limit)
            }
        }

    suspend fun getSimilarArtists(artist: String, limit: Int = 20): Result<List<String>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val doc = fetchDocument(
                    "$BASE_URL/music/${encodeLastFmPath(artist)}/+similar",
                    requireAuth = false
                )
                val artists = doc.select(
                    ".similar-artists-item-name a, .big-artist-list-title a, h3.big-artist-list-title a, .grid-items-item-main-text a"
                ).mapNotNull { el ->
                    el.text().trim().takeIf { it.isNotBlank() }
                }.distinct()
                artists.take(limit)
            }
        }

    suspend fun getSimilarTracks(artist: String, track: String, limit: Int = 30): Result<List<LastFmTrack>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val doc = fetchDocument(
                    "$BASE_URL/music/${encodeLastFmPath(artist)}/_/${encodeLastFmPath(track)}/+similar",
                    requireAuth = false
                )
                val chartlist = parseChartlistTracks(doc, fallbackArtist = null, contextLabel = "similar tracks", allowEmpty = true)
                if (chartlist.isNotEmpty()) {
                    return@runCatching chartlist.take(limit)
                }
                val itemTracks = doc.select("li.track-similar-tracks-item, .similar-tracks-item").mapNotNull { row ->
                    val name = row.selectFirst(".track-similar-tracks-item-name a, .similar-tracks-item-name a")?.text()?.trim()
                        ?: return@mapNotNull null
                    val art = row.selectFirst(".track-similar-tracks-item-artist a, .similar-tracks-item-artist a")?.text()?.trim()
                        .orEmpty()
                    val img = extractImageUrl(row.selectFirst("img")?.attr("src"))
                    LastFmTrack(name = name, artist = art, imageUrl = img)
                }
                itemTracks.take(limit)
            }
        }

    suspend fun searchTracks(track: String, artist: String = "", limit: Int = 15): Result<List<LastFmTrack>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val q = if (artist.isNotBlank()) "$artist $track" else track
                val doc = fetchDocument("$BASE_URL/search/tracks?q=${encodeQuery(q)}", requireAuth = false)
                parseChartlistTracks(doc, fallbackArtist = null, contextLabel = "track search", allowEmpty = true).take(limit)
            }
        }

    suspend fun searchArtists(artist: String, limit: Int = 15): Result<List<String>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val doc = fetchDocument("$BASE_URL/search/artists?q=${encodeQuery(artist)}", requireAuth = false)
                val artists = doc.select(
                    ".artist-result-heading a, h4.artist-result-heading a, .big-artist-list-title a, .grid-items-item-main-text a"
                ).mapNotNull { el ->
                    el.text().trim().takeIf { it.isNotBlank() }
                }.distinct()
                artists.take(limit)
            }
        }

    suspend fun getTagTopTracks(tag: String, limit: Int = 50, page: Int = 1): Result<List<LastFmTrack>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val doc = fetchDocument(
                    "$BASE_URL/tag/${encodeLastFmPath(tag)}/tracks?page=$page",
                    requireAuth = false
                )
                parseChartlistTracks(doc, fallbackArtist = null, contextLabel = "tag top tracks", allowEmpty = true).take(limit)
            }
        }

    suspend fun getArtistTopTracks(artist: String, limit: Int = 20, page: Int = 1): Result<List<LastFmTrack>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val doc = fetchDocument(
                    "$BASE_URL/music/${encodeLastFmPath(artist)}/+tracks?page=$page",
                    requireAuth = false
                )
                parseChartlistTracks(doc, fallbackArtist = artist, contextLabel = "artist top tracks", allowEmpty = true).take(limit)
            }
        }

    private fun parseChartlistTracks(
        doc: Document,
        fallbackArtist: String?,
        contextLabel: String,
        allowEmpty: Boolean = true
    ): List<LastFmTrack> {
        val rows = doc.select("tr.chartlist-row, .chartlist-row")
        if (rows.isEmpty()) {
            val bodyText = doc.body().text()
            val isExpectedEmpty = bodyText.contains("hasn't scrobbled", ignoreCase = true) ||
                bodyText.contains("No tracks", ignoreCase = true) ||
                bodyText.contains("no results", ignoreCase = true) ||
                doc.selectFirst("main, .page-content, #mantle_skin") != null
            if (!allowEmpty && !isExpectedEmpty) {
                throw ParseException("Could not parse Last.fm $contextLabel page.")
            }
            return emptyList()
        }

        val tracks = mutableListOf<LastFmTrack>()
        for (row in rows) {
            val name = row.selectFirst("td.chartlist-name a, .chartlist-name a")?.text()?.trim()
            if (name.isNullOrBlank()) continue
            val artist = row.selectFirst("td.chartlist-artist a, .chartlist-artist a")?.text()?.trim()
                ?.takeIf { it.isNotBlank() }
                ?: fallbackArtist.orEmpty()
            if (artist.isBlank()) continue
            val img = extractImageUrl(row.selectFirst("td.chartlist-image img, .chartlist-image img, img")?.attr("src"))
            tracks.add(LastFmTrack(name = name, artist = artist, imageUrl = img))
        }
        return tracks
    }

    private fun parseChartlistNames(doc: Document, contextLabel: String): List<String> {
        val rows = doc.select("tr.chartlist-row, .chartlist-row")
        if (rows.isEmpty()) {
            val hasMain = doc.selectFirst("main, .page-content, #mantle_skin") != null
            if (!hasMain && doc.body().text().isBlank()) {
                throw ParseException("Could not parse Last.fm $contextLabel page.")
            }
            return emptyList()
        }
        return rows.mapNotNull { row ->
            row.selectFirst("td.chartlist-name a, .chartlist-name a")?.text()?.trim()?.takeIf { it.isNotBlank() }
        }.distinct()
    }

    private fun extractImageUrl(raw: String?): String {
        val src = raw?.trim().orEmpty()
        if (src.isBlank() || src.contains(PLACEHOLDER_IMAGE_HASH)) return ""
        return src
    }

    private fun encodeSegment(value: String): String =
        URLEncoder.encode(value.trim(), "UTF-8").replace("+", "%20")

    private fun encodeLastFmPath(value: String): String =
        URLEncoder.encode(value.trim(), "UTF-8")

    private fun encodeQuery(value: String): String =
        URLEncoder.encode(value.trim(), "UTF-8")

    private fun decodeSegment(value: String): String =
        runCatching { java.net.URLDecoder.decode(value, "UTF-8") }.getOrDefault(value)
}
