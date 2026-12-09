package com.saurav.pixelmusic.data.stats

import android.content.Context
import android.util.AtomicFile
import com.google.gson.Gson
import com.google.gson.JsonElement
import com.google.gson.reflect.TypeToken
import com.saurav.pixelmusic.data.model.Song
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.Year
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import timber.log.Timber

@Singleton
class PlaybackStatsRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val userPreferencesRepository: com.saurav.pixelmusic.data.preferences.UserPreferencesRepository? = null
) {

    private val gson = Gson()
    private val historyFile = File(context.filesDir, "playback_history.json")
    private val atomicHistoryFile = AtomicFile(historyFile)
    private val fileLock = Any()
    private val eventsType = object : TypeToken<MutableList<PlaybackEvent>>() {}.type
    private val _refreshVersion = MutableStateFlow(0L)
    val refreshFlow: StateFlow<Long> = _refreshVersion.asStateFlow()

    @Volatile
    private var cachedTopLimit: Int = 50
    private val statsPrefScope = kotlinx.coroutines.CoroutineScope(
        kotlinx.coroutines.SupervisorJob() + Dispatchers.IO
    )

    init {
        userPreferencesRepository?.let { repo ->
            statsPrefScope.launch {
                runCatching {
                    repo.topSizeFlow.collect { raw ->
                        cachedTopLimit = raw.toIntOrNull()?.coerceAtLeast(1) ?: 50
                    }
                }
            }
        }
    }

    private val sessionGapThresholdMs = TimeUnit.MINUTES.toMillis(30)

    data class PlaybackEvent(
        val songId: String,
        val timestamp: Long,
        val durationMs: Long,
        val startTimestamp: Long? = null,
        val endTimestamp: Long? = null,
        val title: String? = null,
        val artist: String? = null,
        val thumbnail: String? = null,
        // Rich metadata stored so stats work even if the song is later removed from library
        val genre: String? = null,
        val album: String? = null
    )

    data class PlaybackHistoryEntry(
        val songId: String,
        val timestamp: Long,
        val title: String? = null,
        val artist: String? = null,
        val thumbnail: String? = null
    )

    data class SongPlaybackSummary(
        val songId: String,
        val title: String,
        val artist: String,
        val albumArtUri: String?,
        val totalDurationMs: Long,
        val playCount: Int
    )

    data class ArtistPlaybackSummary(
        val artist: String,
        val totalDurationMs: Long,
        val playCount: Int,
        val uniqueSongs: Int
    )

    data class GenrePlaybackSummary(
        val genre: String,
        val totalDurationMs: Long,
        val playCount: Int,
        val uniqueArtists: Int
    )

    data class AlbumPlaybackSummary(
        val album: String,
        val albumArtUri: String?,
        val totalDurationMs: Long,
        val playCount: Int,
        val uniqueSongs: Int
    )

    data class TimelineEntry(
        val label: String,
        val totalDurationMs: Long,
        val playCount: Int
    )

    data class PlaybackSegment(
        val songId: String,
        val startMillis: Long,
        val endMillis: Long
    ) {
        val durationMs: Long
            get() = (endMillis - startMillis).coerceAtLeast(0L)
    }

    data class PlaybackSpan(
        val startMillis: Long,
        val endMillis: Long
    ) {
        val durationMs: Long
            get() = (endMillis - startMillis).coerceAtLeast(0L)
    }

    data class DayListeningDistribution(
        val bucketSizeMinutes: Int,
        val buckets: List<DailyListeningBucket>,
        val maxBucketDurationMs: Long,
        val days: List<DailyListeningDay>
    )

    data class DailyListeningBucket(
        val startMinute: Int,
        val endMinuteExclusive: Int,
        val totalDurationMs: Long
    )

    data class DailyListeningDay(
        val date: LocalDate,
        val buckets: List<DailyListeningBucket>,
        val totalDurationMs: Long
    )

    data class PlaybackStatsSummary(
        val range: StatsTimeRange,
        val startTimestamp: Long?,
        val endTimestamp: Long,
        val totalDurationMs: Long,
        val totalPlayCount: Int,
        val uniqueSongs: Int,
        val averageDailyDurationMs: Long,
        val songs: List<SongPlaybackSummary> = emptyList(),
        val topSongs: List<SongPlaybackSummary> = emptyList(),
        val topGenres: List<GenrePlaybackSummary> = emptyList(),
        val timeline: List<TimelineEntry>,
        val topArtists: List<ArtistPlaybackSummary>,
        val topAlbums: List<AlbumPlaybackSummary>,
        val activeDays: Int,
        val longestStreakDays: Int,
        val totalSessions: Int,
        val averageSessionDurationMs: Long,
        val longestSessionDurationMs: Long,
        val averageSessionsPerDay: Double,
        val dayListeningDistribution: DayListeningDistribution?,
        val peakTimeline: TimelineEntry?,
        val peakDayLabel: String?,
        val peakDayDurationMs: Long,
        val currentStreakDays: Int = 0,
        val previousPeriodDurationMs: Long? = null,
        val durationDeltaPercent: Int? = null,
        val newTracksCount: Int = 0,
        val repeatPlaysCount: Int = 0
    )

    data class WrappedSummary(
        val year: Int,
        val availableYears: List<Int>,
        val totalDurationMs: Long,
        val totalPlayCount: Int,
        val uniqueSongs: Int,
        val uniqueArtists: Int,
        val activeDays: Int,
        val longestStreakDays: Int,
        val currentStreakDays: Int,
        val longestSessionDurationMs: Long,
        val peakDayLabel: String?,
        val peakMonthLabel: String?,
        val peakMonthDurationMs: Long,
        val topSongs: List<SongPlaybackSummary>,
        val topArtists: List<ArtistPlaybackSummary>,
        val topAlbums: List<AlbumPlaybackSummary>,
        val topGenres: List<GenrePlaybackSummary>,
        val dayListeningDistribution: DayListeningDistribution?,
        val monthlyTrend: List<TimelineEntry>,
        val peakTimeOfDayLabel: String,
        val listeningPersonaTitle: String,
        val listeningPersonaSubtitle: String,
        val repeatRatePercent: Int,
        val listeningAge: Int = 24,
        val topFanBadge: String = "Top 5% Listener",
        val quizArtistOptions: List<String> = emptyList(),
        val manifestJson: String = "{}",
        val totalSessions: Int = 0,
        val peakHourOfDay: Int = 21,
        val hourlyDurationsMs: List<Long> = List(24) { 0L }
    )

    suspend fun recordPlayback(
        songId: String,
        durationMs: Long,
        timestamp: Long = System.currentTimeMillis(),
        title: String? = null,
        artist: String? = null,
        thumbnail: String? = null,
        genre: String? = null,
        album: String? = null
    ) = withContext(Dispatchers.IO) {
        if (songId.isBlank()) return@withContext
        val coercedTimestamp = timestamp.coerceAtLeast(0L)
        val coercedDuration = durationMs.coerceAtLeast(0L)
        val start = (coercedTimestamp - coercedDuration).coerceAtLeast(0L)
        // Sanitize placeholder values — don't store known fallback/unknown strings
        val safeGenre = genre?.trim()?.takeIf { it.isNotEmpty() && !isUnknownGenre(it) }
        val safeAlbum = album?.trim()?.takeIf { it.isNotEmpty() && !isUnknownAlbum(it) }
        val sanitizedEvent = PlaybackEvent(
            songId = songId,
            timestamp = coercedTimestamp,
            durationMs = coercedDuration,
            startTimestamp = start,
            endTimestamp = coercedTimestamp,
            title = title,
            artist = artist,
            thumbnail = thumbnail,
            genre = safeGenre,
            album = safeAlbum
        )
        val writeSucceeded = updateEventsAtomically { events ->
            val cutoff = sanitizedEvent.endMillis() - MAX_HISTORY_AGE_MS
            if (cutoff > 0) {
                events.removeAll { it.endMillis() < cutoff }
            }
            events += sanitizedEvent
            events
        }
        if (writeSucceeded) {
            notifyStatsChanged()
        }
    }

    suspend fun loadSummary(
        range: StatsTimeRange,
        songs: List<Song>,
        nowMillis: Long = System.currentTimeMillis()
    ): PlaybackStatsSummary = withContext(Dispatchers.IO) {
        val zoneId = ZoneId.systemDefault()
        val allEvents = readEvents()
        buildSummaryFromEvents(
            range = range,
            songs = songs,
            nowMillis = nowMillis,
            allEvents = allEvents,
            zoneId = zoneId
        )
    }

    internal fun buildSummaryFromEvents(
        range: StatsTimeRange,
        songs: List<Song>,
        nowMillis: Long,
        allEvents: List<PlaybackEvent>,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): PlaybackStatsSummary {
        val (startBound, endBound) = range.resolveBounds(allEvents, nowMillis, zoneId)
        val filteredEvents = allEvents.mapNotNull { event ->
            val start = event.startMillis()
            val end = event.endMillis()
            val lowerBound = startBound ?: Long.MIN_VALUE
            if (end < lowerBound || start > endBound) {
                return@mapNotNull null
            }

            val clippedStart = max(start, lowerBound)
            val clippedEnd = min(end, endBound)
            val clippedDuration = (clippedEnd - clippedStart).coerceAtLeast(0L)
            if (clippedDuration <= 0L) {
                return@mapNotNull null
            }

            event.copy(
                timestamp = clippedEnd,
                durationMs = clippedDuration,
                startTimestamp = clippedStart,
                endTimestamp = clippedEnd
            )
        }

        val songMap = songs.associateBy { it.id }
        val normalizedEvents = filteredEvents
        val latestEventBySongId = normalizedEvents
            .groupBy { it.songId }
            .mapValues { (_, eventsForSong) -> eventsForSong.maxByOrNull { it.endMillis() } }

        val segmentsBySong = normalizedEvents
            .groupBy { it.songId }
            .mapValues { (_, eventsForSong) -> mergeSongEvents(eventsForSong) }

        val overallSpans = mergeSpans(segmentsBySong.values.flatten().map { PlaybackSpan(it.startMillis, it.endMillis) })

        val effectiveStart = startBound
            ?: overallSpans.minOfOrNull { it.startMillis }
            ?: normalizedEvents.minOfOrNull { it.startMillis() }
            ?: allEvents.minOfOrNull { it.startMillis() }
        val effectiveEnd = overallSpans.maxOfOrNull { it.endMillis } ?: endBound

        val totalDuration = overallSpans.sumOf { it.durationMs }
        val totalPlays = segmentsBySong.values.sumOf { it.size }
        val uniqueSongs = segmentsBySong.keys.size

        val allSongs = segmentsBySong
            .mapNotNull { (songId, segmentsForSong) ->
                val song = songMap[songId]
                val fallbackEvent = latestEventBySongId[songId]
                val title = song?.title?.takeIf { it.isNotBlank() }
                    ?: song?.path?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
                    ?: fallbackEvent?.title?.takeIf { it.isNotBlank() }
                    ?: return@mapNotNull null
                val artist = song?.displayArtist?.takeIf { it.isNotBlank() }
                    ?: fallbackEvent?.artist?.takeIf { it.isNotBlank() }
                    ?: UNKNOWN_ARTIST
                val artUri = song?.albumArtUriString?.takeIf { it.isNotBlank() }
                    ?: fallbackEvent?.thumbnail?.takeIf { it.isNotBlank() }
                SongPlaybackSummary(
                    songId = songId,
                    title = title,
                    artist = artist,
                    albumArtUri = artUri,
                    totalDurationMs = segmentsForSong.sumOf { it.durationMs },
                    playCount = segmentsForSong.size
                )
            }
            .sortedWith(
                compareByDescending<SongPlaybackSummary> { it.totalDurationMs }
                    .thenByDescending { it.playCount }
            )
        val topLimit = cachedTopLimit
        val topSongs = allSongs.take(topLimit)

        val topGenres = segmentsBySong.entries
            .groupBy { (songId, _) ->
                // Use stored event genre as fallback when song is no longer in library
                val genre = songMap[songId]?.genre
                    ?: normalizedEvents.lastOrNull { it.songId == songId }?.genre
                val trimmed = genre?.trim()
                if (trimmed.isNullOrEmpty() || isUnknownGenre(trimmed)) null else trimmed
            }
            .filterKeys { it != null }
            .map { (genre, groupedSongs) ->
                val flattened = groupedSongs.flatMap { it.value }
                val uniqueArtists = groupedSongs
                    .flatMap { (songId, _) ->
                        statsArtistNames(songMap[songId], latestEventBySongId[songId]?.artist)
                    }
                    .distinctBy { it.normalizedArtistKey() }
                    .size
                GenrePlaybackSummary(
                    genre = genre!!,
                    totalDurationMs = flattened.sumOf { it.durationMs },
                    playCount = flattened.size,
                    uniqueArtists = uniqueArtists
                )
            }
            .sortedWith(
                compareByDescending<GenrePlaybackSummary> { it.totalDurationMs }
                    .thenByDescending { it.playCount }
            )
            .take(5)

        var daySpan = 1L
        val averageDailyDuration = if (effectiveStart != null) {
            val startInstant = Instant.ofEpochMilli(effectiveStart)
            val endInstant = Instant.ofEpochMilli(effectiveEnd)
            val startDate = startInstant.atZone(zoneId).toLocalDate()
            val endDate = endInstant.atZone(zoneId).toLocalDate()
            daySpan = max(1L, java.time.temporal.ChronoUnit.DAYS.between(startDate, endDate) + 1)
            if (daySpan > 0) totalDuration / daySpan else totalDuration
        } else {
            totalDuration
        }

        val daySlices = overallSpans.flatMap { sliceSpanByDay(it, zoneId) }
        val eventsByDay = daySlices.groupBy { it.date }
        val activeDays = eventsByDay.size
        val sortedDays = eventsByDay.keys.sorted()
        var longestStreak = 0
        var currentStreak = 0
        var lastDay: java.time.LocalDate? = null
        sortedDays.forEach { day ->
            if (lastDay == null || day == lastDay.plusDays(1)) {
                currentStreak += 1
            } else {
                currentStreak = 1
            }
            if (currentStreak > longestStreak) {
                longestStreak = currentStreak
            }
            lastDay = day
        }

        val sessions = computeListeningSessions(overallSpans)
        val totalSessions = sessions.size
        val totalSessionDuration = sessions.sumOf { it.totalDuration }
        val averageSessionDuration = if (totalSessions > 0) totalSessionDuration / totalSessions else 0L
        val longestSessionDuration = sessions.maxOfOrNull { it.totalDuration } ?: 0L
        val averageSessionsPerDay = if (daySpan > 0) totalSessions.toDouble() / daySpan else 0.0

        val timelineBuckets = createTimelineBuckets(
            range = range,
            zoneId = zoneId,
            now = Instant.ofEpochMilli(endBound),
            spans = overallSpans,
            fallbackStart = effectiveStart ?: endBound
        )
        val timelineEntries = accumulateTimelineEntries(timelineBuckets, overallSpans)

        val topArtists = segmentsBySong.entries
            .flatMap { (songId, segmentsForSong) ->
                statsArtistNames(songMap[songId], latestEventBySongId[songId]?.artist).map { artist ->
                    ArtistSongPlayback(
                        artist = artist,
                        songId = songId,
                        segments = segmentsForSong
                    )
                }
            }
            // Filter out unknown/placeholder artist entries — they clutter the top list
            .filter { it.artist != UNKNOWN_ARTIST && it.artist.normalizedArtistKey() != "unknown artist" }
            .groupBy { it.artist.normalizedArtistKey() }
            .map { (_, artistSongs) ->
                val canonicalName = artistSongs
                    .groupingBy { it.artist }
                    .eachCount()
                    .maxByOrNull { it.value }
                    ?.key
                    ?: artistSongs.first().artist
                val flattened = artistSongs.flatMap { it.segments }
                val uniqueSongCount = artistSongs
                    .map { it.songId }
                    .toSet()
                    .size
                ArtistPlaybackSummary(
                    artist = canonicalName,
                    totalDurationMs = flattened.sumOf { it.durationMs },
                    playCount = flattened.size,
                    uniqueSongs = uniqueSongCount
                )
            }
            .sortedWith(
                compareByDescending<ArtistPlaybackSummary> { it.totalDurationMs }
                    .thenByDescending { it.playCount }
            )
            .take(5)

        val topAlbums = segmentsBySong.entries
            .groupBy { (songId, _) ->
                val song = songMap[songId]
                // Use event-stored album as fallback; filter out known placeholder values
                val rawAlbum = (song?.album?.takeIf { it.isNotBlank() }
                    ?: normalizedEvents.lastOrNull { it.songId == songId }?.album)?.trim()
                if (rawAlbum.isNullOrEmpty() || isUnknownAlbum(rawAlbum)) null else rawAlbum
            }
            .filterKeys { it != null }
            .map { (album, groupedSongs) ->
                val flattened = groupedSongs.flatMap { it.value }
                val uniqueSongCount = groupedSongs.size
                val firstSong = groupedSongs
                    .asSequence()
                    .mapNotNull { songMap[it.key] }
                    .firstOrNull()
                val fallbackThumb = groupedSongs
                    .asSequence()
                    .mapNotNull { latestEventBySongId[it.key]?.thumbnail?.takeIf { t -> t.isNotBlank() } }
                    .firstOrNull()
                AlbumPlaybackSummary(
                    album = album!!,
                    albumArtUri = firstSong?.albumArtUriString ?: fallbackThumb,
                    totalDurationMs = flattened.sumOf { it.durationMs },
                    playCount = flattened.size,
                    uniqueSongs = uniqueSongCount
                )
            }
            .sortedWith(
                compareByDescending<AlbumPlaybackSummary> { it.totalDurationMs }
                    .thenByDescending { it.playCount }
            )
            .take(5)

        val peakTimeline = timelineEntries
            .filter { it.totalDurationMs > 0L }
            .maxByOrNull { it.totalDurationMs }

        val durationsByDayOfWeek = daySlices.groupBy { slice ->
            slice.date.dayOfWeek
        }
        val peakDay = durationsByDayOfWeek.maxByOrNull { entry ->
            entry.value.sumOf { it.durationMs }
        }
        val peakDayLabel = peakDay?.key?.getDisplayName(TextStyle.FULL, Locale.US)
        val peakDayDuration = peakDay?.value?.sumOf { it.durationMs } ?: 0L
        val dayListeningDistribution = computeDayListeningDistribution(
            spans = overallSpans,
            zoneId = zoneId,
            range = range,
            startBound = startBound,
            endBound = endBound
        )

        val todayDate = Instant.ofEpochMilli(nowMillis).atZone(zoneId).toLocalDate()
        var activeStreakDays = 0
        if (eventsByDay.isNotEmpty()) {
            var cursor = if (eventsByDay.containsKey(todayDate)) todayDate else todayDate.minusDays(1)
            while (eventsByDay.containsKey(cursor)) {
                activeStreakDays += 1
                cursor = cursor.minusDays(1)
            }
        }

        val priorStartSet = if (startBound != null) {
            allEvents.asSequence()
                .filter { it.endMillis() < startBound }
                .map { it.songId }
                .toHashSet()
        } else {
            emptySet()
        }
        val newTracksCount = if (startBound != null) {
            segmentsBySong.keys.count { it !in priorStartSet }
        } else {
            uniqueSongs
        }
        val repeatPlaysCount = (totalPlays - uniqueSongs).coerceAtLeast(0)

        val previousBounds = resolvePreviousBounds(range, startBound, endBound, nowMillis, zoneId)
        val previousPeriodDurationMs = previousBounds?.let { (prevStart, prevEnd) ->
            val prevSpans = allEvents.mapNotNull { event ->
                val s = event.startMillis()
                val e = event.endMillis()
                if (e < prevStart || s > prevEnd) null
                else {
                    val cs = max(s, prevStart)
                    val ce = min(e, prevEnd)
                    if (ce > cs) PlaybackSpan(cs, ce) else null
                }
            }
            mergeSpans(prevSpans).sumOf { it.durationMs }
        }
        val durationDeltaPercent = if (previousPeriodDurationMs != null && previousPeriodDurationMs > 0L) {
            (((totalDuration - previousPeriodDurationMs).toDouble() / previousPeriodDurationMs.toDouble()) * 100.0).roundToInt()
        } else {
            null
        }

        return PlaybackStatsSummary(
            range = range,
            startTimestamp = startBound,
            endTimestamp = endBound,
            totalDurationMs = totalDuration,
            totalPlayCount = totalPlays,
            uniqueSongs = uniqueSongs,
            averageDailyDurationMs = averageDailyDuration,
            songs = allSongs,
            topSongs = topSongs,
            timeline = timelineEntries,
            topGenres = topGenres,
            topArtists = topArtists,
            topAlbums = topAlbums,
            activeDays = activeDays,
            longestStreakDays = longestStreak,
            totalSessions = totalSessions,
            averageSessionDurationMs = averageSessionDuration,
            longestSessionDurationMs = longestSessionDuration,
            averageSessionsPerDay = averageSessionsPerDay,
            dayListeningDistribution = dayListeningDistribution,
            peakTimeline = peakTimeline,
            peakDayLabel = peakDayLabel,
            peakDayDurationMs = peakDayDuration,
            currentStreakDays = activeStreakDays,
            previousPeriodDurationMs = previousPeriodDurationMs,
            durationDeltaPercent = durationDeltaPercent,
            newTracksCount = newTracksCount,
            repeatPlaysCount = repeatPlaysCount
        )
    }

    private fun mergeExtraEventsWithLocal(
        localEvents: List<PlaybackEvent>,
        extraEvents: List<PlaybackEvent>
    ): List<PlaybackEvent> {
        if (extraEvents.isEmpty()) return localEvents
        val remainingLocalSkips = HashMap<String, Int>()
        localEvents.forEach { event ->
            val cleanId = event.songId.removePrefix("youtube_").removePrefix("youtube://")
            remainingLocalSkips[cleanId] = (remainingLocalSkips[cleanId] ?: 0) + 1
        }
        val filteredExtras = buildList {
            extraEvents.forEach { extra ->
                val cleanId = extra.songId.removePrefix("youtube_").removePrefix("youtube://")
                val skips = remainingLocalSkips[cleanId] ?: 0
                if (skips > 0) {
                    remainingLocalSkips[cleanId] = skips - 1
                } else {
                    add(extra)
                }
            }
        }
        return if (filteredExtras.isEmpty()) localEvents else localEvents + filteredExtras
    }

    suspend fun getLocalEventCount(): Int = withContext(Dispatchers.IO) {
        readEvents().size
    }

    suspend fun getAvailableWrappedYears(
        extraEvents: List<PlaybackEvent> = emptyList()
    ): List<Int> = withContext(Dispatchers.IO) {
        val zoneId = ZoneId.systemDefault()
        val currentYear = LocalDate.now(zoneId).year
        val yearsFromEvents = mergeExtraEventsWithLocal(readEvents(), extraEvents)
            .map { Instant.ofEpochMilli(it.endMillis()).atZone(zoneId).year }
            .distinct()
            .sortedDescending()
        if (yearsFromEvents.isEmpty()) listOf(currentYear) else yearsFromEvents
    }

    suspend fun loadWrappedSummary(
        year: Int,
        songs: List<Song>,
        extraEvents: List<PlaybackEvent> = emptyList()
    ): WrappedSummary = withContext(Dispatchers.IO) {
        val zoneId = ZoneId.systemDefault()
        val allEvents = mergeExtraEventsWithLocal(readEvents(), extraEvents)
        val availableYears = allEvents
            .map { Instant.ofEpochMilli(it.endMillis()).atZone(zoneId).year }
            .distinct()
            .sortedDescending()
            .ifEmpty { listOf(year) }

        val targetYear = Year.of(year)
        val yearStart = targetYear.atDay(1).atStartOfDay(zoneId).toInstant().toEpochMilli()
        val yearEnd = min(
            targetYear.plusYears(1).atDay(1).atStartOfDay(zoneId).toInstant().toEpochMilli() - 1L,
            System.currentTimeMillis()
        )
        val rawYearEvents = allEvents.mapNotNull { event ->
            val s = event.startMillis()
            val e = event.endMillis()
            if (e < yearStart || s > yearEnd) return@mapNotNull null
            val cs = max(s, yearStart)
            val ce = min(e, yearEnd)
            val cd = (ce - cs).coerceAtLeast(0L)
            if (cd <= 0L) null else event.copy(timestamp = ce, durationMs = cd, startTimestamp = cs, endTimestamp = ce)
        }
        // Apply 30-second valid-listen threshold for Wrapped when qualifying streams exist
        val qualifiedYearEvents = rawYearEvents.filter { it.durationMs >= WRAPPED_MIN_LISTEN_MS }
        val yearEvents = if (qualifiedYearEvents.isNotEmpty()) qualifiedYearEvents else rawYearEvents

        val summary = buildSummaryFromEvents(
            range = StatsTimeRange.YEAR,
            songs = songs,
            nowMillis = yearEnd.coerceAtLeast(yearStart),
            allEvents = yearEvents,
            zoneId = zoneId
        )

        val uniqueArtists = summary.songs
            .flatMap { splitIndividualArtistNames(it.artist) }
            .map { it.normalizedArtistKey() }
            .filter { it.isNotBlank() && it != "unknown artist" }
            .distinct()
            .size
            .coerceAtLeast(summary.topArtists.size)

        val peakMonth = summary.timeline.filter { it.totalDurationMs > 0L }.maxByOrNull { it.totalDurationMs }
        val peakTimeOfDay = computePeakTimeOfDayLabel(summary.dayListeningDistribution)
        val repeatRate = if (summary.totalPlayCount > 0) {
            (((summary.totalPlayCount - summary.uniqueSongs).coerceAtLeast(0).toDouble() / summary.totalPlayCount.toDouble()) * 100.0).roundToInt()
        } else 0
        val (personaTitle, personaSubtitle) = computeListeningPersona(
            summary = summary,
            peakTimeOfDay = peakTimeOfDay,
            repeatRatePercent = repeatRate
        )

        val listeningAge = computeListeningAge(
            uniqueSongs = summary.uniqueSongs,
            repeatRatePercent = repeatRate,
            peakTimeOfDay = peakTimeOfDay
        )
        val topArtistHours = (summary.topArtists.firstOrNull()?.totalDurationMs ?: 0L) / 3600000.0
        val topFanBadge = when {
            topArtistHours >= 40.0 -> "Top 0.1% Fan"
            topArtistHours >= 15.0 -> "Top 0.5% Fan"
            topArtistHours >= 5.0 -> "Top 1% Listener"
            topArtistHours >= 1.5 -> "Top 5% Fan"
            else -> "Rising Listener"
        }
        val hourlyTotals = LongArray(24)
        summary.dayListeningDistribution?.buckets?.forEach { bucket ->
            val hr = (bucket.startMinute / 60).coerceIn(0, 23)
            hourlyTotals[hr] += bucket.totalDurationMs
        }
        val peakHourOfDay = if (hourlyTotals.all { it == 0L }) {
            21
        } else {
            hourlyTotals.indices.maxByOrNull { hourlyTotals[it] } ?: 21
        }
        val quizArtistOptions = buildQuizArtistOptions(summary.topArtists)
        val manifestJson = gson.toJson(
            mapOf(
                "year" to year,
                "minutes" to (summary.totalDurationMs / 60000L),
                "plays" to summary.totalPlayCount,
                "persona" to personaTitle,
                "listeningAge" to listeningAge,
                "topFanBadge" to topFanBadge,
                "slides" to listOf("intro", "counter", "quiz", "top_track", "ranked", "persona", "bento")
            )
        )

        WrappedSummary(
            year = year,
            availableYears = availableYears,
            totalDurationMs = summary.totalDurationMs,
            totalPlayCount = summary.totalPlayCount,
            uniqueSongs = summary.uniqueSongs,
            uniqueArtists = uniqueArtists,
            activeDays = summary.activeDays,
            longestStreakDays = summary.longestStreakDays,
            currentStreakDays = summary.currentStreakDays,
            longestSessionDurationMs = summary.longestSessionDurationMs,
            peakDayLabel = summary.peakDayLabel,
            peakMonthLabel = peakMonth?.label,
            peakMonthDurationMs = peakMonth?.totalDurationMs ?: 0L,
            topSongs = summary.songs.take(10),
            topArtists = summary.topArtists,
            topAlbums = summary.topAlbums,
            topGenres = summary.topGenres,
            dayListeningDistribution = summary.dayListeningDistribution,
            monthlyTrend = summary.timeline,
            peakTimeOfDayLabel = peakTimeOfDay,
            listeningPersonaTitle = personaTitle,
            listeningPersonaSubtitle = personaSubtitle,
            repeatRatePercent = repeatRate,
            listeningAge = listeningAge,
            topFanBadge = topFanBadge,
            quizArtistOptions = quizArtistOptions,
            manifestJson = manifestJson,
            totalSessions = summary.totalSessions,
            peakHourOfDay = peakHourOfDay,
            hourlyDurationsMs = hourlyTotals.toList()
        )
    }

    private fun computePeakTimeOfDayLabel(dist: DayListeningDistribution?): String {
        if (dist == null || dist.buckets.isEmpty()) return "Anytime"
        var morning = 0L   // 05:00 - 11:59
        var afternoon = 0L // 12:00 - 16:59
        var evening = 0L   // 17:00 - 21:59
        var lateNight = 0L // 22:00 - 04:59
        dist.buckets.forEach { bucket ->
            val hour = bucket.startMinute / 60
            when (hour) {
                in 5..11 -> morning += bucket.totalDurationMs
                in 12..16 -> afternoon += bucket.totalDurationMs
                in 17..21 -> evening += bucket.totalDurationMs
                else -> lateNight += bucket.totalDurationMs
            }
        }
        return listOf(
            "Morning" to morning,
            "Afternoon" to afternoon,
            "Evening" to evening,
            "Late Night" to lateNight
        ).maxByOrNull { it.second }?.first ?: "Evening"
    }

    private fun computeListeningAge(
        uniqueSongs: Int,
        repeatRatePercent: Int,
        peakTimeOfDay: String
    ): Int {
        val base = when (peakTimeOfDay) {
            "Late Night" -> 21
            "Morning" -> 29
            "Afternoon" -> 26
            else -> 24
        }
        val explorationOffset = when {
            uniqueSongs >= 150 && repeatRatePercent < 40 -> -3
            repeatRatePercent >= 65 -> 5
            else -> 1
        }
        return (base + explorationOffset).coerceIn(18, 45)
    }

    private fun buildQuizArtistOptions(topArtists: List<ArtistPlaybackSummary>): List<String> {
        val topName = topArtists.firstOrNull()?.artist ?: return emptyList()
        val others = topArtists.drop(1).map { it.artist }.filter { it.isNotBlank() && it != topName }
        val pool = (listOf(topName) + others).distinct().take(4)
        return if (pool.size <= 1) pool else pool.sortedBy { it.hashCode() }
    }

    private fun computeListeningPersona(
        summary: PlaybackStatsSummary,
        peakTimeOfDay: String,
        repeatRatePercent: Int
    ): Pair<String, String> {
        return when {
            summary.totalPlayCount == 0 -> "The Quiet Listener" to "Play a few tracks to unlock your listening persona."
            peakTimeOfDay == "Late Night" && summary.averageSessionDurationMs >= TimeUnit.MINUTES.toMillis(25) ->
                "The Midnight Audiophile" to "You come alive after dark with deep, uninterrupted late-night sessions."
            repeatRatePercent >= 65 ->
                "The Loyal Repeater" to "When a track hits right, you keep it on heavy rotation and know every beat."
            summary.uniqueSongs >= 150 && repeatRatePercent < 40 ->
                "The Sound Explorer" to "Always chasing fresh tracks and discovering new artists across your library."
            summary.longestStreakDays >= 14 ->
                "The Daily Ritualist" to "Music is part of your daily rhythm—you rarely miss a single day."
            peakTimeOfDay == "Morning" ->
                "The Sunrise Starter" to "You set the tone early, powering your mornings with your favorite queue."
            else ->
                "The Balanced Curator" to "A steady mix of comfort classics and fresh discoveries all year long."
        }
    }

    private fun resolvePreviousBounds(
        range: StatsTimeRange,
        startBound: Long?,
        endBound: Long,
        nowMillis: Long,
        zoneId: ZoneId
    ): Pair<Long, Long>? {
        val start = startBound ?: return null
        val nowInstant = Instant.ofEpochMilli(nowMillis)
        return when (range) {
            StatsTimeRange.DAY -> {
                val yesterday = nowInstant.atZone(zoneId).toLocalDate().minusDays(1)
                val prevStart = yesterday.atStartOfDay(zoneId).toInstant().toEpochMilli()
                val elapsedToday = (endBound - start).coerceAtLeast(0L)
                prevStart to (prevStart + elapsedToday)
            }
            StatsTimeRange.WEEK -> {
                val prevStart = Instant.ofEpochMilli(start).atZone(zoneId).toLocalDate().minusWeeks(1)
                    .atStartOfDay(zoneId).toInstant().toEpochMilli()
                val elapsed = (endBound - start).coerceAtLeast(0L)
                prevStart to (prevStart + elapsed)
            }
            StatsTimeRange.MONTH -> {
                val prevMonth = YearMonth.from(nowInstant.atZone(zoneId)).minusMonths(1)
                val prevStart = prevMonth.atDay(1).atStartOfDay(zoneId).toInstant().toEpochMilli()
                val prevEnd = prevMonth.atEndOfMonth().plusDays(1).atStartOfDay(zoneId).toInstant().toEpochMilli() - 1L
                val elapsed = (endBound - start).coerceAtLeast(0L)
                prevStart to min(prevStart + elapsed, prevEnd)
            }
            StatsTimeRange.YEAR -> {
                val prevYear = Year.from(nowInstant.atZone(zoneId)).minusYears(1)
                val prevStart = prevYear.atDay(1).atStartOfDay(zoneId).toInstant().toEpochMilli()
                val elapsed = (endBound - start).coerceAtLeast(0L)
                prevStart to (prevStart + elapsed)
            }
            StatsTimeRange.ALL -> null
        }
    }

    suspend fun exportEventsForBackup(): List<PlaybackEvent> = withContext(Dispatchers.IO) {
        readEvents().map { event -> sanitizeEvent(event) }
    }

    suspend fun loadPlaybackHistory(limit: Int = DEFAULT_PLAYBACK_HISTORY_LIMIT): List<PlaybackHistoryEntry> = withContext(Dispatchers.IO) {
        if (limit <= 0) return@withContext emptyList()
        val safeLimit = limit.coerceAtMost(MAX_PLAYBACK_HISTORY_LIMIT)
        readEvents()
            .asSequence()
            .sortedByDescending { event -> event.timestamp }
            .take(safeLimit)
            .map { event ->
                PlaybackHistoryEntry(
                    songId = event.songId,
                    timestamp = event.timestamp.coerceAtLeast(0L),
                    title = event.title,
                    artist = event.artist,
                    thumbnail = event.thumbnail
                )
            }
            .toList()
    }

    suspend fun loadMostPlayedTracks(limit: Int = DEFAULT_PLAYBACK_HISTORY_LIMIT): List<PlaybackHistoryEntry> = withContext(Dispatchers.IO) {
        if (limit <= 0) return@withContext emptyList()
        val safeLimit = limit.coerceAtMost(MAX_PLAYBACK_HISTORY_LIMIT)
        val events = readEvents()
        if (events.isEmpty()) return@withContext emptyList()
        events
            .groupBy { it.songId }
            .map { (_, group) ->
                val playCount = group.size
                val totalDuration = group.sumOf { it.durationMs }
                val latest = group.maxByOrNull { it.timestamp } ?: group.first()
                Triple(playCount, totalDuration, latest)
            }
            .sortedWith(
                compareByDescending<Triple<Int, Long, PlaybackEvent>> { it.first }
                    .thenByDescending { it.second }
                    .thenByDescending { it.third.timestamp }
            )
            .take(safeLimit)
            .map { (_, _, event) ->
                PlaybackHistoryEntry(
                    songId = event.songId,
                    timestamp = event.timestamp.coerceAtLeast(0L),
                    title = event.title,
                    artist = event.artist,
                    thumbnail = event.thumbnail
                )
            }
    }

    suspend fun importEventsFromBackup(
        events: List<PlaybackEvent>,
        clearExisting: Boolean = true
    ) = withContext(Dispatchers.IO) {
        val writeSucceeded = updateEventsAtomically { existingEvents ->
            val base = if (clearExisting) {
                emptyList()
            } else {
                existingEvents
            }
            val merged = (base + events)
                .map { event -> sanitizeEvent(event) }
                .distinctBy { event ->
                    "${event.songId}:${event.startMillis()}:${event.endMillis()}:${event.durationMs}"
                }
                .sortedBy { event -> event.timestamp }
                .toMutableList()
            merged
        }
        if (writeSucceeded) {
            notifyStatsChanged()
        }
    }

    fun requestRefresh() {
        notifyStatsChanged()
    }

    private fun readEvents(): List<PlaybackEvent> {
        val raw = synchronized(fileLock) { readRawHistoryLocked() }
        return parseEvents(raw)
    }

    private fun readRawHistoryLocked(): String? {
        return runCatching {
            atomicHistoryFile.openRead().bufferedReader(Charsets.UTF_8).use { it.readText() }
        }
            .onFailure { throwable ->
                if (throwable !is FileNotFoundException) {
                    Timber.e(throwable, "Failed reading playback history")
                }
            }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
    }

    private fun parseEvents(raw: String?): MutableList<PlaybackEvent> {
        if (raw.isNullOrBlank()) {
            return mutableListOf()
        }

        return runCatching {
            val element = gson.fromJson(raw, JsonElement::class.java)
            parseElement(element)
        }.getOrElse { throwable ->
            Timber.e(throwable, "Failed parsing playback history")
            mutableListOf()
        }
    }

    private fun parseElement(element: JsonElement?): MutableList<PlaybackEvent> {
        if (element == null || element.isJsonNull) return mutableListOf()
        if (element.isJsonArray) {
            val parsed: MutableList<PlaybackEvent> = gson.fromJson(element, eventsType)
            return parsed.mapTo(mutableListOf()) { sanitizeEvent(it) }
        }
        return mutableListOf()
    }

    private fun sanitizeEvent(event: PlaybackEvent): PlaybackEvent {
        val safeDuration = event.durationMs.coerceAtLeast(0L)
        val safeEnd = (event.endTimestamp ?: event.timestamp).coerceAtLeast(0L)
        val safeStart = when {
            event.startTimestamp != null -> event.startTimestamp.coerceIn(0L, safeEnd)
            safeDuration > 0L -> (safeEnd - safeDuration).coerceAtLeast(0L)
            else -> safeEnd
        }
        val normalizedDuration = (safeEnd - safeStart).coerceAtLeast(0L)
        val finalDuration = when {
            event.startTimestamp == null && safeDuration in 1 until normalizedDuration -> safeDuration
            else -> normalizedDuration
        }
        val finalStart = (safeEnd - finalDuration).coerceAtLeast(0L)
        return event.copy(
            songId = event.songId,
            timestamp = safeEnd,
            durationMs = finalDuration,
            startTimestamp = finalStart,
            endTimestamp = safeEnd
        )
    }

    private fun mergeSongEvents(events: List<PlaybackEvent>): List<PlaybackSegment> {
        if (events.isEmpty()) return emptyList()
        val sorted = events.sortedBy { it.startMillis() }
        val songId = sorted.first().songId
        val segments = mutableListOf<PlaybackSegment>()
        var currentStart = sorted.first().startMillis()
        var currentEnd = sorted.first().endMillis()
        for (index in 1 until sorted.size) {
            val event = sorted[index]
            val start = event.startMillis()
            val end = event.endMillis()
            if (start <= currentEnd + SEGMENT_JOIN_TOLERANCE_MS) {
                currentEnd = max(currentEnd, end)
            } else {
                segments += PlaybackSegment(songId, currentStart, currentEnd)
                currentStart = start
                currentEnd = end
            }
        }
        segments += PlaybackSegment(songId, currentStart, currentEnd)
        return segments
    }

    private fun mergeSpans(spans: List<PlaybackSpan>): List<PlaybackSpan> {
        if (spans.isEmpty()) return emptyList()
        val sorted = spans.sortedBy { it.startMillis }
        val merged = mutableListOf<PlaybackSpan>()
        var currentStart = sorted.first().startMillis
        var currentEnd = sorted.first().endMillis
        for (index in 1 until sorted.size) {
            val span = sorted[index]
            val start = span.startMillis
            val end = span.endMillis
            if (start <= currentEnd + SEGMENT_JOIN_TOLERANCE_MS) {
                currentEnd = max(currentEnd, end)
            } else {
                merged += PlaybackSpan(currentStart, currentEnd)
                currentStart = start
                currentEnd = end
            }
        }
        merged += PlaybackSpan(currentStart, currentEnd)
        return merged
    }

    private data class DaySlice(
        val date: LocalDate,
        val durationMs: Long
    )

    private data class ArtistSongPlayback(
        val artist: String,
        val songId: String,
        val segments: List<PlaybackSegment>
    )

    private val artistSplitRegex = Regex(
        """\s*(?:,|;|•|×|&|/|\bfeat\.?|\bft\.?|\bfeaturing\b|\bwith\b|\bx\b)\s*""",
        RegexOption.IGNORE_CASE
    )

    private fun splitIndividualArtistNames(raw: String): List<String> {
        val cleaned = raw.trim()
            .replace("(", " ")
            .replace(")", " ")
        if (cleaned.isBlank()) return emptyList()
        return artistSplitRegex.split(cleaned)
            .map { it.trim().trim(',', ';', '&', '/', '•', '×', '-') }
            .filter { part ->
                val key = part.normalizedArtistKey()
                part.isNotBlank() &&
                    key != "unknown artist" &&
                    key != "various artists" &&
                    key != "various"
            }
    }

    private fun statsArtistNames(song: Song?, fallbackEventArtist: String? = null): List<String> {
        val rawCandidates = when {
            song == null -> listOfNotNull(fallbackEventArtist)
            song.artists.isNotEmpty() -> song.artists
                .sortedByDescending { it.isPrimary }
                .map { it.name }
            else -> listOfNotNull(
                song.displayArtist.takeIf { it.isNotBlank() } ?: fallbackEventArtist
            )
        }
        val splitArtists = rawCandidates
            .flatMap { splitIndividualArtistNames(it) }
            .distinctBy { it.normalizedArtistKey() }
        return splitArtists.ifEmpty { listOf(UNKNOWN_ARTIST) }
    }

    private fun String.normalizedArtistKey(): String = trim().lowercase(Locale.ROOT)

    private fun sliceSpanByDay(span: PlaybackSpan, zoneId: ZoneId): List<DaySlice> {
        if (span.durationMs <= 0L) return emptyList()
        val slices = mutableListOf<DaySlice>()
        var cursor = span.startMillis
        val end = span.endMillis
        while (cursor < end) {
            val zoned = Instant.ofEpochMilli(cursor).atZone(zoneId)
            val dayStart = zoned.toLocalDate().atStartOfDay(zoneId).toInstant().toEpochMilli()
            val nextDayStart = zoned.toLocalDate().plusDays(1).atStartOfDay(zoneId).toInstant().toEpochMilli()
            val sliceEnd = min(end, nextDayStart)
            val sliceDuration = (sliceEnd - cursor).coerceAtLeast(0L)
            if (sliceDuration > 0L) {
                slices += DaySlice(zoned.toLocalDate(), sliceDuration)
            }
            cursor = sliceEnd
        }
        return slices
    }

    private fun computeDayListeningDistribution(
        spans: List<PlaybackSpan>,
        zoneId: ZoneId,
        range: StatsTimeRange,
        startBound: Long?,
        endBound: Long,
        bucketSizeMinutes: Int = 5
    ): DayListeningDistribution? {
        if (spans.isEmpty()) return null
        val bucketDurationMs = TimeUnit.MINUTES.toMillis(bucketSizeMinutes.toLong())
        val minutesPerDay = TimeUnit.DAYS.toMinutes(1)
        val bucketCount = (minutesPerDay / bucketSizeMinutes).toInt().coerceAtLeast(1)
        val totals = LongArray(bucketCount)
        val totalsByDay = mutableMapOf<LocalDate, LongArray>()
        spans.forEach { span ->
            var cursor = span.startMillis
            val end = span.endMillis
            while (cursor < end) {
                val zoned = Instant.ofEpochMilli(cursor).atZone(zoneId)
                val day = zoned.toLocalDate()
                val dayStart = day.atStartOfDay(zoneId).toInstant().toEpochMilli()
                var bucketIndex = ((cursor - dayStart) / bucketDurationMs).toInt()
                if (bucketIndex >= bucketCount) {
                    bucketIndex = bucketCount - 1
                } else if (bucketIndex < 0) {
                    bucketIndex = 0
                }
                val bucketStart = dayStart + bucketIndex * bucketDurationMs
                val bucketEnd = min(end, bucketStart + bucketDurationMs)
                val contribution = (bucketEnd - cursor).coerceAtLeast(0L)
                if (contribution > 0L) {
                    totals[bucketIndex] += contribution
                    val dayTotals = totalsByDay.getOrPut(day) { LongArray(bucketCount) }
                    dayTotals[bucketIndex] += contribution
                }
                cursor = if (bucketEnd > cursor) bucketEnd else end
            }
        }
        val buckets = buildList {
            for (index in 0 until bucketCount) {
                val durationMs = totals[index]
                if (durationMs > 0L) {
                    add(
                        DailyListeningBucket(
                            startMinute = index * bucketSizeMinutes,
                            endMinuteExclusive = (index + 1) * bucketSizeMinutes,
                            totalDurationMs = durationMs
                        )
                    )
                }
            }
        }
        if (buckets.isEmpty()) return null
        val maxBucketDuration = buckets.maxOf { it.totalDurationMs }.coerceAtLeast(0L)

        val daySequence: List<LocalDate> = when (range) {
            StatsTimeRange.DAY -> {
                val anchor = startBound?.let { Instant.ofEpochMilli(it) }
                    ?: spans.minOfOrNull { Instant.ofEpochMilli(it.startMillis) }
                    ?: Instant.ofEpochMilli(endBound)
                listOf(anchor.atZone(zoneId).toLocalDate())
            }
            StatsTimeRange.WEEK -> {
                val anchor = startBound?.let { Instant.ofEpochMilli(it) }
                    ?: spans.minOfOrNull { Instant.ofEpochMilli(it.startMillis) }
                    ?: Instant.ofEpochMilli(endBound)
                val startDate = anchor.atZone(zoneId).toLocalDate()
                (0 until 7).map { offset -> startDate.plusDays(offset.toLong()) }
            }
            else -> totalsByDay.keys.sorted()
        }

        val days = daySequence.map { date ->
            val bucketTotals = totalsByDay[date]
            val dayBuckets = buildList {
                if (bucketTotals != null) {
                    for (index in 0 until bucketCount) {
                        val duration = bucketTotals[index]
                        if (duration > 0L) {
                            add(
                                DailyListeningBucket(
                                    startMinute = index * bucketSizeMinutes,
                                    endMinuteExclusive = (index + 1) * bucketSizeMinutes,
                                    totalDurationMs = duration
                                )
                            )
                        }
                    }
                }
            }
            val totalDuration = bucketTotals?.sumOf { it } ?: 0L
            DailyListeningDay(
                date = date,
                buckets = dayBuckets,
                totalDurationMs = totalDuration
            )
        }

        return DayListeningDistribution(
            bucketSizeMinutes = bucketSizeMinutes,
            buckets = buckets,
            maxBucketDurationMs = maxBucketDuration,
            days = days
        )
    }

    private data class ListeningSessionAggregate(
        var start: Long,
        var end: Long,
        var totalDuration: Long,
        var playCount: Int
    )

    private fun computeListeningSessions(spans: List<PlaybackSpan>): List<ListeningSessionAggregate> {
        if (spans.isEmpty()) return emptyList()
        val sorted = spans.sortedBy { it.startMillis }
        val sessions = mutableListOf<ListeningSessionAggregate>()

        var current = ListeningSessionAggregate(
            start = sorted.first().startMillis,
            end = sorted.first().endMillis,
            totalDuration = sorted.first().durationMs,
            playCount = 1
        )

        for (index in 1 until sorted.size) {
            val span = sorted[index]
            val spanStart = span.startMillis
            val spanEnd = span.endMillis
            val gap = spanStart - current.end
            if (gap <= sessionGapThresholdMs) {
                current.end = max(current.end, spanEnd)
                current.totalDuration += span.durationMs
                current.playCount += 1
            } else {
                sessions += current
                current = ListeningSessionAggregate(
                    start = spanStart,
                    end = spanEnd,
                    totalDuration = span.durationMs,
                    playCount = 1
                )
            }
        }

        sessions += current
        return sessions
    }

    private fun updateEventsAtomically(
        transform: (MutableList<PlaybackEvent>) -> MutableList<PlaybackEvent>
    ): Boolean {
        repeat(MAX_FILE_UPDATE_RETRIES) {
            val rawSnapshot = synchronized(fileLock) { readRawHistoryLocked() }
            val updatedEvents = transform(parseEvents(rawSnapshot))
            val payload = serializeEvents(updatedEvents)

            val writeSucceeded = synchronized(fileLock) {
                val latestRaw = readRawHistoryLocked()
                if (latestRaw != rawSnapshot) {
                    return@synchronized false
                }
                writePayloadLocked(payload)
            }
            if (writeSucceeded) {
                return true
            }
        }

        val fallbackRawSnapshot = synchronized(fileLock) { readRawHistoryLocked() }
        val payload = serializeEvents(transform(parseEvents(fallbackRawSnapshot)))
        return synchronized(fileLock) {
            writePayloadLocked(payload)
        }
    }

    private fun serializeEvents(events: List<PlaybackEvent>): ByteArray {
        val sanitized = events.map { sanitizeEvent(it) }
        return gson.toJson(sanitized).toByteArray(Charsets.UTF_8)
    }

    private fun writePayloadLocked(payload: ByteArray): Boolean {
        var outputStream: FileOutputStream? = null
        return runCatching {
            val parent = historyFile.parentFile
            if (parent != null && !parent.exists() && !parent.mkdirs()) {
                Timber.w("Unable to ensure playback history directory: ${parent.absolutePath}")
            }
            outputStream = atomicHistoryFile.startWrite()
            outputStream?.write(payload)
            outputStream?.fd?.sync()
            outputStream?.let { atomicHistoryFile.finishWrite(it) }
            outputStream = null
            true
        }.onFailure { throwable ->
            outputStream?.let { stream -> atomicHistoryFile.failWrite(stream) }
            Timber.e(throwable, "Failed to persist playback history")
        }.getOrDefault(false)
    }

    private fun accumulateTimelineEntries(
        buckets: List<TimelineBucket>,
        spans: List<PlaybackSpan>
    ): List<TimelineEntry> {
        if (buckets.isEmpty()) return emptyList()
        val durationByBucket = LongArray(buckets.size)
        val playCountByBucket = DoubleArray(buckets.size)
        spans.forEach { span ->
            val spanStart = span.startMillis
            val spanEnd = span.endMillis
            val spanDuration = span.durationMs
            if (spanDuration <= 0L) return@forEach
            buckets.forEachIndexed { index, bucket ->
                val bucketEndExclusive = if (bucket.inclusiveEnd) bucket.endMillis + 1 else bucket.endMillis
                val overlapStart = max(spanStart, bucket.startMillis)
                val overlapEnd = min(spanEnd, bucketEndExclusive)
                val overlap = (overlapEnd - overlapStart).coerceAtLeast(0L)
                if (overlap > 0) {
                    durationByBucket[index] += overlap
                    playCountByBucket[index] += overlap.toDouble() / spanDuration.toDouble()
                }
            }
        }
        return buckets.mapIndexed { index, bucket ->
            TimelineEntry(
                label = bucket.label,
                totalDurationMs = durationByBucket[index],
                playCount = playCountByBucket[index].roundToInt()
            )
        }
    }

    private fun createTimelineBuckets(
        range: StatsTimeRange,
        zoneId: ZoneId,
        now: Instant,
        spans: List<PlaybackSpan>,
        fallbackStart: Long
    ): List<TimelineBucket> {
        return when (range) {
            StatsTimeRange.DAY -> createDayBuckets(zoneId, now)
            StatsTimeRange.WEEK -> createWeekBuckets(zoneId, now)
            StatsTimeRange.MONTH -> createMonthBuckets(zoneId, now)
            StatsTimeRange.YEAR -> createYearBuckets(zoneId, now)
            StatsTimeRange.ALL -> createAllTimeBuckets(zoneId, spans, fallbackStart, now)
        }
    }

    private fun createDayBuckets(zoneId: ZoneId, now: Instant): List<TimelineBucket> {
        val dayStart = now.atZone(zoneId).toLocalDate().atStartOfDay(zoneId).toInstant()
        val formatter = DateTimeFormatter.ofPattern("ha", Locale.US)
        return (0 until 6).map { index ->
            val bucketStart = dayStart.plus(Duration.ofHours((index * 4).toLong()))
            val bucketEnd = bucketStart.plus(Duration.ofHours(4))
            val label = formatter.format(bucketStart.atZone(zoneId)).lowercase(Locale.US)
            TimelineBucket(
                label = label,
                startMillis = bucketStart.toEpochMilli(),
                endMillis = bucketEnd.toEpochMilli(),
                inclusiveEnd = false
            )
        }
    }

    private fun createWeekBuckets(zoneId: ZoneId, now: Instant): List<TimelineBucket> {
        val startOfWeek = now.atZone(zoneId)
            .toLocalDate()
            .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        return (0 until 7).map { index ->
            val day = startOfWeek.plusDays(index.toLong())
            val start = day.atStartOfDay(zoneId).toInstant()
            val end = day.plusDays(1).atStartOfDay(zoneId).toInstant()
            TimelineBucket(
                label = day.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.US),
                startMillis = start.toEpochMilli(),
                endMillis = end.toEpochMilli(),
                inclusiveEnd = false
            )
        }
    }

    private fun createMonthBuckets(zoneId: ZoneId, now: Instant): List<TimelineBucket> {
        val yearMonth = YearMonth.from(now.atZone(zoneId))
        val daysInMonth = yearMonth.lengthOfMonth()
        val bucketCount = 4
        return buildList {
            repeat(bucketCount) { index ->
                val startDay = index * 7 + 1
                if (startDay > daysInMonth) {
                    return@repeat
                }
                val endDay = if (index == bucketCount - 1) {
                    daysInMonth
                } else {
                    minOf(startDay + 6, daysInMonth)
                }
                val start = yearMonth.atDay(startDay).atStartOfDay(zoneId).toInstant()
                val end = yearMonth.atDay(endDay).plusDays(1).atStartOfDay(zoneId).toInstant()
                add(
                    TimelineBucket(
                        label = "Week ${index + 1}",
                        startMillis = start.toEpochMilli(),
                        endMillis = end.toEpochMilli(),
                        inclusiveEnd = false
                    )
                )
            }
        }
    }

    private fun createYearBuckets(zoneId: ZoneId, now: Instant): List<TimelineBucket> {
        val year = Year.from(now.atZone(zoneId))
        return (1..12).map { monthIndex ->
            val start = year.atMonth(monthIndex).atDay(1).atStartOfDay(zoneId).toInstant()
            val end = year.atMonth(monthIndex).atEndOfMonth().plusDays(1).atStartOfDay(zoneId).toInstant()
            TimelineBucket(
                label = year.atMonth(monthIndex).month.getDisplayName(TextStyle.SHORT, Locale.US),
                startMillis = start.toEpochMilli(),
                endMillis = end.toEpochMilli(),
                inclusiveEnd = false
            )
        }
    }

    private fun createAllTimeBuckets(
        zoneId: ZoneId,
        spans: List<PlaybackSpan>,
        fallbackStart: Long,
        now: Instant
    ): List<TimelineBucket> {
        val allSpans = if (spans.isEmpty()) listOf(PlaybackSpan(fallbackStart, fallbackStart)) else spans
        val minTimestamp = allSpans.minOfOrNull { it.startMillis } ?: fallbackStart
        val maxTimestamp = allSpans.maxOfOrNull { it.endMillis } ?: now.toEpochMilli()
        val startYear = Instant.ofEpochMilli(minTimestamp).atZone(zoneId).year
        val endYear = Instant.ofEpochMilli(maxTimestamp).atZone(zoneId).year
        if (startYear > endYear) return emptyList()
        return (startYear..endYear).map { yearValue ->
            val year = Year.of(yearValue)
            val start = year.atDay(1).atStartOfDay(zoneId).toInstant()
            val end = year.plusYears(1).atDay(1).atStartOfDay(zoneId).toInstant()
            TimelineBucket(
                label = yearValue.toString(),
                startMillis = start.toEpochMilli(),
                endMillis = end.toEpochMilli(),
                inclusiveEnd = false
            )
        }
    }

    private fun StatsTimeRange.resolveBounds(
        events: List<PlaybackEvent>,
        nowMillis: Long,
        zoneId: ZoneId
    ): Pair<Long?, Long> {
        val nowInstant = Instant.ofEpochMilli(nowMillis)
        return when (this) {
            StatsTimeRange.DAY -> {
                val start = nowInstant.atZone(zoneId).toLocalDate().atStartOfDay(zoneId).toInstant().toEpochMilli()
                start to nowMillis
            }
            StatsTimeRange.WEEK -> {
                val start = nowInstant.atZone(zoneId)
                    .toLocalDate()
                    .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                    .atStartOfDay(zoneId)
                    .toInstant()
                    .toEpochMilli()
                start to nowMillis
            }
            StatsTimeRange.MONTH -> {
                val start = YearMonth.from(nowInstant.atZone(zoneId))
                    .atDay(1)
                    .atStartOfDay(zoneId)
                    .toInstant()
                    .toEpochMilli()
                start to nowMillis
            }
            StatsTimeRange.YEAR -> {
                val start = nowInstant.atZone(zoneId)
                    .toLocalDate()
                    .withDayOfYear(1)
                    .atStartOfDay(zoneId)
                    .toInstant()
                    .toEpochMilli()
                start to nowMillis
            }
            StatsTimeRange.ALL -> {
                val start = events.minOfOrNull { it.startMillis() }
                start to nowMillis
            }
        }
    }

    private data class TimelineBucket(
        val label: String,
        val startMillis: Long,
        val endMillis: Long,
        val inclusiveEnd: Boolean
    )

    private fun PlaybackEvent.startMillis(): Long {
        val end = (endTimestamp ?: timestamp).coerceAtLeast(0L)
        val inferredStart = (startTimestamp ?: (end - durationMs)).coerceAtLeast(0L)
        return min(inferredStart, end)
    }

    private fun PlaybackEvent.endMillis(): Long {
        val end = (endTimestamp ?: timestamp).coerceAtLeast(0L)
        val start = startMillis()
        return max(end, start)
    }

    private fun notifyStatsChanged() {
        _refreshVersion.update { current ->
            if (current == Long.MAX_VALUE) {
                1L
            } else {
                current + 1L
            }
        }
    }

    companion object {
        private const val DEFAULT_PLAYBACK_HISTORY_LIMIT = 500
        private const val MAX_PLAYBACK_HISTORY_LIMIT = 5_000
        private const val MAX_FILE_UPDATE_RETRIES = 3
        const val UNKNOWN_ARTIST = "Unknown Artist"
        private val MAX_HISTORY_AGE_MS = TimeUnit.DAYS.toMillis(730) // Keep roughly two years of history
        private const val SEGMENT_JOIN_TOLERANCE_MS = 0L
        private const val WRAPPED_MIN_LISTEN_MS = 30_000L
        /** Genre values that are placeholder/fallback/source labels and should not appear in top-genre stats. */
        val UNKNOWN_GENRE_KEYS: Set<String> = setOf(
            "unknown genre", "unknown", "<unknown>", "youtube music", "youtube",
            "local music", "local", "none", "other", "misc", "default", "n/a"
        )
        /** Album values that are placeholder/fallback/source labels and should not appear in top-album stats. */
        val UNKNOWN_ALBUM_KEYS: Set<String> = setOf(
            "unknown album", "unknown", "<unknown>", "youtube music", "youtube", "local music"
        )

        private fun isUnknownGenre(value: String): Boolean =
            value.trim().lowercase(Locale.US) in UNKNOWN_GENRE_KEYS

        private fun isUnknownAlbum(value: String): Boolean =
            value.trim().lowercase(Locale.US) in UNKNOWN_ALBUM_KEYS
    }
}

enum class StatsTimeRange(val displayName: String) {
    DAY("Today"),
    WEEK("Week to Date"),
    MONTH("Month to Date"),
    YEAR("Year to Date"),
    ALL("All Time")
}
