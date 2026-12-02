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
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PersonSearch
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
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
import androidx.core.content.FileProvider
import coil.compose.AsyncImage
import com.example.domain.model.ExtractedItemKind
import com.example.domain.model.ExtractedRecord
import com.example.domain.model.ExtractionBatch
import com.example.domain.model.PostMetadata
import com.example.ui.components.PostMetadataCard
import com.example.ui.theme.AmberAccent
import com.example.ui.theme.CoralPrimary
import com.example.ui.theme.EmeraldConnected
import com.example.ui.theme.IndigoSecondary
import com.example.ui.theme.PlusJakartaFontFamily
import com.example.ui.viewmodel.ResultSortOrder
import com.example.ui.viewmodel.ResultViewMode
import com.example.ui.viewmodel.ResultsUiState
import com.example.util.CsvExporter
import com.example.util.ExcelXlsxExporter
import com.example.util.HtmlReportExporter
import com.example.util.InstagramUrlParser
import com.example.util.JsonExporter
import com.example.util.PersianDateFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private enum class ExportFormat(
    val titleFa: String,
    val subtitleFa: String,
    val extension: String,
    val mimeType: String,
    val accent: Color,
    val icon: ImageVector,
) {
    XLSX(
        titleFa = "اکسل حرفه‌ای (XLSX)",
        subtitleFa = "کاربرگ واقعی اکسل با راست‌به‌چپ فارسی و ستون‌های مرتب",
        extension = "xlsx",
        mimeType = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        accent = Color(0xFF10B981),
        icon = Icons.Rounded.TableChart,
    ),
    HTML(
        titleFa = "گزارش وب تعاملی (HTML)",
        subtitleFa = "صفحه وب انیمیشنی با جستجو، فیلتر، تم تاریک/روشن و کپی لینک",
        extension = "html",
        mimeType = "text/html",
        accent = Color(0xFFFF4D6D),
        icon = Icons.Rounded.Language,
    ),
    JSON(
        titleFa = "خروجی ساختاریافته (JSON)",
        subtitleFa = "فرمت کامل داده‌ها برای برنامه‌نویسی، بایگانی و تحلیل",
        extension = "json",
        mimeType = "application/json",
        accent = Color(0xFF7C5CFF),
        icon = Icons.Rounded.Code,
    ),
    CSV(
        titleFa = "جدول متنی (CSV)",
        subtitleFa = "فایل سبک با کدگذاری UTF-8 برای اکسل و گوگل‌شیت",
        extension = "csv",
        mimeType = "text/csv",
        accent = Color(0xFFFF9F1C),
        icon = Icons.Rounded.FileDownload,
    ),
}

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
    onInspectProfile: (String) -> Unit,
    onRefreshMedia: suspend (ExtractionBatch) -> PostMetadata? = { it.postMetadata },
    onNavigateBack: () -> Unit,
) {
    BackHandler { onNavigateBack() }

    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val coroutineScope = rememberCoroutineScope()
    val tableScrollState = rememberScrollState()
    var selectedRecord by remember { mutableStateOf<ExtractedRecord?>(null) }
    var showExportDialog by remember { mutableStateOf(false) }
    var showPostMetaBanner by remember { mutableStateOf(false) }
    var showMediaViewerDialog by remember { mutableStateOf(false) }
    var pendingSaveFormat by remember { mutableStateOf(ExportFormat.XLSX) }

    val createDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("*/*"),
    ) { uri ->
        val batch = state.batch ?: return@rememberLauncherForActivityResult
        if (uri != null) {
            coroutineScope.launch {
                val res = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri)?.use { out ->
                            when (pendingSaveFormat) {
                                ExportFormat.XLSX -> ExcelXlsxExporter.writeXlsx(batch, out)
                                ExportFormat.JSON -> out.write(JsonExporter.toJson(batch).toByteArray(Charsets.UTF_8))
                                ExportFormat.HTML -> out.write(HtmlReportExporter.toHtml(batch).toByteArray(Charsets.UTF_8))
                                ExportFormat.CSV -> out.write(CsvExporter.toCsv(batch).toByteArray(Charsets.UTF_8))
                            }
                        } ?: error("Output stream unavailable")
                    }
                }
                res.onSuccess {
                    Toast.makeText(
                        context,
                        "${pendingSaveFormat.titleFa} با موفقیت ذخیره شد",
                        Toast.LENGTH_SHORT,
                    ).show()
                }.onFailure {
                    Toast.makeText(context, "خطا در ذخیره‌سازی فایل", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    fun shareOrOpenExport(batch: ExtractionBatch, format: ExportFormat, openDirectly: Boolean) {
        coroutineScope.launch {
            val fileResult = withContext(Dispatchers.IO) {
                runCatching {
                    val dir = File(context.cacheDir, "exports").apply { mkdirs() }
                    val file = File(dir, "instacomment_${batch.shortcode}.${format.extension}")
                    file.outputStream().use { out ->
                        when (format) {
                            ExportFormat.XLSX -> ExcelXlsxExporter.writeXlsx(batch, out)
                            ExportFormat.JSON -> out.write(JsonExporter.toJson(batch).toByteArray(Charsets.UTF_8))
                            ExportFormat.HTML -> out.write(HtmlReportExporter.toHtml(batch).toByteArray(Charsets.UTF_8))
                            ExportFormat.CSV -> out.write(CsvExporter.toCsv(batch).toByteArray(Charsets.UTF_8))
                        }
                    }
                    FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                }
            }
            fileResult.onSuccess { uri ->
                val intent = if (openDirectly) {
                    Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(uri, format.mimeType)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                } else {
                    Intent(Intent.ACTION_SEND).apply {
                        type = format.mimeType
                        putExtra(Intent.EXTRA_STREAM, uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                }
                runCatching {
                    context.startActivity(
                        Intent.createChooser(
                            intent,
                            if (openDirectly) "باز کردن ${format.titleFa}" else "اشتراک‌گذاری ${format.titleFa}",
                        ),
                    )
                }.onFailure {
                    Toast.makeText(context, "برنامه‌ای برای باز کردن این فرمت یافت نشد؛ از گزینه ذخیره استفاده کنید.", Toast.LENGTH_SHORT).show()
                }
            }.onFailure {
                Toast.makeText(context, "خطا در آماده‌سازی فایل خروجی", Toast.LENGTH_SHORT).show()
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
                    if (state.batch?.postMetadata != null) {
                        IconButton(
                            onClick = { showPostMetaBanner = !showPostMetaBanner },
                            modifier = Modifier.testTag("toggle_post_meta_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Info,
                                contentDescription = "مشخصات پست",
                                tint = if (showPostMetaBanner) CoralPrimary else MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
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
                        onClick = { showExportDialog = true },
                        enabled = state.batch != null,
                        modifier = Modifier.testTag("export_menu_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FileDownload,
                            contentDescription = "خروجی اکسل، JSON و HTML",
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
            val commentLikesSum = remember(batch.items) {
                batch.items
                    .filter { it.kind == ExtractedItemKind.COMMENT || it.kind == ExtractedItemKind.REPLY }
                    .sumOf { it.likeCount }
            }
            val displayedCommentLikes = if (batch.totalCommentLikes > 0) batch.totalCommentLikes else commentLikesSum
            val commentLikesLabel = if (batch.totalCommentLikes > 0 || commentLikesSum == 0) {
                "لایک کامنت"
            } else {
                "جمع لایک کامنت"
            }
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
                SummaryBadge(commentLikesLabel, displayedCommentLikes, Color(0xFF9333EA), Modifier.weight(1f))
            }

            if (showPostMetaBanner && batch.postMetadata != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surface)
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                ) {
                    PostMetadataCard(
                        meta = batch.postMetadata,
                        onInspectOwner = onInspectProfile,
                        onCopyPostUrl = { url ->
                            clipboard.setText(AnnotatedString(url))
                            Toast.makeText(context, "لینک پست کپی شد", Toast.LENGTH_SHORT).show()
                        },
                        onWatchMedia = { showMediaViewerDialog = true },
                    )
                }
            }

            if (showMediaViewerDialog) {
                PostMediaViewerDialog(
                    batch = batch,
                    onRefreshMedia = onRefreshMedia,
                    onOpenResults = null,
                    onDismiss = { showMediaViewerDialog = false },
                )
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
                            onInspectProfile = {
                                onInspectProfile(record.username.ifBlank { record.userId })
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
                Toast.makeText(context, "لینک مستقیم کپی شد", Toast.LENGTH_SHORT).show()
            },
            onInspectProfile = {
                selectedRecord = null
                onInspectProfile(record.username.ifBlank { record.userId })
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

    if (showExportDialog && state.batch != null) {
        val batch = state.batch
        ExportFormatsDialog(
            onDismiss = { showExportDialog = false },
            onSaveFile = { format ->
                showExportDialog = false
                pendingSaveFormat = format
                createDocumentLauncher.launch("instacomment_${batch.shortcode}.${format.extension}")
            },
            onShareOrOpen = { format, openDirectly ->
                showExportDialog = false
                shareOrOpenExport(batch, format, openDirectly)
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
    onInspectProfile: () -> Unit,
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
                TextButton(
                    onClick = onInspectProfile,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PersonSearch,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "استخراج اطلاعات",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }

            if (record.referenceUrl.isNotBlank()) {
                Spacer(modifier = Modifier.height(10.dp))
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(onClick = onCopyLink),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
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
                        Spacer(modifier = Modifier.width(6.dp))
                        Icon(
                            imageVector = Icons.Rounded.ContentCopy,
                            contentDescription = "کپی لینک مستقیم",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp),
                        )
                    }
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
        if (imageUrl.isNotBlank()) {
            AsyncImage(
                model = imageUrl,
                contentDescription = "پروفایل $username",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(size)
                    .clip(CircleShape),
            )
        }
    }
}

@Composable
private fun RecordDetailDialog(
    record: ExtractedRecord,
    onDismiss: () -> Unit,
    onCopyLink: () -> Unit,
    onInspectProfile: () -> Unit,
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
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(onClick = onCopyLink),
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Text(
                                text = record.referenceUrl,
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = PlusJakartaFontFamily,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Icon(
                            imageVector = Icons.Rounded.ContentCopy,
                            contentDescription = "کپی لینک مستقیم",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
                OutlinedButton(
                    onClick = onInspectProfile,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PersonSearch,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("استخراج اطلاعات پیج")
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

@Composable
private fun ExportFormatsDialog(
    onDismiss: () -> Unit,
    onSaveFile: (ExportFormat) -> Unit,
    onShareOrOpen: (ExportFormat, Boolean) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "خروجی گزارش استخراج",
                style = MaterialTheme.typography.titleLarge,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "فرمت دلخواه خود را برای ذخیره در گوشی یا اشتراک‌گذاری / باز کردن فوری انتخاب کنید:",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                ExportFormat.entries.forEach { format ->
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = format.accent.copy(alpha = 0.09f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(format.accent.copy(alpha = 0.16f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = format.icon,
                                        contentDescription = null,
                                        tint = format.accent,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                                Spacer(modifier = Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = format.titleFa,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    Text(
                                        text = format.subtitleFa,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OutlinedButton(
                                    onClick = { onSaveFile(format) },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.FileDownload,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("ذخیره", style = MaterialTheme.typography.labelMedium)
                                }
                                Button(
                                    onClick = {
                                        onShareOrOpen(format, format == ExportFormat.HTML)
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(
                                        imageVector = if (format == ExportFormat.HTML) {
                                            Icons.AutoMirrored.Rounded.OpenInNew
                                        } else {
                                            Icons.Rounded.Share
                                        },
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = if (format == ExportFormat.HTML) "باز کردن" else "ارسال",
                                        style = MaterialTheme.typography.labelMedium,
                                    )
                                }
                            }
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
