package com.saurav.pixelmusic.data.database

import androidx.paging.PagingSource
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import androidx.sqlite.db.SimpleSQLiteQuery
import com.saurav.pixelmusic.utils.AudioMeta
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

private val SONG_SEARCH_QUERY_TOKEN_REGEX = Regex("""[\p{L}\p{N}]+""")
private const val EMPTY_SONG_SEARCH_MATCH_QUERY = "pixelmusicemptyquery*"

private fun buildSongTitleSearchMatchQuery(query: String): String {
    val tokens = SONG_SEARCH_QUERY_TOKEN_REGEX
        .findAll(query)
        .map { it.value.trim() }
        .filter { it.isNotEmpty() }
        .take(6)
        .toList()

    if (tokens.isEmpty()) return EMPTY_SONG_SEARCH_MATCH_QUERY

    return tokens.joinToString(separator = " AND ") { "title:${it}*" }
}

private fun buildSongSearchMatchQuery(query: String): String {
    val tokens = SONG_SEARCH_QUERY_TOKEN_REGEX
        .findAll(query)
        .map { it.value.trim() }
        .filter { it.isNotEmpty() }
        .take(6)
        .toList()

    if (tokens.isEmpty()) return EMPTY_SONG_SEARCH_MATCH_QUERY

    return tokens.joinToString(separator = " AND ") { "${it}*" }
}

private const val SONG_DETAIL_PROJECTION = """
    songs.id AS id,
    songs.title AS title,
    songs.artist_name AS artist_name,
    songs.artist_id AS artist_id,
    songs.album_artist AS album_artist,
    songs.album_name AS album_name,
    songs.album_id AS album_id,
    songs.content_uri_string AS content_uri_string,
    songs.album_art_uri_string AS album_art_uri_string,
    songs.duration AS duration,
    songs.genre AS genre,
    songs.file_path AS file_path,
    songs.parent_directory_path AS parent_directory_path,
    songs.is_favorite AS is_favorite,
    COALESCE(song_lyrics.content, songs.lyrics) AS lyrics,
    songs.track_number AS track_number,
    songs.disc_number AS disc_number,
    songs.year AS year,
    songs.date_added AS date_added,
    songs.mime_type AS mime_type,
    songs.bitrate AS bitrate,
    songs.sample_rate AS sample_rate,
    songs.telegram_chat_id AS telegram_chat_id,
    songs.telegram_file_id AS telegram_file_id,
    songs.artists_json AS artists_json,
    songs.source_type AS source_type,
    songs.album_browse_id AS album_browse_id,
    songs.in_library AS in_library
"""

// Projection for list queries: excludes lyrics to prevent CursorWindow overflow (2MB limit)
// when loading large libraries. Lyrics are only needed for the Now Playing screen (getSongById).
private const val SONG_LIST_PROJECTION = """
    id, title, artist_name, artist_id, album_artist, album_name, album_id,
    content_uri_string, album_art_uri_string, duration, genre, file_path,
    parent_directory_path, is_favorite, NULL AS lyrics, track_number, disc_number,
    year, date_added, mime_type, bitrate, sample_rate, telegram_chat_id,
    telegram_file_id, artists_json, source_type, album_browse_id, in_library
"""

// Projection for list queries with table alias: excludes lyrics to prevent CursorWindow overflow
private const val SONG_LIST_TABLE_PROJECTION = """
    songs.id, songs.title, songs.artist_name, songs.artist_id, songs.album_artist, songs.album_name, songs.album_id,
    songs.content_uri_string, songs.album_art_uri_string, songs.duration, songs.genre, songs.file_path,
    songs.parent_directory_path, songs.is_favorite, NULL AS lyrics, songs.track_number, songs.disc_number,
    songs.year, songs.date_added, songs.mime_type, songs.bitrate, songs.sample_rate, songs.telegram_chat_id,
    songs.telegram_file_id, songs.artists_json, songs.source_type, songs.album_browse_id, songs.in_library
"""

data class DeviceCapabilitySongRow(
    val filePath: String,
    val contentUriString: String,
    val mimeType: String?,
    val duration: Long,
    val bitrate: Int?,
    val sampleRate: Int?,
    val sourceType: Int
)

@Dao
interface MusicDao {

    // --- Insert Operations ---
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertSongsIgnoreConflicts(songs: List<SongEntity>): List<Long>

    @Update
    suspend fun updateSongs(songs: List<SongEntity>)

    @Query("UPDATE songs SET file_path = :filePath WHERE id = :songId")
    suspend fun updateSongFilePath(songId: Long, filePath: String)

    @Query("UPDATE songs SET file_path = :filePath, parent_directory_path = :parentPath WHERE id = :songId")
    suspend fun updateSongFilePathAndParent(songId: Long, filePath: String, parentPath: String)

    @Query("UPDATE songs SET album_art_uri_string = :artPath WHERE id = :songId")
    suspend fun updateSongArtwork(songId: Long, artPath: String)

    @Query("UPDATE songs SET genre = :genre WHERE id = :songId")
    suspend fun updateSongGenre(songId: Long, genre: String)

    @Query("SELECT id FROM songs WHERE source_type = :type")
    suspend fun getSongIdsBySourceType(type: Int): List<Long>

    @Transaction
    suspend fun getSongsBySourceType(type: Int): List<SongEntity> {
        val ids = getSongIdsBySourceType(type)
        return getSongsByIdsListSimple(ids)
    }


    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAlbumsIgnoreConflicts(albums: List<AlbumEntity>): List<Long>

