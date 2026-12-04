package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.DownloadForOffline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.ManageSearch
import androidx.compose.material.icons.rounded.PersonSearch
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.domain.model.BulkPostCommentMatch
import com.example.domain.model.BulkPostScanItemResult
import com.example.domain.model.BulkPostScanStatus
import com.example.ui.theme.AmberAccent
import com.example.ui.theme.CoralPrimary
import com.example.ui.theme.EmeraldConnected
import com.example.ui.theme.IndigoSecondary
import com.example.ui.theme.PlusJakartaFontFamily
import com.example.ui.viewmodel.BulkCommentSearchUiState
import com.example.util.InstagramUrlParser
import com.example.util.PersianDateFormatter

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun BulkCommentSearchScreen(
    state: BulkCommentSearchUiState,
    onLinksInputChange: (String) -> Unit,
    onTargetUserInputChange: (String) -> Unit,
    onIncludeLikesChange: (Boolean) -> Unit,
    onOnlyShowMatchedChange: (Boolean) -> Unit,
    onStartSearch: () -> Unit,
    onStopSearch: () -> Unit,
    onExtractPost: (String) -> Unit,
    onInspectProfile: (String) -> Unit,
    onOpenLogs: () -> Unit = {},
    onNavigateBack: () -> Unit,
) {
    BackHandler { onNavigateBack() }
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current

    val matchedPostsCount = remember(state.results) {
        state.results.count { it.status == BulkPostScanStatus.MATCHED }
    }
    val totalMatchesCount = remember(state.results) {
        state.results.sumOf { it.matches.size }
    }
    val scannedPostsCount = remember(state.results) {
        state.results.count {
            it.status == BulkPostScanStatus.MATCHED ||
                it.status == BulkPostScanStatus.NOT_FOUND ||
                it.status == BulkPostScanStatus.ERROR
        }
    }
    val displayedResults = remember(state.results, state.onlyShowMatched) {
        if (state.onlyShowMatched) {
            state.results.filter { it.status == BulkPostScanStatus.MATCHED }
        } else {
            state.results
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "جستجوی کامنت کاربر در چند پست",
                            style = MaterialTheme.typography.titleLarge,
                        )
                        Text(
                            text = "اسکن همزمان لینک‌های متعدد برای یافتن کامنت‌ها و پاسخ‌های کاربر هدف",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = onNavigateBack,
                        modifier = Modifier.testTag("bulk_search_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "بازگشت",
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = onOpenLogs,
                        modifier = Modifier.testTag("bulk_search_logs_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.BugReport,
                            contentDescription = "مشاهده لاگر",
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
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                item(key = "input_card") {
                    Surface(
                        shape = RoundedCornerShape(22.dp),
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 2.dp,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(CircleShape)
                                        .background(IndigoSecondary.copy(alpha = 0.14f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ManageSearch,
                                        contentDescription = null,
                                        tint = IndigoSecondary,
                                    )
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "لینک پست‌ها و کاربر هدف",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    Text(
                                        text = "چندین لینک پست یا ریلز را در خطوط جداگانه وارد کنید تا تک‌تک بررسی شوند",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "لینک پست‌ها / ریلزها:",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                TextButton(
                                    onClick = {
                                        val clip = clipboard.getText()?.text.orEmpty().trim()
                                        if (clip.isNotEmpty()) {
                                            val next = if (state.linksInput.isBlank()) clip else "${state.linksInput.trimEnd()}\n$clip"
                                            onLinksInputChange(next)
                                        }
                                    },
                                    enabled = !state.isScanning,
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ContentPaste,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("چسباندن لینک")
                                }
                            }

                            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                OutlinedTextField(
                                    value = state.linksInput,
                                    onValueChange = onLinksInputChange,
                                    placeholder = {
                                        Text(
                                            text = "https://www.instagram.com/p/...\nhttps://www.instagram.com/reel/...",
                                            fontFamily = PlusJakartaFontFamily,
                                        )
                                    },
                                    minLines = 3,
                                    maxLines = 7,
                                    shape = RoundedCornerShape(16.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("bulk_links_input"),
                                )

                                OutlinedTextField(
                                    value = state.targetUserInput,
                                    onValueChange = onTargetUserInputChange,
                                    label = { Text("کاربر هدف (@username، لینک پیج یا آیدی عددی)") },
                                    placeholder = {
                                        Text(
                                            text = "@username یا 123456789",
                                            fontFamily = PlusJakartaFontFamily,
                                        )
                                    },
                                    singleLine = true,
                                    trailingIcon = {
                                        if (state.targetUserInput.isNotEmpty()) {
                                            IconButton(onClick = { onTargetUserInputChange("") }) {
                                                Icon(Icons.Rounded.Clear, contentDescription = "پاک کردن")
                                            }
                                        }
                                    },
                                    shape = RoundedCornerShape(16.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("bulk_target_user_input"),
                                )
                            }

                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "بررسی لایک‌های پست همزمان",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                        Text(
                                            text = "علاوه بر کامنت‌ها و پاسخ‌ها، لیست لایک‌کنندگان پست هم بررسی شود",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Switch(
                                        checked = state.includePostLikes,
                                        onCheckedChange = onIncludeLikesChange,
                                        enabled = !state.isScanning,
                                        modifier = Modifier.testTag("bulk_include_likes_switch"),
                                    )
                                }
                            }

                            AnimatedVisibility(visible = state.error != null) {
                                Surface(
                                    color = MaterialTheme.colorScheme.errorContainer,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(modifier = Modifier.padding(12.dp)) {
                                        Text(
                                            text = state.error.orEmpty(),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onErrorContainer,
                                        )
                                        TextButton(onClick = onOpenLogs) {
                                            Text("مشاهده لاگر (دلیل دقیق خطا)")
                                        }
                                    }
                                }
                            }

                            if (state.isScanning) {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    val total = state.results.size.coerceAtLeast(1)
                                    LinearProgressIndicator(
                                        progress = { (scannedPostsCount.toFloat() / total.toFloat()).coerceIn(0f, 1f) },
                                        color = IndigoSecondary,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(6.dp)
                                            .clip(RoundedCornerShape(50)),
                                    )
                                    Text(
                                        text = "در حال بررسی $scannedPostsCount از ${state.results.size} پست… ($totalMatchesCount مورد پیدا شده)",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = IndigoSecondary,
                                    )
                                    OutlinedButton(
                                        onClick = onStopSearch,
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .defaultMinSize(minHeight = 48.dp)
                                            .testTag("bulk_search_stop_button"),
                                    ) {
                                        Icon(Icons.Rounded.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("توقف اسکن و حفظ نتایج فعلی")
                                    }
                                }
                            } else {
                                Button(
                                    onClick = onStartSearch,
                                    shape = RoundedCornerShape(14.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = IndigoSecondary,
                                        contentColor = Color.White,
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = 52.dp)
                                        .testTag("bulk_search_start_button"),
                                ) {
                                    Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(20.dp))
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("شروع جستجوی کامنت در پست‌ها")
                                }
                            }
                        }
                    }
                }

                // Target User & Scan Summary Card
                state.targetProfile?.let { profile ->
                    item(key = "target_summary") {
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = MaterialTheme.colorScheme.surface,
                            tonalElevation = 2.dp,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    ThumbnailAvatar(profile.profilePicUrlHd, profile.username, 48.dp)
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "@${profile.username}",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontFamily = PlusJakartaFontFamily,
                                            fontWeight = FontWeight.Bold,
                                        )
                                        Text(
                                            text = "آیدی عددی: ${profile.userId.ifBlank { "نامشخص" }}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                    OutlinedButton(
                                        onClick = { onInspectProfile(profile.username.ifBlank { profile.userId }) },
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                                    ) {
                                        Icon(Icons.Rounded.PersonSearch, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("استعلام پیج", style = MaterialTheme.typography.labelMedium)
                                    }
                                }

                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    BulkStatChip("کل پست‌ها", state.results.size, IndigoSecondary)
                                    BulkStatChip("بررسی‌شده", scannedPostsCount, AmberAccent)
                                    BulkStatChip("پست با تطابق", matchedPostsCount, EmeraldConnected)
                                    BulkStatChip("کل موارد یافت‌شده", totalMatchesCount, CoralPrimary)
                                }
                            }
                        }
                    }
                }

                // Filter Chips
                if (state.results.isNotEmpty()) {
                    item(key = "result_filters") {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            FilterChip(
                                selected = !state.onlyShowMatched,
                                onClick = { onOnlyShowMatchedChange(false) },
                                label = { Text("همه لینک‌ها (${state.results.size})") },
                            )
                            FilterChip(
                                selected = state.onlyShowMatched,
                                onClick = { onOnlyShowMatchedChange(true) },
                                label = { Text("فقط موارد یافت‌شده ($matchedPostsCount)") },
                            )
                        }
                    }

                    if (displayedResults.isEmpty()) {
                        item(key = "empty_filtered") {
                            Surface(
                                shape = RoundedCornerShape(18.dp),
                                color = MaterialTheme.colorScheme.surface,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = "هنوز کامنت یا لایکی از کاربر هدف در این فیلتر یافت نشده است.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(18.dp),
                                )
                            }
                        }
                    } else {
                        items(
                            items = displayedResults,
                            key = { it.shortcode + "_" + it.postType },
                        ) { item ->
                            BulkPostResultCard(
                                item = item,
                                onExtractPost = { onExtractPost(item.postUrl) },
                                onCopyLink = { url ->
                                    clipboard.setText(AnnotatedString(url))
                                    Toast.makeText(context, "لینک مستقیم کپی شد", Toast.LENGTH_SHORT).show()
                                },
                                onOpenExternal = { url ->
                                    if (InstagramUrlParser.isSafeInstagramHttpsUrl(url)) {
                                        runCatching {
                                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                        }
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BulkStatChip(label: String, count: Int, accent: Color) {
    Surface(
        shape = RoundedCornerShape(50),
        color = accent.copy(alpha = 0.13f),
    ) {
        Text(
            text = "$label: ${PersianDateFormatter.formatCount(count)}",
            style = MaterialTheme.typography.labelSmall,
            color = accent,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
        )
    }
}

@Composable
private fun BulkPostResultCard(
    item: BulkPostScanItemResult,
    onExtractPost: () -> Unit,
    onCopyLink: (String) -> Unit,
    onOpenExternal: (String) -> Unit,
) {
    val (statusColor, statusText) = when (item.status) {
        BulkPostScanStatus.PENDING -> MaterialTheme.colorScheme.onSurfaceVariant to "در انتظار"
        BulkPostScanStatus.SCANNING -> IndigoSecondary to "در حال بررسی…"
        BulkPostScanStatus.MATCHED -> EmeraldConnected to "یافت شد (${item.matches.size})"
        BulkPostScanStatus.NOT_FOUND -> MaterialTheme.colorScheme.onSurfaceVariant to "یافت نشد"
        BulkPostScanStatus.ERROR -> CoralPrimary to "خطا در دریافت"
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = if (item.status == BulkPostScanStatus.MATCHED) 2.dp else 1.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Text(
                            text = "/${item.postType}/${item.shortcode}",
                            style = MaterialTheme.typography.titleSmall,
                            fontFamily = PlusJakartaFontFamily,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    val subtitleParts = buildList {
                        if (item.postOwnerUsername.isNotBlank()) add("@${item.postOwnerUsername}")
                        if (item.scannedCommentCount > 0) add("${item.scannedCommentCount} کامنت بررسی‌شده")
                    }
                    if (subtitleParts.isNotEmpty()) {
                        Text(
                            text = subtitleParts.joinToString(" • "),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                Surface(
                    shape = RoundedCornerShape(50),
                    color = statusColor.copy(alpha = 0.14f),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (item.status == BulkPostScanStatus.SCANNING) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                color = IndigoSecondary,
                                modifier = Modifier.size(12.dp),
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                        } else if (item.status == BulkPostScanStatus.MATCHED) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = EmeraldConnected,
                                modifier = Modifier.size(13.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                        } else if (item.status == BulkPostScanStatus.ERROR) {
                            Icon(
                                imageVector = Icons.Rounded.ErrorOutline,
                                contentDescription = null,
                                tint = CoralPrimary,
                                modifier = Modifier.size(13.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                        }
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.labelSmall,
                            color = statusColor,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }

            if (item.errorMessage.isNotBlank()) {
                Text(
                    text = item.errorMessage,
                    style = MaterialTheme.typography.labelSmall,
                    color = CoralPrimary,
                )
            }

            if (item.matches.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    item.matches.forEach { match ->
                        BulkMatchedCommentCard(
                            match = match,
                            onCopyLink = { onCopyLink(match.referenceUrl) },
                            onOpenExternal = { onOpenExternal(match.referenceUrl) },
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = { onOpenExternal(item.postUrl) },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("پست در اینستاگرام", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                FilledTonalButton(
                    onClick = onExtractPost,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DownloadForOffline,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("استخراج کامل این پست", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun BulkMatchedCommentCard(
    match: BulkPostCommentMatch,
    onCopyLink: () -> Unit,
    onOpenExternal: () -> Unit,
) {
    val (accent, badgeLabel, icon) = when {
        match.isPostLike -> Triple(CoralPrimary, "لایک پست", Icons.Rounded.Favorite)
        match.isReply -> Triple(AmberAccent, "پاسخ به کامنت", Icons.Rounded.Forum)
        else -> Triple(EmeraldConnected, "کامنت اصلی", Icons.Rounded.Forum)
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = accent.copy(alpha = 0.08f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(15.dp),
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = badgeLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = accent,
                        fontWeight = FontWeight.Bold,
                    )
                }
                val metaText = buildList {
                    if (match.createdAtUtc > 0L) add(PersianDateFormatter.formatCompactJalali(match.createdAtUtc))
                    if (match.likeCount > 0) add("${match.likeCount} لایک")
                }.joinToString(" • ")
                if (metaText.isNotBlank()) {
                    Text(
                        text = metaText,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (match.text.isNotBlank()) {
                Text(
                    text = match.text,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(
                    onClick = onCopyLink,
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                ) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("کپی لینک", style = MaterialTheme.typography.labelMedium)
                }
                TextButton(
                    onClick = onOpenExternal,
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                ) {
                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("مشاهده در اینستاگرام", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}
