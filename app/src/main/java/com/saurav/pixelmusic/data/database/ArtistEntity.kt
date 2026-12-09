package com.saurav.pixelmusic.data.database

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.saurav.pixelmusic.data.model.Artist
import com.saurav.pixelmusic.utils.normalizeMetadataTextOrEmpty

@Entity(
    tableName = "artists",
    indices = [
        Index(value = ["name"], unique = false), // Índice en el nombre para búsquedas rápidas
        Index(value = ["in_library"], unique = false)
    ]
)
data class ArtistEntity(
    @PrimaryKey val id: Long,
    @ColumnInfo(name = "name") val name: String,
    @ColumnInfo(name = "track_count") val trackCount: Int,
    @ColumnInfo(name = "image_url") val imageUrl: String? = null,
    @ColumnInfo(name = "custom_image_uri") val customImageUri: String? = null,
    @ColumnInfo(name = "channel_id") val channelId: String? = null,
    @ColumnInfo(name = "in_library", defaultValue = "0") val inLibrary: Boolean = false
)

fun ArtistEntity.toArtist(): Artist {
    return Artist(
        id = this.id,
        name = this.name.normalizeMetadataTextOrEmpty(),
        songCount = this.trackCount, // El modelo Artist usa songCount, MediaStore usa NUMBER_OF_TRACKS
        imageUrl = this.imageUrl,
        customImageUri = this.customImageUri,
        channelId = this.channelId
    )
}

fun List<ArtistEntity>.toArtists(): List<Artist> {
    return this.map { it.toArtist() }
}

fun Artist.toEntity(): ArtistEntity {
    return ArtistEntity(
        id = this.id,
        name = this.name,
        trackCount = this.songCount,
        imageUrl = this.imageUrl,
        customImageUri = this.customImageUri,
        channelId = this.channelId
    )
}
