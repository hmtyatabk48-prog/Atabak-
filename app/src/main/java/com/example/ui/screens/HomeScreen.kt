package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Collections
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.DownloadForOffline
import androidx.compose.material.icons.rounded.FactCheck
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.ManageAccounts
import androidx.compose.material.icons.rounded.ManageSearch
import androidx.compose.material.icons.rounded.MarkChatRead
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PersonSearch
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.RssFeed
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.domain.model.ExtractionBatch
import com.example.domain.model.InstagramAccount
import com.example.domain.model.ServerConnectionConfig
import com.example.domain.model.ServerModeChoice
import com.example.domain.model.ServerStatusSnapshot
import com.example.ui.theme.AmberAccent
import com.example.ui.theme.CoralPrimary
import com.example.ui.theme.EmeraldConnected
import com.example.ui.theme.IndigoSecondary
import com.example.ui.theme.PlusJakartaFontFamily
import com.example.ui.theme.PlumDeep
import com.example.util.PersianDateFormatter

@Composable
fun HomeScreen(
    account: InstagramAccount,
    accountCount: Int,
    recentBatches: List<ExtractionBatch>,
    logErrorCount: Int = 0,
    serverConfig: ServerConnectionConfig? = null,
    serverStatus: ServerStatusSnapshot = ServerStatusSnapshot(),
    onOpenExtract: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenBulkCommentSearch: () -> Unit = {},
    onOpenProfileLookup: () -> Unit,
    onOpenInfoGather: () -> Unit,
    onOpenDmQueue: () -> Unit,
    onOpenHashtagMonitor: () -> Unit,
    onOpenExtractedPosts: () -> Unit = {},
    onOpenServerMode: () -> Unit = {},
    onOpenAccounts: () -> Unit,
    onOpenLogs: () -> Unit = {},
    onOpenBatch: (String) -> Unit,
    onDeleteBatch: (String) -> Unit,
    onDisconnect: () -> Unit,
) {
    var showLogoutConfirm by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .statusBarsPadding()
                .navigationBarsPadding(),
            contentAlignment = Alignment.TopCenter,
        ) {
            LazyColumn(
                modifier = Modifier
                    .widthIn(max = 720.dp)
                    .fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                // Connected Account Header
                item(key = "header") {
                    ConnectedAccountHeader(
                        account = account,
                        accountCount = accountCount,
                        logErrorCount = logErrorCount,
                        onOpenAccounts = onOpenAccounts,
                        onOpenLogs = onOpenLogs,
                        onDisconnectClick = { showLogoutConfirm = true },
                    )
                }

                // Server / Direct Network Mode Status Banner
                item(key = "server_mode_banner") {
                    val isPersonal = serverConfig?.modeChoice == ServerModeChoice.PERSONAL_SERVER
                    val bannerColor = when {
                        isPersonal && serverStatus.isTunnelActive -> EmeraldConnected
                        isPersonal -> AmberAccent
                        else -> IndigoSecondary
                    }
                    val titleText = when {
                        isPersonal && serverStatus.isTunnelActive ->
                            "سرور شخصی متصل • ${serverStatus.remoteIpCountry.ifBlank { serverConfig?.sshHost.orEmpty() }}"
                        isPersonal && serverStatus.isConnecting ->
                            "در حال برقراری تونل سرور شخصی…"
                        isPersonal ->
                            "نسخه با سرور شخصی (${serverConfig?.sshHost.orEmpty()})"
                        else ->
                            "نسخه بدون سرور شخصی (اتصال مستقیم گوشی)"
                    }
                    val subtitleText = when {
                        isPersonal && serverStatus.isTunnelActive ->
                            "ترافیک OkHttp و WebView از سرور شخصی عبور می‌کند (بدون نیاز به فیلترشکن)"
                        isPersonal && !serverStatus.lastError.isNullOrBlank() ->
                            serverStatus.lastError.orEmpty()
                        isPersonal ->
                            "برای بررسی وضعیت یا اتصال مجدد کلیک کنید"
                        else ->
                            "درخواست‌ها مستقیم از اینترنت گوشی ارسال می‌شوند • قابل تغییر در هر زمان"
                    }
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = bannerColor.copy(alpha = 0.11f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .clickable(onClick = onOpenServerMode)
                            .testTag("home_server_mode_banner"),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(bannerColor.copy(alpha = 0.18f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = if (isPersonal) Icons.Rounded.Dns else Icons.Rounded.PhoneAndroid,
                                    contentDescription = "حالت اتصال سرور",
                                    tint = bannerColor,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = titleText,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = bannerColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = subtitleText,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            TextButton(onClick = onOpenServerMode) {
                                Text("تغییر")
                            }
                        }
                    }
                }

                // Section Label
                item(key = "actions_title") {
                    Column {
                        Text(
                            text = "عملیات اصلی",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "یکی از دو ابزار استخراج یا جستجوی کامنت را انتخاب کنید",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                // Primary Two Options: Extract & Search
                item(key = "main_actions") {
                    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                        val isWide = maxWidth >= 520.dp
                        if (isWide) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                PrimaryOptionCard(
                                    title = "استخراج",
                                    subtitle = "استخراج ۰ تا ۱۰۰ کامنت‌ها، پاسخ‌ها، لایک پست و لایک کامنت",
                                    badge = "جدول + خروجی اکسل",
                                    icon = Icons.Rounded.DownloadForOffline,
                                    gradientColors = listOf(CoralPrimary, AmberAccent),
                                    onClick = onOpenExtract,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("home_extract_card"),
                                )
                                PrimaryOptionCard(
                                    title = "جستجو",
                                    subtitle = "نمایش فوری کامنت و پاسخ‌ها با ارسال لینک یا شناسه کامنت",
                                    badge = "لینک یا ID کامنت",
                                    icon = Icons.Rounded.ManageSearch,
                                    gradientColors = listOf(IndigoSecondary, PlumDeep),
                                    onClick = onOpenSearch,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("home_search_card"),
                                )
                            }
                        } else {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                PrimaryOptionCard(
                                    title = "استخراج",
                                    subtitle = "استخراج ۰ تا ۱۰۰ کامنت‌ها، پاسخ‌ها، لایک پست و لایک کامنت",
                                    badge = "جدول + خروجی اکسل",
                                    icon = Icons.Rounded.DownloadForOffline,
                                    gradientColors = listOf(CoralPrimary, AmberAccent),
                                    onClick = onOpenExtract,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("home_extract_card"),
                                )
                                PrimaryOptionCard(
                                    title = "جستجو",
                                    subtitle = "نمایش فوری کامنت و پاسخ‌ها با ارسال لینک یا شناسه کامنت",
                                    badge = "لینک یا ID کامنت",
                                    icon = Icons.Rounded.ManageSearch,
                                    gradientColors = listOf(IndigoSecondary, PlumDeep),
                                    onClick = onOpenSearch,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("home_search_card"),
                                )
                            }
                        }
                    }
                }

                // Specialized Tools Section
                item(key = "advanced_tools") {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "ابزارهای پیشرفته و خودکارسازی",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        SecondaryToolCard(
                            title = "جستجوی کامنت کاربر در چند پست",
                            subtitle = "لیست لینک پست‌ها + آیدی کاربر هدف را بدهید تا تک‌تک کامنت‌ها و پاسخ‌هایش پیدا شود",
                            icon = Icons.Rounded.FactCheck,
                            accent = IndigoSecondary,
                            onClick = onOpenBulkCommentSearch,
                            modifier = Modifier.testTag("home_bulk_comment_search_card"),
                        )
                        SecondaryToolCard(
                            title = "کسب اطلاعات",
                            subtitle = "یافتن پست‌های لایک‌شده و تمامی کامنت‌های ثبت‌شده یک کاربر با آیدی یا آیدی عددی",
                            icon = Icons.Rounded.Radar,
                            accent = EmeraldConnected,
                            onClick = onOpenInfoGather,
                            modifier = Modifier.testTag("home_info_gather_card"),
                        )
                        SecondaryToolCard(
                            title = "استعلام پیج و آیدی عددی",
                            subtitle = "تبدیل نام کاربری یا لینک پروفایل به آیدی عددی و بالعکس + سال ساخت، تغییر آیدی، بیو، تماس و آمار پیج",
                            icon = Icons.Rounded.PersonSearch,
                            accent = CoralPrimary,
                            onClick = onOpenProfileLookup,
                            modifier = Modifier.testTag("home_profile_lookup_card"),
                        )
                        SecondaryToolCard(
                            title = "دستیار صف دایرکت",
                            subtitle = "ارسال کد تأیید به یک یا چند پیج و استخراج نوبتی (صف) پست‌های ارسالی در پیوی",
                            icon = Icons.Rounded.MarkChatRead,
                            accent = IndigoSecondary,
                            onClick = onOpenDmQueue,
                            modifier = Modifier.testTag("home_dm_queue_card"),
                        )
                        SecondaryToolCard(
                            title = "مانیتورینگ هشتگ (RSS Feed)",
                            subtitle = "ساخت فید RSS آنلاین، زمان‌بندی دلخواه بروزرسانی و ارسال به ربات تلگرام",
                            icon = Icons.Rounded.RssFeed,
                            accent = AmberAccent,
                            onClick = onOpenHashtagMonitor,
                            modifier = Modifier.testTag("home_hashtag_monitor_card"),
                        )
                        SecondaryToolCard(
                            title = "پست‌های استخراج‌شده (${recentBatches.size})",
                            subtitle = "گالری پست‌ها و ریلزهای استخراج‌شده با پخش ویدیو و مشاهده تصویر داخل برنامه",
                            icon = Icons.Rounded.Collections,
                            accent = CoralPrimary,
                            onClick = onOpenExtractedPosts,
                            modifier = Modifier.testTag("home_extracted_posts_card"),
                        )
                        SecondaryToolCard(
                            title = if (logErrorCount > 0) "لاگر و گزارش خطاها ($logErrorCount خطا)" else "لاگر و گزارش خطاها",
                            subtitle = "نمایش دقیق وضعیت درخواست‌ها، پاسخ سرور، WebView و علت خطاها",
                            icon = Icons.Rounded.BugReport,
                            accent = if (logErrorCount > 0) CoralPrimary else IndigoSecondary,
                            onClick = onOpenLogs,
                            modifier = Modifier.testTag("home_logs_card"),
                        )
                    }
                }

                // Recent Extraction History
                item(key = "history_header") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.History,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "استخراج‌های اخیر",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                    }
                }

                if (recentBatches.isEmpty()) {
                    item(key = "empty_history") {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.surface,
                            tonalElevation = 1.dp,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.TableChart,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                                    modifier = Modifier.size(38.dp),
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                                Text(
                                    text = "هنوز استخراجی انجام نداده‌اید",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "با زدن گزینه «استخراج» لینک یک پست یا ریلز را وارد کنید تا گزارش جدولی آن اینجا ذخیره شود.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                } else {
                    items(
                        items = recentBatches,
                        key = { it.batchId },
                        contentType = { "batch_card" },
                    ) { batch ->
                        HistoryBatchCard(
                            batch = batch,
                            onClick = { onOpenBatch(batch.batchId) },
                            onDelete = { onDeleteBatch(batch.batchId) },
                        )
                    }
                }
            }
        }
    }

    if (showLogoutConfirm) {
        AlertDialog(
            onDismissRequest = { showLogoutConfirm = false },
            title = { Text("خروج از حساب اینستاگرام") },
            text = {
                Text("آیا مطمئن هستید که می‌خواهید اتصال حساب @${account.username} را قطع کنید؟")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showLogoutConfirm = false
                        onDisconnect()
                    },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                ) {
                    Text("قطع اتصال")
                }
            },
            dismissButton = {
                TextButton(onClick = { showLogoutConfirm = false }) {
                    Text("انصراف")
                }
            },
        )
    }
}

