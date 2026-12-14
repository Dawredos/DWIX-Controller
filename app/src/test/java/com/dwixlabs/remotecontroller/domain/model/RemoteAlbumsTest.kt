package com.dwixlabs.remotecontroller.domain.model

import org.junit.Assert.assertEquals
import org.junit.Test

class RemoteAlbumsTest {
    private fun item(key: String, bucket: String, album: String, taken: Long, thumb: String? = null) = RemoteMediaItem(
        mediaKey = key, deviceId = "d", bucketId = bucket, albumName = album, displayName = key,
        mimeType = "image/jpeg", sizeBytes = 1, width = 1, height = 1, durationMs = null,
        dateTakenMillis = taken, thumbnailPath = thumb,
    )

    @Test
    fun groupsByBucketAndSortsByCount() {
        val albums = listOf(
            item("a", "1", "Camera", 10, "a.jpg"),
            item("b", "1", "Camera", 30, "b.jpg"),
            item("c", "2", "WhatsApp", 20),
        ).toAlbums()
        assertEquals(listOf("1", "2"), albums.map { it.bucketId })
        assertEquals(2, albums[0].itemCount)
        assertEquals("b.jpg", albums[0].coverThumbnailPath)
    }

    @Test
    fun emptyListHasNoAlbums() {
        assertEquals(emptyList<RemoteAlbum>(), emptyList<RemoteMediaItem>().toAlbums())
    }
}
