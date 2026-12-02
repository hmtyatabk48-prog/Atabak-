package com.example.ui.screens

import android.content.Intent
import android.media.MediaPlayer
import android.net.Uri
import android.widget.MediaController
import android.widget.Toast
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Collections
import androidx.compose.material.icons.rounded.Comment
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Photo
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import coil.compose.AsyncImage
import com.example.domain.model.ExtractionBatch
import com.example.domain.model.PostMetadata
import com.example.ui.theme.AmberAccent
import com.example.ui.theme.CoralPrimary
import com.example.ui.theme.EmeraldConnected
import com.example.ui.theme.IndigoSecondary
import com.example.ui.theme.PlusJakartaFontFamily
import com.example.util.InstagramUrlParser
import com.example.util.PersianDateFormatter
import kotlinx.coroutines.launch

private enum class MediaGalleryFilter(val labelFa: String) {
    ALL("همه پست‌ها"),
    VIDEO_ONLY("ویدیو و ریلز"),
    PHOTO_ONLY("عکس و آلبوم"),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExtractedPostsScreen(
    batches: List<ExtractionBatch>,
    onOpenBatchResults: (String) -> Unit,
    onDeleteBatch: (String) -> Unit,
    onRefreshMedia: suspend (ExtractionBatch) -> PostMetadata?,
    onNavigateBack: () -> Unit,
) {
    BackHandler { onNavigateBack() }
    var filter by remember { mutableStateOf(MediaGalleryFilter.ALL) }
    var selectedBatch by remember { mutableStateOf<ExtractionBatch?>(null) }

    val filteredBatches = remember(batches, filter) {
        when (filter) {
            MediaGalleryFilter.ALL -> batches
            MediaGalleryFilter.VIDEO_ONLY -> batches.filter {
                it.postMetadata?.isVideo == true || it.postType.equals("reel", ignoreCase = true)
            }
            MediaGalleryFilter.PHOTO_ONLY -> batches.filter {
                it.postMetadata?.isVideo != true && !it.postType.equals("reel", ignoreCase = true)
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "پست‌های استخراج‌شده",
                            style = MaterialTheme.typography.titleLarge,
                        )
                        Text(
                            text = "${batches.size} پست بایگانی‌شده • نمایش و پخش داخل برنامه",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = onNavigateBack,
                        modifier = Modifier.testTag("extracted_posts_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "بازگشت",
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .navigationBarsPadding(),
            contentAlignment = Alignment.TopCenter,
        ) {
            LazyColumn(
                modifier = Modifier
                    .widthIn(max = 720.dp)
                    .fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "filter_row") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        MediaGalleryFilter.entries.forEach { itemFilter ->
                            FilterChip(
                                selected = filter == itemFilter,
                                onClick = { filter = itemFilter },
                                label = { Text(itemFilter.labelFa) },
                            )
                        }
                    }
                }

                if (filteredBatches.isEmpty()) {
                    item(key = "empty_gallery") {
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = MaterialTheme.colorScheme.surface,
                            tonalElevation = 1.dp,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(28.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Collections,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                                    modifier = Modifier.size(44.dp),
                                )
                                Text(
                                    text = "پست استخراج‌شده‌ای در این بخش وجود ندارد",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    text = "هر پستی که از بخش «استخراج» یا «دستیار صف دایرکت» استخراج کنید با تصویر، ویدیو و آمار کامل اینجا ذخیره می‌شود.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                } else {
                    items(filteredBatches, key = { it.batchId }) { batch ->
                        ExtractedPostGalleryCard(
                            batch = batch,
                            onClick = { selectedBatch = batch },
                            onOpenResults = { onOpenBatchResults(batch.batchId) },
                            onDelete = { onDeleteBatch(batch.batchId) },
                        )
                    }
                }
            }
        }
    }

    val activeBatch = selectedBatch
    if (activeBatch != null) {
        PostMediaViewerDialog(
            batch = activeBatch,
            onRefreshMedia = onRefreshMedia,
            onOpenResults = {
                selectedBatch = null
                onOpenBatchResults(activeBatch.batchId)
            },
            onDismiss = { selectedBatch = null },
        )
    }
}

@Composable
private fun ExtractedPostGalleryCard(
    batch: ExtractionBatch,
    onClick: () -> Unit,
    onOpenResults: () -> Unit,
    onDelete: () -> Unit,
) {
    val meta = batch.postMetadata
    val isVideo = meta?.isVideo == true || batch.postType.equals("reel", ignoreCase = true)

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
            .testTag("extracted_post_card_${batch.shortcode}"),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(76.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center,
                ) {
                    val thumb = meta?.thumbnailUrl.orEmpty()
                    if (thumb.isNotBlank()) {
                        AsyncImage(
                            model = thumb,
                            contentDescription = "تصویر پست ${batch.shortcode}",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Icon(
                            imageVector = if (isVideo) Icons.Rounded.Movie else Icons.Rounded.Photo,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(30.dp),
                        )
                    }

                    if (isVideo) {
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.62f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = "پخش ویدیو",
                                tint = Color.White,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.width(12.dp))

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Text(
                                text = if (!meta?.ownerUsername.isNullOrBlank()) {
                                    "@${meta?.ownerUsername}"
                                } else {
                                    "/${batch.postType}/${batch.shortcode}"
                                },
                                style = MaterialTheme.typography.titleSmall,
                                fontFamily = PlusJakartaFontFamily,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = (if (isVideo) CoralPrimary else IndigoSecondary).copy(alpha = 0.14f),
                        ) {
                            Text(
                                text = if (isVideo) "ویدیو / ریلز" else "پست",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isVideo) CoralPrimary else IndigoSecondary,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            )
                        }
                    }

                    if (!meta?.caption.isNullOrBlank()) {
                        Text(
                            text = meta?.caption.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = "${batch.totalComments} کامنت • ${batch.totalReplies} پاسخ • ${batch.totalPostLikes} لایک",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    Text(
                        text = PersianDateFormatter.formatJalaliMonthDay(batch.extractedAtMillis),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                IconButton(onClick = onDelete) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "حذف پست بایگانی",
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = onClick,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isVideo) CoralPrimary else IndigoSecondary,
                        contentColor = Color.White,
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp),
                ) {
                    Icon(
                        imageVector = if (isVideo) Icons.Rounded.PlayArrow else Icons.Rounded.Photo,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (isVideo) "پخش ویدیو" else "مشاهده پست", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                FilledTonalButton(
                    onClick = onOpenResults,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.TableChart,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("جدول نتایج", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
fun PostMediaViewerDialog(
    batch: ExtractionBatch,
    onRefreshMedia: suspend (ExtractionBatch) -> PostMetadata?,
    onOpenResults: (() -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var activeMeta by remember(batch.batchId) { mutableStateOf(batch.postMetadata) }
    var isRefreshing by remember(batch.batchId) { mutableStateOf(false) }
    var isVideoBuffering by remember(batch.batchId) { mutableStateOf(true) }
    var videoPlaybackError by remember(batch.batchId) { mutableStateOf<String?>(null) }

    val isVideo = activeMeta?.isVideo == true || batch.postType.equals("reel", ignoreCase = true)
    val videoUrl = activeMeta?.videoUrl.orEmpty()
    val thumbUrl = activeMeta?.thumbnailUrl.orEmpty()

    // Automatically fetch fresh CDN media links if this older batch had no media URL saved yet
    LaunchedEffect(batch.batchId) {
        val needsFetch = activeMeta == null ||
            (isVideo && activeMeta?.videoUrl.isNullOrBlank()) ||
            (!isVideo && activeMeta?.thumbnailUrl.isNullOrBlank())
        if (needsFetch) {
            isRefreshing = true
            val fresh = runCatching { onRefreshMedia(batch) }.getOrNull()
            if (fresh != null) {
                activeMeta = fresh
                videoPlaybackError = null
            }
            isRefreshing = false
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = if (isVideo) Icons.Rounded.Movie else Icons.Rounded.Photo,
                    contentDescription = null,
                    tint = if (isVideo) CoralPrimary else IndigoSecondary,
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column {
                    Text(
                        text = if (!activeMeta?.ownerUsername.isNullOrBlank()) {
                            "@${activeMeta?.ownerUsername}"
                        } else {
                            "/${batch.postType}/${batch.shortcode}"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        fontFamily = PlusJakartaFontFamily,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = if (isVideo) "نمایشگر ویدیو و ریلز" else "نمایشگر تصویر پست",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 480.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(if (isVideo) 9f / 14f else 1f)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color.Black),
                    contentAlignment = Alignment.Center,
                ) {
                    if (isVideo && videoUrl.isNotBlank() && videoPlaybackError == null) {
                        AndroidView(
                            factory = { ctx ->
                                VideoView(ctx).apply {
                                    val controller = MediaController(ctx)
                                    controller.setAnchorView(this)
                                    setMediaController(controller)
                                    setOnPreparedListener { mp ->
                                        isVideoBuffering = false
                                        mp.isLooping = true
                                        start()
                                    }
                                    setOnErrorListener { _, what, extra ->
                                        isVideoBuffering = false
                                        videoPlaybackError = "لینک ویدیو منقضی شده یا قابل پخش نیست (کد $what/$extra). دکمه «بروزرسانی لینک و پخش» را بزنید."
                                        true
                                    }
                                    setVideoURI(Uri.parse(videoUrl))
                                    requestFocus()
                                }
                            },
                            update = { vv ->
                                if (vv.tag != videoUrl) {
                                    vv.tag = videoUrl
                                    isVideoBuffering = true
                                    vv.setVideoURI(Uri.parse(videoUrl))
                                    vv.start()
                                }
                            },
                            modifier = Modifier.fillMaxSize(),
                        )
                        if (isVideoBuffering) {
                            CircularProgressIndicator(color = Color.White)
                        }
                    } else if (thumbUrl.isNotBlank()) {
                        AsyncImage(
                            model = thumbUrl,
                            contentDescription = "تصویر پست ${batch.shortcode}",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else if (!isRefreshing) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(16.dp),
                        ) {
                            Icon(
                                imageVector = if (isVideo) Icons.Rounded.Movie else Icons.Rounded.Photo,
                                contentDescription = null,
                                tint = Color.White.copy(alpha = 0.7f),
                                modifier = Modifier.size(36.dp),
                            )
                            Text(
                                text = "فایل مدیا یافت نشد",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.85f),
                            )
                        }
                    }

                    if (isRefreshing) {
                        CircularProgressIndicator(color = Color.White)
                    }
                }

                if (videoPlaybackError != null) {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = videoPlaybackError.orEmpty(),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                }

                if (isVideo) {
                    FilledTonalButton(
                        onClick = {
                            scope.launch {
                                isRefreshing = true
                                videoPlaybackError = null
                                isVideoBuffering = true
                                val fresh = runCatching { onRefreshMedia(batch) }.getOrNull()
                                if (fresh != null) {
                                    activeMeta = fresh
                                    if (fresh.videoUrl.isBlank()) {
                                        videoPlaybackError = "لینک مستقیم ویدیو در پاسخ اینستاگرام موجود نبود؛ از «باز کردن در اینستاگرام» استفاده کنید."
                                    }
                                } else {
                                    Toast.makeText(context, "دریافت لینک تازه ناموفق بود", Toast.LENGTH_SHORT).show()
                                }
                                isRefreshing = false
                            }
                        },
                        enabled = !isRefreshing,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp),
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("بروزرسانی لینک ویدیو و پخش مجدد")
                    }
                }

                if (!activeMeta?.caption.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = activeMeta?.caption.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = {
                            if (InstagramUrlParser.isSafeInstagramHttpsUrl(batch.postUrl)) {
                                runCatching {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(batch.postUrl)))
                                }
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp),
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("اینستاگرام", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (onOpenResults != null) {
                        Button(
                            onClick = onOpenResults,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = EmeraldConnected),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp),
                        ) {
                            Icon(Icons.Rounded.TableChart, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("جدول نتایج", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("بستن")
            }
        },
    )
}
