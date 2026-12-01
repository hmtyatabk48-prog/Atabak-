package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Login
import androidx.compose.material.icons.rounded.ManageAccounts
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Refresh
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.domain.model.InstagramAccount
import com.example.ui.theme.CoralPrimary
import com.example.ui.theme.EmeraldConnected
import com.example.ui.theme.IndigoSecondary
import com.example.ui.theme.PlusJakartaFontFamily
import com.example.util.PersianDateFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountsScreen(
    accounts: List<InstagramAccount>,
    activeUserId: String?,
    isVerifying: Boolean,
    refreshingUserId: String?,
    loginError: String?,
    onClearError: () -> Unit,
    onAddAccountViaWebView: () -> Unit,
    onAddAccountViaSessionId: (String) -> Unit,
    onSelectActive: (String) -> Unit,
    onAutoRefreshSession: (InstagramAccount) -> Unit,
    onUpdateSessionViaWebView: (InstagramAccount) -> Unit,
    onUpdateSessionViaInput: (targetUserId: String, rawSession: String) -> Unit,
    onDeleteAccount: (String) -> Unit,
    onOpenLogs: () -> Unit = {},
    onNavigateBack: () -> Unit,
) {
    BackHandler { onNavigateBack() }

    val context = LocalContext.current
    var selectedAccount by remember { mutableStateOf<InstagramAccount?>(null) }
    var showAddSessionDialog by remember { mutableStateOf(false) }
    var accountToUpdate by remember { mutableStateOf<InstagramAccount?>(null) }
    var accountToDelete by remember { mutableStateOf<InstagramAccount?>(null) }

    fun copyAccountSessionId(account: InstagramAccount) {
        val sid = account.extractSessionId()
        if (sid.isBlank()) {
            Toast.makeText(context, "سشن آیدی برای این حساب یافت نشد", Toast.LENGTH_SHORT).show()
            return
        }
        runCatching {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("Instagram Session ID", sid))
            Toast.makeText(
                context,
                "سشن آیدی @${account.username} در کلیپ‌بورد کپی شد",
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "حساب‌های کاربری",
                            style = MaterialTheme.typography.titleLarge,
                        )
                        Text(
                            text = "${accounts.size} حساب ثبت‌شده • کلیک روی هر حساب = کپی Session ID",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = onNavigateBack,
                        modifier = Modifier.testTag("accounts_back_button"),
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
                    .widthIn(max = 680.dp)
                    .fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                item(key = "add_account_card") {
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
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(CircleShape)
                                        .background(CoralPrimary.copy(alpha = 0.14f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ManageAccounts,
                                        contentDescription = null,
                                        tint = CoralPrimary,
                                    )
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "تعریف حساب کاربری جدید",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    Text(
                                        text = "می‌توانید چند اکانت اینستاگرام اضافه کنید، بین آن‌ها جابه‌جا شوید یا سشن آیدی هرکدام را کپی و آپدیت کنید.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }

                            AnimatedVisibility(visible = loginError != null) {
                                Surface(
                                    color = MaterialTheme.colorScheme.errorContainer,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(modifier = Modifier.padding(12.dp)) {
                                        Text(
                                            text = loginError.orEmpty(),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onErrorContainer,
                                        )
                                        TextButton(onClick = onOpenLogs) {
                                            Text("مشاهده لاگر (دلیل دقیق خطا)")
                                        }
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Button(
                                    onClick = {
                                        onClearError()
                                        onAddAccountViaWebView()
                                    },
                                    enabled = !isVerifying,
                                    shape = RoundedCornerShape(14.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = CoralPrimary,
                                        contentColor = Color.White,
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("add_account_webview_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Login,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("ورود جدید", style = MaterialTheme.typography.labelLarge)
                                }

                                OutlinedButton(
                                    onClick = {
                                        onClearError()
                                        showAddSessionDialog = true
                                    },
                                    enabled = !isVerifying,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("add_account_session_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Key,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("با Session ID", style = MaterialTheme.typography.labelLarge)
                                }
                            }

                            if (isVerifying) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    CircularProgressIndicator(
                                        color = CoralPrimary,
                                        strokeWidth = 2.dp,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = "در حال بررسی و ثبت اطلاعات حساب…",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }

                item(key = "list_title") {
                    Text(
                        text = "حساب‌های ذخیره‌شده",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                }

                items(
                    items = accounts,
                    key = { it.userId },
                ) { account ->
                    val isActive = account.userId == activeUserId
                    val isRefreshing = refreshingUserId == account.userId
                    AccountItemCard(
                        account = account,
                        isActive = isActive,
                        isRefreshing = isRefreshing,
                        isAnyBusy = isVerifying || refreshingUserId != null,
                        onCardClick = {
                            copyAccountSessionId(account)
                            selectedAccount = account
                        },
                        onCopyClick = { copyAccountSessionId(account) },
                        onUpdateClick = {
                            onClearError()
                            onAutoRefreshSession(account)
                        },
                        onDeleteClick = { accountToDelete = account },
                    )
                }
            }
        }
    }

    selectedAccount?.let { acc ->
        val freshAcc = accounts.firstOrNull { it.userId == acc.userId } ?: acc
        val isActive = freshAcc.userId == activeUserId
        AccountDetailDialog(
            account = freshAcc,
            isActive = isActive,
            isRefreshing = refreshingUserId == freshAcc.userId,
            onDismiss = { selectedAccount = null },
            onCopySessionId = { copyAccountSessionId(freshAcc) },
            onSetActive = {
                onSelectActive(freshAcc.userId)
                selectedAccount = null
            },
            onAutoRefreshSession = {
                selectedAccount = null
                onClearError()
                onAutoRefreshSession(freshAcc)
            },
            onUpdateSession = {
                selectedAccount = null
                onClearError()
                accountToUpdate = freshAcc
            },
            onDelete = {
                selectedAccount = null
                accountToDelete = freshAcc
            },
        )
    }

    if (showAddSessionDialog) {
        SessionIdInputDialog(
            title = "افزودن حساب با Session ID",
            subtitle = "مقدار sessionid یا کوکی کامل حساب جدید را وارد کنید:",
            confirmText = "افزودن حساب",
            isBusy = isVerifying,
            onDismiss = { showAddSessionDialog = false },
            onSubmit = { raw ->
                showAddSessionDialog = false
                onAddAccountViaSessionId(raw)
            },
        )
    }

    accountToUpdate?.let { acc ->
        UpdateAccountSessionDialog(
            account = acc,
            isBusy = isVerifying,
            onDismiss = { accountToUpdate = null },
            onSubmitDirect = { raw ->
                accountToUpdate = null
                onUpdateSessionViaInput(acc.userId, raw)
            },
            onReLoginWebView = {
                accountToUpdate = null
                onUpdateSessionViaWebView(acc)
            },
        )
    }

    accountToDelete?.let { acc ->
        AlertDialog(
            onDismissRequest = { accountToDelete = null },
            title = { Text("حذف حساب کاربری") },
            text = {
                Text("آیا می‌خواهید حساب @${acc.username} را از لیست حساب‌های ذخیره‌شده حذف کنید؟")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteAccount(acc.userId)
                        accountToDelete = null
                    },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                ) {
                    Text("حذف حساب")
                }
            },
            dismissButton = {
                TextButton(onClick = { accountToDelete = null }) {
                    Text("انصراف")
                }
            },
        )
    }
}

@Composable
private fun AccountItemCard(
    account: InstagramAccount,
    isActive: Boolean,
    isRefreshing: Boolean,
    isAnyBusy: Boolean,
    onCardClick: () -> Unit,
    onCopyClick: () -> Unit,
    onUpdateClick: () -> Unit,
    onDeleteClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = if (isActive) {
            EmeraldConnected.copy(alpha = 0.08f)
        } else {
            MaterialTheme.colorScheme.surface
        },
        tonalElevation = if (isActive) 0.dp else 2.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onCardClick)
            .testTag("account_card_${account.username}"),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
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
                            text = "@${account.username}",
                            style = MaterialTheme.typography.titleMedium,
                            fontFamily = PlusJakartaFontFamily,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (isActive) {
                            Spacer(modifier = Modifier.width(8.dp))
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = EmeraldConnected.copy(alpha = 0.16f),
                            ) {
                                Text(
                                    text = "حساب فعال",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = EmeraldConnected,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }
                    if (account.fullName.isNotBlank()) {
                        Text(
                            text = account.fullName,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        text = "شناسه: ${account.userId} • ${
                            if (account.connectedAtMillis > 0L) {
                                PersianDateFormatter.formatJalaliMonthDay(account.connectedAtMillis)
                            } else {
                                "ثبت‌شده"
                            }
                        }",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilledTonalButton(
                    onClick = onCopyClick,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("کپی Session ID", style = MaterialTheme.typography.labelMedium)
                }
                OutlinedButton(
                    onClick = onUpdateClick,
                    enabled = !isAnyBusy,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.testTag("account_auto_refresh_${account.username}"),
                ) {
                    if (isRefreshing) {
                        CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            color = CoralPrimary,
                            modifier = Modifier.size(15.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("در حال آپدیت…", style = MaterialTheme.typography.labelMedium)
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "آپدیت خودکار سشن آیدی",
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("آپدیت", style = MaterialTheme.typography.labelMedium)
                    }
                }
                IconButton(onClick = onDeleteClick) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "حذف حساب",
                        tint = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }
}

@Composable
private fun AccountDetailDialog(
    account: InstagramAccount,
    isActive: Boolean,
    isRefreshing: Boolean,
    onDismiss: () -> Unit,
    onCopySessionId: () -> Unit,
    onSetActive: () -> Unit,
    onAutoRefreshSession: () -> Unit,
    onUpdateSession: () -> Unit,
    onDelete: () -> Unit,
) {
    val sessionId = remember(account) { account.extractSessionId() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text(
                    text = "@${account.username}",
                    style = MaterialTheme.typography.titleLarge,
                    fontFamily = PlusJakartaFontFamily,
                )
                if (account.fullName.isNotBlank()) {
                    Text(
                        text = account.fullName,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "مقدار Session ID این حساب (با کلیک کپی می‌شود):",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(onClick = onCopySessionId),
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Text(
                                text = sessionId.ifBlank { "ناموجود" },
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = PlusJakartaFontFamily,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Icon(
                            imageVector = Icons.Rounded.ContentCopy,
                            contentDescription = "کپی سشن آیدی",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }

                if (!isActive) {
                    Button(
                        onClick = onSetActive,
                        colors = ButtonDefaults.buttonColors(containerColor = EmeraldConnected),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("انتخاب به عنوان حساب فعال")
                    }
                }

                FilledTonalButton(
                    onClick = onAutoRefreshSession,
                    enabled = !isRefreshing,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("آپدیت خودکار سشن از اینستاگرام")
                }

                OutlinedButton(
                    onClick = onUpdateSession,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Key,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("تغییر / ورود دستی سشن جدید")
                }

                TextButton(
                    onClick = onDelete,
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("حذف حساب کاربری")
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onCopySessionId) {
                Text("کپی Session ID")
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
private fun UpdateAccountSessionDialog(
    account: InstagramAccount,
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onSubmitDirect: (String) -> Unit,
    onReLoginWebView: () -> Unit,
) {
    var input by remember { mutableStateOf("") }
    val clipboard = LocalClipboardManager.current

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "آپدیت سشن آیدی @${account.username}",
                style = MaterialTheme.typography.titleMedium,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Session ID جدید را جایگذاری کنید یا دوباره داخل برنامه وارد حساب شوید:",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    OutlinedTextField(
                        value = input,
                        onValueChange = { input = it },
                        placeholder = {
                            Text(
                                text = "sessionid=... یا مقدار جدید",
                                fontFamily = PlusJakartaFontFamily,
                            )
                        },
                        maxLines = 4,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                FilledTonalButton(
                    onClick = {
                        val clip = clipboard.getText()?.text.orEmpty().trim()
                        if (clip.isNotEmpty()) input = clip
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentPaste,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("چسباندن از حافظه")
                }
                OutlinedButton(
                    onClick = onReLoginWebView,
                    enabled = !isBusy,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Login,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("آپدیت با ورود درون‌برنامه‌ای")
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSubmitDirect(input) },
                enabled = input.isNotBlank() && !isBusy,
                colors = ButtonDefaults.buttonColors(containerColor = IndigoSecondary),
            ) {
                Text("آپدیت و تأیید")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("انصراف")
            }
        },
    )
}

@Composable
private fun SessionIdInputDialog(
    title: String,
    subtitle: String,
    confirmText: String,
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onSubmit: (String) -> Unit,
) {
    var input by remember { mutableStateOf("") }
    val clipboard = LocalClipboardManager.current

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    OutlinedTextField(
                        value = input,
                        onValueChange = { input = it },
                        placeholder = {
                            Text(
                                text = "sessionid=5829... یا فقط مقدار متنی",
                                fontFamily = PlusJakartaFontFamily,
                            )
                        },
                        maxLines = 4,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                FilledTonalButton(
                    onClick = {
                        val clip = clipboard.getText()?.text.orEmpty().trim()
                        if (clip.isNotEmpty()) input = clip
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentPaste,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("چسباندن از حافظه")
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSubmit(input) },
                enabled = input.isNotBlank() && !isBusy,
                colors = ButtonDefaults.buttonColors(containerColor = CoralPrimary),
            ) {
                Text(confirmText)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("انصراف")
            }
        },
    )
}