    @Update
    suspend fun updateAlbums(albums: List<AlbumEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertArtistsIgnoreConflicts(artists: List<ArtistEntity>): List<Long>

    @Update
    suspend fun updateArtists(artists: List<ArtistEntity>)

    @Query("SELECT * FROM artists WHERE id IN (:artistIds)")
    suspend fun getArtistsByIdsBatchRaw(artistIds: List<Long>): List<ArtistEntity>

    suspend fun getArtistsByIds(artistIds: List<Long>): List<ArtistEntity> {
        if (artistIds.isEmpty()) return emptyList()
        if (artistIds.size <= SONG_BATCH_SIZE) return getArtistsByIdsBatchRaw(artistIds)
        return artistIds.chunked(SONG_BATCH_SIZE).flatMap { chunk ->
            getArtistsByIdsBatchRaw(chunk)
        }
    }

    @Transaction
    suspend fun insertSongs(songs: List<SongEntity>) {
        if (songs.isEmpty()) return
        val insertResults = insertSongsIgnoreConflicts(songs)
        val songsToUpdate = mutableListOf<SongEntity>()
        insertResults.forEachIndexed { index, rowId ->
            if (rowId == -1L) songsToUpdate.add(songs[index])
        }
        if (songsToUpdate.isNotEmpty()) {
            val existingById = songsToUpdate.map { it.id }
                .chunked(500)
                .flatMap { getSongsByIdsListSimple(it) }
                .associateBy { it.id }
            val mergedSongs = songsToUpdate.mapNotNull { incoming ->
                val existing = existingById[incoming.id]
                val merged = if (existing == null || incoming.sourceType != SourceType.YOUTUBE) {
                    incoming
                } else {
                    val keepExistingAlbum = existing.albumName.isNotBlank() &&
                        existing.albumName != "YouTube Music" &&
                        (incoming.albumName.isBlank() || incoming.albumName == "YouTube Music")
                    incoming.copy(
                        albumName = if (keepExistingAlbum) existing.albumName else incoming.albumName,
                        albumId = if (keepExistingAlbum) existing.albumId else incoming.albumId,
                        albumBrowseId = incoming.albumBrowseId ?: existing.albumBrowseId,
                        trackNumber = if (incoming.trackNumber > 0) incoming.trackNumber else existing.trackNumber,
                        year = if (incoming.year > 0) incoming.year else existing.year,
                        dateAdded = if (existing.dateAdded > 0L) existing.dateAdded else incoming.dateAdded,
                        isFavorite = existing.isFavorite || incoming.isFavorite,
                        inLibrary = existing.inLibrary || incoming.inLibrary
                    )
                }
                if (existing != null && merged == existing) null else merged
            }
            if (mergedSongs.isNotEmpty()) {
                updateSongs(mergedSongs)
            }
        }
    }

    @Transaction
    suspend fun insertAlbums(albums: List<AlbumEntity>) {
        if (albums.isEmpty()) return
        val insertResults = insertAlbumsIgnoreConflicts(albums)
        val albumsToUpdate = mutableListOf<AlbumEntity>()
        insertResults.forEachIndexed { index, rowId ->
            if (rowId == -1L) albumsToUpdate.add(albums[index])
        }
        if (albumsToUpdate.isNotEmpty()) {
            val existingById = albumsToUpdate.map { it.id }
                .chunked(500)
                .flatMap { getAlbumsByIds(it) }
                .associateBy { it.id }
            val mergedAlbums = albumsToUpdate.mapNotNull { incoming ->
                val existing = existingById[incoming.id]
                val merged = if (existing == null) {
                    incoming
                } else {
                    incoming.copy(
                        albumArtUriString = incoming.albumArtUriString?.takeIf { it.isNotBlank() } ?: existing.albumArtUriString,
                        dateAdded = if (existing.dateAdded > 0L) existing.dateAdded else incoming.dateAdded,
                        year = if (incoming.year > 0) incoming.year else existing.year,
                        inLibrary = existing.inLibrary || incoming.inLibrary
                    )
                }
                if (existing != null && merged == existing) null else merged
            }
            if (mergedAlbums.isNotEmpty()) {
                updateAlbums(mergedAlbums)
            }
        }
    }

    @Transaction
    suspend fun insertArtists(artists: List<ArtistEntity>) {
        if (artists.isEmpty()) return
        val insertResults = insertArtistsIgnoreConflicts(artists)
        val artistsToUpdate = mutableListOf<ArtistEntity>()
        insertResults.forEachIndexed { index, rowId ->
            if (rowId == -1L) artistsToUpdate.add(artists[index])
        }
        if (artistsToUpdate.isNotEmpty()) {
            val existingById = artistsToUpdate.map { it.id }
                .chunked(500)
                .flatMap { getArtistsByIds(it) }
                .associateBy { it.id }
            val mergedArtists = artistsToUpdate.mapNotNull { incoming ->
                val existing = existingById[incoming.id]
                val merged = if (existing == null) {
                    incoming
                } else {
                    incoming.copy(
                        imageUrl = incoming.imageUrl?.takeIf { it.isNotBlank() } ?: existing.imageUrl,
                        customImageUri = incoming.customImageUri ?: existing.customImageUri,
                        channelId = incoming.channelId?.takeIf { it.isNotBlank() } ?: existing.channelId,
                        inLibrary = existing.inLibrary || incoming.inLibrary
                    )
                }
                if (existing != null && merged == existing) null else merged
            }
            if (mergedArtists.isNotEmpty()) {
                updateArtists(mergedArtists)
            }
        }
    }



    @Transaction
    suspend fun insertMusicData(songs: List<SongEntity>, albums: List<AlbumEntity>, artists: List<ArtistEntity>) {
        insertArtists(artists)
        insertAlbums(albums)
        insertSongs(songs)
    }

    @Transaction
    suspend fun clearAllMusicData() {
        clearAllSongs()
        clearAllAlbums()
        clearAllArtists()
    }

    // --- Clear Operations ---
    @Query("DELETE FROM songs")
    suspend fun clearAllSongs()

    @Query("DELETE FROM albums")
    suspend fun clearAllAlbums()

    @Query("DELETE FROM artists")
    suspend fun clearAllArtists()

    // --- Incremental Sync Operations ---
    @Query("SELECT id FROM songs")
    suspend fun getAllSongIds(): List<Long>

    @Query("SELECT id FROM songs WHERE source_type = 0")
    suspend fun getAllMediaStoreSongIds(): List<Long>

    @Query("DELETE FROM songs WHERE id IN (:songIds)")
    suspend fun deleteSongsByIds(songIds: List<Long>)

    @Query("DELETE FROM song_artist_cross_ref WHERE song_id IN (:songIds)")
    suspend fun deleteCrossRefsBySongIds(songIds: List<Long>)

    @Query("DELETE FROM favorites WHERE songId IN (:songIds)")
    suspend fun deleteFavoritesBySongIds(songIds: List<Long>)

    @Query("DELETE FROM lyrics WHERE songId IN (:songIds)")
    suspend fun deleteLyricsBySongIds(songIds: List<Long>)

    @Query("SELECT id FROM songs WHERE source_type = 7")
    suspend fun getAllYoutubeSongIds(): List<Long>

    @Transaction
    suspend fun deleteSongsAndRelatedData(songIds: List<Long>) {
        if (songIds.isEmpty()) return
        songIds.chunked(CROSS_REF_BATCH_SIZE).forEach { chunk ->
            deleteCrossRefsBySongIds(chunk)
            deleteFavoritesBySongIds(chunk)
            deleteLyricsBySongIds(chunk)
            deleteSongsByIds(chunk)
        }
        deleteOrphanedAlbums()
        deleteOrphanedArtists()
    }

    @Transaction
    suspend fun clearAllYoutubeSongs() {
        val youtubeSongIds = getAllYoutubeSongIds()
        if (youtubeSongIds.isEmpty()) return
        deleteSongsAndRelatedData(youtubeSongIds)
    }

    @Transaction
    suspend fun incrementalSyncMusicData(
        songs: List<SongEntity>,
        albums: List<AlbumEntity>,
        artists: List<ArtistEntity>,
        crossRefs: List<SongArtistCrossRef>,
        deletedSongIds: List<Long>
    ) {
        // Protect cloud songs from deletion during generic media scan
        // Only allow explicit deletions if the list is non-empty.
        // During general refresh, deletedSongIds strictly contains local MediaStore IDs only.
        if (deletedSongIds.isNotEmpty()) {
            deletedSongIds.chunked(CROSS_REF_BATCH_SIZE).forEach { chunk ->
                deleteCrossRefsBySongIds(chunk)
                deleteFavoritesBySongIds(chunk)
                deleteLyricsBySongIds(chunk)
                deleteSongsByIds(chunk)
            }
        }

        // Upsert artists, albums, and songs.
        insertArtists(artists)
        insertAlbums(albums)

        // Insert songs in chunks to allow concurrent reads
        songs.chunked(SONG_BATCH_SIZE).forEach { chunk ->
            insertSongs(chunk)
        }

        // Delete old cross-refs for updated songs and insert new ones
        val updatedSongIds = songs.map { it.id }
        updatedSongIds.chunked(CROSS_REF_BATCH_SIZE).forEach { chunk ->
            deleteCrossRefsBySongIds(chunk)
        }
        crossRefs.chunked(CROSS_REF_BATCH_SIZE).forEach { chunk ->
            insertSongArtistCrossRefs(chunk)
        }

        // Clean up orphaned albums and artists
        deleteOrphanedAlbums()
        deleteOrphanedArtists()
    }

    // --- Directory Helper ---
    @Query("SELECT DISTINCT parent_directory_path FROM songs")
    suspend fun getDistinctParentDirectories(): List<String>

    // --- Song Queries ---
    // Updated getSongs to include Telegram songs (negative IDs) regardless of directory filter
    @Query("""
        SELECT id
        FROM songs
        WHERE (:applyDirectoryFilter = 0 OR id < 0 OR parent_directory_path IN (:allowedParentDirs))
        ORDER BY title ASC
    """)
    fun getSongIdsFlow(
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean
    ): Flow<List<Long>>

    fun getSongs(
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean
    ): Flow<List<SongEntity>> = getSongIdsFlow(
        allowedParentDirs = allowedParentDirs,
        applyDirectoryFilter = applyDirectoryFilter
    ).map { ids ->
        if (ids.isEmpty()) emptyList()
        else {
            val byId = getSongsByIdsListSimple(ids).associateBy { it.id }
            ids.mapNotNull { byId[it] }
        }
    }

    @Query("SELECT " + SONG_LIST_PROJECTION + " FROM songs WHERE id IN (:songIds)")
    suspend fun getSongsByIdsBatchRaw(songIds: List<Long>): List<SongEntity>

    suspend fun getSongsByIdsListSimple(songIds: List<Long>): List<SongEntity> {
        if (songIds.isEmpty()) return emptyList()
        if (songIds.size <= SONG_BATCH_SIZE) return getSongsByIdsBatchRaw(songIds)
        return songIds.chunked(SONG_BATCH_SIZE).flatMap { chunk ->
            getSongsByIdsBatchRaw(chunk)
        }
    }

    @Query("SELECT content_uri_string FROM songs WHERE id IN (:songIds) AND content_uri_string LIKE 'youtube://%'")
    suspend fun getYoutubeContentUrisByIdsRaw(songIds: List<Long>): List<String>

    suspend fun getYoutubeContentUrisByIds(songIds: List<Long>): List<String> {
        if (songIds.isEmpty()) return emptyList()
        if (songIds.size <= SONG_BATCH_SIZE) return getYoutubeContentUrisByIdsRaw(songIds)
        return songIds.chunked(SONG_BATCH_SIZE).flatMap { chunk ->
            getYoutubeContentUrisByIdsRaw(chunk)
        }
    }

    /**
     * Resolves the unified-table song id for a given content URI. Used when the
     * currently-playing song was loaded from a non-unified source (e.g. raw Telegram
     * repository Songs whose ids are "chatId_messageId" strings) and we need the
     * matching negative-Long id to position the song inside the library list.
     */
    @Query("SELECT id FROM songs WHERE content_uri_string = :contentUri LIMIT 1")
    suspend fun getSongIdByContentUri(contentUri: String): Long?

    @Query(
        "SELECT " + SONG_DETAIL_PROJECTION + """
        FROM songs
        LEFT JOIN lyrics AS song_lyrics ON song_lyrics.songId = songs.id
        WHERE songs.id = :songId
        """
    )
    fun getSongById(songId: Long): Flow<SongEntity?>

    @Query(
        "SELECT " + SONG_DETAIL_PROJECTION + """
        FROM songs
        LEFT JOIN lyrics AS song_lyrics ON song_lyrics.songId = songs.id
        WHERE songs.id = :songId
        """
    )
    suspend fun getSongByIdOnce(songId: Long): SongEntity?

    @Query(
        "SELECT " + SONG_DETAIL_PROJECTION + """
        FROM songs
        LEFT JOIN lyrics AS song_lyrics ON song_lyrics.songId = songs.id
        WHERE songs.file_path = :path
        LIMIT 1
        """
    )
    suspend fun getSongByPath(path: String): SongEntity?

    @Query("""
        SELECT id
        FROM songs
        WHERE id IN (:songIds)
        AND (:applyDirectoryFilter = 0 OR id < 0 OR parent_directory_path IN (:allowedParentDirs))
    """)
    fun getMatchingSongIdsFlow(
        songIds: List<Long>,
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean
    ): Flow<List<Long>>

    fun getSongsByIds(
        songIds: List<Long>,
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean
    ): Flow<List<SongEntity>> {
        if (songIds.isEmpty()) return flowOf(emptyList())
        if (songIds.size <= SONG_BATCH_SIZE) {
            return getMatchingSongIdsFlow(songIds, allowedParentDirs, applyDirectoryFilter)
                .map { ids -> getSongsByIdsListSimple(ids) }
        }
        val chunkFlows = songIds.chunked(SONG_BATCH_SIZE).map { chunk ->
            getMatchingSongIdsFlow(chunk, allowedParentDirs, applyDirectoryFilter)
        }
        return combine(chunkFlows) { arrays ->
            arrays.flatMap { it }
        }.map { ids -> getSongsByIdsListSimple(ids) }
    }

    @Query("SELECT id FROM songs WHERE album_id = :albumId ORDER BY disc_number ASC, track_number ASC")
    fun getSongIdsByAlbumIdFlow(albumId: Long): Flow<List<Long>>

    fun getSongsByAlbumId(albumId: Long): Flow<List<SongEntity>> =
        getSongIdsByAlbumIdFlow(albumId).map { ids ->
            if (ids.isEmpty()) emptyList()
            else {
                val byId = getSongsByIdsListSimple(ids).associateBy { it.id }
                ids.mapNotNull { byId[it] }
            }
        }

    @Query("SELECT id FROM songs WHERE artist_id = :artistId ORDER BY title ASC")
    fun getSongIdsByArtistIdFlow(artistId: Long): Flow<List<Long>>

    fun getSongsByArtistId(artistId: Long): Flow<List<SongEntity>> =
        getSongIdsByArtistIdFlow(artistId).map { ids ->
            if (ids.isEmpty()) emptyList()
            else {
                val byId = getSongsByIdsListSimple(ids).associateBy { it.id }
                ids.mapNotNull { byId[it] }
            }
        }

    @Query("""
        SELECT """ + SONG_LIST_TABLE_PROJECTION + """
        FROM songs
        INNER JOIN songs_fts ON songs_fts.rowid = songs.id
        WHERE (:applyDirectoryFilter = 0 OR songs.id < 0 OR songs.parent_directory_path IN (:allowedParentDirs))
        AND (
            songs.source_type = 0
            OR songs.is_favorite = 1
            OR (songs.file_path IS NOT NULL AND songs.file_path != '')
            OR CAST(songs.id AS TEXT) IN (SELECT song_id FROM playlist_songs)
            OR songs.content_uri_string IN (SELECT REPLACE(song_id, 'youtube_', 'youtube://') FROM playlist_songs)
            OR CAST(songs.id AS TEXT) IN (SELECT song_id FROM song_engagements WHERE play_count > 0)
            OR songs.content_uri_string IN (SELECT REPLACE(song_id, 'youtube_', 'youtube://') FROM song_engagements WHERE play_count > 0)
            OR (
                songs.artist_id IN (SELECT id FROM artists WHERE channel_id IS NOT NULL AND channel_id != '')
                AND songs.id NOT IN (SELECT related_song_id FROM related_song_map)
            )
        )
        AND songs_fts MATCH :matchQuery
        ORDER BY songs.title ASC
        LIMIT 500
    """)
    fun searchSongsMatch(
        matchQuery: String,
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean
    ): Flow<List<SongEntity>>

    @Query("""
        SELECT """ + SONG_LIST_PROJECTION + """
        FROM songs
        WHERE (:applyDirectoryFilter = 0 OR id < 0 OR parent_directory_path IN (:allowedParentDirs))
        AND (
            source_type = 0
            OR is_favorite = 1
            OR (file_path IS NOT NULL AND file_path != '')
            OR CAST(id AS TEXT) IN (SELECT song_id FROM playlist_songs)
            OR content_uri_string IN (SELECT REPLACE(song_id, 'youtube_', 'youtube://') FROM playlist_songs)
            OR CAST(id AS TEXT) IN (SELECT song_id FROM song_engagements WHERE play_count > 0)
            OR content_uri_string IN (SELECT REPLACE(song_id, 'youtube_', 'youtube://') FROM song_engagements WHERE play_count > 0)
            OR (
                artist_id IN (SELECT id FROM artists WHERE channel_id IS NOT NULL AND channel_id != '')
                AND id NOT IN (SELECT related_song_id FROM related_song_map)
            )
        )
        AND (title LIKE '%' || :query || '%' OR artist_name LIKE '%' || :query || '%')
        ORDER BY title ASC
        LIMIT 500
    """)
    fun searchSongsLike(
        query: String,
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean
    ): Flow<List<SongEntity>>

    fun searchSongs(
        query: String,
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean
    ): Flow<List<SongEntity>> {
        val ftsFlow = searchSongsMatch(
            matchQuery = buildSongSearchMatchQuery(query),
            allowedParentDirs = allowedParentDirs,
            applyDirectoryFilter = applyDirectoryFilter
        )
        val likeFlow = searchSongsLike(
            query = query.trim(),
            allowedParentDirs = allowedParentDirs,
            applyDirectoryFilter = applyDirectoryFilter
        )
        return ftsFlow.combine(likeFlow) { ftsResults, likeResults ->
            val seen = LinkedHashMap<Long, SongEntity>(ftsResults.size + likeResults.size)
            ftsResults.forEach { seen.putIfAbsent(it.id, it) }
            likeResults.forEach { seen.putIfAbsent(it.id, it) }
            seen.values.toList()
        }
    }

    @Query("SELECT COUNT(*) FROM songs")
    fun getSongCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM songs WHERE source_type != 0")
    fun getCloudSongCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM songs")
    suspend fun getSongCountOnce(): Int

    @Query("""
        SELECT
            file_path AS filePath,
            content_uri_string AS contentUriString,
            mime_type AS mimeType,
            duration,
            bitrate,
            sample_rate AS sampleRate,
            source_type AS sourceType
        FROM songs
    """)
    suspend fun getDeviceCapabilitySongRows(): List<DeviceCapabilitySongRow>

    /**
     * Returns random songs for efficient shuffle without loading all songs into memory.
     * Uses SQLite RANDOM() for true randomness.
     */
    @Query("""
        SELECT """ + SONG_LIST_PROJECTION + """
        FROM songs
        WHERE (:applyDirectoryFilter = 0 OR id < 0 OR parent_directory_path IN (:allowedParentDirs))
        ORDER BY RANDOM()
        LIMIT :limit
    """)
    suspend fun getRandomSongs(
        limit: Int,
        allowedParentDirs: List<String> = emptyList(),
        applyDirectoryFilter: Boolean = false
    ): List<SongEntity>

    @Query("""
        SELECT """ + SONG_LIST_PROJECTION + """
        FROM songs
        WHERE (:applyDirectoryFilter = 0 OR id < 0 OR parent_directory_path IN (:allowedParentDirs))
        ORDER BY title COLLATE NOCASE ASC, artist_name COLLATE NOCASE ASC, id ASC
        LIMIT 1
    """)
    suspend fun getFirstPlayableSong(
        allowedParentDirs: List<String> = emptyList(),
        applyDirectoryFilter: Boolean = false
    ): SongEntity?

    @Query("""
        SELECT id
        FROM songs
        WHERE (:applyDirectoryFilter = 0 OR id < 0 OR parent_directory_path IN (:allowedParentDirs))
    """)
    fun getAllSongIdsFilteredFlow(
        allowedParentDirs: List<String> = emptyList(),
        applyDirectoryFilter: Boolean = false
    ): Flow<List<Long>>

    fun getAllSongs(
        allowedParentDirs: List<String> = emptyList(),
        applyDirectoryFilter: Boolean = false
    ): Flow<List<SongEntity>> = getAllSongIdsFilteredFlow(
        allowedParentDirs = allowedParentDirs,
        applyDirectoryFilter = applyDirectoryFilter
    ).map { ids ->
        if (ids.isEmpty()) emptyList()
        else {
            val byId = getSongsByIdsListSimple(ids).associateBy { it.id }
            ids.mapNotNull { byId[it] }
        }
    }

    @Query("""
        SELECT id
        FROM songs
        WHERE id IN (
            SELECT MIN(id)
            FROM songs
            WHERE album_art_uri_string IS NOT NULL
            AND album_art_uri_string != ''
            AND (:applyDirectoryFilter = 0 OR id < 0 OR parent_directory_path IN (:allowedParentDirs))
            GROUP BY album_art_uri_string
        )
        ORDER BY title COLLATE NOCASE ASC, artist_name COLLATE NOCASE ASC, id ASC
    """)
    fun getDistinctAlbumArtSongIdsFlow(
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean
    ): Flow<List<Long>>

    fun getDistinctAlbumArtSongs(
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean
    ): Flow<List<SongEntity>> = getDistinctAlbumArtSongIdsFlow(
        allowedParentDirs = allowedParentDirs,
        applyDirectoryFilter = applyDirectoryFilter
    ).map { ids ->
        if (ids.isEmpty()) emptyList()
        else {
            val byId = getSongsByIdsListSimple(ids).associateBy { it.id }
            ids.mapNotNull { byId[it] }
        }
    }

    @Query("""
        SELECT """ + SONG_LIST_PROJECTION + """
        FROM songs
        WHERE (:applyDirectoryFilter = 0 OR id < 0 OR parent_directory_path IN (:allowedParentDirs))
        ORDER BY date_added DESC, id DESC
        LIMIT :limit
    """)
    fun getHomeMixPreviewSongs(
        limit: Int,
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean
    ): Flow<List<SongEntity>>

    @Query("""
        SELECT id, parent_directory_path, title, album_art_uri_string, date_added FROM songs
        WHERE (:applyDirectoryFilter = 0 OR id < 0 OR parent_directory_path IN (:allowedParentDirs))
        AND (
            :filterMode = 0
            OR (
                :filterMode = 1
                AND (source_type = 0 OR (file_path IS NOT NULL AND file_path != ''))
            )
            OR (
                :filterMode = 2
                AND source_type != 0
            )
            OR (
                :filterMode = 3
                AND (file_path IS NOT NULL AND file_path != '')
            )
        )
        ORDER BY parent_directory_path ASC, title ASC
    """)
    fun getFolderSongs(
        allowedParentDirs: List<String> = emptyList(),
        applyDirectoryFilter: Boolean = false,
        filterMode: Int
    ): Flow<List<FolderSongRow>>

    @Query("""
        SELECT id FROM songs
        WHERE (:applyDirectoryFilter = 0 OR parent_directory_path IN (:allowedParentDirs))
        AND (
            :filterMode = 0
            OR (
                :filterMode = 1
                AND (source_type = 0 OR (file_path IS NOT NULL AND file_path != ''))
            )
            OR (
                :filterMode = 2
                AND source_type != 0
            )
            OR (
                :filterMode = 3
                AND (file_path IS NOT NULL AND file_path != '')
            )
        )
        ORDER BY
            CASE WHEN :sortOrder = 'song_default_order' THEN track_number END ASC,
            CASE WHEN :sortOrder = 'song_title_az' THEN title END COLLATE NOCASE ASC,
            CASE WHEN :sortOrder = 'song_title_za' THEN title END COLLATE NOCASE DESC,
            CASE WHEN :sortOrder = 'song_artist' THEN artist_name END COLLATE NOCASE ASC,
            CASE WHEN :sortOrder = 'song_artist_desc' THEN artist_name END COLLATE NOCASE DESC,
            CASE WHEN :sortOrder = 'song_album' THEN album_name END COLLATE NOCASE ASC,
            CASE WHEN :sortOrder = 'song_album_desc' THEN album_name END COLLATE NOCASE DESC,
            CASE WHEN :sortOrder = 'song_date_added' THEN date_added END DESC,
            CASE WHEN :sortOrder = 'song_date_added_asc' THEN date_added END ASC,
            CASE WHEN :sortOrder = 'song_duration' THEN duration END DESC,
            CASE WHEN :sortOrder = 'song_duration_asc' THEN duration END ASC,
            title COLLATE NOCASE ASC,
            id ASC
    """)
    suspend fun getSongIdsSorted(
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean,
        sortOrder: String,
        filterMode: Int
    ): List<Long>

    @Query("""
        SELECT songs.id FROM songs
        INNER JOIN favorites ON songs.id = favorites.songId AND favorites.isFavorite = 1
        WHERE (:applyDirectoryFilter = 0 OR songs.parent_directory_path IN (:allowedParentDirs))
        AND (
            :filterMode = 0
            OR (
                :filterMode = 1
                AND (songs.source_type = 0 OR (songs.file_path IS NOT NULL AND songs.file_path != ''))
            )
            OR (
                :filterMode = 2
                AND songs.source_type != 0
            )
            OR (
                :filterMode = 3
                AND (songs.file_path IS NOT NULL AND songs.file_path != '')
            )
        )
        ORDER BY
            CASE WHEN :sortOrder = 'liked_title_az' THEN songs.title END COLLATE NOCASE ASC,
            CASE WHEN :sortOrder = 'liked_title_za' THEN songs.title END COLLATE NOCASE DESC,
            CASE WHEN :sortOrder = 'liked_artist' THEN songs.artist_name END COLLATE NOCASE ASC,
            CASE WHEN :sortOrder = 'liked_artist_desc' THEN songs.artist_name END COLLATE NOCASE DESC,
            CASE WHEN :sortOrder = 'liked_album' THEN songs.album_name END COLLATE NOCASE ASC,
            CASE WHEN :sortOrder = 'liked_album_desc' THEN songs.album_name END COLLATE NOCASE DESC,
            CASE WHEN :sortOrder = 'liked_date_liked' THEN favorites.timestamp END DESC,
            CASE WHEN :sortOrder = 'liked_date_liked_asc' THEN favorites.timestamp END ASC,
            songs.title COLLATE NOCASE ASC,
            songs.id ASC
    """)
    suspend fun getFavoriteSongIdsSorted(
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean,
        sortOrder: String,
        filterMode: Int
    ): List<Long>

    // --- Paginated Queries for Large Libraries ---
    /**
     * Returns a PagingSource for songs, enabling efficient pagination for large libraries.
     * Room auto-generates the PagingSource implementation.
     */
    @Query("""
        SELECT """ + SONG_LIST_PROJECTION + """
        FROM songs
        WHERE (:applyDirectoryFilter = 0 OR id < 0 OR parent_directory_path IN (:allowedParentDirs))
        AND (
            (
                :filterMode = 2
                AND source_type != 0
                AND (
                    in_library = 1
                    OR id IN (SELECT songId FROM favorites WHERE isFavorite = 1)
                )
            )
            OR (
                :filterMode != 2
                AND (
                    source_type = 0
                    OR in_library = 1
                    OR id IN (SELECT songId FROM favorites WHERE isFavorite = 1)
                    OR (file_path IS NOT NULL AND file_path != '')
                )
                AND (
                    :filterMode = 0
                    OR (
                        :filterMode = 1
                        AND (source_type = 0 OR (file_path IS NOT NULL AND file_path != ''))
                    )
                    OR (
                        :filterMode = 3
                        AND (file_path IS NOT NULL AND file_path != '')
                    )
                )
            )
        )
        ORDER BY
            CASE WHEN :sortOrder = 'song_default_order' THEN track_number END ASC,
            CASE WHEN :sortOrder = 'song_title_az' THEN title END COLLATE NOCASE ASC,
            CASE WHEN :sortOrder = 'song_title_za' THEN title END COLLATE NOCASE DESC,
            CASE WHEN :sortOrder = 'song_artist' THEN artist_name END COLLATE NOCASE ASC,
            CASE WHEN :sortOrder = 'song_artist_desc' THEN artist_name END COLLATE NOCASE DESC,
            CASE WHEN :sortOrder = 'song_album' THEN album_name END COLLATE NOCASE ASC,
            CASE WHEN :sortOrder = 'song_album_desc' THEN album_name END COLLATE NOCASE DESC,
            CASE WHEN :sortOrder = 'song_date_added' THEN date_added END DESC,
            CASE WHEN :sortOrder = 'song_date_added_asc' THEN date_added END ASC,
            CASE WHEN :sortOrder = 'song_duration' THEN duration END DESC,
            CASE WHEN :sortOrder = 'song_duration_asc' THEN duration END ASC,

            -- Secondary sort falls back to title for consistency (case-insensitive)
            title COLLATE NOCASE ASC,
            id ASC
    """)
    fun getSongsPaginated(
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean,
        sortOrder: String,
        filterMode: Int
    ): PagingSource<Int, SongEntity>

    @Query("""
        SELECT """ + SONG_LIST_PROJECTION + """
        FROM songs
        WHERE (:applyDirectoryFilter = 0 OR id < 0 OR parent_directory_path IN (:allowedParentDirs))
        AND (
            (
                :filterMode = 2
                AND source_type != 0
                AND (
                    in_library = 1
                    OR id IN (SELECT songId FROM favorites WHERE isFavorite = 1)
                )
            )
            OR (
                :filterMode != 2
                AND (
                    source_type = 0
                    OR in_library = 1
                    OR id IN (SELECT songId FROM favorites WHERE isFavorite = 1)
                    OR (file_path IS NOT NULL AND file_path != '')
                )
                AND (
                    :filterMode = 0
                    OR (
                        :filterMode = 1
                        AND (source_type = 0 OR (file_path IS NOT NULL AND file_path != ''))
                    )
                    OR (
                        :filterMode = 3
                        AND (file_path IS NOT NULL AND file_path != '')
                    )
                )
            )
        )
        ORDER BY
            CASE WHEN :sortOrder = 'song_default_order' THEN track_number END ASC,
            CASE WHEN :sortOrder = 'song_title_az' THEN title END COLLATE NOCASE ASC,
            CASE WHEN :sortOrder = 'song_title_za' THEN title END COLLATE NOCASE DESC,
            CASE WHEN :sortOrder = 'song_artist' THEN artist_name END COLLATE NOCASE ASC,
            CASE WHEN :sortOrder = 'song_artist_desc' THEN artist_name END COLLATE NOCASE DESC,
            CASE WHEN :sortOrder = 'song_album' THEN album_name END COLLATE NOCASE ASC,
            CASE WHEN :sortOrder = 'song_album_desc' THEN album_name END COLLATE NOCASE DESC,
            CASE WHEN :sortOrder = 'song_date_added' THEN date_added END DESC,
            CASE WHEN :sortOrder = 'song_date_added_asc' THEN date_added END ASC,
            CASE WHEN :sortOrder = 'song_duration' THEN duration END DESC,
            CASE WHEN :sortOrder = 'song_duration_asc' THEN duration END ASC,
            title COLLATE NOCASE ASC,
            id ASC
        LIMIT :limit OFFSET :offset
    """)
    suspend fun getSongsPage(
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean,
        sortOrder: String,
        filterMode: Int,
        limit: Int,
        offset: Int
    ): List<SongEntity>

    // --- Paginated Favorites Queries ---
    /**
     * Returns a PagingSource for favorite songs, enabling efficient pagination.
     * Joins songs with favorites table and supports multi-sort.
     */
    @Query("""
        SELECT """ + SONG_LIST_TABLE_PROJECTION + """
        FROM songs
        INNER JOIN favorites ON songs.id = favorites.songId AND favorites.isFavorite = 1
        WHERE (:applyDirectoryFilter = 0 OR songs.id < 0 OR songs.parent_directory_path IN (:allowedParentDirs))
        AND (
            :filterMode = 0
            OR (
                :filterMode = 1
                AND (songs.source_type = 0 OR (songs.file_path IS NOT NULL AND songs.file_path != ''))
            )
            OR (
                :filterMode = 2
                AND songs.source_type != 0
            )
            OR (
                :filterMode = 3
                AND (songs.file_path IS NOT NULL AND songs.file_path != '')
            )
        )
        ORDER BY
            CASE WHEN :sortOrder = 'liked_title_az' THEN songs.title END COLLATE NOCASE ASC,
            CASE WHEN :sortOrder = 'liked_title_za' THEN songs.title END COLLATE NOCASE DESC,
            CASE WHEN :sortOrder = 'liked_artist' THEN songs.artist_name END COLLATE NOCASE ASC,
            CASE WHEN :sortOrder = 'liked_artist_desc' THEN songs.artist_name END COLLATE NOCASE DESC,
            CASE WHEN :sortOrder = 'liked_album' THEN songs.album_name END COLLATE NOCASE ASC,
            CASE WHEN :sortOrder = 'liked_album_desc' THEN songs.album_name END COLLATE NOCASE DESC,
            CASE WHEN :sortOrder = 'liked_date_liked' THEN favorites.timestamp END DESC,
            CASE WHEN :sortOrder = 'liked_date_liked_asc' THEN favorites.timestamp END ASC,
            songs.title COLLATE NOCASE ASC,
            songs.id ASC
    """)
    fun getFavoriteSongsPaginated(
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean,
        sortOrder: String,
        filterMode: Int
    ): PagingSource<Int, SongEntity>

    /**
     * Returns all favorite songs as a list (for playback queue when shuffling).
     * Chunked via IDs to prevent CursorWindow 2MB overflow on large favorite collections.
     */
    @Transaction
    suspend fun getFavoriteSongsList(
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean,
        filterMode: Int
    ): List<SongEntity> {
        val ids = getFavoriteSongIdsSorted(
            allowedParentDirs = allowedParentDirs,
            applyDirectoryFilter = applyDirectoryFilter,
            sortOrder = "liked_title_az",
            filterMode = filterMode
        )
        if (ids.isEmpty()) return emptyList()
        val byId = getSongsByIdsListSimple(ids).associateBy { it.id }
        return ids.mapNotNull { byId[it] }
    }

    @Query("""
        SELECT """ + SONG_LIST_PROJECTION + """
        FROM songs
        INNER JOIN favorites ON songs.id = favorites.songId AND favorites.isFavorite = 1
        WHERE (:applyDirectoryFilter = 0 OR songs.id < 0 OR songs.parent_directory_path IN (:allowedParentDirs))
        AND (
            :filterMode = 0
            OR (
                :filterMode = 1
                AND (songs.source_type = 0 OR (songs.file_path IS NOT NULL AND songs.file_path != ''))
            )
            OR (
                :filterMode = 2
                AND songs.source_type != 0
            )
            OR (
                :filterMode = 3
                AND (songs.file_path IS NOT NULL AND songs.file_path != '')
            )
        )
        ORDER BY
            CASE WHEN :sortOrder = 'liked_title_az' THEN songs.title END COLLATE NOCASE ASC,
            CASE WHEN :sortOrder = 'liked_title_za' THEN songs.title END COLLATE NOCASE DESC,
            CASE WHEN :sortOrder = 'liked_artist' THEN songs.artist_name END COLLATE NOCASE ASC,
            CASE WHEN :sortOrder = 'liked_artist_desc' THEN songs.artist_name END COLLATE NOCASE DESC,
            CASE WHEN :sortOrder = 'liked_album' THEN songs.album_name END COLLATE NOCASE ASC,
            CASE WHEN :sortOrder = 'liked_album_desc' THEN songs.album_name END COLLATE NOCASE DESC,
            CASE WHEN :sortOrder = 'liked_date_liked' THEN favorites.timestamp END DESC,
            CASE WHEN :sortOrder = 'liked_date_liked_asc' THEN favorites.timestamp END ASC,
            songs.title COLLATE NOCASE ASC,
            songs.id ASC
        LIMIT :limit OFFSET :offset
    """)
    suspend fun getFavoriteSongsPage(
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean,
        sortOrder: String,
        filterMode: Int,
        limit: Int,
        offset: Int
    ): List<SongEntity>

    /**
     * Returns the count of favorite songs (reactive).
     */
    @Query("""
        SELECT COUNT(*) FROM songs
        INNER JOIN favorites ON songs.id = favorites.songId AND favorites.isFavorite = 1
        WHERE (:applyDirectoryFilter = 0 OR songs.id < 0 OR songs.parent_directory_path IN (:allowedParentDirs))
        AND (
            :filterMode = 0
            OR (
                :filterMode = 1
                AND (songs.source_type = 0 OR (songs.file_path IS NOT NULL AND songs.file_path != ''))
            )
            OR (
                :filterMode = 2
                AND songs.source_type != 0
            )
            OR (
                :filterMode = 3
                AND (songs.file_path IS NOT NULL AND songs.file_path != '')
            )
        )
    """)
    fun getFavoriteSongCount(
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean,
        filterMode: Int
    ): Flow<Int>

    // --- Paginated Search Query ---
    /**
     * Returns a PagingSource for search results, enabling efficient pagination for large result sets.
     */
    @Query("""
        SELECT """ + SONG_LIST_TABLE_PROJECTION + """
        FROM songs
        INNER JOIN songs_fts ON songs_fts.rowid = songs.id
        WHERE (:applyDirectoryFilter = 0 OR songs.id < 0 OR songs.parent_directory_path IN (:allowedParentDirs))
        AND (
            songs.source_type = 0
            OR songs.is_favorite = 1
            OR (songs.file_path IS NOT NULL AND songs.file_path != '')
            OR CAST(songs.id AS TEXT) IN (SELECT song_id FROM playlist_songs)
            OR songs.content_uri_string IN (SELECT REPLACE(song_id, 'youtube_', 'youtube://') FROM playlist_songs)
            OR CAST(songs.id AS TEXT) IN (SELECT song_id FROM song_engagements WHERE play_count > 0)
            OR songs.content_uri_string IN (SELECT REPLACE(song_id, 'youtube_', 'youtube://') FROM song_engagements WHERE play_count > 0)
            OR (
                songs.artist_id IN (SELECT id FROM artists WHERE channel_id IS NOT NULL AND channel_id != '')
                AND songs.id NOT IN (SELECT related_song_id FROM related_song_map)
            )
        )
        AND songs_fts MATCH :matchQuery
        ORDER BY songs.title ASC
    """)
    fun searchSongsPaginatedMatch(
        matchQuery: String,
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean
    ): PagingSource<Int, SongEntity>

    fun searchSongsPaginated(
        query: String,
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean
    ): PagingSource<Int, SongEntity> = searchSongsPaginatedMatch(
        matchQuery = buildSongSearchMatchQuery(query),
        allowedParentDirs = allowedParentDirs,
        applyDirectoryFilter = applyDirectoryFilter
    )

    /**
     * Search songs with a result limit for non-paginated contexts (FTS).
     */
    @Query("""
        SELECT """ + SONG_LIST_TABLE_PROJECTION + """
        FROM songs
        INNER JOIN songs_fts ON songs_fts.rowid = songs.id
        WHERE (:applyDirectoryFilter = 0 OR songs.id < 0 OR songs.parent_directory_path IN (:allowedParentDirs))
        AND (
            songs.source_type = 0
            OR songs.is_favorite = 1
            OR (songs.file_path IS NOT NULL AND songs.file_path != '')
            OR CAST(songs.id AS TEXT) IN (SELECT song_id FROM playlist_songs)
            OR songs.content_uri_string IN (SELECT REPLACE(song_id, 'youtube_', 'youtube://') FROM playlist_songs)
            OR CAST(songs.id AS TEXT) IN (SELECT song_id FROM song_engagements WHERE play_count > 0)
            OR songs.content_uri_string IN (SELECT REPLACE(song_id, 'youtube_', 'youtube://') FROM song_engagements WHERE play_count > 0)
            OR (
                songs.artist_id IN (SELECT id FROM artists WHERE channel_id IS NOT NULL AND channel_id != '')
                AND songs.id NOT IN (SELECT related_song_id FROM related_song_map)
            )
        )
        AND songs_fts MATCH :matchQuery
        ORDER BY songs.title ASC
        LIMIT :limit
    """)
    fun searchSongsLimitedMatch(
        matchQuery: String,
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean,
        limit: Int
    ): Flow<List<SongEntity>>

    /**
     * LIKE-based search focusing only on titles.
     */
    @Query("""
        SELECT """ + SONG_LIST_PROJECTION + """
        FROM songs
        WHERE (:applyDirectoryFilter = 0 OR id < 0 OR parent_directory_path IN (:allowedParentDirs))
        AND (
            source_type = 0
            OR is_favorite = 1
            OR (file_path IS NOT NULL AND file_path != '')
            OR CAST(id AS TEXT) IN (SELECT song_id FROM playlist_songs)
            OR content_uri_string IN (SELECT REPLACE(song_id, 'youtube_', 'youtube://') FROM playlist_songs)
            OR CAST(id AS TEXT) IN (SELECT song_id FROM song_engagements WHERE play_count > 0)
            OR content_uri_string IN (SELECT REPLACE(song_id, 'youtube_', 'youtube://') FROM song_engagements WHERE play_count > 0)
            OR (
                artist_id IN (SELECT id FROM artists WHERE channel_id IS NOT NULL AND channel_id != '')
                AND id NOT IN (SELECT related_song_id FROM related_song_map)
            )
        )
        AND title LIKE '%' || :query || '%'
        ORDER BY title ASC
        LIMIT :limit
    """)
    fun searchSongsLimitedByTitleLike(
        query: String,
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean,
        limit: Int
    ): Flow<List<SongEntity>>

    /**
     * LIKE-based fallback search for songs that FTS tokenization may miss.
     */
    @Query("""
        SELECT """ + SONG_LIST_PROJECTION + """
        FROM songs
        WHERE (:applyDirectoryFilter = 0 OR id < 0 OR parent_directory_path IN (:allowedParentDirs))
        AND (
            source_type = 0
            OR is_favorite = 1
            OR (file_path IS NOT NULL AND file_path != '')
            OR CAST(id AS TEXT) IN (SELECT song_id FROM playlist_songs)
            OR content_uri_string IN (SELECT REPLACE(song_id, 'youtube_', 'youtube://') FROM playlist_songs)
            OR CAST(id AS TEXT) IN (SELECT song_id FROM song_engagements WHERE play_count > 0)
            OR content_uri_string IN (SELECT REPLACE(song_id, 'youtube_', 'youtube://') FROM song_engagements WHERE play_count > 0)
            OR (
                artist_id IN (SELECT id FROM artists WHERE channel_id IS NOT NULL AND channel_id != '')
                AND id NOT IN (SELECT related_song_id FROM related_song_map)
            )
        )
        AND (title LIKE '%' || :query || '%' OR artist_name LIKE '%' || :query || '%')
        ORDER BY title ASC
        LIMIT :limit
    """)
    fun searchSongsLimitedLike(
        query: String,
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean,
        limit: Int
    ): Flow<List<SongEntity>>

    @Query("""
        SELECT """ + SONG_LIST_PROJECTION + """
        FROM songs
        WHERE (:applyDirectoryFilter = 0 OR id < 0 OR parent_directory_path IN (:allowedParentDirs))
        AND (source_type = 0 OR (file_path IS NOT NULL AND file_path != ''))
        AND (
            (:titleOnly = 1 AND title LIKE '%' || :query || '%')
            OR (:titleOnly = 0 AND (title LIKE '%' || :query || '%' OR artist_name LIKE '%' || :query || '%' OR album_name LIKE '%' || :query || '%'))
        )
        ORDER BY title ASC
        LIMIT :limit
    """)
    suspend fun searchLocalSongsLimitedOnce(
        query: String,
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean,
        limit: Int,
        titleOnly: Boolean = false
    ): List<SongEntity>

    @Query("""
        SELECT
            COALESCE(albums.id, songs.album_id) AS id,
            COALESCE(NULLIF(TRIM(albums.title), ''), NULLIF(TRIM(songs.album_name), ''), 'Unknown Album') AS title,
            COALESCE(NULLIF(TRIM(albums.artist_name), ''), songs.artist_name) AS artist_name,
            COALESCE(albums.artist_id, songs.artist_id) AS artist_id,
            COALESCE(albums.album_artist, songs.album_artist) AS album_artist,
            COALESCE(NULLIF(TRIM(albums.album_art_uri_string), ''), MAX(songs.album_art_uri_string)) AS album_art_uri_string,
            COUNT(songs.id) AS song_count,
            COALESCE(albums.date_added, MAX(songs.date_added)) AS date_added,
            COALESCE(albums.year, MAX(songs.year)) AS year,
            COALESCE(MAX(albums.in_library), 0) AS in_library
        FROM songs
        LEFT JOIN albums ON albums.id = songs.album_id
        WHERE (:applyDirectoryFilter = 0 OR songs.id < 0 OR songs.parent_directory_path IN (:allowedParentDirs))
        AND (songs.source_type = 0 OR (songs.file_path IS NOT NULL AND songs.file_path != ''))
        AND LOWER(TRIM(COALESCE(NULLIF(TRIM(albums.title), ''), NULLIF(TRIM(songs.album_name), ''), ''))) != 'youtube music'
        AND (
            COALESCE(NULLIF(TRIM(albums.title), ''), songs.album_name) LIKE '%' || :query || '%'
            OR COALESCE(NULLIF(TRIM(albums.artist_name), ''), songs.artist_name) LIKE '%' || :query || '%'
        )
        GROUP BY songs.album_id
        HAVING COUNT(songs.id) >= :minTracks
        ORDER BY COALESCE(NULLIF(TRIM(albums.title), ''), NULLIF(TRIM(songs.album_name), ''), 'Unknown Album') COLLATE NOCASE ASC
        LIMIT 50
    """)
    suspend fun searchLocalAlbumsOnce(
        query: String,
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean,
        minTracks: Int
    ): List<AlbumEntity>

    @Query("""
        SELECT artists.id, artists.name, artists.image_url, artists.custom_image_uri,
               artists.channel_id, artists.in_library, COUNT(DISTINCT songs.id) AS track_count
        FROM artists
        INNER JOIN songs ON songs.artist_id = artists.id
        WHERE (:applyDirectoryFilter = 0 OR songs.id < 0 OR songs.parent_directory_path IN (:allowedParentDirs))
        AND (songs.source_type = 0 OR (songs.file_path IS NOT NULL AND songs.file_path != ''))
        AND artists.name LIKE '%' || :query || '%'
        GROUP BY artists.id
        ORDER BY artists.name ASC
        LIMIT 50
    """)
    suspend fun searchLocalArtistsOnce(
        query: String,
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean
    ): List<ArtistEntity>

    fun searchSongsLimited(
        query: String,
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean,
        limit: Int,
        titleOnly: Boolean = false
    ): Flow<List<SongEntity>> {
        val ftsFlow = searchSongsLimitedMatch(
            matchQuery = if (titleOnly) buildSongTitleSearchMatchQuery(query) else buildSongSearchMatchQuery(query),
            allowedParentDirs = allowedParentDirs,
            applyDirectoryFilter = applyDirectoryFilter,
            limit = limit
        )
        val likeFlow = if (titleOnly) {
            searchSongsLimitedByTitleLike(
                query = query.trim(),
                allowedParentDirs = allowedParentDirs,
                applyDirectoryFilter = applyDirectoryFilter,
                limit = limit
            )
        } else {
            searchSongsLimitedLike(
                query = query.trim(),
                allowedParentDirs = allowedParentDirs,
                applyDirectoryFilter = applyDirectoryFilter,
                limit = limit
            )
        }
        return ftsFlow.combine(likeFlow) { ftsResults, likeResults ->
            val seen = LinkedHashMap<Long, SongEntity>(ftsResults.size + likeResults.size)
            ftsResults.forEach { seen.putIfAbsent(it.id, it) }
            likeResults.forEach { seen.putIfAbsent(it.id, it) }
            seen.values.toList().take(limit)
        }
    }

    // --- Paginated Genre Query ---
    /**
     * Returns a PagingSource for songs in a specific genre.
     */
    @Query("""
        SELECT """ + SONG_LIST_PROJECTION + """
        FROM songs
        WHERE (:applyDirectoryFilter = 0 OR parent_directory_path IN (:allowedParentDirs))
        AND genre LIKE :genreName
        ORDER BY title ASC
    """)
    fun getSongsByGenrePaginated(
        genreName: String,
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean
    ): PagingSource<Int, SongEntity>

    // --- Album Queries ---
    @Query("""
        SELECT
            albums.id AS id,
            albums.title AS title,
            albums.artist_name AS artist_name,
            albums.artist_id AS artist_id,
            albums.album_artist AS album_artist,
            albums.album_art_uri_string AS album_art_uri_string,
            COUNT(songs.id) AS song_count,
            albums.date_added AS date_added,
            albums.year AS year,
            albums.in_library AS in_library
        FROM songs
        INNER JOIN albums ON albums.id = songs.album_id
        WHERE (:applyDirectoryFilter = 0 OR songs.id < 0 OR songs.parent_directory_path IN (:allowedParentDirs))
        AND (
            songs.source_type = 0
            OR songs.is_favorite = 1
            OR songs.id IN (SELECT songId FROM favorites WHERE isFavorite = 1)
            OR (songs.file_path IS NOT NULL AND songs.file_path != '')
            OR CAST(songs.id AS TEXT) IN (SELECT song_id FROM playlist_songs)
            OR songs.content_uri_string IN (SELECT REPLACE(song_id, 'youtube_', 'youtube://') FROM playlist_songs)
            OR CAST(songs.id AS TEXT) IN (SELECT song_id FROM song_engagements WHERE play_count > 0)
            OR songs.content_uri_string IN (SELECT REPLACE(song_id, 'youtube_', 'youtube://') FROM song_engagements WHERE play_count > 0)
            OR (
                songs.artist_id IN (SELECT id FROM artists WHERE channel_id IS NOT NULL AND channel_id != '')
                AND songs.id NOT IN (SELECT related_song_id FROM related_song_map)
            )
        )
        AND (
            :filterMode = 0
            OR (
                :filterMode = 1
                AND (songs.source_type = 0 OR (songs.file_path IS NOT NULL AND songs.file_path != ''))
            )
            OR (
                :filterMode = 2
                AND songs.source_type != 0
            )
            OR (
                :filterMode = 3
                AND (songs.file_path IS NOT NULL AND songs.file_path != '')
            )
        )
        GROUP BY
            albums.id,
            albums.title,
            albums.artist_name,
            albums.artist_id,
            albums.album_artist,
            albums.album_art_uri_string,
            albums.date_added,
            albums.year,
            albums.in_library
        HAVING COUNT(songs.id) >= :minTracks
        ORDER BY albums.title ASC
    """)
    fun getAlbums(
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean,
        filterMode: Int,
        minTracks: Int
    ): Flow<List<AlbumEntity>>

    @Query("""
        SELECT
            COALESCE(albums.id, songs.album_id) AS id,
            COALESCE(NULLIF(TRIM(albums.title), ''), NULLIF(TRIM(songs.album_name), ''), 'Unknown Album') AS title,
            COALESCE(NULLIF(TRIM(albums.artist_name), ''), songs.artist_name) AS artist_name,
            COALESCE(albums.artist_id, songs.artist_id) AS artist_id,
            COALESCE(albums.album_artist, songs.album_artist) AS album_artist,
            COALESCE(NULLIF(TRIM(albums.album_art_uri_string), ''), MAX(songs.album_art_uri_string)) AS album_art_uri_string,
            COUNT(songs.id) AS song_count,
            COALESCE(albums.date_added, MAX(songs.date_added)) AS date_added,
            COALESCE(albums.year, MAX(songs.year)) AS year,
            COALESCE(MAX(albums.in_library), 0) AS in_library
        FROM songs
        LEFT JOIN albums ON albums.id = songs.album_id
        WHERE (:applyDirectoryFilter = 0 OR songs.id < 0 OR songs.parent_directory_path IN (:allowedParentDirs))
        AND (
            songs.source_type = 0
            OR songs.is_favorite = 1
            OR songs.id IN (SELECT songId FROM favorites WHERE isFavorite = 1)
            OR (songs.file_path IS NOT NULL AND songs.file_path != '')
            OR CAST(songs.id AS TEXT) IN (SELECT song_id FROM playlist_songs)
            OR songs.content_uri_string IN (SELECT REPLACE(song_id, 'youtube_', 'youtube://') FROM playlist_songs)
            OR CAST(songs.id AS TEXT) IN (SELECT song_id FROM song_engagements WHERE play_count > 0)
            OR songs.content_uri_string IN (SELECT REPLACE(song_id, 'youtube_', 'youtube://') FROM song_engagements WHERE play_count > 0)
            OR (
                songs.artist_id IN (SELECT id FROM artists WHERE channel_id IS NOT NULL AND channel_id != '')
                AND songs.id NOT IN (SELECT related_song_id FROM related_song_map)
            )
        )
        AND (
            :filterMode = 0
            OR (
                :filterMode = 1
                AND (songs.source_type = 0 OR (songs.file_path IS NOT NULL AND songs.file_path != ''))
            )
            OR (
                :filterMode = 2
                AND songs.source_type != 0
            )
            OR (
                :filterMode = 3
                AND (songs.file_path IS NOT NULL AND songs.file_path != '')
            )
        )
        AND LOWER(TRIM(COALESCE(NULLIF(TRIM(albums.title), ''), NULLIF(TRIM(songs.album_name), ''), ''))) != 'youtube music'
        GROUP BY songs.album_id
        HAVING COUNT(songs.id) >= :minTracks
        ORDER BY
            CASE WHEN :sortOrder = 'album_title_az' THEN COALESCE(NULLIF(TRIM(albums.title), ''), NULLIF(TRIM(songs.album_name), ''), 'Unknown Album') END COLLATE NOCASE ASC,
            CASE WHEN :sortOrder = 'album_title_za' THEN COALESCE(NULLIF(TRIM(albums.title), ''), NULLIF(TRIM(songs.album_name), ''), 'Unknown Album') END COLLATE NOCASE DESC,
            CASE WHEN :sortOrder = 'album_artist' THEN COALESCE(NULLIF(TRIM(albums.album_artist), ''), NULLIF(TRIM(songs.album_artist), ''), NULLIF(TRIM(albums.artist_name), ''), songs.artist_name) END COLLATE NOCASE ASC,
            CASE WHEN :sortOrder = 'album_artist_desc' THEN COALESCE(NULLIF(TRIM(albums.album_artist), ''), NULLIF(TRIM(songs.album_artist), ''), NULLIF(TRIM(albums.artist_name), ''), songs.artist_name) END COLLATE NOCASE DESC,
            CASE WHEN :sortOrder = 'album_release_year' THEN COALESCE(albums.year, MAX(songs.year)) END DESC,
            CASE WHEN :sortOrder = 'album_release_year_asc' THEN COALESCE(albums.year, MAX(songs.year)) END ASC,
            CASE WHEN :sortOrder = 'album_date_added' THEN COALESCE(albums.date_added, MAX(songs.date_added)) END DESC,
            CASE WHEN :sortOrder = 'album_size_asc' THEN COUNT(songs.id) END ASC,
            CASE WHEN :sortOrder = 'album_size_desc' THEN COUNT(songs.id) END DESC,
            COALESCE(NULLIF(TRIM(albums.title), ''), NULLIF(TRIM(songs.album_name), ''), 'Unknown Album') COLLATE NOCASE ASC,
            COALESCE(NULLIF(TRIM(albums.artist_name), ''), songs.artist_name) COLLATE NOCASE ASC,
            COALESCE(albums.id, songs.album_id) ASC
    """)
    fun getAlbumsPaginated(
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean,
        filterMode: Int,
        sortOrder: String,
        minTracks: Int
    ): PagingSource<Int, AlbumEntity>

    @Query("""
        SELECT
            albums.id AS id,
            albums.title AS title,
            albums.artist_name AS artist_name,
            albums.artist_id AS artist_id,
            albums.album_artist AS album_artist,
            albums.album_art_uri_string AS album_art_uri_string,
            COUNT(songs.id) AS song_count,
            albums.date_added AS date_added,
            albums.year AS year,
            albums.in_library AS in_library
        FROM songs
        INNER JOIN albums ON albums.id = songs.album_id
        WHERE (:applyDirectoryFilter = 0 OR songs.id < 0 OR songs.parent_directory_path IN (:allowedParentDirs))
        AND (
            songs.source_type = 0
            OR songs.is_favorite = 1
            OR songs.id IN (SELECT songId FROM favorites WHERE isFavorite = 1)
            OR (songs.file_path IS NOT NULL AND songs.file_path != '')
            OR CAST(songs.id AS TEXT) IN (SELECT song_id FROM playlist_songs)
            OR songs.content_uri_string IN (SELECT REPLACE(song_id, 'youtube_', 'youtube://') FROM playlist_songs)
            OR CAST(songs.id AS TEXT) IN (SELECT song_id FROM song_engagements WHERE play_count > 0)
            OR songs.content_uri_string IN (SELECT REPLACE(song_id, 'youtube_', 'youtube://') FROM song_engagements WHERE play_count > 0)
            OR (
                songs.artist_id IN (SELECT id FROM artists WHERE channel_id IS NOT NULL AND channel_id != '')
                AND songs.id NOT IN (SELECT related_song_id FROM related_song_map)
            )
        )
        AND (
            :filterMode = 0
            OR (
                :filterMode = 1
                AND (songs.source_type = 0 OR (songs.file_path IS NOT NULL AND songs.file_path != ''))
            )
            OR (
                :filterMode = 2
                AND songs.source_type != 0
            )
            OR (
                :filterMode = 3
                AND (songs.file_path IS NOT NULL AND songs.file_path != '')
            )
        )
        GROUP BY
            albums.id,
            albums.title,
            albums.artist_name,
            albums.artist_id,
            albums.album_artist,
            albums.album_art_uri_string,
            albums.date_added,
            albums.year,
            albums.in_library
        HAVING COUNT(songs.id) >= :minTracks
        ORDER BY
            CASE WHEN :sortOrder = 'album_title_az' THEN albums.title END COLLATE NOCASE ASC,
            CASE WHEN :sortOrder = 'album_title_za' THEN albums.title END COLLATE NOCASE DESC,
            CASE WHEN :sortOrder = 'album_artist' THEN COALESCE(NULLIF(TRIM(albums.album_artist), ''), albums.artist_name) END COLLATE NOCASE ASC,
            CASE WHEN :sortOrder = 'album_artist_desc' THEN COALESCE(NULLIF(TRIM(albums.album_artist), ''), albums.artist_name) END COLLATE NOCASE DESC,
            CASE WHEN :sortOrder = 'album_release_year' THEN albums.year END DESC,
            CASE WHEN :sortOrder = 'album_release_year_asc' THEN albums.year END ASC,
            CASE WHEN :sortOrder = 'album_date_added' THEN albums.date_added END DESC,
            CASE WHEN :sortOrder = 'album_size_asc' THEN song_count END ASC,
            CASE WHEN :sortOrder = 'album_size_desc' THEN song_count END DESC,
            albums.title COLLATE NOCASE ASC,
            albums.artist_name COLLATE NOCASE ASC,
            albums.id ASC
        LIMIT :limit OFFSET :offset
    """)
    suspend fun getAlbumsPage(
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean,
        filterMode: Int,
        sortOrder: String,
        minTracks: Int,
        limit: Int,
        offset: Int
    ): List<AlbumEntity>

    @Query("""
        SELECT
            albums.id AS id,
            albums.title AS title,
            albums.artist_name AS artist_name,
            albums.artist_id AS artist_id,
            albums.album_artist AS album_artist,
            albums.album_art_uri_string AS album_art_uri_string,
            (
                SELECT COUNT(*)
                FROM songs
                WHERE songs.album_id = albums.id
            ) AS song_count,
            albums.date_added AS date_added,
            albums.year AS year,
            albums.in_library AS in_library
        FROM albums
        WHERE albums.id = :albumId
        LIMIT 1
    """)
    fun getAlbumById(albumId: Long): Flow<AlbumEntity?>

    @Query("""
        SELECT
            albums.id AS id,
            albums.title AS title,
            albums.artist_name AS artist_name,
            albums.artist_id AS artist_id,
            albums.album_artist AS album_artist,
            albums.album_art_uri_string AS album_art_uri_string,
            (
                SELECT COUNT(*)
                FROM songs
                WHERE songs.album_id = albums.id
            ) AS song_count,
            albums.date_added AS date_added,
            albums.year AS year,
            albums.in_library AS in_library
        FROM albums
        WHERE albums.title LIKE '%' || :query || '%'
        AND song_count >= :minTracks
        ORDER BY albums.title ASC
    """)
    fun searchAlbums(query: String, minTracks: Int = 1): Flow<List<AlbumEntity>>

    @Query("SELECT COUNT(*) FROM albums")
    fun getAlbumCount(): Flow<Int>

    // Version of getAlbums that returns a List for one-shot reads
    @Query("""
        SELECT
            albums.id AS id,
            albums.title AS title,
            albums.artist_name AS artist_name,
            albums.artist_id AS artist_id,
            albums.album_artist AS album_artist,
            albums.album_art_uri_string AS album_art_uri_string,
            COUNT(songs.id) AS song_count,
            albums.date_added AS date_added,
            albums.year AS year,
            albums.in_library AS in_library
        FROM songs
        INNER JOIN albums ON albums.id = songs.album_id
        WHERE (:applyDirectoryFilter = 0 OR songs.id < 0 OR songs.parent_directory_path IN (:allowedParentDirs))
        AND (
            songs.source_type = 0
            OR songs.is_favorite = 1
            OR (songs.file_path IS NOT NULL AND songs.file_path != '')
            OR CAST(songs.id AS TEXT) IN (SELECT song_id FROM playlist_songs)
            OR songs.content_uri_string IN (SELECT REPLACE(song_id, 'youtube_', 'youtube://') FROM playlist_songs)
            OR CAST(songs.id AS TEXT) IN (SELECT song_id FROM song_engagements WHERE play_count > 0)
            OR songs.content_uri_string IN (SELECT REPLACE(song_id, 'youtube_', 'youtube://') FROM song_engagements WHERE play_count > 0)
            OR (
                songs.artist_id IN (SELECT id FROM artists WHERE channel_id IS NOT NULL AND channel_id != '')
                AND songs.id NOT IN (SELECT related_song_id FROM related_song_map)
            )
        )
        GROUP BY
            albums.id,
            albums.title,
            albums.artist_name,
            albums.artist_id,
            albums.album_artist,
            albums.album_art_uri_string,
            albums.date_added,
            albums.year,
            albums.in_library
        HAVING COUNT(songs.id) >= :minTracks
        ORDER BY albums.title ASC
    """)
    suspend fun getAllAlbumsList(
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean,
        minTracks: Int
    ): List<AlbumEntity>

    @Query("""
        SELECT
            albums.id AS id,
            albums.title AS title,
            albums.artist_name AS artist_name,
            albums.artist_id AS artist_id,
            albums.album_artist AS album_artist,
            albums.album_art_uri_string AS album_art_uri_string,
            COUNT(songs.id) AS song_count,
            albums.date_added AS date_added,
            albums.year AS year,
            albums.in_library AS in_library
        FROM albums
        LEFT JOIN songs ON albums.id = songs.album_id
        WHERE albums.artist_id = :artistId
        GROUP BY
            albums.id,
            albums.title,
            albums.artist_name,
            albums.artist_id,
            albums.album_artist,
            albums.album_art_uri_string,
            albums.date_added,
            albums.year,
            albums.in_library
        ORDER BY albums.title ASC
    """)
    fun getAlbumsByArtistId(artistId: Long): Flow<List<AlbumEntity>>

    @Query("""
        SELECT
            albums.id AS id,
            albums.title AS title,
            albums.artist_name AS artist_name,
            albums.artist_id AS artist_id,
            albums.album_artist AS album_artist,
            albums.album_art_uri_string AS album_art_uri_string,
            COUNT(songs.id) AS song_count,
            albums.date_added AS date_added,
            albums.year AS year,
            albums.in_library AS in_library
        FROM songs
        INNER JOIN albums ON albums.id = songs.album_id
        WHERE (:applyDirectoryFilter = 0 OR songs.id < 0 OR songs.parent_directory_path IN (:allowedParentDirs))
        AND (albums.title LIKE '%' || :query || '%' OR albums.artist_name LIKE '%' || :query || '%')
        GROUP BY
            albums.id,
            albums.title,
            albums.artist_name,
            albums.artist_id,
            albums.album_artist,
            albums.album_art_uri_string,
            albums.date_added,
            albums.year,
            albums.in_library
        HAVING COUNT(songs.id) >= :minTracks
        ORDER BY albums.title ASC
    """)
    fun searchAlbums(
        query: String,
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean,
        minTracks: Int
    ): Flow<List<AlbumEntity>>

    // --- Artist Queries ---
    @Query("""
        SELECT DISTINCT artists.* FROM artists
        LEFT JOIN songs ON artists.id = songs.artist_id AND (
            songs.source_type = 0
            OR songs.is_favorite = 1
            OR (songs.file_path IS NOT NULL AND songs.file_path != '')
            OR CAST(songs.id AS TEXT) IN (SELECT song_id FROM playlist_songs)
            OR songs.content_uri_string IN (SELECT REPLACE(song_id, 'youtube_', 'youtube://') FROM playlist_songs)
            OR CAST(songs.id AS TEXT) IN (SELECT song_id FROM song_engagements WHERE play_count > 0)
            OR songs.content_uri_string IN (SELECT REPLACE(song_id, 'youtube_', 'youtube://') FROM song_engagements WHERE play_count > 0)
            OR (
                songs.artist_id IN (SELECT id FROM artists WHERE channel_id IS NOT NULL AND channel_id != '')
                AND songs.id NOT IN (SELECT related_song_id FROM related_song_map)
            )
        )
        WHERE (artists.channel_id IS NOT NULL AND artists.channel_id != '')
           OR (songs.id IS NOT NULL AND (:applyDirectoryFilter = 0 OR songs.id < 0 OR songs.parent_directory_path IN (:allowedParentDirs)))
        ORDER BY artists.name ASC
    """)
    fun getArtists(
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean
    ): Flow<List<ArtistEntity>>

    @Query("""
        SELECT artists.id, artists.name, artists.image_url, artists.custom_image_uri,
               artists.channel_id, artists.in_library, COUNT(DISTINCT songs.id) AS track_count
        FROM artists
        LEFT JOIN song_artist_cross_ref ON song_artist_cross_ref.artist_id = artists.id
        LEFT JOIN songs ON song_artist_cross_ref.song_id = songs.id AND (
            songs.source_type = 0
            OR songs.is_favorite = 1
            OR (songs.file_path IS NOT NULL AND songs.file_path != '')
            OR CAST(songs.id AS TEXT) IN (SELECT song_id FROM playlist_songs)
            OR songs.content_uri_string IN (SELECT REPLACE(song_id, 'youtube_', 'youtube://') FROM playlist_songs)
            OR CAST(songs.id AS TEXT) IN (SELECT song_id FROM song_engagements WHERE play_count > 0)
            OR songs.content_uri_string IN (SELECT REPLACE(song_id, 'youtube_', 'youtube://') FROM song_engagements WHERE play_count > 0)
            OR (
                songs.artist_id IN (SELECT id FROM artists WHERE channel_id IS NOT NULL AND channel_id != '')
                AND songs.id NOT IN (SELECT related_song_id FROM related_song_map)
            )
        )
        WHERE (artists.channel_id IS NOT NULL AND artists.channel_id != '')
           OR (
               songs.id IS NOT NULL 
               AND (:applyDirectoryFilter = 0 OR songs.id < 0 OR songs.parent_directory_path IN (:allowedParentDirs))
               AND (
                   :filterMode = 0
                   OR (
                       :filterMode = 1
                       AND (songs.source_type = 0 OR (songs.file_path IS NOT NULL AND songs.file_path != ''))
                   )
                   OR (
                       :filterMode = 2
                       AND songs.source_type != 0
                   )
                   OR (
                       :filterMode = 3
                       AND (songs.file_path IS NOT NULL AND songs.file_path != '')
                   )
               )
           )
        GROUP BY artists.id
        ORDER BY
            CASE WHEN :sortOrder = 'artist_name_az' THEN artists.name END COLLATE NOCASE ASC,
            CASE WHEN :sortOrder = 'artist_name_za' THEN artists.name END COLLATE NOCASE DESC,
            CASE WHEN :sortOrder = 'artist_num_songs_desc' THEN track_count END DESC,
            CASE WHEN :sortOrder = 'artist_num_songs_asc' THEN track_count END ASC,
            artists.name COLLATE NOCASE ASC,
            artists.id ASC
    """)
    fun getArtistsPaginated(
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean,
        filterMode: Int,
        sortOrder: String
    ): PagingSource<Int, ArtistEntity>

    /**
     * Returns strictly local/downloaded artists deduplicated by normalized artist name
     * for Local Mode / Offline filter, excluding online-only YouTube channels.
     */
    @Query("""
        SELECT
            MIN(artists.id) AS id,
            TRIM(artists.name) AS name,
            COALESCE(
                MAX(NULLIF(artists.custom_image_uri, '')),
                MAX(NULLIF(artists.image_url, '')),
                MAX(NULLIF(songs.album_art_uri_string, ''))
            ) AS image_url,
            MAX(NULLIF(artists.custom_image_uri, '')) AS custom_image_uri,
            NULL AS channel_id,
            0 AS in_library,
            COUNT(DISTINCT songs.id) AS track_count
        FROM artists
        INNER JOIN song_artist_cross_ref ON song_artist_cross_ref.artist_id = artists.id
        INNER JOIN songs ON song_artist_cross_ref.song_id = songs.id
        WHERE (
            (:filterMode = 1 AND (songs.source_type = 0 OR (songs.file_path IS NOT NULL AND songs.file_path != '')))
            OR (:filterMode = 3 AND (songs.file_path IS NOT NULL AND songs.file_path != ''))
        )
        AND (:applyDirectoryFilter = 0 OR songs.id < 0 OR songs.parent_directory_path IN (:allowedParentDirs))
        AND TRIM(artists.name) != ''
        GROUP BY LOWER(TRIM(artists.name))
        HAVING COUNT(DISTINCT songs.id) > 0
        ORDER BY
            CASE WHEN :sortOrder = 'artist_name_az' THEN TRIM(artists.name) END COLLATE NOCASE ASC,
            CASE WHEN :sortOrder = 'artist_name_za' THEN TRIM(artists.name) END COLLATE NOCASE DESC,
            CASE WHEN :sortOrder = 'artist_num_songs_desc' THEN track_count END DESC,
            CASE WHEN :sortOrder = 'artist_num_songs_asc' THEN track_count END ASC,
            TRIM(artists.name) COLLATE NOCASE ASC,
            MIN(artists.id) ASC
    """)
    fun getLocalArtistsPaginated(
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean,
        filterMode: Int,
        sortOrder: String
    ): PagingSource<Int, ArtistEntity>

    @Query("SELECT * FROM artists WHERE channel_id = :channelId LIMIT 1")
    suspend fun getArtistByChannelId(channelId: String): ArtistEntity?

    /**
     * Returns only YouTube Music artists (id < 0) for the Library Artists tab.
     * Filters out local MediaStore artists which may have combined/unsplit artist strings.
     */
    @Query("""
        SELECT
            MIN(artists.id) AS id,
            TRIM(artists.name) AS name,
            COALESCE(
                MAX(NULLIF(TRIM(artists.custom_image_uri), '')),
                MAX(NULLIF(TRIM(artists.image_url), '')),
                MAX(NULLIF(TRIM(songs.album_art_uri_string), ''))
            ) AS image_url,
            MAX(NULLIF(TRIM(artists.custom_image_uri), '')) AS custom_image_uri,
            MAX(NULLIF(TRIM(artists.channel_id), '')) AS channel_id,
            1 AS in_library,
            COUNT(DISTINCT songs.id) AS track_count
        FROM artists
        LEFT JOIN song_artist_cross_ref ON song_artist_cross_ref.artist_id = artists.id
        LEFT JOIN songs ON song_artist_cross_ref.song_id = songs.id AND (
            songs.in_library = 1
            OR songs.id IN (SELECT songId FROM favorites WHERE isFavorite = 1)
        )
        WHERE artists.id < 0
          AND artists.in_library = 1
          AND TRIM(artists.name) != ''
        GROUP BY LOWER(TRIM(artists.name))
        ORDER BY
            CASE WHEN :sortOrder = 'artist_name_az' THEN TRIM(artists.name) END COLLATE NOCASE ASC,
            CASE WHEN :sortOrder = 'artist_name_za' THEN TRIM(artists.name) END COLLATE NOCASE DESC,
            CASE WHEN :sortOrder = 'artist_num_songs_desc' THEN track_count END DESC,
            CASE WHEN :sortOrder = 'artist_num_songs_asc' THEN track_count END ASC,
            TRIM(artists.name) COLLATE NOCASE ASC,
            MIN(artists.id) ASC
    """)
    fun getYouTubeOnlyArtistsPaginated(
        sortOrder: String
    ): PagingSource<Int, ArtistEntity>

    @Query("""
        SELECT * FROM albums
        WHERE id < 0 AND in_library = 1
        ORDER BY
            CASE WHEN :sortOrder = 'album_title_az' THEN title END COLLATE NOCASE ASC,
            CASE WHEN :sortOrder = 'album_title_za' THEN title END COLLATE NOCASE DESC,
            CASE WHEN :sortOrder = 'album_artist' THEN COALESCE(NULLIF(TRIM(album_artist), ''), artist_name) END COLLATE NOCASE ASC,
            CASE WHEN :sortOrder = 'album_artist_desc' THEN COALESCE(NULLIF(TRIM(album_artist), ''), artist_name) END COLLATE NOCASE DESC,
            CASE WHEN :sortOrder = 'album_release_year' THEN year END DESC,
            CASE WHEN :sortOrder = 'album_release_year_asc' THEN year END ASC,
            CASE WHEN :sortOrder = 'album_date_added' THEN date_added END DESC,
            CASE WHEN :sortOrder = 'album_size_asc' THEN song_count END ASC,
            CASE WHEN :sortOrder = 'album_size_desc' THEN song_count END DESC,
            title COLLATE NOCASE ASC,
            id ASC
    """)
    fun getYouTubeLibraryAlbumsPaginated(sortOrder: String): PagingSource<Int, AlbumEntity>

    @Query("SELECT * FROM albums WHERE id IN (:albumIds)")
    suspend fun getAlbumsByIds(albumIds: List<Long>): List<AlbumEntity>

    @Query("SELECT in_library FROM albums WHERE id = :albumId")
    suspend fun isAlbumInLibrary(albumId: Long): Boolean?

    @Query("UPDATE songs SET in_library = :inLibrary WHERE id = :songId")
    suspend fun setSongInLibrary(songId: Long, inLibrary: Boolean)

    @Query("UPDATE songs SET in_library = 1 WHERE id IN (:songIds)")
    suspend fun markSongsInLibrary(songIds: List<Long>)

    @Query("UPDATE songs SET in_library = 0 WHERE source_type != 0")
    suspend fun clearAllYoutubeSongsInLibrary()

    @Query("UPDATE songs SET is_favorite = 0 WHERE source_type != 0")
    suspend fun clearAllYoutubeSongsFavoriteFlag()

    @Query("UPDATE songs SET is_favorite = 1 WHERE id IN (:songIds)")
    suspend fun markSongsFavoriteFlag(songIds: List<Long>)

    @Query("UPDATE albums SET in_library = :inLibrary WHERE id = :albumId")
    suspend fun setAlbumInLibrary(albumId: Long, inLibrary: Boolean)

    @Query("UPDATE albums SET in_library = 0 WHERE id < 0")
    suspend fun clearAllYoutubeAlbumsInLibrary()

    @Query("UPDATE albums SET in_library = 1 WHERE id IN (:albumIds)")
    suspend fun markAlbumsInLibrary(albumIds: List<Long>)

    @Query("UPDATE artists SET in_library = :inLibrary WHERE id = :artistId")
    suspend fun setArtistInLibrary(artistId: Long, inLibrary: Boolean)

    @Query("UPDATE artists SET in_library = 0 WHERE id < 0")
    suspend fun clearAllYoutubeArtistsInLibrary()

    @Query("UPDATE artists SET in_library = 1 WHERE id IN (:artistIds)")
    suspend fun markArtistsInLibrary(artistIds: List<Long>)

    @Query("""
        SELECT * FROM artists
        WHERE id < 0
          AND (image_url IS NULL OR TRIM(image_url) = '')
          AND (custom_image_uri IS NULL OR TRIM(custom_image_uri) = '')
          AND TRIM(name) != ''
        ORDER BY in_library DESC, name COLLATE NOCASE ASC
        LIMIT 80
    """)
    suspend fun getYouTubeArtistsMissingImage(): List<ArtistEntity>

    @Query("""
        SELECT artists.id, artists.name, artists.image_url, artists.custom_image_uri,
               artists.channel_id, artists.in_library, COUNT(DISTINCT songs.id) AS track_count
        FROM artists
        LEFT JOIN song_artist_cross_ref ON song_artist_cross_ref.artist_id = artists.id
        LEFT JOIN songs ON song_artist_cross_ref.song_id = songs.id AND (
            songs.source_type = 0
            OR songs.is_favorite = 1
            OR (songs.file_path IS NOT NULL AND songs.file_path != '')
            OR CAST(songs.id AS TEXT) IN (SELECT song_id FROM playlist_songs)
            OR songs.content_uri_string IN (SELECT REPLACE(song_id, 'youtube_', 'youtube://') FROM playlist_songs)
            OR CAST(songs.id AS TEXT) IN (SELECT song_id FROM song_engagements WHERE play_count > 0)
            OR songs.content_uri_string IN (SELECT REPLACE(song_id, 'youtube_', 'youtube://') FROM song_engagements WHERE play_count > 0)
            OR (
                songs.artist_id IN (SELECT id FROM artists WHERE channel_id IS NOT NULL AND channel_id != '')
                AND songs.id NOT IN (SELECT related_song_id FROM related_song_map)
            )
        )
        WHERE (artists.channel_id IS NOT NULL AND artists.channel_id != '')
           OR (
               songs.id IS NOT NULL 
               AND (:applyDirectoryFilter = 0 OR songs.id < 0 OR songs.parent_directory_path IN (:allowedParentDirs))
               AND (
                   :filterMode = 0
                   OR (
                       :filterMode = 1
                       AND (songs.source_type = 0 OR (songs.file_path IS NOT NULL AND songs.file_path != ''))
                   )
                   OR (
                       :filterMode = 2
                       AND songs.source_type != 0
                   )
                   OR (
                       :filterMode = 3
                       AND (songs.file_path IS NOT NULL AND songs.file_path != '')
                   )
               )
           )
        GROUP BY artists.id
        ORDER BY
            CASE WHEN :sortOrder = 'artist_name_az' THEN artists.name END COLLATE NOCASE ASC,
            CASE WHEN :sortOrder = 'artist_name_za' THEN artists.name END COLLATE NOCASE DESC,
            CASE WHEN :sortOrder = 'artist_num_songs_desc' THEN track_count END DESC,
            CASE WHEN :sortOrder = 'artist_num_songs_asc' THEN track_count END ASC,
            artists.name COLLATE NOCASE ASC,
            artists.id ASC
        LIMIT :limit OFFSET :offset
    """)
    suspend fun getArtistsPage(
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean,
        filterMode: Int,
        sortOrder: String,
        limit: Int,
        offset: Int
    ): List<ArtistEntity>

    /**
     * Unfiltered list of all artists (including those only reachable via cross-refs).
     */
    @Query("SELECT * FROM artists ORDER BY name ASC")
    fun getAllArtistsRaw(): Flow<List<ArtistEntity>>

    @Query("SELECT * FROM artists WHERE id = :artistId")
    fun getArtistById(artistId: Long): Flow<ArtistEntity?>

    @Query("""
        SELECT DISTINCT artists.* FROM artists
        LEFT JOIN songs ON artists.id = songs.artist_id AND (
            songs.source_type = 0
            OR songs.is_favorite = 1
            OR (songs.file_path IS NOT NULL AND songs.file_path != '')
            OR CAST(songs.id AS TEXT) IN (SELECT song_id FROM playlist_songs)
            OR songs.content_uri_string IN (SELECT REPLACE(song_id, 'youtube_', 'youtube://') FROM playlist_songs)
            OR CAST(songs.id AS TEXT) IN (SELECT song_id FROM song_engagements WHERE play_count > 0)
            OR songs.content_uri_string IN (SELECT REPLACE(song_id, 'youtube_', 'youtube://') FROM song_engagements WHERE play_count > 0)
            OR (
                songs.artist_id IN (SELECT id FROM artists WHERE channel_id IS NOT NULL AND channel_id != '')
                AND songs.id NOT IN (SELECT related_song_id FROM related_song_map)
            )
        )
        WHERE ((artists.channel_id IS NOT NULL AND artists.channel_id != '') OR songs.id IS NOT NULL)
        AND artists.name LIKE '%' || :query || '%'
        ORDER BY artists.name ASC
    """)
    fun searchArtists(query: String): Flow<List<ArtistEntity>>

    @Query("SELECT COUNT(*) FROM artists")
    fun getArtistCount(): Flow<Int>

    // Version of getArtists that returns a List for one-shot reads
    @Query("""
        SELECT DISTINCT artists.* FROM artists
        LEFT JOIN songs ON artists.id = songs.artist_id AND (
            songs.source_type = 0
            OR songs.is_favorite = 1
            OR (songs.file_path IS NOT NULL AND songs.file_path != '')
            OR CAST(songs.id AS TEXT) IN (SELECT song_id FROM playlist_songs)
            OR songs.content_uri_string IN (SELECT REPLACE(song_id, 'youtube_', 'youtube://') FROM playlist_songs)
            OR CAST(songs.id AS TEXT) IN (SELECT song_id FROM song_engagements WHERE play_count > 0)
            OR songs.content_uri_string IN (SELECT REPLACE(song_id, 'youtube_', 'youtube://') FROM song_engagements WHERE play_count > 0)
            OR (
                songs.artist_id IN (SELECT id FROM artists WHERE channel_id IS NOT NULL AND channel_id != '')
                AND songs.id NOT IN (SELECT related_song_id FROM related_song_map)
            )
        )
        WHERE (artists.channel_id IS NOT NULL AND artists.channel_id != '')
           OR (songs.id IS NOT NULL AND (:applyDirectoryFilter = 0 OR songs.id < 0 OR songs.parent_directory_path IN (:allowedParentDirs)))
        ORDER BY artists.name ASC
    """)
    suspend fun getAllArtistsList(
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean
    ): List<ArtistEntity>

    /**
     * Unfiltered list of all artists (one-shot).
     */
    @Query("SELECT * FROM artists ORDER BY name ASC")
    suspend fun getAllArtistsListRaw(): List<ArtistEntity>

    @Query("""
        SELECT artists.id, artists.name, artists.image_url, artists.custom_image_uri,
               artists.channel_id, artists.in_library, COUNT(DISTINCT songs.id) AS track_count
        FROM artists
        LEFT JOIN song_artist_cross_ref ON song_artist_cross_ref.artist_id = artists.id
        LEFT JOIN songs ON song_artist_cross_ref.song_id = songs.id AND (
            songs.source_type = 0
            OR songs.is_favorite = 1
            OR (songs.file_path IS NOT NULL AND songs.file_path != '')
            OR CAST(songs.id AS TEXT) IN (SELECT song_id FROM playlist_songs)
            OR songs.content_uri_string IN (SELECT REPLACE(song_id, 'youtube_', 'youtube://') FROM playlist_songs)
            OR CAST(songs.id AS TEXT) IN (SELECT song_id FROM song_engagements WHERE play_count > 0)
            OR songs.content_uri_string IN (SELECT REPLACE(song_id, 'youtube_', 'youtube://') FROM song_engagements WHERE play_count > 0)
            OR (
                songs.artist_id IN (SELECT id FROM artists WHERE channel_id IS NOT NULL AND channel_id != '')
                AND songs.id NOT IN (SELECT related_song_id FROM related_song_map)
            )
        )
        WHERE ((artists.channel_id IS NOT NULL AND artists.channel_id != '')
           OR (songs.id IS NOT NULL AND (:applyDirectoryFilter = 0 OR songs.id < 0 OR songs.parent_directory_path IN (:allowedParentDirs))))
        AND artists.name LIKE '%' || :query || '%'
        GROUP BY artists.id
        ORDER BY artists.name ASC
    """)
    fun searchArtists(
        query: String,
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean
    ): Flow<List<ArtistEntity>>

    // --- Artist Image Operations ---
    @Query("SELECT image_url FROM artists WHERE id = :artistId")
    suspend fun getArtistImageUrl(artistId: Long): String?

    @Query("SELECT image_url FROM artists WHERE LOWER(TRIM(name)) = LOWER(TRIM(:name)) LIMIT 1")
    suspend fun getArtistImageUrlByNormalizedName(name: String): String?

    @Query("UPDATE artists SET image_url = :imageUrl WHERE id = :artistId")
    suspend fun updateArtistImageUrl(artistId: Long, imageUrl: String)

    @Query("SELECT id FROM artists WHERE name = :name LIMIT 1")
    suspend fun getArtistIdByName(name: String): Long?

    @Query("SELECT id FROM artists WHERE LOWER(TRIM(name)) = LOWER(TRIM(:name)) LIMIT 1")
    suspend fun getArtistIdByNormalizedName(name: String): Long?

    @Query("SELECT MAX(id) FROM artists")
    suspend fun getMaxArtistId(): Long?

    // --- Artist Custom Image Operations ---
    @Query("UPDATE artists SET custom_image_uri = :uri WHERE id = :artistId")
    suspend fun updateArtistCustomImage(artistId: Long, uri: String?)

    @Query("SELECT custom_image_uri FROM artists WHERE id = :artistId")
    suspend fun getArtistCustomImage(artistId: Long): String?

    // --- Genre Queries ---
    // Example: Get all songs for a specific genre
    @Query("""
        SELECT id
        FROM songs
        WHERE (:applyDirectoryFilter = 0 OR id < 0 OR parent_directory_path IN (:allowedParentDirs))
        AND genre LIKE :genreName
        ORDER BY title ASC
    """)
    fun getSongIdsByGenreFlow(
        genreName: String,
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean
    ): Flow<List<Long>>

    fun getSongsByGenre(
        genreName: String,
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean
    ): Flow<List<SongEntity>> = getSongIdsByGenreFlow(
        genreName = genreName,
        allowedParentDirs = allowedParentDirs,
        applyDirectoryFilter = applyDirectoryFilter
    ).map { ids ->
        if (ids.isEmpty()) emptyList()
        else {
            val byId = getSongsByIdsListSimple(ids).associateBy { it.id }
            ids.mapNotNull { byId[it] }
        }
    }

    @Query("""
        SELECT id
        FROM songs
        WHERE (:applyDirectoryFilter = 0 OR id < 0 OR parent_directory_path IN (:allowedParentDirs))
        AND (genre IS NULL OR genre = '')
        ORDER BY title ASC
    """)
    fun getSongIdsWithNullGenreFlow(
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean
    ): Flow<List<Long>>

    fun getSongsWithNullGenre(
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean
    ): Flow<List<SongEntity>> = getSongIdsWithNullGenreFlow(
        allowedParentDirs = allowedParentDirs,
        applyDirectoryFilter = applyDirectoryFilter
    ).map { ids ->
        if (ids.isEmpty()) emptyList()
        else {
            val byId = getSongsByIdsListSimple(ids).associateBy { it.id }
            ids.mapNotNull { byId[it] }
        }
    }

    // Example: Get all unique genre names
    @Query("SELECT DISTINCT genre FROM songs WHERE genre IS NOT NULL AND genre != '' ORDER BY genre ASC")
    fun getUniqueGenres(): Flow<List<String>>

    @Query("""
        SELECT DISTINCT genre FROM songs
        WHERE genre IS NOT NULL AND genre != ''
        AND (:applyDirectoryFilter = 0 OR id < 0 OR parent_directory_path IN (:allowedParentDirs))
        ORDER BY genre ASC
    """)
    fun getUniqueGenres(
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean
    ): Flow<List<String>>

    @Query("""
        SELECT EXISTS(
            SELECT 1 FROM songs
            WHERE (:applyDirectoryFilter = 0 OR id < 0 OR parent_directory_path IN (:allowedParentDirs))
            AND (genre IS NULL OR genre = '')
        )
    """)
    fun hasUnknownGenre(
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean
    ): Flow<Boolean>

    // --- Combined Queries (Potentially useful for more complex scenarios) ---
    // E.g., Get all album art URIs from songs (could be useful for theme preloading from SSoT)
    @Query("SELECT DISTINCT album_art_uri_string FROM songs WHERE album_art_uri_string IS NOT NULL")
    fun getAllUniqueAlbumArtUrisFromSongs(): Flow<List<String>>

    @Query("DELETE FROM albums WHERE NOT EXISTS (SELECT 1 FROM songs WHERE songs.album_id = albums.id)")
    suspend fun deleteOrphanedAlbums()

    @Query("""
        DELETE FROM artists 
        WHERE NOT EXISTS (SELECT 1 FROM song_artist_cross_ref WHERE song_artist_cross_ref.artist_id = artists.id)
          AND NOT EXISTS (SELECT 1 FROM songs WHERE songs.artist_id = artists.id)
          AND NOT EXISTS (SELECT 1 FROM albums WHERE albums.artist_id = artists.id)
    """)
    suspend fun deleteOrphanedArtists()

    // --- Favorite Operations ---
    @Query("UPDATE songs SET is_favorite = :isFavorite WHERE id = :songId")
    suspend fun setFavoriteStatus(songId: Long, isFavorite: Boolean)

    @Query("SELECT is_favorite FROM songs WHERE id = :songId")
    suspend fun getFavoriteStatus(songId: Long): Boolean?

    // Transaction to toggle favorite status
    @Transaction
    suspend fun toggleFavoriteStatus(songId: Long): Boolean {
        val currentStatus = getFavoriteStatus(songId) ?: false
        val newStatus = !currentStatus
        setFavoriteStatus(songId, newStatus)
        if (newStatus) {
            upsertFavoriteSync(songId, System.currentTimeMillis())
        } else {
            deleteFavoriteSync(songId)
        }
        return newStatus
    }

    @Query("INSERT OR REPLACE INTO favorites (songId, isFavorite, timestamp) VALUES (:songId, 1, :timestamp)")
    suspend fun upsertFavoriteSync(songId: Long, timestamp: Long)

    @Query("DELETE FROM favorites WHERE songId = :songId")
    suspend fun deleteFavoriteSync(songId: Long)

    @Query("""
        UPDATE songs
        SET title = :title,
            artist_name = :artist,
            artist_id = :artistId,
            artists_json = :artistsJson,
            album_name = :album,
            genre = :genre,
            track_number = :trackNumber,
            disc_number = :discNumber
        WHERE id = :songId
    """)
    suspend fun updateSongMetadata(
        songId: Long,
        title: String,
        artist: String,
        artistId: Long,
        artistsJson: String?,
        album: String,
        genre: String?,
        trackNumber: Int,
        discNumber: Int?
    )

    @Transaction
    suspend fun updateSongMetadataAndArtistLinks(
        songId: Long,
        title: String,
        artist: String,
        artistId: Long,
        artistsJson: String?,
        album: String,
        genre: String?,
        trackNumber: Int,
        discNumber: Int?,
        artistsToEnsure: List<ArtistEntity>,
        crossRefs: List<SongArtistCrossRef>
    ) {
        if (artistsToEnsure.isNotEmpty()) {
            insertArtistsIgnoreConflicts(artistsToEnsure)
        }

        updateSongMetadata(
            songId = songId,
            title = title,
            artist = artist,
            artistId = artistId,
            artistsJson = artistsJson,
            album = album,
            genre = genre,
            trackNumber = trackNumber,
            discNumber = discNumber
        )

        deleteCrossRefsForSong(songId)
        if (crossRefs.isNotEmpty()) {
            crossRefs.chunked(CROSS_REF_BATCH_SIZE).forEach { chunk ->
                insertSongArtistCrossRefs(chunk)
            }
        }

        deleteOrphanedArtists()
    }

    @Query("UPDATE songs SET album_art_uri_string = :albumArtUri WHERE id = :songId")
    suspend fun updateSongAlbumArt(songId: Long, albumArtUri: String?)

    @Query("UPDATE songs SET lyrics = :lyrics WHERE id = :songId")
    suspend fun updateLyrics(songId: Long, lyrics: String)

    @Query("UPDATE songs SET lyrics = NULL WHERE id = :songId")
    suspend fun resetLyrics(songId: Long)

    @Query("UPDATE songs SET lyrics = NULL")
    suspend fun resetAllLyrics()

    @Transaction
    suspend fun getAllSongsList(): List<SongEntity> {
        val allIds = getAllSongIds()
        if (allIds.isEmpty()) return emptyList()
        return getSongsByIdsListSimple(allIds)
    }

    @Query("SELECT id, title, artist_name, album_name, duration FROM songs WHERE source_type = 0")
    suspend fun getAllLocalSongSummaries(): List<SongSummary>

    @Query("SELECT album_art_uri_string FROM songs WHERE id=:id")
    suspend fun getAlbumArtUriById(id: Long) : String?

    @Query("DELETE FROM songs WHERE id=:id")
    suspend fun deleteById(id: Long)

    @Query("""
    SELECT mime_type AS mimeType,
           bitrate,
           sample_rate AS sampleRate
    FROM songs
    WHERE id = :id
    """)
    suspend fun getAudioMetadataById(id: Long): AudioMeta?

    // ===== Song-Artist Cross Reference (Junction Table) Operations =====

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertSongArtistCrossRefs(crossRefs: List<SongArtistCrossRef>)

    @Query("SELECT * FROM song_artist_cross_ref")
    fun getAllSongArtistCrossRefs(): Flow<List<SongArtistCrossRef>>

    @Query("SELECT * FROM song_artist_cross_ref")
    suspend fun getAllSongArtistCrossRefsList(): List<SongArtistCrossRef>

    @Query("DELETE FROM song_artist_cross_ref")
    suspend fun clearAllSongArtistCrossRefs()

    @Query("DELETE FROM song_artist_cross_ref WHERE song_id = :songId")
    suspend fun deleteCrossRefsForSong(songId: Long)

    @Query("DELETE FROM song_artist_cross_ref WHERE artist_id = :artistId")
    suspend fun deleteCrossRefsForArtist(artistId: Long)

    /**
     * Get all artists for a specific song using the junction table.
     */
    @Query("""
        SELECT artists.* FROM artists
        INNER JOIN song_artist_cross_ref ON artists.id = song_artist_cross_ref.artist_id
        WHERE song_artist_cross_ref.song_id = :songId
        ORDER BY song_artist_cross_ref.is_primary DESC, artists.name ASC
    """)
    fun getArtistsForSong(songId: Long): Flow<List<ArtistEntity>>

    /**
     * Get all artists for a specific song (one-shot).
     */
    @Query("""
        SELECT artists.* FROM artists
        INNER JOIN song_artist_cross_ref ON artists.id = song_artist_cross_ref.artist_id
        WHERE song_artist_cross_ref.song_id = :songId
        ORDER BY song_artist_cross_ref.is_primary DESC, artists.name ASC
    """)
    suspend fun getArtistsForSongList(songId: Long): List<ArtistEntity>

    /**
     * Get all songs for a specific artist using the junction table.
     */
    @Query("""
        SELECT songs.id
        FROM songs
        INNER JOIN song_artist_cross_ref ON songs.id = song_artist_cross_ref.song_id
        WHERE song_artist_cross_ref.artist_id = :artistId
        ORDER BY songs.title ASC
    """)
    fun getSongIdsForArtistFlow(artistId: Long): Flow<List<Long>>

    fun getSongsForArtist(artistId: Long): Flow<List<SongEntity>> =
        getSongIdsForArtistFlow(artistId).map { ids ->
            if (ids.isEmpty()) emptyList()
            else {
                val byId = getSongsByIdsListSimple(ids).associateBy { it.id }
                ids.mapNotNull { byId[it] }
            }
        }

    @Query("""
        SELECT DISTINCT songs.id
        FROM songs
        LEFT JOIN song_artist_cross_ref ON songs.id = song_artist_cross_ref.song_id
        LEFT JOIN artists ON artists.id = song_artist_cross_ref.artist_id
        WHERE (songs.source_type = 0 OR (songs.file_path IS NOT NULL AND songs.file_path != ''))
        AND (
            songs.artist_id = :artistId
            OR song_artist_cross_ref.artist_id = :artistId
            OR (:artistName != '' AND LOWER(TRIM(artists.name)) = LOWER(TRIM(:artistName)))
            OR (:artistName != '' AND LOWER(TRIM(songs.artist_name)) = LOWER(TRIM(:artistName)))
        )
        ORDER BY songs.title COLLATE NOCASE ASC
    """)
    fun getLocalSongIdsForArtistFlow(artistId: Long, artistName: String): Flow<List<Long>>

    fun getLocalSongsForArtist(artistId: Long, artistName: String): Flow<List<SongEntity>> =
        getLocalSongIdsForArtistFlow(artistId, artistName).map { ids ->
            if (ids.isEmpty()) emptyList()
            else {
                val byId = getSongsByIdsListSimple(ids).associateBy { it.id }
                ids.mapNotNull { byId[it] }
            }
        }

    /**
     * Get all songs for a specific artist (one-shot).
     */
    @Query("""
        SELECT songs.id
        FROM songs
        INNER JOIN song_artist_cross_ref ON songs.id = song_artist_cross_ref.song_id
        WHERE song_artist_cross_ref.artist_id = :artistId
        ORDER BY songs.title ASC
    """)
    suspend fun getSongIdsForArtistList(artistId: Long): List<Long>

    @Transaction
    suspend fun getSongsForArtistList(artistId: Long): List<SongEntity> {
        val ids = getSongIdsForArtistList(artistId)
        if (ids.isEmpty()) return emptyList()
        val byId = getSongsByIdsListSimple(ids).associateBy { it.id }
        return ids.mapNotNull { byId[it] }
    }

    /**
     * Get the cross-references for a specific song.
     */
    @Query("SELECT * FROM song_artist_cross_ref WHERE song_id = :songId")
    suspend fun getCrossRefsForSong(songId: Long): List<SongArtistCrossRef>

    /**
     * Get the primary artist for a song.
     */
    @Query("""
        SELECT artists.id AS artist_id, artists.name FROM artists
        INNER JOIN song_artist_cross_ref ON artists.id = song_artist_cross_ref.artist_id
        WHERE song_artist_cross_ref.song_id = :songId AND song_artist_cross_ref.is_primary = 1
        LIMIT 1
    """)
    suspend fun getPrimaryArtistForSong(songId: Long): PrimaryArtistInfo?

    /**
     * Get song count for an artist from the junction table.
     */
    @Query("SELECT COUNT(*) FROM song_artist_cross_ref WHERE artist_id = :artistId")
    suspend fun getSongCountForArtist(artistId: Long): Int

    /**
     * Get all artists with their song counts computed from the junction table.
     */
    @Query("""
        SELECT artists.id, artists.name, artists.image_url, artists.custom_image_uri,
               artists.channel_id, artists.in_library, COUNT(DISTINCT song_artist_cross_ref.song_id) AS track_count
        FROM artists
        LEFT JOIN song_artist_cross_ref ON artists.id = song_artist_cross_ref.artist_id
        GROUP BY artists.id
        ORDER BY artists.name ASC
    """)
    fun getArtistsWithSongCounts(): Flow<List<ArtistEntity>>

    /**
     * Get all artists with song counts, filtered by allowed directories.
     */
    @Query("""
        SELECT artists.id, artists.name, artists.image_url, artists.custom_image_uri,
               artists.channel_id, artists.in_library, COUNT(DISTINCT songs.id) AS track_count
        FROM songs
        INNER JOIN song_artist_cross_ref ON song_artist_cross_ref.song_id = songs.id
        INNER JOIN artists ON artists.id = song_artist_cross_ref.artist_id
        WHERE (:applyDirectoryFilter = 0 OR songs.id < 0 OR songs.parent_directory_path IN (:allowedParentDirs))
        AND (
            :filterMode = 0
            OR (
                :filterMode = 1
                AND (songs.source_type = 0 OR (songs.file_path IS NOT NULL AND songs.file_path != ''))
            )
            OR (
                :filterMode = 2
                AND songs.source_type != 0
            )
            OR (
                :filterMode = 3
                AND (songs.file_path IS NOT NULL AND songs.file_path != '')
            )
        )
        GROUP BY artists.id
        ORDER BY artists.name ASC
    """)
    fun getArtistsWithSongCountsFiltered(
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean,
        filterMode: Int
    ): Flow<List<ArtistEntity>>

    /**
     * Clear all music data including cross-references.
     */
    @Transaction
    suspend fun clearAllMusicDataWithCrossRefs() {
        clearAllSongArtistCrossRefs()
        clearAllSongs()
        clearAllAlbums()
        clearAllArtists()
    }

    /**
     * Insert music data with cross-references in a single transaction.
     * Uses chunked inserts for cross-refs to avoid SQLite variable limits.
     */
    @Transaction
    suspend fun insertMusicDataWithCrossRefs(
        songs: List<SongEntity>,
        albums: List<AlbumEntity>,
        artists: List<ArtistEntity>,
        crossRefs: List<SongArtistCrossRef>
    ) {
        insertArtists(artists)
        insertAlbums(albums)
        insertSongs(songs)
        // Insert cross-refs in chunks to avoid SQLite variable limit.
        // Each SongArtistCrossRef has 3 fields, so batch size is calculated accordingly.
        crossRefs.chunked(CROSS_REF_BATCH_SIZE).forEach { chunk ->
            insertSongArtistCrossRefs(chunk)
        }
    }

    @Transaction
    suspend fun rebuildMusicDataWithCrossRefs(
        songs: List<SongEntity>,
        albums: List<AlbumEntity>,
        artists: List<ArtistEntity>,
        crossRefs: List<SongArtistCrossRef>
    ) {
        // Save current cloud songs before clearing to prevent accidental data loss
        // Only clear if we have new songs to insert, or we are explicitly asked to REBUILD everything.
        // We handle this logic at the worker/repository level to be more precise.

        clearAllSongArtistCrossRefs()
        clearAllSongs()
        clearAllAlbums()
        clearAllArtists()

        insertArtists(artists)
        insertAlbums(albums)
        insertSongs(songs)
        crossRefs.chunked(CROSS_REF_BATCH_SIZE).forEach { chunk ->
            insertSongArtistCrossRefs(chunk)
        }
    }

    // --- Related Song Map Operations (for YouTube autoplay continuation) ---
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertRelatedSongMaps(maps: List<RelatedSongMap>)

    @Query("SELECT COUNT(*) > 0 FROM related_song_map WHERE song_id = :songId")
    suspend fun hasRelatedSongs(songId: Long): Boolean

    @Query("""
        SELECT artists_json FROM songs
        INNER JOIN favorites ON songs.id = favorites.songId AND favorites.isFavorite = 1
        WHERE songs.source_type = 7 AND artists_json IS NOT NULL
    """)
    suspend fun getFavoriteSongsArtistsJson(): List<String>

    @Query("""
        SELECT s.artists_json FROM songs s
        INNER JOIN song_engagements e ON (
            'youtube_' || SUBSTR(s.content_uri_string, 11) = e.song_id
        )
        WHERE s.source_type = 7 AND s.artists_json IS NOT NULL
        ORDER BY e.play_count DESC, e.last_played_timestamp DESC
        LIMIT 50
    """)
    suspend fun getMostPlayedYoutubeArtistsJson(): List<String>


    @Query("""
        SELECT """ + SONG_LIST_TABLE_PROJECTION + """
        FROM songs
        INNER JOIN related_song_map ON songs.id = related_song_map.related_song_id
        WHERE related_song_map.song_id = :songId
        ORDER BY RANDOM()
        LIMIT :limit
    """)
    suspend fun getRelatedSongs(songId: Long, limit: Int = 10): List<SongEntity>

    /**
     * Quick Picks: top recently-played songs weighted by play_count,
     * restricted to source types with meaningful engagement data.
     */
    @Query("""
        SELECT """ + SONG_LIST_PROJECTION + """
        FROM songs
        WHERE 
            -- Exclude all played songs and favorite songs to avoid overlap with Daily Mix
            is_favorite = 0
            AND CASE WHEN source_type = 7 THEN 'youtube_' || SUBSTR(content_uri_string, 11) ELSE CAST(id AS TEXT) END NOT IN (
                SELECT song_id
                FROM song_engagements
                WHERE play_count > 0
            )
            -- Main selection criteria for relevant unplayed discoveries
            AND (
                -- 1. The artist of the song has been played or is a favorite artist
                artist_id IN (
                    SELECT artist_id
                    FROM songs
                    WHERE is_favorite = 1 OR CASE WHEN source_type = 7 THEN 'youtube_' || SUBSTR(content_uri_string, 11) ELSE CAST(id AS TEXT) END IN (
                        SELECT song_id
                        FROM song_engagements
                        WHERE play_count > 0
                    )
                )
                -- 2. The song is related to a played or favorite song
                OR id IN (
                    SELECT related_song_id
                    FROM related_song_map
                    WHERE song_id IN (
                        SELECT id
                        FROM songs
                        WHERE is_favorite = 1 OR CASE WHEN source_type = 7 THEN 'youtube_' || SUBSTR(content_uri_string, 11) ELSE CAST(id AS TEXT) END IN (
                            SELECT song_id
                            FROM song_engagements
                            WHERE play_count > 0
                        )
                    )
                )
            )
        ORDER BY (
            CASE
                -- Prioritize related songs of favorites (highest relevance discovery)
                WHEN id IN (
                    SELECT related_song_id
                    FROM related_song_map
                    WHERE song_id IN (
                        SELECT id
                        FROM songs
                        WHERE is_favorite = 1
                    )
                ) THEN 4

                -- Songs by favorite artists
                WHEN artist_id IN (
                    SELECT artist_id
                    FROM songs
                    WHERE is_favorite = 1
                ) THEN 3

                -- Related to recently played
                WHEN id IN (
                    SELECT related_song_id
                    FROM related_song_map
                    WHERE song_id IN (
                        SELECT id
                        FROM songs
                        WHERE CASE WHEN source_type = 7 THEN 'youtube_' || SUBSTR(content_uri_string, 11) ELSE CAST(id AS TEXT) END IN (
                            SELECT song_id
                            FROM song_engagements
                            WHERE play_count > 0
                        )
                    )
                ) THEN 2

                -- Fallback
                ELSE 1
            END
        ) DESC, id DESC
        LIMIT :limit
    """)
    fun quickPicks(limit: Int = 20): Flow<List<SongEntity>>

    @Query("""
        SELECT """ + SONG_LIST_PROJECTION + """
        FROM songs
        WHERE id != :songId AND (
            -- Same artist
            artist_id = :artistId
            -- Same album
            OR album_id = :albumId
            -- Same genre
            OR (genre IS NOT NULL AND genre = :genre)
            -- Related songs
            OR id IN (
                SELECT related_song_id
                FROM related_song_map
                WHERE song_id = :songId
            )
            -- Songs in the same playlist
            OR CAST(id AS TEXT) IN (
                SELECT song_id
                FROM playlist_songs
                WHERE playlist_id IN (
                    SELECT playlist_id
                    FROM playlist_songs
                    WHERE song_id = CAST(:songId AS TEXT)
                )
            )
        )
        ORDER BY RANDOM()
        LIMIT :limit
    """)
    suspend fun getLocalRelatedSongs(
        songId: Long,
        artistId: Long,
        albumId: Long,
        genre: String?,
        limit: Int = 10
    ): List<SongEntity>


    @Query("SELECT " + SONG_LIST_PROJECTION + " FROM songs WHERE genre = :genre AND id != :excludeId ORDER BY RANDOM() LIMIT :limit")
    suspend fun getSongsByGenre(genre: String, excludeId: Long = 0, limit: Int = 10): List<SongEntity>

    @Query("SELECT " + SONG_LIST_PROJECTION + " FROM songs WHERE artist_name LIKE '%' || :artistName || '%' ORDER BY RANDOM() LIMIT :limit")
    suspend fun getSongsByArtistName(artistName: String, limit: Int = 5): List<SongEntity>

    @Query("""
        SELECT """ + SONG_LIST_PROJECTION + """
        FROM songs 
        WHERE CASE WHEN source_type = 7 THEN 'youtube_' || SUBSTR(content_uri_string, 11) ELSE CAST(id AS TEXT) END IN (
            SELECT song_id 
            FROM song_engagements 
            WHERE play_count >= 3 AND last_played_timestamp < :thirtyDaysAgo
        )
        ORDER BY RANDOM()
        LIMIT 100
    """)
    fun forgottenFavorites(thirtyDaysAgo: Long): Flow<List<SongEntity>>

    @Query("""
        SELECT """ + SONG_LIST_PROJECTION + """
        FROM songs 
        WHERE CASE WHEN source_type = 7 THEN 'youtube_' || SUBSTR(content_uri_string, 11) ELSE CAST(id AS TEXT) END = (
            SELECT song_id 
            FROM song_engagements 
            WHERE last_played_timestamp > 0 
            ORDER BY last_played_timestamp DESC 
            LIMIT 1
        )
    """)
    suspend fun getLastPlayedSong(): SongEntity?

    @Query("""
        SELECT COUNT(DISTINCT song_id) FROM song_artist_cross_ref
        INNER JOIN artists ON artists.id = song_artist_cross_ref.artist_id
        WHERE artists.name = :artistName COLLATE NOCASE
    """)
    suspend fun getLocalSongCountByArtistName(artistName: String): Int

    /**
     * Returns all artists with a YouTube channel_id, ranked by total play count across their songs.
     * Used to personalize New Release ordering (ArchiveTune pattern).
     * Returns a pair of (artistChannelId, isFavourited) ordered most-played first.
     */
    @Query("""
        SELECT
            a.channel_id AS channelId,
            COALESCE(SUM(e.play_count), 0) AS totalPlayCount,
            MAX(CASE WHEN s.is_favorite = 1 THEN 1 ELSE 0 END) AS isFavourite
        FROM artists a
        INNER JOIN song_artist_cross_ref cr ON cr.artist_id = a.id
        INNER JOIN songs s ON s.id = cr.song_id
        LEFT JOIN song_engagements e ON (
            CASE WHEN s.source_type = 7
                THEN 'youtube_' || SUBSTR(s.content_uri_string, 11)
                ELSE CAST(s.id AS TEXT)
            END = e.song_id
        )
        WHERE a.channel_id IS NOT NULL AND a.channel_id != ''
        GROUP BY a.channel_id
        ORDER BY isFavourite DESC, totalPlayCount DESC
    """)
    suspend fun getArtistsByPlayCount(): List<ArtistPlayCountRow>

    companion object {
        /**
         * SQLite has a limit on the number of variables per statement (default 999, higher in newer versions).
         * Each SongArtistCrossRef insert uses 3 variables (songId, artistId, isPrimary).
         * The batch size is calculated so that batchSize * 3 <= SQLITE_MAX_VARIABLE_NUMBER.
         */
        private const val SQLITE_MAX_VARIABLE_NUMBER = 999 // Increase if you know your SQLite version supports more
        private const val CROSS_REF_FIELDS_PER_OBJECT = 3
        val CROSS_REF_BATCH_SIZE: Int = SQLITE_MAX_VARIABLE_NUMBER / CROSS_REF_FIELDS_PER_OBJECT

        /**
         * Batch size for song inserts during incremental sync.
         * Allows database reads to interleave with writes for better UX.
         */
        const val SONG_BATCH_SIZE = 500
    }
}
