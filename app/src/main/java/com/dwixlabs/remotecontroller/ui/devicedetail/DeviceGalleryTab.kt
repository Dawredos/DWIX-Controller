package com.dwixlabs.remotecontroller.ui.devicedetail

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items as rowItems
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.dwixlabs.remotecontroller.core.designsystem.component.DwixEmptyState
import com.dwixlabs.remotecontroller.domain.model.RemoteMediaItem
import com.dwixlabs.remotecontroller.domain.model.toAlbums
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Thumbnail galeri kamera yang dikirim Agent lewat relay (frame GALLERY_MEDIA). */
@Composable
fun DeviceGalleryTab(
    media: List<RemoteMediaItem>,
    onRequestSync: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val albums = remember(media) { media.toAlbums() }
    var selectedBucketId by rememberSaveable { mutableStateOf<String?>(null) }
    // Album yang dipilih bisa hilang (mis. cache dipangkas); kembali ke "Semua".
    val activeBucketId = selectedBucketId?.takeIf { id -> albums.any { it.bucketId == id } }
    val visibleMedia = if (activeBucketId == null) media else media.filter { it.bucketId == activeBucketId }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Synced Media (${visibleMedia.size})", style = MaterialTheme.typography.titleMedium)
            FilledTonalButton(onClick = onRequestSync) {
                Icon(Icons.Outlined.Sync, contentDescription = null, modifier = Modifier.padding(end = 6.dp))
                Text("Sync")
            }
        }

        if (albums.isNotEmpty()) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item(key = "all") {
                    FilterChip(
                        selected = activeBucketId == null,
                        onClick = { selectedBucketId = null },
                        label = { Text("Semua (${media.size})") },
                    )
                }
                rowItems(albums, key = { it.bucketId }) { album ->
                    FilterChip(
                        selected = activeBucketId == album.bucketId,
                        onClick = { selectedBucketId = album.bucketId },
                        label = { Text("${album.name} (${album.itemCount})", maxLines = 1) },
                    )
                }
            }
        }

        if (media.isEmpty()) {
            DwixEmptyState(
                icon = Icons.Outlined.PhotoLibrary,
                title = "No Media Synced",
                description = "Semua album di DWIX Camera tersinkron otomatis setelah izin media diberikan. " +
                    "Minta sinkron bila belum muncul. Hanya thumbnail yang dikirim lewat relay, berkas asli tetap di perangkat.",
                actionLabel = "Request Gallery Sync",
                onAction = onRequestSync,
            )
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(110.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(visibleMedia, key = { it.mediaKey }) { item -> MediaThumbnail(item) }
            }
        }
    }
}

@Composable
private fun MediaThumbnail(item: RemoteMediaItem) {
    val bitmap by produceState<ImageBitmap?>(initialValue = null, item.thumbnailPath) {
        value = item.thumbnailPath?.let { path ->
            withContext(Dispatchers.IO) {
                runCatching { BitmapFactory.decodeFile(path)?.asImageBitmap() }.getOrNull()
            }
        }
    }
    Box(
        modifier = Modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant),
    ) {
        val image = bitmap
        if (image != null) {
            Image(
                bitmap = image,
                contentDescription = item.displayName,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Icon(
                Icons.Outlined.Image,
                contentDescription = null,
                modifier = Modifier.align(Alignment.Center),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (item.isVideo) {
            Icon(
                Icons.Outlined.PlayCircle,
                contentDescription = "Video",
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(4.dp)
                    .size(22.dp),
                tint = Color.White,
            )
        }
    }
}
