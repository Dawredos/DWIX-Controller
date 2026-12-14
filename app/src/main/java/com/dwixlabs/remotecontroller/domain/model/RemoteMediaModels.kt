package com.dwixlabs.remotecontroller.domain.model

/** Media dari galeri kamera yang sudah disinkronkan (hanya thumbnail, bukan berkas asli). */
data class RemoteMediaItem(
    val mediaKey: String,
    val deviceId: String,
    val bucketId: String,
    val albumName: String,
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val width: Int,
    val height: Int,
    val durationMs: Long?,
    val dateTakenMillis: Long,
    val thumbnailPath: String?,
) {
    val isVideo: Boolean get() = mimeType.startsWith("video/")
}

/** Album dari galeri kamera yang sudah tersinkron, dikelompokkan per bucket. */
data class RemoteAlbum(
    val bucketId: String,
    val name: String,
    val itemCount: Int,
    val coverThumbnailPath: String?,
)

/** Kelompokkan media per album; album dengan item terbanyak lebih dulu, nama sebagai pemecah seri. */
fun List<RemoteMediaItem>.toAlbums(): List<RemoteAlbum> =
    groupBy { it.bucketId }
        .map { (bucketId, items) ->
            val newest = items.maxByOrNull { it.dateTakenMillis }
            RemoteAlbum(
                bucketId = bucketId,
                name = items.first().albumName.ifBlank { "Album" },
                itemCount = items.size,
                coverThumbnailPath = newest?.thumbnailPath,
            )
        }
        .sortedWith(compareByDescending<RemoteAlbum> { it.itemCount }.thenBy { it.name.lowercase() })
