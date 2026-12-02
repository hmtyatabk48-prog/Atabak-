package com.example.ui.screens

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.MarkChatRead
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Queue
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.TableChart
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
import androidx.compose.runtime.setValue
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
import com.example.domain.model.ExtractionQueueItem
import com.example.domain.model.ExtractionType
import com.example.domain.model.PairedDmPartner
import com.example.domain.model.QueueItemStatus
import com.example.ui.theme.AmberAccent
import com.example.ui.theme.CoralPrimary
import com.example.ui.theme.EmeraldConnected
import com.example.ui.theme.IndigoSecondary
import com.example.ui.theme.PlusJakartaFontFamily
import com.example.ui.viewmodel.DmQueueUiState
import com.example.util.AppNotifier
import com.example.util.PersianDateFormatter

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DmQueueScreen(
    state: DmQueueUiState,
    partners: List<PairedDmPartner>,
    queueItems: List<ExtractionQueueItem>,
    onUsernamesChange: (String) -> Unit,
    onPairSubmit: () -> Unit,
    onConfirmPartner: (PairedDmPartner) -> Unit,
    onResendCode: (PairedDmPartner) -> Unit = {},
    onResendWelcomeDm: (PairedDmPartner) -> Unit = {},
    onDeletePartner: (String) -> Unit,
    onScanInbox: () -> Unit,
    onManualPostUrlChange: (String) -> Unit,
    onManualEnqueue: () -> Unit,
    onSelectExtractionType: (ExtractionType) -> Unit,
    onStartQueue: () -> Unit,
    onPauseQueue: () -> Unit,
    onRetryItem: (ExtractionQueueItem) -> Unit,
    onDeleteQueueItem: (String) -> Unit,
    onClearCompleted: () -> Unit,
    onOpenBatchResults: (String) -> Unit,
    onOpenLogs: () -> Unit = {},
    onNavigateBack: () -> Unit,
) {
    BackHandler { onNavigateBack() }
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    var hasNotificationPermission by remember {
        mutableStateOf(AppNotifier.hasNotificationPermission(context))
    }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasNotificationPermission = granted
        if (granted) {
            Toast.makeText(context, "اعلان‌های پس‌زمینه فعال شد", Toast.LENGTH_SHORT).show()
        }
    }
    LaunchedEffect(Unit) {
        if (!hasNotificationPermission && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "دستیار صف دایرکت",
                            style = MaterialTheme.typography.titleLarge,
                        )
                        Text(
                            text = "اتصال پیج با کد تأیید و صف نوبتی استخراج",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = onNavigateBack,
                        modifier = Modifier.testTag("dm_queue_back_button"),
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
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (!hasNotificationPermission && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    item(key = "notification_permission_banner") {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = AmberAccent.copy(alpha = 0.14f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .clickable {
                                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                }
                                .testTag("dm_notification_permission_banner"),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.NotificationsActive,
                                    contentDescription = null,
                                    tint = AmberAccent,
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = "اعلان‌های پس‌زمینه غیرفعال است — برای اطلاع‌رسانی خودکار هنگام دریافت پست و پایان استخراج اینجا را بزنید",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }

                if (state.backgroundAutoMonitorActive || state.latestInboxMessageText.isNotBlank()) {
                    item(key = "auto_monitor_and_latest_dm_card") {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.surface,
                            tonalElevation = 2.dp,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                if (state.backgroundAutoMonitorActive) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Surface(
                                            shape = RoundedCornerShape(50),
                                            color = EmeraldConnected.copy(alpha = 0.14f),
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.CheckCircle,
                                                    contentDescription = null,
                                                    tint = EmeraldConnected,
                                                    modifier = Modifier.size(14.dp),
                                                )
                                                Spacer(modifier = Modifier.width(5.dp))
                                                Text(
                                                    text = "پایش خودکار دایرکت فعال است (حتی در پس‌زمینه)",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = EmeraldConnected,
                                                    fontWeight = FontWeight.SemiBold,
                                                )
                                            }
                                        }
                                    }
                                }

                                if (state.latestInboxMessageText.isNotBlank()) {
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = IndigoSecondary.copy(alpha = 0.09f),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("dm_latest_inbox_message_box"),
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.Top,
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Forum,
                                                contentDescription = null,
                                                tint = IndigoSecondary,
                                                modifier = Modifier
                                                    .padding(top = 2.dp)
                                                    .size(18.dp),
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                Text(
                                                    text = "آخرین پیام دایرکت:",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = IndigoSecondary,
                                                    fontWeight = FontWeight.Bold,
                                                )
                                                Text(
                                                    text = state.latestInboxMessageText,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    maxLines = 3,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Step 1: Add & Pair one or multiple Instagram IDs
                item(key = "pair_card") {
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
                                text = "۱. معرفی حساب‌های ارسال‌کننده پست (تکی یا چندتایی)",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = "نام کاربری یک یا چند پیج را با کاما یا خط جدید وارد کنید. برنامه کد تأیید اختصاصی می‌سازد و در دایرکت ارسال می‌کند. پس از تأیید، هر پستی که آن پیج‌ها در دایرکت بفرستند در صف نوبتی استخراج می‌شود.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )

                            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                OutlinedTextField(
                                    value = state.usernamesInput,
                                    onValueChange = onUsernamesChange,
                                    placeholder = {
                                        Text(
                                            text = "page1, page2, https://instagram.com/page3/",
                                            fontFamily = PlusJakartaFontFamily,
                                        )
                                    },
                                    minLines = 2,
                                    maxLines = 4,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("dm_usernames_input"),
                                )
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
                                            color = MaterialTheme.colorScheme.onErrorContainer,
                                            style = MaterialTheme.typography.bodySmall,
                                        )
                                        TextButton(onClick = onOpenLogs) {
                                            Text("مشاهده لاگر (دلیل دقیق خطا)")
                                        }
                                    }
                                }
                            }

                            AnimatedVisibility(visible = state.statusBanner != null) {
                                Surface(
                                    color = EmeraldConnected.copy(alpha = 0.14f),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(
                                        text = state.statusBanner.orEmpty(),
                                        color = EmeraldConnected,
                                        style = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.padding(12.dp),
                                    )
                                }
                            }

                            Button(
                                onClick = onPairSubmit,
                                enabled = !state.isPairing,
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = CoralPrimary,
                                    contentColor = Color.White,
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("dm_pair_submit_button"),
                            ) {
                                if (state.isPairing) {
                                    CircularProgressIndicator(
                                        color = Color.White,
                                        strokeWidth = 2.dp,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("در حال ثبت و ارسال کد…")
                                } else {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.Send,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("ثبت پیج‌ها و صدور کد تأیید")
                                }
                            }
                        }
                    }
                }

                // Paired Partners List
                if (partners.isNotEmpty()) {
                    item(key = "partners_header") {
                        Text(
                            text = "پیج‌های متصل‌شده (${partners.size})",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    items(partners, key = { it.userId }) { partner ->
                        PairedPartnerCard(
                            partner = partner,
                            onCopyCode = {
                                clipboard.setText(AnnotatedString(partner.pairingCode))
                                Toast.makeText(context, "کد ${partner.pairingCode} کپی شد", Toast.LENGTH_SHORT).show()
                            },
                            onOpenDm = {
                                runCatching {
                                    context.startActivity(
                                        Intent(Intent.ACTION_VIEW, Uri.parse("https://www.instagram.com/direct/inbox/")),
                                    )
                                }
                            },
                            onConfirm = { onConfirmPartner(partner) },
                            onResend = { onResendCode(partner) },
                            onResendWelcomeDm = { onResendWelcomeDm(partner) },
                            onDelete = { onDeletePartner(partner.userId) },
                        )
                    }
                }

                // Step 2: Scan DM Inbox & Queue Controls
                item(key = "queue_controls") {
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
                            Text(
                                text = "۲. دریافت پست از دایرکت و صف استخراج نوبتی",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = "نوع استخراج پیش‌فرض صف را مشخص کنید؛ پست‌ها به ترتیب (FIFO) و با مکث هوشمند ضد مسدودیت استخراج می‌شوند:",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )

                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                listOf(
                                    ExtractionType.COMMENTS_ONLY,
                                    ExtractionType.POST_LIKES_AND_COMMENTS,
                                    ExtractionType.ALL,
                                ).forEach { mode ->
                                    FilterChip(
                                        selected = state.selectedExtractionType == mode,
                                        onClick = { onSelectExtractionType(mode) },
                                        label = { Text(mode.titleFa) },
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                FilledTonalButton(
                                    onClick = onScanInbox,
                                    enabled = !state.isScanningInbox,
                                    shape = RoundedCornerShape(14.dp),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag("scan_dm_inbox_button"),
                                ) {
                                    if (state.isScanningInbox) {
                                        CircularProgressIndicator(
                                            strokeWidth = 2.dp,
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("اسکن دایرکت…", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    } else {
                                        Icon(
                                            imageVector = Icons.Rounded.Sync,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("بررسی دایرکت", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }

                                Button(
                                    onClick = if (state.isQueueRunning) onPauseQueue else onStartQueue,
                                    shape = RoundedCornerShape(14.dp),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (state.isQueueRunning) AmberAccent else IndigoSecondary,
                                        contentColor = Color.White,
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag("toggle_queue_run_button"),
                                ) {
                                    Icon(
                                        imageVector = if (state.isQueueRunning) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = if (state.isQueueRunning) "توقف صف" else "اجرای صف",
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }

                            AnimatedVisibility(visible = state.isQueueRunning && state.activeQueueStatusText.isNotBlank()) {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    LinearProgressIndicator(
                                        color = IndigoSecondary,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(6.dp)
                                            .clip(RoundedCornerShape(50)),
                                    )
                                    Text(
                                        text = state.activeQueueStatusText,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = IndigoSecondary,
                                    )
                                }
                            }

                            // Manual post enqueue row
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                OutlinedTextField(
                                    value = state.manualPostUrlInput,
                                    onValueChange = onManualPostUrlChange,
                                    label = {
                                        Text(
                                            text = "افزودن لینک پست به صف",
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    },
                                    placeholder = {
                                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                            Text(
                                                text = "https://instagram.com/p/...",
                                                fontFamily = PlusJakartaFontFamily,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    },
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.weight(1f),
                                )
                                FilledTonalButton(
                                    onClick = onManualEnqueue,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.height(52.dp),
                                ) {
                                    Icon(Icons.Rounded.Add, contentDescription = "افزودن به صف")
                                }
                            }
                        }
                    }
                }

                // Queue Items Section
                item(key = "queue_header") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.Queue,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "صف استخراج (${queueItems.size})",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        if (queueItems.any { it.status == QueueItemStatus.COMPLETED }) {
                            TextButton(onClick = onClearCompleted) {
                                Text("پاکسازی تکمیل‌شده‌ها")
                            }
                        }
                    }
                }

                if (queueItems.isEmpty()) {
                    item(key = "empty_queue") {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = "صف استخراج در حال حاضر خالی است. پس از دریافت پست در دایرکت یا افزودن لینک دستی، اینجا نمایش داده می‌شود.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(18.dp),
                            )
                        }
                    }
                } else {
                    items(queueItems, key = { it.queueId }) { item ->
                        QueueItemCard(
                            item = item,
                            onRetry = { onRetryItem(item) },
                            onOpenResults = { item.resultBatchId?.let(onOpenBatchResults) },
                            onDelete = { onDeleteQueueItem(item.queueId) },
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PairedPartnerCard(
    partner: PairedDmPartner,
    onCopyCode: () -> Unit,
    onOpenDm: () -> Unit,
    onConfirm: () -> Unit,
    onResend: () -> Unit,
    onResendWelcomeDm: () -> Unit,
    onDelete: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ThumbnailAvatar(partner.profilePicUrl, partner.username, 40.dp)
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Text(
                                text = "@${partner.username}",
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
                            color = (if (partner.isVerified) EmeraldConnected else AmberAccent).copy(alpha = 0.14f),
                        ) {
                            Text(
                                text = if (partner.isVerified) "تأییدشده" else "در انتظار کد",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (partner.isVerified) EmeraldConnected else AmberAccent,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            )
                        }
                    }
                    Text(
                        text = when {
                            partner.isVerified -> "متصل و تأییدشده • آماده دریافت خودکار پست از دایرکت"
                            partner.dmSent -> "کد در دایرکت ارسال شد؛ پس از ارسال کد یا پست «بررسی دایرکت» را بزنید"
                            else -> "ارسال خودکار دایرکت انجام نشد؛ کد را دستی بفرستید یا دوباره تلاش کنید"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (partner.isVerified) EmeraldConnected else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onDelete) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "حذف حساب ارسال‌کننده",
                    )
                }
            }

            // Pairing Code Box
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClick = onCopyCode),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "کد اتصال:",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Text(
                                text = partner.pairingCode,
                                style = MaterialTheme.typography.titleSmall,
                                fontFamily = PlusJakartaFontFamily,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Icon(
                            imageVector = Icons.Rounded.ContentCopy,
                            contentDescription = "کپی کد",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }

            if (partner.lastMessageText.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "آخرین پیام: ${partner.lastMessageText}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    )
                }
            }

            if (partner.dmDeliveryError.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.75f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "خطای ارسال دایرکت: ${partner.dmDeliveryError}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    )
                }
            }

            if (partner.isVerified && partner.welcomeDmSent) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = EmeraldConnected.copy(alpha = 0.12f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = EmeraldConnected,
                            modifier = Modifier.size(14.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "پیام «صفحه شما تأیید شد» به دایرکت ارسال شده است",
                            style = MaterialTheme.typography.labelSmall,
                            color = EmeraldConnected,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = onOpenDm,
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                ) {
                    Text("باز کردن دایرکت", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (!partner.dmSent || !partner.isVerified) {
                    FilledTonalButton(
                        onClick = onResend,
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Send,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("ارسال مجدد کد تأیید", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (partner.isVerified && !partner.welcomeDmSent) {
                    FilledTonalButton(
                        onClick = onResendWelcomeDm,
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("resend_welcome_dm_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Send,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("ارسال مجدد پیام تأیید / خوش‌آمدگویی", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (!partner.isVerified) {
                    Button(
                        onClick = onConfirm,
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = EmeraldConnected),
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MarkChatRead,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("تأیید اتصال", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable
private fun QueueItemCard(
    item: ExtractionQueueItem,
    onRetry: () -> Unit,
    onOpenResults: () -> Unit,
    onDelete: () -> Unit,
) {
    val accent = when (item.status) {
        QueueItemStatus.PENDING -> AmberAccent
        QueueItemStatus.RUNNING -> IndigoSecondary
        QueueItemStatus.COMPLETED -> EmeraldConnected
        QueueItemStatus.FAILED -> CoralPrimary
    }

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
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(RoundedCornerShape(50))
                        .background(accent),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "/${item.postType}/${item.shortcode}",
                        style = MaterialTheme.typography.titleSmall,
                        fontFamily = PlusJakartaFontFamily,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "از @${item.sourceUsername} • ${item.extractionType.titleFa}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Surface(
                    shape = RoundedCornerShape(50),
                    color = accent.copy(alpha = 0.14f),
                ) {
                    Text(
                        text = item.status.labelFa,
                        style = MaterialTheme.typography.labelSmall,
                        color = accent,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
                IconButton(onClick = onDelete) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "حذف از صف",
                    )
                }
            }

            if (!item.errorMessage.isNullOrBlank()) {
                Text(
                    text = item.errorMessage,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            if (item.status == QueueItemStatus.COMPLETED && item.dmReplySent) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = EmeraldConnected.copy(alpha = 0.14f),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = EmeraldConnected,
                            modifier = Modifier.size(13.dp),
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = "پاسخ «استخراج شد» روی پست ارسال شد",
                            style = MaterialTheme.typography.labelSmall,
                            color = EmeraldConnected,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = PersianDateFormatter.formatJalaliMonthDay(item.createdAtMillis),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                when (item.status) {
                    QueueItemStatus.COMPLETED -> {
                        if (item.resultBatchId != null) {
                            FilledTonalButton(
                                onClick = onOpenResults,
                                shape = RoundedCornerShape(10.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.TableChart,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("مشاهده نتایج و اکسل")
                            }
                        }
                    }
                    QueueItemStatus.FAILED -> {
                        OutlinedButton(
                            onClick = onRetry,
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("تلاش مجدد")
                        }
                    }
                    else -> Unit
                }
            }
        }
    }
}
