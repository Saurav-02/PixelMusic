package com.saurav.pixelmusic.data.playlist

import android.content.Context
import android.net.Uri
import com.saurav.pixelmusic.data.model.Playlist
import com.saurav.pixelmusic.data.model.Song
import com.saurav.pixelmusic.data.repository.MusicRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.BufferedReader
import java.io.InputStreamReader
import javax.inject.Inject
import javax.inject.Singleton
import com.saurav.pixelmusic.edition.EditionHooks
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

@Singleton
class M3uManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val musicRepository: MusicRepository,
    private val editionHooks: EditionHooks
) {

    private fun getSongExportPath(song: Song): String {
        val youtubeId = song.youtubeId 
            ?: if (song.id.startsWith("youtube_")) song.id.substringAfter("youtube_")
               else if (song.contentUriString.startsWith("youtube://")) song.contentUriString.substringAfter("youtube://")
               else null
        return if (youtubeId != null) {
            "youtube://$youtubeId"
        } else {
            song.path
        }
    }

    private fun parseYoutubeId(input: String): String? {
        val trimmed = input.trim()
        if (trimmed.startsWith("youtube://")) {
            return trimmed.substringAfter("youtube://").trim().takeIf { it.isNotEmpty() }
        }
        
        // Match YouTube URL patterns:
        // - y2u.be/ID
        // - youtu.be/ID
        // - youtube.com/watch?v=ID
        // - music.youtube.com/watch?v=ID
        // - youtube.com/embed/ID
        // - youtube.com/v/ID
        val regex = Regex(
            """(?:https?://)?(?:www\.|music\.)?(?:youtube\.com/(?:watch\?v=|embed/|v/)|youtu\.be/|y2u\.be/)([a-zA-Z0-9_-]{11})""",
            RegexOption.IGNORE_CASE
        )
        return regex.find(trimmed)?.groupValues?.getOrNull(1)
    }

    private suspend fun fetchYoutubeSongDetails(
        youtubeId: String,
        fallbackTitle: String,
        fallbackArtist: String,
        fallbackDuration: Long = 0L,
        fallbackAlbum: String = "YouTube Music"
    ): Song = editionHooks.fetchYoutubeSongDetailsForImport(
        youtubeId = youtubeId,
        fallbackTitle = fallbackTitle,
        fallbackArtist = fallbackArtist,
        fallbackDuration = fallbackDuration,
        fallbackAlbum = fallbackAlbum
    )

    private suspend fun searchAndFetchYoutubeSong(
        title: String,
        artist: String,
        fallbackDuration: Long = 0L,
        fallbackAlbum: String = "YouTube Music"
    ): Song? = editionHooks.searchYoutubeSongForImport(
        title = title,
        artist = artist,
        fallbackDuration = fallbackDuration,
        fallbackAlbum = fallbackAlbum
    )

    // ---------- Playlist link import ----------

    sealed interface PlaylistLink {
        data class YouTube(val playlistId: String) : PlaylistLink
        data class Spotify(
            val playlistId: String,
            val isAlbum: Boolean = false,
            val isTrack: Boolean = false,
        ) : PlaylistLink
        data class PendingUrl(
            val url: String,
            val assumedPlatform: String? = null,
        ) : PlaylistLink
        data object Unsupported : PlaylistLink
    }

    data class LinkImportResult(
        val name: String,
        val songs: List<Song>,
        val failedCount: Int,
        val sourceLabel: String,
    )

    fun parsePlaylistLink(raw: String): PlaylistLink {
        val rawTrimmed = raw.trim()
        if (rawTrimmed.isEmpty()) return PlaylistLink.Unsupported

        // Normalize potential truncated schemes from copy-pasting (e.g. ttps:// or tps://)
        var cleanedText = rawTrimmed
        if (cleanedText.startsWith("ttps://", ignoreCase = true)) {
            cleanedText = "h$cleanedText"
        } else if (cleanedText.startsWith("tps://", ignoreCase = true)) {
            cleanedText = "ht$cleanedText"
        }

        val extractedUrl = Regex("""https?://\S+""").find(cleanedText)?.value ?: cleanedText
        var url = extractedUrl.trimEnd('.', ',', ')', ']', '>', ';', '!', '?')

        if (!url.startsWith("http://") && !url.startsWith("https://") && !url.startsWith("spotify:")) {
            val lowerCheck = url.lowercase()
            if (lowerCheck.contains("spotify.com") || lowerCheck.contains("spotify.link") ||
                lowerCheck.contains("spotify.app.link") || lowerCheck.contains("spoti.fi") ||
                lowerCheck.contains("youtube.com") || lowerCheck.contains("youtu.be")
            ) {
                url = "https://$url"
            }
        }

        // 1. YouTube ?list= or &list= query param
        Regex("""[?&]list=([a-zA-Z0-9_-]+)""").find(url)?.let {
            return PlaylistLink.YouTube(it.groupValues[1])
        }

        // 2. YouTube Music / YouTube browse URL: /browse/VL... or /browse/MPREb_...
        Regex("""(?:music\.)?youtube\.com/browse/(?:VL)?([a-zA-Z0-9_-]+)""").find(url)?.let {
            return PlaylistLink.YouTube(it.groupValues[1])
        }

        // 3. Raw YouTube playlist / album ID
        if (cleanedText.matches(Regex("""^(?:VL)?(?:PL|OLAK|RDCLAK|CLAK|UU|FL|LL|LM)[a-zA-Z0-9_-]{8,}$""")) ||
            cleanedText.startsWith("MPREb_")
        ) {
            return PlaylistLink.YouTube(cleanedText.removePrefix("VL"))
        }

        // 4. Direct Spotify playlist URL (handles optional locale /intl-xx/, /user/xyz/, etc.)
        Regex("""open\.spotify\.com/(?:.+/)?playlist/([a-zA-Z0-9]+)""").find(url)?.let {
            return PlaylistLink.Spotify(it.groupValues[1], isAlbum = false, isTrack = false)
        }

        // 5. Direct Spotify album URL
        Regex("""open\.spotify\.com/(?:.+/)?album/([a-zA-Z0-9]+)""").find(url)?.let {
            return PlaylistLink.Spotify(it.groupValues[1], isAlbum = true, isTrack = false)
        }

        // 6. Direct Spotify track URL
        Regex("""open\.spotify\.com/(?:.+/)?track/([a-zA-Z0-9]+)""").find(url)?.let {
            return PlaylistLink.Spotify(it.groupValues[1], isAlbum = false, isTrack = true)
        }

        // 7. Spotify URI
        Regex("""spotify:(playlist|album|track):([a-zA-Z0-9]+)""").find(cleanedText)?.let {
            val type = it.groupValues[1]
            val id = it.groupValues[2]
            return PlaylistLink.Spotify(
                playlistId = id,
                isAlbum = (type == "album"),
                isTrack = (type == "track")
            )
        }

        // 8. Raw Spotify ID (22 base62 alphanumeric characters)
        if (cleanedText.matches(Regex("""^[a-zA-Z0-9]{22}$"""))) {
            return PlaylistLink.Spotify(cleanedText, isAlbum = false, isTrack = false)
        }

        // 9. Spotify short link / share link / unparsed Spotify URL (e.g. open.spotify.com/s/..., spotify.link/..., spoti.fi/..., spotify.app.link/...)
        val lower = url.lowercase()
        if (lower.contains("spotify.com") || lower.contains("spotify.link") || lower.contains("spotify.app.link") ||
            lower.contains("spoti.fi") || lower.startsWith("spotify:")
        ) {
            val assumed = if (lower.contains("album")) "Spotify Album"
            else if (lower.contains("track")) "Spotify Track"
            else "Spotify"
            return PlaylistLink.PendingUrl(url, assumedPlatform = assumed)
        }

        // 10. Generic HTTP(S) URL that might redirect to a playlist
        if (url.startsWith("http://") || url.startsWith("https://")) {
            return PlaylistLink.PendingUrl(url, assumedPlatform = null)
        }

        return PlaylistLink.Unsupported
    }

    fun detectPlatform(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null

        val lower = trimmed.lowercase()
        if (lower.contains("spotify") || lower.contains("spoti.fi")) {
            return if (lower.contains("album")) "Spotify Album"
            else if (lower.contains("track")) "Spotify Track"
            else "Spotify"
        }
        if (lower.contains("youtube") || lower.contains("youtu.be") || lower.contains("y2u.be") || lower.contains("list=")) {
            return "YouTube Music"
        }

        return when (val link = parsePlaylistLink(raw)) {
            is PlaylistLink.YouTube -> "YouTube Music"
            is PlaylistLink.Spotify -> if (link.isTrack) "Spotify Track" else if (link.isAlbum) "Spotify Album" else "Spotify"
            is PlaylistLink.PendingUrl -> link.assumedPlatform
            PlaylistLink.Unsupported -> null
        }
    }

    suspend fun fetchPlaylistFromLink(
        link: PlaylistLink,
        onProgress: (current: Int, total: Int, title: String, artist: String) -> Unit = { _, _, _, _ -> },
    ): LinkImportResult = withContext(Dispatchers.IO) {
        val resolved = resolvePendingLink(link)
        when (resolved) {
            is PlaylistLink.YouTube -> fetchYouTubeLinkPlaylist(resolved.playlistId, onProgress)
            is PlaylistLink.Spotify -> fetchSpotifyLinkPlaylist(resolved.playlistId, resolved.isAlbum, resolved.isTrack, onProgress)
            is PlaylistLink.PendingUrl, PlaylistLink.Unsupported ->
                throw IllegalArgumentException("Couldn't find a valid YouTube or Spotify playlist or album at this link.")
        }
    }

    private suspend fun resolvePendingLink(link: PlaylistLink): PlaylistLink = withContext(Dispatchers.IO) {
        if (link !is PlaylistLink.PendingUrl) return@withContext link

        // Step 1: Check if link URL already directly has an ID
        extractPlaylistLinkFromAny(link.url)?.let { return@withContext it }

        var currentUrl = link.url.trim()
        if (!currentUrl.startsWith("http://") && !currentUrl.startsWith("https://")) {
            currentUrl = "https://$currentUrl"
        }

        val client = okhttp3.OkHttpClient.Builder()
            .followRedirects(true)
            .followSslRedirects(true)
            .build()

        // Desktop UA avoids Spotify redirecting mobile users to app deep links / intents
        val userAgents = listOf(
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/127.0.0.0 Safari/537.36",
            "curl/7.88.1",
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"
        )

        var redirectHops = 0
        while (redirectHops < 8) {
            extractPlaylistLinkFromAny(currentUrl)?.let { return@withContext it }

            var nextUrl: String? = null
            var matched: PlaylistLink? = null

            for (ua in userAgents) {
                try {
                    val request = okhttp3.Request.Builder()
                        .url(currentUrl)
                        .header("User-Agent", ua)
                        .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                        .header("Accept-Language", "en-US,en;q=0.9")
                        .build()

                    client.newCall(request).execute().use { response ->
                        // 1. Check final URL
                        val finalUrl = response.request.url.toString()
                        extractPlaylistLinkFromAny(finalUrl)?.let {
                            matched = it
                            return@use
                        }

                        // 2. Check Location header (from response or priorResponse)
                        val loc = response.header("Location") ?: response.priorResponse?.header("Location")
                        if (!loc.isNullOrBlank()) {
                            extractPlaylistLinkFromAny(loc)?.let {
                                matched = it
                                return@use
                            }
                            if (loc.startsWith("http://") || loc.startsWith("https://")) {
                                nextUrl = loc
                            } else if (loc.startsWith("/")) {
                                nextUrl = response.request.url.resolve(loc)?.toString()
                            }
                        }

                        // 3. Check response body
                        val body = response.body.string()
                        extractPlaylistLinkFromAny(body)?.let {
                            matched = it
                            return@use
                        }
                    }
                } catch (_: Exception) { }

                if (matched != null) return@withContext matched!!
                if (nextUrl != null) break
            }

            if (nextUrl != null && nextUrl != currentUrl) {
                currentUrl = nextUrl!!
                redirectHops++
            } else {
                break
            }
        }

        extractPlaylistLinkFromAny(currentUrl)?.let { return@withContext it }
        throw IllegalArgumentException("Couldn't find a valid YouTube or Spotify playlist or album at this link.")
    }

    private fun extractPlaylistLinkFromAny(raw: String): PlaylistLink? {
        if (raw.isBlank()) return null
        val decoded = try {
            java.net.URLDecoder.decode(raw, "UTF-8")
        } catch (_: Exception) { raw }

        // 1. Spotify playlist
        Regex("""(?:open\.spotify\.com/(?:[a-zA-Z0-9_.-]+/)*playlist/|spotify:(?:[a-zA-Z0-9_.-]+:)?playlist:|spotify://playlist/|/playlist/|playlist=)([a-zA-Z0-9]{15,30})""")
            .find(decoded)?.let {
                return PlaylistLink.Spotify(it.groupValues[1], isAlbum = false, isTrack = false)
            }
        Regex("""(?:playlist[/:]|playlist%3A)([a-zA-Z0-9]{22})""")
            .find(decoded)?.let {
                return PlaylistLink.Spotify(it.groupValues[1], isAlbum = false, isTrack = false)
            }
        Regex("""playlist/([a-zA-Z0-9]+)""")
            .find(decoded)?.let {
                return PlaylistLink.Spotify(it.groupValues[1], isAlbum = false, isTrack = false)
            }

        // 2. Spotify album
        Regex("""(?:open\.spotify\.com/(?:[a-zA-Z0-9_.-]+/)*album/|spotify:(?:[a-zA-Z0-9_.-]+:)?album:|spotify://album/|/album/|album=)([a-zA-Z0-9]{15,30})""")
            .find(decoded)?.let {
                return PlaylistLink.Spotify(it.groupValues[1], isAlbum = true, isTrack = false)
            }
        Regex("""(?:album[/:]|album%3A)([a-zA-Z0-9]{22})""")
            .find(decoded)?.let {
                return PlaylistLink.Spotify(it.groupValues[1], isAlbum = true, isTrack = false)
            }
        Regex("""album/([a-zA-Z0-9]+)""")
            .find(decoded)?.let {
                return PlaylistLink.Spotify(it.groupValues[1], isAlbum = true, isTrack = false)
            }

        // 3. Spotify track
        Regex("""(?:open\.spotify\.com/(?:[a-zA-Z0-9_.-]+/)*track/|spotify:(?:[a-zA-Z0-9_.-]+:)?track:|spotify://track/|/track/|track=)([a-zA-Z0-9]{15,30})""")
            .find(decoded)?.let {
                return PlaylistLink.Spotify(it.groupValues[1], isAlbum = false, isTrack = true)
            }
        Regex("""(?:track[/:]|track%3A)([a-zA-Z0-9]{22})""")
            .find(decoded)?.let {
                return PlaylistLink.Spotify(it.groupValues[1], isAlbum = false, isTrack = true)
            }
        Regex("""track/([a-zA-Z0-9]+)""")
            .find(decoded)?.let {
                return PlaylistLink.Spotify(it.groupValues[1], isAlbum = false, isTrack = true)
            }

        // 4. YouTube playlist
        Regex("""[?&]list=([a-zA-Z0-9_-]+)""").find(decoded)?.let {
            return PlaylistLink.YouTube(it.groupValues[1])
        }

        return null
    }

    private suspend fun fetchYouTubeLinkPlaylist(
        playlistId: String,
        onProgress: (Int, Int, String, String) -> Unit,
    ): LinkImportResult {
        val result = editionHooks.fetchYouTubeLinkPlaylistForImport(playlistId, musicRepository, onProgress)
            ?: throw IllegalArgumentException("YouTube playlist import is not available in this edition.")
        return LinkImportResult(
            name = result.first,
            songs = result.second,
            failedCount = 0,
            sourceLabel = result.third,
        )
    }

    private suspend fun fetchSpotifyLinkPlaylist(
        playlistId: String,
        isAlbum: Boolean = false,
        isTrack: Boolean = false,
        onProgress: (Int, Int, String, String) -> Unit,
    ): LinkImportResult {
        val result = editionHooks.fetchSpotifyLinkPlaylistForImport(playlistId, isAlbum, isTrack, musicRepository, onProgress)
            ?: throw IllegalArgumentException("Spotify playlist import is not available in this edition.")
        val label = if (isTrack) "Spotify Track" else if (isAlbum) "Spotify Album" else "Spotify"
        return LinkImportResult(
            name = result.first,
            songs = result.second,
            failedCount = result.third,
            sourceLabel = label,
        )
    }

    /**
     * Uploads an imported playlist to the logged-in YouTube Music account.
     * Returns the remote playlist ID.
     */
    suspend fun uploadPlaylistToYouTubeMusic(
        name: String,
        songs: List<Song>,
        onProgress: (current: Int, total: Int) -> Unit = { _, _ -> },
    ): Result<String> = editionHooks.uploadPlaylistToYouTubeMusic(name, songs, onProgress)

    suspend fun parseM3u(
        uri: Uri,
        onProgress: (current: Int, total: Int, title: String, artist: String) -> Unit = { _, _, _, _ -> }
    ): Pair<String, List<String>> {
        var playlistName = "Imported Playlist"

        // Try to get the filename as playlist name first
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val nameIndex = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
            if (nameIndex != -1 && cursor.moveToFirst()) {
                playlistName = cursor.getString(nameIndex).removeSuffix(".m3u").removeSuffix(".m3u8")
            }
        }

        val entries = mutableListOf<M3uEntry>()
        context.contentResolver.openInputStream(uri)?.use { inputStream ->
            BufferedReader(InputStreamReader(inputStream)).use { reader ->
                var line: String?
                var lastExtInf: String? = null
                while (reader.readLine().also { line = it } != null) {
                    val trimmedLine = line?.trim() ?: continue
                    if (trimmedLine.isEmpty()) continue
                    if (trimmedLine.startsWith("#EXTINF:")) {
                        lastExtInf = trimmedLine
                        continue
                    }
                    if (trimmedLine.startsWith("#")) continue

                    // Decode URL-encoded chars (%20 etc.) and normalize file:// URIs
                    val rawDecoded = try {
                        java.net.URLDecoder.decode(trimmedLine, "UTF-8")
                    } catch (e: Exception) {
                        trimmedLine
                    }
                    // Strip file:// / file:/// scheme to get a plain filesystem path
                    val decodedLine = when {
                        rawDecoded.startsWith("file:///") -> rawDecoded.removePrefix("file://")
                        rawDecoded.startsWith("file://") -> rawDecoded.removePrefix("file://")
                        else -> rawDecoded
                    }

                    var extTitle = ""
                    var extArtist = ""
                    var extDurationMs = 0L
                    lastExtInf?.let { extInf ->
                        // #EXTINF: <duration> [optional attrs],<display title>
                        // Duration is the first space-separated token after ':'
                        val afterColon = extInf.substringAfter(":", "")
                        val durationStr = afterColon.substringBefore(",", "").trim().split(" ").firstOrNull()?.trimEnd() ?: ""
                        val secs = durationStr.toLongOrNull() ?: 0L
                        extDurationMs = secs * 1000L

                        // Everything after the first comma is the display name
                        val metaPart = extInf.substringAfter(",", "").trim()
                        if (metaPart.isNotBlank()) {
                            // Split only on " - " (with spaces) to avoid breaking hyphenated titles
                            val dashIdx = metaPart.indexOf(" - ")
                            if (dashIdx > 0) {
                                extArtist = metaPart.substring(0, dashIdx).trim()
                                extTitle = metaPart.substring(dashIdx + 3).trim()
                            } else {
                                extTitle = metaPart.trim()
                            }
                        }
                    }
                    entries.add(M3uEntry(decodedLine, extTitle, extArtist, extDurationMs))
                    lastExtInf = null
                }
            }
        }

        // Load a filtered one-shot snapshot so import respects the current library visibility rules.
        val allSongs = musicRepository.getAllSongsOnce()

        // Build lookup maps for fast matching
        val songsByPath = allSongs.associateBy { it.path }
        val songsByFileName = allSongs.groupBy { it.path.substringAfterLast("/").substringBeforeLast(".") }
        val songsByContentUriFileName = allSongs.groupBy { it.contentUriString.substringAfterLast("/") }
        val songsByYoutubeId = allSongs.filter { it.youtubeId != null }.associateBy { it.youtubeId!! }
        val songsByTitleAndArtist = allSongs.groupBy { "${it.title.lowercase().trim()} - ${it.artist.lowercase().trim()}" }
        val songsByTitle = allSongs.groupBy { it.title.lowercase().trim() }

        val totalSongs = entries.size
        val resolvedIds = Array<String?>(totalSongs) { null }
        val entriesNeedingNetwork = mutableListOf<Pair<Int, M3uEntry>>()

        for ((index, entry) in entries.withIndex()) {
            val titleFallback = if (entry.extTitle.isNotBlank()) entry.extTitle else entry.path.substringAfterLast("/").substringBeforeLast(".")
            val artistFallback = if (entry.extArtist.isNotBlank()) entry.extArtist else "Unknown Artist"

            val youtubeId = parseYoutubeId(entry.path)
            if (youtubeId != null) {
                val songId = "youtube_$youtubeId"
                val existingSong = songsByYoutubeId[youtubeId]
                    ?: allSongs.find { it.id == songId || it.contentUriString == "youtube://$youtubeId" }
                if (existingSong != null) {
                    resolvedIds[index] = existingSong.id
                } else {
                    entriesNeedingNetwork.add(index to entry)
                }
                continue
            }

            // 1) Try exact path match
            val songByPath = songsByPath[entry.path]
            if (songByPath != null) {
                resolvedIds[index] = songByPath.id
                continue
            }

            // 2) Try filename match from path column
            val fileName = entry.path.substringAfterLast("/").substringBeforeLast(".")
            val matchedSong = songsByFileName[fileName]?.firstOrNull()
                ?: songsByContentUriFileName[fileName]?.firstOrNull()
            if (matchedSong != null) {
                resolvedIds[index] = matchedSong.id
                continue
            }

            // 3) Try Title & Artist match
            if (entry.extTitle.isNotBlank()) {
                val key = "${entry.extTitle.lowercase().trim()} - ${entry.extArtist.lowercase().trim()}"
                val matchByTitleAndArtist = songsByTitleAndArtist[key]?.firstOrNull()
                if (matchByTitleAndArtist != null) {
                    resolvedIds[index] = matchByTitleAndArtist.id
                    continue
                }

                val matchByTitle = songsByTitle[entry.extTitle.lowercase().trim()]?.firstOrNull()
                if (matchByTitle != null) {
                    resolvedIds[index] = matchByTitle.id
                    continue
                }

                // No local match, needs YouTube lookup
                entriesNeedingNetwork.add(index to entry)
            } else if (entry.path.isNotBlank()) {
                // If it is a local path with no title info and didn't match, fallback to local filename resolution search
                val fileNameSearch = entry.path.substringAfterLast("/").substringBeforeLast(".")
                if (fileNameSearch.isNotBlank()) {
                    entriesNeedingNetwork.add(index to entry)
                }
            }
        }

        val processedCount = java.util.concurrent.atomic.AtomicInteger(totalSongs - entriesNeedingNetwork.size)
        // Send initial progress count from local matching
        onProgress(processedCount.get(), totalSongs, "Resolving local library matches...", "")

        val newSongsToInsert = java.util.concurrent.CopyOnWriteArrayList<Song>()
        val semaphore = Semaphore(5)

        withContext(Dispatchers.IO) {
            val deferreds = entriesNeedingNetwork.map { (index, entry) ->
                async {
                    semaphore.withPermit {
                        val youtubeId = parseYoutubeId(entry.path)
                        val titleFallback = if (entry.extTitle.isNotBlank()) entry.extTitle else entry.path.substringAfterLast("/").substringBeforeLast(".")
                        val artistFallback = if (entry.extArtist.isNotBlank()) entry.extArtist else "Unknown Artist"

                        val song = if (youtubeId != null) {
                            fetchYoutubeSongDetails(
                                youtubeId = youtubeId,
                                fallbackTitle = titleFallback,
                                fallbackArtist = artistFallback,
                                fallbackDuration = entry.extDurationMs
                            )
                        } else {
                            searchAndFetchYoutubeSong(
                                title = titleFallback,
                                artist = artistFallback,
                                fallbackDuration = entry.extDurationMs
                            )
                        }

                        if (song != null) {
                            newSongsToInsert.add(song)
                            resolvedIds[index] = song.id
                        }

                        val current = processedCount.incrementAndGet()
                        onProgress(
                            if (current > totalSongs) totalSongs else current,
                            totalSongs,
                            song?.title ?: titleFallback,
                            song?.artist ?: artistFallback
                        )
                    }
                }
            }
            deferreds.awaitAll()
        }

        if (newSongsToInsert.isNotEmpty()) {
            musicRepository.insertYoutubeSongs(newSongsToInsert.toList())
        }

        val songIds = resolvedIds.filterNotNull()
        return Pair(playlistName, songIds)
    }

    fun generateM3u(playlist: Playlist, songs: List<Song>): String {
        val sb = StringBuilder()
        sb.append("#EXTM3U\n")
        for (song in songs) {
            sb.append("#EXTINF:${song.duration / 1000},${song.artist} - ${song.title}\n")
            sb.append("${getSongExportPath(song)}\n")
        }
        return sb.toString()
    }

    // ---------------------------------------------------------------------------
    // CSV support
    // ---------------------------------------------------------------------------

    private fun escapeCsv(value: String): String {
        return if (value.contains(',') || value.contains('"') || value.contains('\n')) {
            '"' + value.replace("\"", "\"\"") + '"'
        } else value
    }

    fun generateCsv(songs: List<Song>): String {
        val sb = StringBuilder()
        sb.append("Title,Artist,Album,Duration (ms),Path\n")
        for (song in songs) {
            sb.append(escapeCsv(song.title)).append(',')
            sb.append(escapeCsv(song.artist)).append(',')
            sb.append(escapeCsv(song.album)).append(',')
            sb.append(song.duration).append(',')
            sb.append(escapeCsv(getSongExportPath(song))).append('\n')
        }
        return sb.toString()
    }

    suspend fun parseCsv(
        uri: Uri,
        onProgress: (current: Int, total: Int, title: String, artist: String) -> Unit = { _, _, _, _ -> }
    ): Pair<String, List<String>> {
        var playlistName = "Imported Playlist"

        // Derive playlist name from file name
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val nameIndex = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
            if (nameIndex != -1 && cursor.moveToFirst()) {
                playlistName = cursor.getString(nameIndex).removeSuffix(".csv")
            }
        }

        val entries = mutableListOf<CsvEntry>()

        context.contentResolver.openInputStream(uri)?.use { inputStream ->
            BufferedReader(InputStreamReader(inputStream)).use { reader ->
                var isFirstLine = true
                var line: String?
                
                var titleIdx = 0
                var artistIdx = 1
                var albumIdx = 2
                var durationIdx = 3
                var pathIdx = 4

                while (reader.readLine().also { line = it } != null) {
                    val trimmedLine = line?.trim() ?: continue
                    if (trimmedLine.isEmpty()) continue
                    
                    // Parse CSV row
                    val cols = splitCsvRow(trimmedLine)
                    
                    if (isFirstLine) {
                        isFirstLine = false
                        val lowercaseCols = cols.map { it.lowercase().trim() }
                        val t = lowercaseCols.indexOfFirst { it in listOf("title", "track", "track name", "name", "song", "song name", "trackname") }
                        val a = lowercaseCols.indexOfFirst { it in listOf("artist", "artist name", "artists", "artistname") }
                        val al = lowercaseCols.indexOfFirst { it in listOf("album", "album name", "album title", "albumname") }
                        val d = lowercaseCols.indexOfFirst { it in listOf("duration", "duration (ms)", "length", "time", "durationms") }
                        val p = lowercaseCols.indexOfFirst { it in listOf("path", "file", "filepath", "uri", "url", "location") }

                        if (t != -1 || a != -1) {
                            if (t != -1) titleIdx = t
                            if (a != -1) artistIdx = a
                            if (al != -1) albumIdx = al
                            if (d != -1) durationIdx = d
                            if (p != -1) pathIdx = p
                            continue
                        }
                    }
                    
                    val title = cols.getOrNull(titleIdx)?.trim() ?: ""
                    val artist = cols.getOrNull(artistIdx)?.trim() ?: ""
                    val album = cols.getOrNull(albumIdx)?.trim() ?: ""
                    val durationStr = if (durationIdx != -1) cols.getOrNull(durationIdx)?.trim() ?: "" else ""
                    val rawPath = if (pathIdx != -1) cols.getOrNull(pathIdx)?.trim() ?: "" else ""
                    val path = try {
                        java.net.URLDecoder.decode(rawPath, "UTF-8")
                    } catch (e: Exception) {
                        rawPath
                    }

                    if (title.isBlank() && path.isBlank()) continue
                    entries.add(CsvEntry(title, artist, album, durationStr, path))
                }
            }
        }

        val allSongs = musicRepository.getAllSongsOnce()
        val songsByPath = allSongs.associateBy { it.path }
        val songsByTitle = allSongs.groupBy { it.title.lowercase().trim() }
        val songsByFileName = allSongs.groupBy { it.path.substringAfterLast("/").substringBeforeLast(".") }
        val songsByYoutubeId = allSongs.filter { it.youtubeId != null }.associateBy { it.youtubeId!! }
        val songsByTitleAndArtist = allSongs.groupBy { "${it.title.lowercase().trim()} - ${it.artist.lowercase().trim()}" }

        val totalSongs = entries.size
        val resolvedIds = Array<String?>(totalSongs) { null }
        val entriesNeedingNetwork = mutableListOf<Pair<Int, CsvEntry>>()

        for ((index, entry) in entries.withIndex()) {
            val youtubeId = if (entry.path.isNotBlank()) parseYoutubeId(entry.path) else null
            if (youtubeId != null) {
                val songId = "youtube_$youtubeId"
                val existingSong = songsByYoutubeId[youtubeId]
                    ?: allSongs.find { it.id == songId || it.contentUriString == "youtube://$youtubeId" }
                if (existingSong != null) {
                    resolvedIds[index] = existingSong.id
                } else {
                    entriesNeedingNetwork.add(index to entry)
                }
                continue
            }

            // 1) Try exact path match
            if (entry.path.isNotBlank()) {
                val songByPath = songsByPath[entry.path]
                if (songByPath != null) {
                    resolvedIds[index] = songByPath.id
                    continue
                }

                // Try filename match from path column
                val fileName = entry.path.substringAfterLast("/").substringBeforeLast(".")
                val matchedSong = songsByFileName[fileName]?.firstOrNull()
                if (matchedSong != null) {
                    resolvedIds[index] = matchedSong.id
                    continue
                }
            }

            // 2) Try Title & Artist match
            if (entry.title.isNotBlank()) {
                val key = "${entry.title.lowercase().trim()} - ${entry.artist.lowercase().trim()}"
                val matchByTitleAndArtist = songsByTitleAndArtist[key]?.firstOrNull()
                if (matchByTitleAndArtist != null) {
                    resolvedIds[index] = matchByTitleAndArtist.id
                    continue
                }

                val matchByTitle = songsByTitle[entry.title.lowercase().trim()]?.firstOrNull()
                if (matchByTitle != null) {
                    resolvedIds[index] = matchByTitle.id
                    continue
                }

                // No local match, needs YouTube lookup
                entriesNeedingNetwork.add(index to entry)
            } else if (entry.path.isNotBlank()) {
                // Local path with no title info and didn't match, fallback to local filename resolution search
                val fileNameSearch = entry.path.substringAfterLast("/").substringBeforeLast(".")
                if (fileNameSearch.isNotBlank()) {
                    entriesNeedingNetwork.add(index to entry)
                }
            }
        }

        val processedCount = java.util.concurrent.atomic.AtomicInteger(totalSongs - entriesNeedingNetwork.size)
        // Send initial progress count from local matching
        onProgress(processedCount.get(), totalSongs, "Resolving local library matches...", "")

        val newSongsToInsert = java.util.concurrent.CopyOnWriteArrayList<Song>()
        val semaphore = Semaphore(5)

        withContext(Dispatchers.IO) {
            val deferreds = entriesNeedingNetwork.map { (index, entry) ->
                async {
                    semaphore.withPermit {
                        val youtubeId = if (entry.path.isNotBlank()) parseYoutubeId(entry.path) else null
                        val titleFallback = if (entry.title.isNotBlank()) entry.title else entry.path.substringAfterLast("/").substringBeforeLast(".")
                        val artistFallback = if (entry.artist.isNotBlank()) entry.artist else "Unknown Artist"
                        val durationMs = entry.durationStr.toLongOrNull() ?: 0L

                        val song = if (youtubeId != null) {
                            fetchYoutubeSongDetails(
                                youtubeId = youtubeId,
                                fallbackTitle = titleFallback,
                                fallbackArtist = artistFallback,
                                fallbackDuration = durationMs,
                                fallbackAlbum = entry.album.ifBlank { "YouTube Music" }
                            )
                        } else {
                            searchAndFetchYoutubeSong(
                                title = titleFallback,
                                artist = artistFallback,
                                fallbackDuration = durationMs,
                                fallbackAlbum = entry.album.ifBlank { "YouTube Music" }
                            )
                        }

                        if (song != null) {
                            newSongsToInsert.add(song)
                            resolvedIds[index] = song.id
                        }

                        val current = processedCount.incrementAndGet()
                        onProgress(
                            if (current > totalSongs) totalSongs else current,
                            totalSongs,
                            song?.title ?: titleFallback,
                            song?.artist ?: artistFallback
                        )
                    }
                }
            }
            deferreds.awaitAll()
        }

        if (newSongsToInsert.isNotEmpty()) {
            musicRepository.insertYoutubeSongs(newSongsToInsert.toList())
        }

        val songIds = resolvedIds.filterNotNull()
        return Pair(playlistName, songIds)
    }

    /** Minimal CSV row splitter that handles double-quoted fields. */
    private fun splitCsvRow(row: String): List<String> {
        val result = mutableListOf<String>()
        val current = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < row.length) {
            val c = row[i]
            when {
                c == '"' && !inQuotes -> inQuotes = true
                c == '"' && inQuotes && i + 1 < row.length && row[i + 1] == '"' -> {
                    current.append('"'); i++ // escaped quote
                }
                c == '"' && inQuotes -> inQuotes = false
                c == ',' && !inQuotes -> { result.add(current.toString()); current.clear() }
                else -> current.append(c)
            }
            i++
        }
        result.add(current.toString())
        return result
    }
}

private data class M3uEntry(
    val path: String,
    val extTitle: String = "",
    val extArtist: String = "",
    val extDurationMs: Long = 0L
)

private data class CsvEntry(
    val title: String,
    val artist: String,
    val album: String,
    val durationStr: String,
    val path: String
)
