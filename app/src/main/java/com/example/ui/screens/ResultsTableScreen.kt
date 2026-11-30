package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SubdirectoryArrowLeft
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.domain.model.ExtractedItemKind
import com.example.domain.model.ExtractedRecord
import com.example.ui.theme.AmberAccent
import com.example.ui.theme.CoralPrimary
import com.example.ui.theme.IndigoSecondary
import com.example.ui.theme.PlusJakartaFontFamily
import com.example.ui.viewmodel.ResultSortOrder
import com.example.ui.viewmodel.ResultViewMode
import com.example.ui.viewmodel.ResultsUiState
import com.example.util.CsvExporter
import com.example.util.InstagramUrlParser
import com.example.util.PersianDateFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ResultsTableScreen(
    state: ResultsUiState,
    onFilterChange: (String) -> Unit,
    onKindFilterChange: (ExtractedItemKind?) -> Unit,
    onSortChange: (ResultSortOrder) -> Unit,
    onViewModeChange: (ResultViewMode) -> Unit,
    onToggleParentCollapsed: (String) -> Unit,
    onInspectInSearch: (String) -> Unit,
    onNavigateBack: () -> Unit,
) {
    BackHandler { onNavigateBack() }

    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val tableScrollState = rememberScrollState()
    var selectedRecord by remember { mutableStateOf<ExtractedRecord?>(null) }

    val exportCsvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv"),
    ) { uri ->
        val batch = state.batch ?: return@rememberLauncherForActivityResult
        if (uri != null) {
            runCatching {
                val csv = CsvExporter.toCsv(batch)
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(csv.toByteArray(Charsets.UTF_8))
                }
            }.onSuccess {
                Toast.makeText(context, "فایل اکسل (CSV) با موفقیت ذخیره شد", Toast.LENGTH_SHORT).show()
            }.onFailure {
                Toast.makeText(context, "خطا در ذخیره‌سازی فایل", Toast.LENGTH_SHORT).show()
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "نتایج استخراج",
                            style = MaterialTheme.typography.titleLarge,
                        )
                        state.batch?.let { batch ->
                            Text(
                                text = "/${batch.postType}/${batch.shortcode} • ${state.displayedItems.size} مورد",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = PlusJakartaFontFamily,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = onNavigateBack,
                        modifier = Modifier.testTag("results_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "بازگشت",
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = {
                            val next = if (state.viewMode == ResultViewMode.TABLE) {
                                ResultViewMode.TREE_CARDS
                            } else {
                                ResultViewMode.TABLE
                            }
                            onViewModeChange(next)
                        },
                        modifier = Modifier.testTag("toggle_view_mode_button"),
                    ) {
                        Icon(
                            imageVector = if (state.viewMode == ResultViewMode.TABLE) {
                                Icons.Rounded.AccountTree
                            } else {
                                Icons.Rounded.TableChart
                            },
                            contentDescription = "تغییر نمای جدول و درختی",
                        )
                    }
                    IconButton(
                        onClick = {
                            val shortcode = state.batch?.shortcode ?: "export"
                            exportCsvLauncher.launch("instacomment_$shortcode.csv")
                        },
                        enabled = state.batch != null,
                        modifier = Modifier.testTag("export_csv_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FileDownload,
                            contentDescription = "خروجی اکسل CSV",
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { innerPadding ->
        if (state.isLoading || state.batch == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(color = CoralPrimary)
            }
            return@Scaffold
        }

        val batch = state.batch

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .navigationBarsPadding(),
        ) {
            // Compact Summary Strip
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SummaryBadge("کامنت", batch.totalComments, CoralPrimary, Modifier.weight(1f))
                SummaryBadge("پاسخ", batch.totalReplies, IndigoSecondary, Modifier.weight(1f))
                SummaryBadge("لایک پست", batch.totalPostLikes, AmberAccent, Modifier.weight(1f))
                SummaryBadge("لایک کامنت", batch.totalCommentLikes, Color(0xFF9333EA), Modifier.weight(1f))
            }

            // Filter & Sort Controls
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = state.filterQuery,
                    onValueChange = onFilterChange,
                    placeholder = { Text("جستجو در نام کاربری، متن کامنت یا شناسه…") },
                    leadingIcon = {
                        Icon(imageVector = Icons.Rounded.Search, contentDescription = null)
                    },
                    trailingIcon = {
                        if (state.filterQuery.isNotEmpty()) {
                            IconButton(onClick = { onFilterChange("") }) {
                                Icon(imageVector = Icons.Rounded.Clear, contentDescription = "پاک کردن فیلتر")
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("results_filter_input"),
                )

                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    item {
                        FilterChip(
                            selected = state.kindFilter == null,
                            onClick = { onKindFilterChange(null) },
                            label = { Text("همه") },
                        )
                    }
                    items(ExtractedItemKind.entries) { kind ->
                        FilterChip(
                            selected = state.kindFilter == kind,
                            onClick = {
                                onKindFilterChange(if (state.kindFilter == kind) null else kind)
                            },
                            label = { Text(kind.labelFa) },
                        )
                    }
                    items(ResultSortOrder.entries) { order ->
                        FilterChip(
                            selected = state.sortOrder == order,
                            onClick = { onSortChange(order) },
                            label = { Text(order.labelFa) },
                        )
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            if (state.displayedItems.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "موردی با فیلتر فعلی پیدا نشد.",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else if (state.viewMode == ResultViewMode.TABLE) {
                val totalTableWidth = COL_AVATAR + COL_USER + COL_TEXT + COL_TIME + COL_LIKES + COL_REPLIES + COL_LINK + 24.dp
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .horizontalScroll(tableScrollState),
                ) {
                    Column(
                        modifier = Modifier
                            .width(totalTableWidth)
                            .fillMaxHeight(),
                    ) {
                        TableHeaderRow()
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline)

                        LazyColumn(
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("results_table_list"),
                            contentPadding = PaddingValues(bottom = 24.dp),
                        ) {
                            items(
                                items = state.displayedItems,
                                key = { it.uniqueKey },
                                contentType = { it.kind },
                            ) { record ->
                                TableDataRow(
                                    record = record,
                                    isCollapsed = record.itemId in state.collapsedParentIds,
                                    onToggleCollapse = { onToggleParentCollapsed(record.itemId) },
                                    onCopyLink = {
                                        clipboard.setText(AnnotatedString(record.referenceUrl))
                                        Toast.makeText(context, "لینک / شناسه کپی شد", Toast.LENGTH_SHORT).show()
                                    },
                                    onRowClick = { selectedRecord = record },
                                )
                                HorizontalDivider(
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
                                )
                            }
                        }
                    }
                }
            } else {
                // Smooth Tree Card View
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("results_cards_list"),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(
                        items = state.displayedItems,
                        key = { it.uniqueKey },
                        contentType = { it.kind },
                    ) { record ->
                        TreeRecordCard(
                            record = record,
                            isCollapsed = record.itemId in state.collapsedParentIds,
                            onToggleCollapse = { onToggleParentCollapsed(record.itemId) },
                            onCopyLink = {
                                clipboard.setText(AnnotatedString(record.referenceUrl))
                                Toast.makeText(context, "لینک / شناسه کپی شد", Toast.LENGTH_SHORT).show()
                            },
                            onClick = { selectedRecord = record },
                        )
                    }
                }
            }
        }
    }

    selectedRecord?.let { record ->
        RecordDetailDialog(
            record = record,
            onDismiss = { selectedRecord = null },
            onCopyLink = {
                clipboard.setText(AnnotatedString(record.referenceUrl))
                Toast.makeText(context, "لینک کپی شد", Toast.LENGTH_SHORT).show()
            },
            onInspectInSearch = {
                selectedRecord = null
                onInspectInSearch(record.referenceUrl)
            },
            onOpenExternal = {
                if (InstagramUrlParser.isSafeInstagramHttpsUrl(record.referenceUrl)) {
                    runCatching {
                        context.startActivity(
                            Intent(Intent.ACTION_VIEW, Uri.parse(record.referenceUrl)),
                        )
                    }
                }
            },
        )
    }
}

@Composable
private fun SummaryBadge(
    label: String,
    count: Int,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = accent.copy(alpha = 0.1f),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(vertical = 6.dp, horizontal = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = PersianDateFormatter.formatCount(count),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                fontFamily = PlusJakartaFontFamily,
                color = accent,
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

// Column Widths for synchronized lag-free table
private val COL_AVATAR: Dp = 56.dp
private val COL_USER: Dp = 150.dp
private val COL_TEXT: Dp = 240.dp
private val COL_TIME: Dp = 148.dp
private val COL_LIKES: Dp = 74.dp
private val COL_REPLIES: Dp = 88.dp
private val COL_LINK: Dp = 290.dp

@Composable
private fun TableHeaderRow() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HeaderCell("پروفایل", COL_AVATAR)
        HeaderCell("نام کاربری", COL_USER)
        HeaderCell("کامنت / نوع", COL_TEXT)
        HeaderCell("زمان ثبت", COL_TIME)
        HeaderCell("لایک", COL_LIKES)
        HeaderCell("پاسخ", COL_REPLIES)
        HeaderCell("شناسه / لینک کامنت", COL_LINK)
    }
}

@Composable
private fun HeaderCell(title: String, width: Dp) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier
            .width(width)
            .padding(horizontal = 6.dp),
    )
}

