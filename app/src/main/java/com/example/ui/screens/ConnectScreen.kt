package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Login
import androidx.compose.material.icons.rounded.ManageSearch
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.model.ServerConnectionConfig
import com.example.domain.model.ServerModeChoice
import com.example.domain.model.ServerStatusSnapshot
import com.example.ui.theme.AmberAccent
import com.example.ui.theme.CoralPrimary
import com.example.ui.theme.EmeraldConnected
import com.example.ui.theme.IndigoSecondary
import com.example.ui.theme.PlusJakartaFontFamily
import com.example.ui.theme.PlumDeep

@Composable
fun ConnectScreen(
    isVerifying: Boolean,
    loginError: String?,
    openSessionDialogInitially: Boolean = false,
    serverConfig: ServerConnectionConfig? = null,
    serverStatus: ServerStatusSnapshot = ServerStatusSnapshot(),
    onOpenServerMode: () -> Unit = {},
    onOpenInAppAuth: () -> Unit,
    onConnectWithSessionIdOrCookie: (rawInput: String) -> Unit,
    onClearError: () -> Unit,
    onOpenLogs: () -> Unit = {},
) {
    var showSessionIdDialog by remember(openSessionDialogInitially) {
        mutableStateOf(openSessionDialogInitially)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        MaterialTheme.colorScheme.background,
                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    ),
                ),
            )
            .statusBarsPadding()
            .navigationBarsPadding(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 560.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Surface(
                    shape = RoundedCornerShape(28.dp),
                    tonalElevation = 4.dp,
                    shadowElevation = 10.dp,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Box(modifier = Modifier.fillMaxWidth()) {
                        Image(
                            painter = painterResource(id = R.drawable.img_connect_hero),
                            contentDescription = "تصویر معرفی اپلیکیشن اینستاکامینت",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(210.dp),
                        )
                        Box(
                            modifier = Modifier
                                .matchParentSize()
                                .background(
                                    Brush.verticalGradient(
                                        colors = listOf(
                                            Color.Transparent,
                                            PlumDeep.copy(alpha = 0.88f),
                                        ),
                                    ),
                                ),
                        )
                        Column(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(20.dp),
                        ) {
                            Surface(
                                color = CoralPrimary,
                                shape = RoundedCornerShape(50),
                            ) {
                                Text(
                                    text = "تحلیلگر کامنت و تعاملات",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                                )
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = "اینستاکامینت",
                                style = MaterialTheme.typography.displaySmall,
                                color = Color.White,
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                val isPersonalMode = serverConfig?.modeChoice == ServerModeChoice.PERSONAL_SERVER
                val modeAccent = when {
                    isPersonalMode && serverStatus.isTunnelActive -> EmeraldConnected
                    isPersonalMode -> AmberAccent
                    else -> IndigoSecondary
                }
                val modeLabel = when {
                    isPersonalMode && serverStatus.isTunnelActive ->
                        "سرور شخصی متصل (${serverStatus.remoteIpCountry.ifBlank { serverConfig?.sshHost.orEmpty() }})"
                    isPersonalMode && serverStatus.isConnecting ->
                        "در حال اتصال به سرور شخصی…"
                    isPersonalMode ->
                        "نسخه سرور شخصی (${serverConfig?.sshHost.orEmpty()})"
                    else ->
                        "نسخه بدون سرور شخصی (اتصال مستقیم گوشی)"
                }
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = modeAccent.copy(alpha = 0.12f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(
                                imageVector = if (isPersonalMode) Icons.Rounded.Dns else Icons.Rounded.PhoneAndroid,
                                contentDescription = null,
                                tint = modeAccent,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = modeLabel,
                                style = MaterialTheme.typography.labelMedium,
                                color = modeAccent,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        TextButton(
                            onClick = onOpenServerMode,
                            modifier = Modifier.testTag("connect_switch_server_mode_button"),
                        ) {
                            Text("تغییر حالت")
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                Text(
                    text = "اتصال سریع به حساب اینستاگرام",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onBackground,
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "به‌دلیل محدودیت امنیتی هسته اندروید، حتی با دادن تمام مجوزها هیچ برنامه‌ای نمی‌تواند کوکی خصوصی برنامه نصب‌شده اینستاگرام را بخواند؛ می‌توانید از طریق احراز هویت درون‌برنامه‌ای یا مستقیم با Session ID متصل شوید.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )

                Spacer(modifier = Modifier.height(18.dp))

                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    FeatureBulletCard(
                        icon = Icons.Rounded.Forum,
                        title = "استخراج ۰ تا ۱۰۰ کامنت و پاسخ‌ها",
                        subtitle = "نمایش پاسخ‌ها به صورت زیرمجموعه مرتب زیر کامنت اصلی",
                    )
                    FeatureBulletCard(
                        icon = Icons.Rounded.TableChart,
                        title = "جدول کامل با پروفایل بندانگشتی و شناسه",
                        subtitle = "به همراه تعداد لایک، زمان ثبت، لینک مستقیم و خروجی اکسل",
                    )
                    FeatureBulletCard(
                        icon = Icons.Rounded.ManageSearch,
                        title = "جستجوی فوری با لینک یا شناسه کامنت",
                        subtitle = "پیدا کردن سریع هر کامنت بدون لگ و با جزئیات کامل",
                    )
                }
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 20.dp),
            ) {
                AnimatedVisibility(visible = loginError != null) {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 12.dp),
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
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

                Button(
                    onClick = {
                        onClearError()
                        onOpenInAppAuth()
                    },
                    enabled = !isVerifying,
                    shape = RoundedCornerShape(18.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = CoralPrimary,
                        contentColor = Color.White,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .testTag("connect_instagram_button"),
                ) {
                    if (isVerifying) {
                        CircularProgressIndicator(
                            color = Color.White,
                            strokeWidth = 2.5.dp,
                            modifier = Modifier.size(22.dp),
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = "در حال تأیید حساب…",
                            style = MaterialTheme.typography.titleMedium,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Login,
                            contentDescription = null,
                            modifier = Modifier.size(22.dp),
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "متصل به اینستاگرام",
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                OutlinedButton(
                    onClick = {
                        onClearError()
                        showSessionIdDialog = true
                    },
                    enabled = !isVerifying,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("connect_sessionid_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Key,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "اتصال مستقیم با Session ID یا کوکی",
                        style = MaterialTheme.typography.titleSmall,
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = null,
                        tint = EmeraldConnected,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "بدون خروج به مرورگر خارجی • ذخیره رمزنگاری‌شده روی دستگاه",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }

    if (showSessionIdDialog) {
        SessionIdConnectDialog(
            isVerifying = isVerifying,
            onDismiss = { showSessionIdDialog = false },
            onSubmit = { raw ->
                showSessionIdDialog = false
                onConnectWithSessionIdOrCookie(raw)
            },
        )
    }
}

@Composable
private fun SessionIdConnectDialog(
    isVerifying: Boolean,
    onDismiss: () -> Unit,
    onSubmit: (String) -> Unit,
) {
    var input by remember { mutableStateOf("") }
    val clipboard = LocalClipboardManager.current

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "اتصال با Session ID / کوکی",
                style = MaterialTheme.typography.titleLarge,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "مقدار sessionid یا رشته کامل کوکی اینستاگرام را وارد کنید تا بدون باز شدن صفحه ورود متصل شوید:",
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
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("sessionid_input"),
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
                enabled = input.isNotBlank() && !isVerifying,
                colors = ButtonDefaults.buttonColors(containerColor = CoralPrimary),
                modifier = Modifier.testTag("sessionid_submit_button"),
            ) {
                Text("اتصال فوری")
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
private fun FeatureBulletCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.linearGradient(
                            colors = listOf(
                                CoralPrimary.copy(alpha = 0.16f),
                                AmberAccent.copy(alpha = 0.16f),
                            ),
                        ),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = CoralPrimary,
                    modifier = Modifier.size(22.dp),
                )
            }
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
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
