package com.dwixlabs.remotecontroller.domain.model

/** Media dari galeri kamera yang sudah disinkronkan (hanya thumbnail, bukan berkas asli). */
data class RemoteMediaItem(
    val mediaKey: String,
    val deviceId: String,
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