@Composable
private fun TableDataRow(
    record: ExtractedRecord,
    isCollapsed: Boolean,
    onToggleCollapse: () -> Unit,
    onCopyLink: () -> Unit,
    onRowClick: () -> Unit,
) {
    val isReply = record.kind == ExtractedItemKind.REPLY
    val rowBg = if (isReply) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.16f)
    } else {
        MaterialTheme.colorScheme.surface
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(rowBg)
            .clickable(onClick = onRowClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 1. Thumbnail Avatar (بندانگشتی)
        Box(
            modifier = Modifier
                .width(COL_AVATAR)
                .padding(horizontal = 4.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (isReply) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .width(3.dp)
                            .height(34.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(CoralPrimary),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    ThumbnailAvatar(record.profilePicUrl, record.username, 32.dp)
                }
            } else {
                ThumbnailAvatar(record.profilePicUrl, record.username, 38.dp)
            }
        }

        // 2. Username
        Column(
            modifier = Modifier
                .width(COL_USER)
                .padding(horizontal = 6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (isReply) {
                    Icon(
                        imageVector = Icons.Rounded.SubdirectoryArrowLeft,
                        contentDescription = "پاسخ",
                        tint = CoralPrimary,
                        modifier = Modifier.size(14.dp),
                    )
                    Spacer(modifier = Modifier.width(3.dp))
                }
                Text(
                    text = "@${record.username}",
                    style = MaterialTheme.typography.labelLarge,
                    fontFamily = PlusJakartaFontFamily,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (record.isVerified) {
                    Spacer(modifier = Modifier.width(4.dp))
                    Icon(
                        imageVector = Icons.Rounded.Verified,
                        contentDescription = "تأییدشده",
                        tint = Color(0xFF3897F0),
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
            Text(
                text = record.kind.labelFa,
                style = MaterialTheme.typography.labelSmall,
                color = if (isReply) CoralPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        // 3. Comment Text
        Text(
            text = record.text.ifBlank { "—" },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .width(COL_TEXT)
                .padding(horizontal = 6.dp),
        )

        // 4. Timestamp
        Text(
            text = if (record.createdAtUtc > 0L) {
                PersianDateFormatter.formatCompactJalali(record.createdAtUtc)
            } else {
                "—"
            },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .width(COL_TIME)
                .padding(horizontal = 6.dp),
        )

        // 5. Likes count
        Text(
            text = if (record.kind == ExtractedItemKind.POST_LIKE ||
                record.kind == ExtractedItemKind.COMMENT_LIKE
            ) {
                "❤️"
            } else {
                record.likeCount.toString()
            },
            style = MaterialTheme.typography.labelMedium,
            fontFamily = PlusJakartaFontFamily,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier
                .width(COL_LIKES)
                .padding(horizontal = 6.dp),
        )

        // 6. Reply count + collapse toggle
        Box(
            modifier = Modifier
                .width(COL_REPLIES)
                .padding(horizontal = 4.dp),
        ) {
            if (record.kind == ExtractedItemKind.COMMENT && record.replyCount > 0) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable(onClick = onToggleCollapse),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    ) {
                        Text(
                            text = "${record.replyCount}",
                            style = MaterialTheme.typography.labelMedium,
                            fontFamily = PlusJakartaFontFamily,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        Icon(
                            imageVector = if (isCollapsed) Icons.Rounded.ExpandMore else Icons.Rounded.ExpandLess,
                            contentDescription = "باز یا بسته کردن زیرمجموعه پاسخ‌ها",
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            } else {
                Text(
                    text = record.replyCount.toString(),
                    style = MaterialTheme.typography.labelMedium,
                    fontFamily = PlusJakartaFontFamily,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // 7. Reference URL / Comment ID
        Row(
            modifier = Modifier
                .width(COL_LINK)
                .padding(horizontal = 6.dp)
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onCopyLink)
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Text(
                    text = record.referenceUrl,
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = PlusJakartaFontFamily,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(modifier = Modifier.width(4.dp))
            Icon(
                imageVector = Icons.Rounded.ContentCopy,
                contentDescription = "کپی لینک",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(14.dp),
            )
        }
    }
}

@Composable
private fun TreeRecordCard(
    record: ExtractedRecord,
    isCollapsed: Boolean,
    onToggleCollapse: () -> Unit,
    onCopyLink: () -> Unit,
    onClick: () -> Unit,
) {
    val isReply = record.kind == ExtractedItemKind.REPLY

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = if (isReply) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.22f)
        } else {
            MaterialTheme.colorScheme.surface
        },
        tonalElevation = if (isReply) 0.dp else 2.dp,
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = if (isReply) 22.dp else 0.dp)
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ThumbnailAvatar(record.profilePicUrl, record.username, 38.dp)
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "@${record.username}",
                            style = MaterialTheme.typography.titleSmall,
                            fontFamily = PlusJakartaFontFamily,
                            fontWeight = FontWeight.Bold,
                        )
                        if (record.isVerified) {
                            Spacer(modifier = Modifier.width(4.dp))
                            Icon(
                                imageVector = Icons.Rounded.Verified,
                                contentDescription = "تأییدشده",
                                tint = Color(0xFF3897F0),
                                modifier = Modifier.size(15.dp),
                            )
                        }
                    }
                    Text(
                        text = if (record.createdAtUtc > 0L) {
                            PersianDateFormatter.formatTimestamp(record.createdAtUtc)
                        } else {
                            record.kind.labelFa
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                ) {
                    Text(
                        text = record.kind.labelFa,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }

            if (record.text.isNotBlank()) {
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = record.text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = "❤️ ${record.likeCount}",
                        style = MaterialTheme.typography.labelMedium,
                        fontFamily = PlusJakartaFontFamily,
                    )
                    if (record.kind == ExtractedItemKind.COMMENT && record.replyCount > 0) {
                        Text(
                            text = if (isCollapsed) "نمایش ${record.replyCount} پاسخ" else "بستن ${record.replyCount} پاسخ",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.clickable(onClick = onToggleCollapse),
                        )
                    }
                }
                IconButton(onClick = onCopyLink, modifier = Modifier.size(36.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = "کپی لینک",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

@Composable
fun ThumbnailAvatar(
    imageUrl: String,
    username: String,
    size: Dp,
) {
    if (imageUrl.isNotBlank()) {
        AsyncImage(
            model = imageUrl,
            contentDescription = "پروفایل $username",
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(size)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant),
        )
    } else {
        Box(
            modifier = Modifier
                .size(size)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.Person,
                contentDescription = "پروفایل $username",
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(size * 0.55f),
            )
        }
    }
}

@Composable
private fun RecordDetailDialog(
    record: ExtractedRecord,
    onDismiss: () -> Unit,
    onCopyLink: () -> Unit,
    onInspectInSearch: () -> Unit,
    onOpenExternal: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ThumbnailAvatar(record.profilePicUrl, record.username, 42.dp)
                Spacer(modifier = Modifier.width(10.dp))
                Column {
                    Text(
                        text = "@${record.username}",
                        style = MaterialTheme.typography.titleMedium,
                        fontFamily = PlusJakartaFontFamily,
                    )
                    Text(
                        text = record.kind.labelFa,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (record.text.isNotBlank()) {
                    Text(
                        text = record.text,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                Text(
                    text = "زمان: ${PersianDateFormatter.formatTimestamp(record.createdAtUtc)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "لایک: ${record.likeCount} • پاسخ: ${record.replyCount}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Text(
                            text = record.referenceUrl,
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = PlusJakartaFontFamily,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                }
                if (record.kind == ExtractedItemKind.COMMENT || record.kind == ExtractedItemKind.REPLY) {
                    OutlinedButton(
                        onClick = onInspectInSearch,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("باز کردن در بخش جستجو")
                    }
                }
                Button(
                    onClick = onOpenExternal,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("مشاهده در اینستاگرام")
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onCopyLink) {
                Text("کپی لینک")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("بستن")
            }
        },
    )
}
