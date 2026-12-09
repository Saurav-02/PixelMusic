/*
 * ArchiveTune (2026)
 * © Chartreux Westia — github.com/ianshulyadav
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */



package saurav.shru.pixelmusic.innertube

import saurav.shru.pixelmusic.innertube.models.YouTubeClient
import saurav.shru.pixelmusic.innertube.utils.parseCookieString
import saurav.shru.pixelmusic.innertube.utils.sha1
import java.util.Locale

data class PlaybackAuthState(
    val cookie: String? = null,
    val visitorData: String? = null,
    val dataSyncId: String? = null,
    val poToken: String? = null,
    val poTokenGvs: String? = null,
    val poTokenPlayer: String? = null,
    val webClientPoTokenEnabled: Boolean = true,
) {
    val hasLoginCookie: Boolean
        get() {
            val currentCookie = cookie ?: return false
            val parsed = parseCookieString(currentCookie)
            return "SAPISID" in parsed || "__Secure-1PAPISID" in parsed || "__Secure-3PAPISID" in parsed
        }

    /**
     * Brand Account channel page ID extracted from raw `DATASYNC_ID` when formatted as
     * `<PAGE_ID>||<USER_ID>`. Personal channels (`<USER_ID>||` or bare `<USER_ID>`) do not
     * send `X-Goog-PageId`.
     */
    val delegatedPageId: String?
        get() {
            val raw = dataSyncId.normalizeAuthValue() ?: return null
            if (!raw.contains("||") || raw.endsWith("||")) return null
            return raw.substringBefore("||").normalizeAuthValue()
        }

    /**
     * Value passed to `context.user.onBehalfOfUser` for Brand Account delegation.
     */
    val onBehalfOfUserId: String?
        get() = delegatedPageId

    val hasPlaybackLoginContext: Boolean
        get() = hasLoginCookie && !dataSyncId.isNullOrBlank()

    val sessionId: String?
        get() = if (hasPlaybackLoginContext) dataSyncId else visitorData

    val fingerprint: String
        get() = sha1(
            listOf(
                cookie.orEmpty(),
                visitorData.orEmpty(),
                dataSyncId.orEmpty(),
                poToken.orEmpty(),
                poTokenGvs.orEmpty(),
                poTokenPlayer.orEmpty(),
                webClientPoTokenEnabled.toString(),
            ).joinToString(separator = "\u0000")
        )

    fun normalized(): PlaybackAuthState =
        copy(
            cookie = cookie.normalizeAuthValue(),
            visitorData = visitorData.normalizeAuthValue(),
            dataSyncId = dataSyncId.normalizeDataSyncId(),
            poToken = poToken.normalizeAuthValue(),
            poTokenGvs = poTokenGvs.normalizeAuthValue(),
            poTokenPlayer = poTokenPlayer.normalizeAuthValue(),
        )

    fun resolvePlayerPoToken(
        client: YouTubeClient,
        explicitPoToken: String? = null,
    ): String? {
        val explicit = explicitPoToken.normalizeAuthValue()
        if (explicit != null) return explicit
        if (!webClientPoTokenEnabled) return null
        if (!needsServiceIntegrity(client)) return null
        return (poTokenPlayer ?: poToken).normalizeAuthValue()
    }

    fun resolveGvsPoToken(client: YouTubeClient? = null): String? {
        if (client != null && !needsServiceIntegrity(client)) return null
        if (!webClientPoTokenEnabled) return null
        return (poTokenGvs ?: poToken).normalizeAuthValue()
    }

    companion object {
        val EMPTY = PlaybackAuthState()

        internal fun needsServiceIntegrity(client: YouTubeClient): Boolean {
            val name = client.clientName.uppercase(Locale.US)
            return name == "WEB" ||
                name == "WEB_REMIX" ||
                name == "WEB_CREATOR" ||
                name == "MWEB" ||
                name == "WEB_EMBEDDED_PLAYER" ||
                name == "TVHTML5" ||
                name == "TVHTML5_SIMPLY_EMBEDDED_PLAYER" ||
                name == "TVHTML5_SIMPLY"
        }
    }
}

private fun String?.normalizeAuthValue(): String? {
    val trimmed = this?.trim()
    return trimmed?.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
}

private fun String?.normalizeDataSyncId(): String? {
    return this.normalizeAuthValue()
}