@Composable
private fun ConnectedAccountHeader(
    account: InstagramAccount,
    accountCount: Int,
    logErrorCount: Int,
    onOpenAccounts: () -> Unit,
    onOpenLogs: () -> Unit,
    onDisconnectClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
        shadowElevation = 2.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .clickable(onClick = onOpenAccounts),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (account.profilePicUrl.isNotBlank()) {
                    AsyncImage(
                        model = account.profilePicUrl,
                        contentDescription = "آواتار ${account.username}",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape),
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Person,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }

                Spacer(modifier = Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "اینستاکامینت",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Surface(
                            color = EmeraldConnected.copy(alpha = 0.14f),
                            shape = RoundedCornerShape(50),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(EmeraldConnected),
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "متصل",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = EmeraldConnected,
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "@${account.username}" +
                            if (account.fullName.isNotBlank()) " • ${account.fullName}" else "",
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = PlusJakartaFontFamily,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                IconButton(
                    onClick = onOpenLogs,
                    modifier = Modifier.testTag("open_logs_header_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.BugReport,
                        contentDescription = "لاگر و گزارش خطاها",
                        tint = if (logErrorCount > 0) CoralPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                IconButton(
                    onClick = onDisconnectClick,
                    modifier = Modifier.testTag("disconnect_account_button"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Logout,
                        contentDescription = "خروج از حساب اینستاگرام",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            FilledTonalButton(
                onClick = onOpenAccounts,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("open_accounts_button"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.ManageAccounts,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "بخش حساب کاربری ($accountCount حساب ثبت‌شده • کپی و آپدیت سشن)",
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun PrimaryOptionCard(
    title: String,
    subtitle: String,
    badge: String,
    icon: ImageVector,
    gradientColors: List<Color>,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        shadowElevation = 6.dp,
        modifier = modifier
            .clip(RoundedCornerShape(24.dp))
            .clickable(onClick = onClick),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(Brush.linearGradient(colors = gradientColors))
                .padding(20.dp),
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color.White.copy(alpha = 0.2f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = title,
                            tint = Color.White,
                            modifier = Modifier.size(28.dp),
                        )
                    }
                    Surface(
                        color = Color.White.copy(alpha = 0.2f),
                        shape = RoundedCornerShape(50),
                    ) {
                        Text(
                            text = badge,
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        )
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineMedium,
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.9f),
                )
            }
        }
    }
}

@Composable
private fun HistoryBatchCard(
    batch: ExtractionBatch,
    onClick: () -> Unit,
    onDelete: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(8.dp),
                    ) {
                        Text(
                            text = batch.extractionType.titleFa,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "/${batch.postType}/${batch.shortcode}",
                        style = MaterialTheme.typography.labelMedium,
                        fontFamily = PlusJakartaFontFamily,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                val summaryParts = buildList {
                    if (batch.totalComments > 0) add("${batch.totalComments} کامنت")
                    if (batch.totalReplies > 0) add("${batch.totalReplies} پاسخ")
                    if (batch.totalPostLikes > 0) add("${batch.totalPostLikes} لایک پست")
                    if (batch.totalCommentLikes > 0) add("${batch.totalCommentLikes} لایک کامنت")
                }.ifEmpty { listOf("۰ مورد") }
                Text(
                    text = summaryParts.joinToString(" • "),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = PersianDateFormatter.formatJalaliMonthDay(batch.extractedAtMillis),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = "حذف سابقه استخراج",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun SecondaryToolCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(accent.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = accent,
                    modifier = Modifier.size(24.dp),
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
