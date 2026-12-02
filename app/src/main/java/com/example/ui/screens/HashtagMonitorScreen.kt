package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RssFeed
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Tag
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import coil.compose.AsyncImage
import com.example.domain.model.HashtagPost
import com.example.domain.model.MonitoredHashtag
import com.example.ui.theme.AmberAccent
import com.example.ui.theme.CoralPrimary
import com.example.ui.theme.EmeraldConnected
import com.example.ui.theme.IndigoSecondary
import com.example.ui.theme.PlusJakartaFontFamily
import com.example.ui.viewmodel.HashtagMonitorUiState
import com.example.util.InstagramUrlParser
import com.example.util.PersianDateFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.FilterChip
import com.example.domain.model.RefreshIntervalUnit

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun HashtagMonitorScreen(
    state: HashtagMonitorUiState,
    monitoredTags: List<MonitoredHashtag>,
    discoveredPosts: List<HashtagPost>,
    onSearchInputChange: (String) -> Unit,
    onSearchPreview: () -> Unit,
    onConfirmMonitorTag: () -> Unit,
    onOpenRss: (String) -> Unit,
    onCloseRss: () -> Unit,
    onToggleActive: (MonitoredHashtag) -> Unit,
    onDeleteTag: (String) -> Unit,
    onRefreshNow: () -> Unit,
    onRefreshAmountChange: (String) -> Unit = {},
    onRefreshUnitChange: (RefreshIntervalUnit) -> Unit = {},
    onApplyRefreshConfig: () -> Unit = {},
    onTelegramTokenChange: (String) -> Unit,
    onTelegramChatIdChange: (String) -> Unit,
    onTelegramEnabledChange: (Boolean) -> Unit,
    onSaveAndTestTelegram: (Boolean) -> Unit,
    onInspectOwner: (String) -> Unit,
    onOpenLogs: () -> Unit = {},
    onNavigateBack: () -> Unit,
) {
    BackHandler { onNavigateBack() }
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    val saveRssLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/rss+xml"),
    ) { uri ->
        val xml = state.rssXmlPreview
        if (uri != null && xml.isNotBlank()) {
            scope.launch {
                val res = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri)?.use { out ->
                            out.write(xml.toByteArray(Charsets.UTF_8))
                        } ?: error("Output stream unavailable")
                    }
                }
                Toast.makeText(
                    context,
                    if (res.isSuccess) "فایل RSS Feed با موفقیت ذخیره شد" else "خطا در ذخیره فایل RSS",
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }

    fun shareRssXml(tag: String, xml: String) {
        scope.launch {
            val uriRes = withContext(Dispatchers.IO) {
                runCatching {
                    val dir = File(context.cacheDir, "exports").apply { mkdirs() }
                    val file = File(dir, "hashtag_${tag}_rss.xml")
                    file.writeText(xml, Charsets.UTF_8)
                    FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                }
            }
            uriRes.onSuccess { uri ->
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "application/rss+xml"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                runCatching {
                    context.startActivity(Intent.createChooser(intent, "ارسال فایل RSS Feed"))
                }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "مانیتورینگ هشتگ (RSS Feed)",
                            style = MaterialTheme.typography.titleLarge,
                        )
                        Text(
                            text = "بروزرسانی خودکار ${state.appliedRefreshLabel} + RSS آنلاین + تلگرام",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = onNavigateBack,
                        modifier = Modifier.testTag("hashtag_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "بازگشت",
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = onRefreshNow,
                        enabled = !state.isRefreshingAll && monitoredTags.isNotEmpty(),
                    ) {
                        if (state.isRefreshingAll) {
                            CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "بروزرسانی فوری هشتگ‌ها",
                            )
                        }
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
                // Search Hashtag Card
                item(key = "hashtag_search_card") {
                    Surface(
                        shape = RoundedCornerShape(22.dp),
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 2.dp,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = "جستجو و فعال‌سازی RSS هشتگ",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                            OutlinedTextField(
                                value = state.searchInput,
                                onValueChange = onSearchInputChange,
                                placeholder = { Text("نام هشتگ (مثلاً تهران یا technology)") },
                                leadingIcon = { Icon(Icons.Rounded.Tag, contentDescription = null) },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(onSearch = { onSearchPreview() }),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("hashtag_search_input"),
                            )

                            AnimatedVisibility(visible = state.error != null) {
                                Surface(
                                    color = MaterialTheme.colorScheme.errorContainer,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(modifier = Modifier.padding(12.dp)) {
                                        Text(
                                            text = state.error.orEmpty(),
                                            color = MaterialTheme.colorScheme.onErrorContainer,
                                            style = MaterialTheme.typography.bodySmall,
                                        )
                                        TextButton(onClick = onOpenLogs) {
                                            Text("مشاهده لاگر (دلیل دقیق خطا)")
                                        }
                                    }
                                }
                            }

                            AnimatedVisibility(visible = state.statusMessage != null) {
                                Surface(
                                    color = EmeraldConnected.copy(alpha = 0.14f),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(
                                        text = state.statusMessage.orEmpty(),
                                        color = EmeraldConnected,
                                        style = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.padding(12.dp),
                                    )
                                }
                            }

                            Button(
                                onClick = onSearchPreview,
                                enabled = !state.isSearchingTag,
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = AmberAccent,
                                    contentColor = Color.White,
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("hashtag_search_button"),
                            ) {
                                if (state.isSearchingTag) {
                                    CircularProgressIndicator(
                                        color = Color.White,
                                        strokeWidth = 2.dp,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("در حال جستجوی هشتگ…")
                                } else {
                                    Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("جستجوی هشتگ")
                                }
                            }

                            // Confirmation Banner once hashtag preview is found
                            AnimatedVisibility(visible = state.previewTag.isNotBlank()) {
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Surface(
                                        shape = RoundedCornerShape(16.dp),
                                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(12.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            val totalCountText = if (state.previewTotalMediaCount > 0L) {
                                                "${String.format("%,d", state.previewTotalMediaCount)} پست کل در اینستاگرام"
                                            } else {
                                                "آمار کل در حال بروزرسانی"
                                            }
                                            Text(
                                                text = "#${state.previewTag} • $totalCountText",
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold,
                                            )
                                            Text(
                                                text = "${state.previewPosts.size} پست نمونه پیدا شد",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
                                            )
                                            Button(
                                                onClick = onConfirmMonitorTag,
                                                shape = RoundedCornerShape(12.dp),
                                                colors = ButtonDefaults.buttonColors(
                                                    containerColor = EmeraldConnected,
                                                    contentColor = Color.White,
                                                ),
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .testTag("confirm_hashtag_rss_button"),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.RssFeed,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(18.dp),
                                                )
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text("تأیید، ساخت RSS Feed و مانیتورینگ (${state.appliedRefreshLabel})")
                                            }
                                        }
                                    }

                                    if (state.previewPosts.isNotEmpty()) {
                                        Text(
                                            text = "نمونه پست‌های یافت‌شده برای #${state.previewTag}",
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                        state.previewPosts.take(6).forEach { post ->
                                            HashtagPostCard(
                                                post = post,
                                                onInspectOwner = onInspectOwner,
                                                onCopyLink = {
                                                    clipboard.setText(AnnotatedString(post.postUrl))
                                                    Toast.makeText(context, "لینک پست کپی شد", Toast.LENGTH_SHORT).show()
                                                },
                                                onOpenExternal = {
                                                    if (InstagramUrlParser.isSafeInstagramHttpsUrl(post.postUrl)) {
                                                        runCatching {
                                                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(post.postUrl)))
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

                // Refresh Schedule & Live Online RSS Card
                item(key = "refresh_and_live_rss_card") {
                    Surface(
                        shape = RoundedCornerShape(22.dp),
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 2.dp,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Rounded.Schedule,
                                    contentDescription = null,
                                    tint = EmeraldConnected,
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Column {
                                    Text(
                                        text = "زمان‌بندی بروزرسانی و RSS آنلاین",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    Text(
                                        text = "وضعیت فعلی: ${state.appliedRefreshLabel}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = EmeraldConnected,
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                    OutlinedTextField(
                                        value = state.refreshAmountInput,
                                        onValueChange = onRefreshAmountChange,
                                        label = { Text("بازه") },
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .width(96.dp)
                                            .testTag("rss_refresh_amount_input"),
                                    )
                                }
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    RefreshIntervalUnit.entries.forEach { unit ->
                                        FilterChip(
                                            selected = state.refreshUnit == unit,
                                            onClick = { onRefreshUnitChange(unit) },
                                            label = { Text(unit.labelFa) },
                                        )
                                    }
                                }
                            }

                            Button(
                                onClick = onApplyRefreshConfig,
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = EmeraldConnected),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("apply_refresh_schedule_button"),
                            ) {
                                Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("اعمال و ذخیره زمان‌بندی")
                            }

                            if (state.rssServerFeedUrl.isNotBlank()) {
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = IndigoSecondary.copy(alpha = 0.08f),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(
                                        modifier = Modifier.padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(
                                                imageVector = Icons.Rounded.Public,
                                                contentDescription = null,
                                                tint = IndigoSecondary,
                                                modifier = Modifier.size(16.dp),
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(
                                                text = "لینک آنلاین و زنده فید RSS:",
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.Bold,
                                                color = IndigoSecondary,
                                            )
                                        }
                                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                            Text(
                                                text = state.rssServerFeedUrl,
                                                style = MaterialTheme.typography.labelSmall,
                                                fontFamily = PlusJakartaFontFamily,
                                                color = MaterialTheme.colorScheme.onSurface,
                                            )
                                            if (!state.rssServerLanUrl.isNullOrBlank()) {
                                                Text(
                                                    text = "شبکه وای‌فای: ${state.rssServerLanUrl}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontFamily = PlusJakartaFontFamily,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                        }
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            OutlinedButton(
                                                onClick = {
                                                    clipboard.setText(AnnotatedString(state.rssServerFeedUrl))
                                                    Toast.makeText(context, "لینک زنده XML کپی شد", Toast.LENGTH_SHORT).show()
                                                },
                                                shape = RoundedCornerShape(10.dp),
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .defaultMinSize(minHeight = 48.dp),
                                            ) {
                                                Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Text("کپی لینک XML", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                            FilledTonalButton(
                                                onClick = {
                                                    val targetUrl = state.rssServerLiveHtmlUrl.ifBlank { state.rssServerFeedUrl }
                                                    runCatching {
                                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(targetUrl)))
                                                    }
                                                },
                                                shape = RoundedCornerShape(10.dp),
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .defaultMinSize(minHeight = 48.dp),
                                            ) {
                                                Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(15.dp))
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Text("صفحه زنده RSS", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Telegram Bot Configuration Card
                item(key = "telegram_config_card") {
                    Surface(
                        shape = RoundedCornerShape(22.dp),
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 2.dp,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Rounded.NotificationsActive,
                                        contentDescription = null,
                                        tint = IndigoSecondary,
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = "ارسال خودکار به ربات تلگرام",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                                Switch(
                                    checked = state.telegramEnabled,
                                    onCheckedChange = onTelegramEnabledChange,
                                )
                            }

                            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                OutlinedTextField(
                                    value = state.botTokenInput,
                                    onValueChange = onTelegramTokenChange,
                                    label = { Text("توکن ربات تلگرام (Bot Token)") },
                                    placeholder = { Text("123456789:AAH...") },
                                    singleLine = true,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("telegram_token_input"),
                                )
                                OutlinedTextField(
                                    value = state.adminChatIdInput,
                                    onValueChange = onTelegramChatIdChange,
                                    label = { Text("آیدی عددی ادمین تلگرام (Admin Chat ID)") },
                                    placeholder = { Text("123456789") },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("telegram_chat_id_input"),
                                )
                            }

                            AnimatedVisibility(visible = !state.telegramLastError.isNullOrBlank()) {
                                Surface(
                                    color = MaterialTheme.colorScheme.errorContainer,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(
                                        text = "خطای ارسال تلگرام: ${state.telegramLastError.orEmpty()}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer,
                                        modifier = Modifier.padding(10.dp),
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OutlinedButton(
                                    onClick = { onSaveAndTestTelegram(false) },
                                    enabled = !state.isTestingTelegram,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .defaultMinSize(minHeight = 48.dp),
                                ) {
                                    Text("ذخیره تنظیمات")
                                }
                                Button(
                                    onClick = { onSaveAndTestTelegram(true) },
                                    enabled = !state.isTestingTelegram,
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = IndigoSecondary),
                                    modifier = Modifier
                                        .weight(1f)
                                        .defaultMinSize(minHeight = 48.dp),
                                ) {
                                    if (state.isTestingTelegram) {
                                        CircularProgressIndicator(
                                            color = Color.White,
                                            strokeWidth = 2.dp,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Rounded.Send,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("ذخیره و ارسال تست")
                                    }
                                }
                            }
                        }
                    }
                }

                // Active Monitored Hashtags
                if (monitoredTags.isNotEmpty()) {
                    item(key = "monitored_tags_header") {
                        Text(
                            text = "هشتگ‌های در حال مانیتورینگ (${monitoredTags.size})",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    items(monitoredTags, key = { it.tagName }) { tag ->
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.surface,
                            tonalElevation = 1.dp,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "#${tag.tagName}",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                        )
                                        val countSummary = if (tag.hashtagMediaCount > 0L) {
                                            "کل: ${String.format("%,d", tag.hashtagMediaCount)} پست • رصدشده: ${tag.totalPostsFound}"
                                        } else {
                                            "${tag.totalPostsFound} پست رصدشده"
                                        }
                                        Text(
                                            text = "$countSummary • آخرین بررسی: ${PersianDateFormatter.formatJalaliMonthDay(tag.lastCheckedMillis)}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    Switch(
                                        checked = tag.isActive,
                                        onCheckedChange = { onToggleActive(tag) },
                                    )
                                    IconButton(onClick = { onDeleteTag(tag.tagName) }) {
                                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "حذف هشتگ")
                                    }
                                }
                                FilledTonalButton(
                                    onClick = { onOpenRss(tag.tagName) },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Icon(Icons.Rounded.RssFeed, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("مشاهده و دریافت فایل RSS Feed")
                                }
                            }
                        }
                    }
                }

                // Discovered Hashtag Posts
                if (discoveredPosts.isNotEmpty()) {
                    item(key = "discovered_posts_header") {
                        Text(
                            text = "پست‌های رصدشده (${discoveredPosts.size})",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    items(discoveredPosts, key = { it.id }) { post ->
                        HashtagPostCard(
                            post = post,
                            onInspectOwner = onInspectOwner,
                            onCopyLink = {
                                clipboard.setText(AnnotatedString(post.postUrl))
                                Toast.makeText(context, "لینک پست کپی شد", Toast.LENGTH_SHORT).show()
                            },
                            onOpenExternal = {
                                if (InstagramUrlParser.isSafeInstagramHttpsUrl(post.postUrl)) {
                                    runCatching {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(post.postUrl)))
                                    }
                                }
                            },
                        )
                    }
                }
            }
        }
    }

    // RSS XML Preview & Export Dialog
    val openRssTag = state.selectedRssTag
    if (openRssTag != null && state.rssXmlPreview.isNotBlank()) {
        AlertDialog(
            onDismissRequest = onCloseRss,
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.RssFeed, contentDescription = null, tint = AmberAccent)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("فید RSS هشتگ #$openRssTag")
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (state.rssServerFeedUrl.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = IndigoSecondary.copy(alpha = 0.1f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    clipboard.setText(AnnotatedString(state.rssServerFeedUrl))
                                    Toast.makeText(context, "لینک زنده RSS کپی شد", Toast.LENGTH_SHORT).show()
                                },
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text(
                                    text = "لینک آنلاین XML (برای کپی لمس کنید):",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = IndigoSecondary,
                                    fontWeight = FontWeight.Bold,
                                )
                                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                    Text(
                                        text = state.rssServerFeedUrl,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = PlusJakartaFontFamily,
                                    )
                                }
                            }
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 240.dp)
                            .verticalScroll(rememberScrollState()),
                    ) {
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Text(
                                text = state.rssXmlPreview,
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = PlusJakartaFontFamily,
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
                                clipboard.setText(AnnotatedString(state.rssXmlPreview))
                                Toast.makeText(context, "متن RSS XML کپی شد", Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("کپی XML")
                        }
                        OutlinedButton(
                            onClick = { saveRssLauncher.launch("hashtag_${openRssTag}_rss.xml") },
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Rounded.FileDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("ذخیره فایل")
                        }
                    }
                    Button(
                        onClick = { shareRssXml(openRssTag, state.rssXmlPreview) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("اشتراک‌گذاری فایل RSS")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = onCloseRss) {
                    Text("بستن")
                }
            },
        )
    }
}

@Composable
private fun HashtagPostCard(
    post: HashtagPost,
    onInspectOwner: (String) -> Unit,
    onCopyLink: () -> Unit,
    onOpenExternal: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (post.thumbnailUrl.isNotBlank()) {
                    AsyncImage(
                        model = post.thumbnailUrl,
                        contentDescription = post.shortcode,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(56.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant),
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                }
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = if (post.ownerUsername.isNotBlank()) "@${post.ownerUsername}" else post.shortcode,
                            style = MaterialTheme.typography.titleSmall,
                            fontFamily = PlusJakartaFontFamily,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = AmberAccent.copy(alpha = 0.14f),
                        ) {
                            Text(
                                text = "#${post.tagName}",
                                style = MaterialTheme.typography.labelSmall,
                                color = AmberAccent,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            )
                        }
                        if (post.isNew) {
                            Spacer(modifier = Modifier.width(6.dp))
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = CoralPrimary.copy(alpha = 0.16f),
                            ) {
                                Text(
                                    text = "جدید",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = CoralPrimary,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }
                    Text(
                        text = if (post.takenAtUtc > 0L) {
                            PersianDateFormatter.formatCompactJalali(post.takenAtUtc)
                        } else {
                            PersianDateFormatter.formatJalaliMonthDay(post.discoveredAtMillis)
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (post.caption.isNotBlank()) {
                Text(
                    text = post.caption,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (post.ownerUsername.isNotBlank()) {
                    FilledTonalButton(
                        onClick = { onInspectOwner(post.ownerUsername) },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("استخراج اطلاعات", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                OutlinedButton(
                    onClick = onCopyLink,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("کپی لینک", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = onOpenExternal) {
                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = "باز کردن پست")
                }
            }
        }
    }
}
