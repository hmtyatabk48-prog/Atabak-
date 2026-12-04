package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.domain.model.ServerConnectionConfig
import com.example.domain.model.ServerModeChoice
import com.example.domain.model.ServerStatusSnapshot
import com.example.ui.theme.CoralPrimary
import com.example.ui.theme.EmeraldConnected
import com.example.ui.theme.IndigoSecondary
import com.example.ui.theme.PlusJakartaFontFamily

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ServerModeScreen(
    initialConfig: ServerConnectionConfig,
    status: ServerStatusSnapshot,
    allowBackDismiss: Boolean,
    onSelectDirectMode: () -> Unit,
    onSetupPersonalServer: (host: String, port: Int, username: String, password: String) -> Unit,
    onDismiss: () -> Unit,
) {
    if (allowBackDismiss) {
        BackHandler(enabled = !status.isConnecting) { onDismiss() }
    }

    var selectedPersonal by remember(initialConfig.modeChoice) {
        mutableStateOf(initialConfig.modeChoice == ServerModeChoice.PERSONAL_SERVER)
    }
    var sshHost by remember(initialConfig.sshHost) { mutableStateOf(initialConfig.sshHost) }
    var sshPortText by remember(initialConfig.sshPort) {
        mutableStateOf((initialConfig.sshPort.takeIf { it in 1..65535 } ?: 22).toString())
    }
    var sshUsername by remember(initialConfig.sshUsername) {
        mutableStateOf(initialConfig.sshUsername.ifBlank { "root" })
    }
    var sshPassword by remember(initialConfig.sshPassword) { mutableStateOf(initialConfig.sshPassword) }
    var passwordVisible by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            if (allowBackDismiss) {
                TopAppBar(
                    title = { Text("حالت اتصال و سرور شخصی") },
                    navigationIcon = {
                        IconButton(
                            onClick = onDismiss,
                            enabled = !status.isConnecting,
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
            }
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .then(if (!allowBackDismiss) Modifier.statusBarsPadding() else Modifier)
                .navigationBarsPadding(),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 600.dp)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = Color.Transparent,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(22.dp))
                            .background(
                                Brush.linearGradient(
                                    colors = listOf(IndigoSecondary, CoralPrimary),
                                ),
                            )
                            .padding(20.dp),
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(CircleShape)
                                        .background(Color.White.copy(alpha = 0.2f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Public,
                                        contentDescription = null,
                                        tint = Color.White,
                                    )
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Column {
                                    Text(
                                        text = "انتخاب نحوه اتصال به اینستاگرام و تلگرام",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White,
                                    )
                                    Text(
                                        text = "هر زمان بخواهید می‌توانید از صفحه اصلی بین دو نسخه جابه‌جا شوید",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.White.copy(alpha = 0.9f),
                                    )
                                }
                            }
                        }
                    }
                }

                // Option 1: Personal Server
                ModeOptionCard(
                    title = "۱. نسخه با سرور شخصی (بدون نیاز به فیلترشکن)",
                    subtitle = "اتصال با SSH به سرور لینوکس (مثل VPS فرانسه)، نصب و کامپایل خودکار تونل و عبور کامل ترافیک برنامه و وب‌ویو از سرور شما",
                    selected = selectedPersonal,
                    icon = Icons.Rounded.Dns,
                    accent = EmeraldConnected,
                    onClick = { if (!status.isConnecting) selectedPersonal = true },
                    testTag = "mode_personal_server_card",
                )

                AnimatedVisibility(visible = selectedPersonal) {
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
                            Text(
                                text = "مشخصات SSH سرور لینوکس (VPS)",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = "برنامه به‌صورت خودکار وارد سرور می‌شود، پیش‌نیازها و هسته پروکسی C/Python را کامپایل و سرویس دائمی راه‌اندازی می‌کند و تونل رمزنگاری‌شده باز می‌کند.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )

                            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    OutlinedTextField(
                                        value = sshHost,
                                        onValueChange = { sshHost = it },
                                        label = { Text("IP یا دامنه سرور") },
                                        placeholder = { Text("51.x.x.x", fontFamily = PlusJakartaFontFamily) },
                                        singleLine = true,
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier
                                            .weight(2.2f)
                                            .testTag("vps_host_input"),
                                    )
                                    OutlinedTextField(
                                        value = sshPortText,
                                        onValueChange = { s -> sshPortText = s.filter(Char::isDigit).take(5) },
                                        label = { Text("پورت SSH") },
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("vps_port_input"),
                                    )
                                }

                                OutlinedTextField(
                                    value = sshUsername,
                                    onValueChange = { sshUsername = it },
                                    label = { Text("نام کاربری (معمولاً root یا ubuntu)") },
                                    singleLine = true,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("vps_user_input"),
                                )

                                OutlinedTextField(
                                    value = sshPassword,
                                    onValueChange = { sshPassword = it },
                                    label = { Text("رمز عبور SSH سرور") },
                                    singleLine = true,
                                    visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                                    trailingIcon = {
                                        IconButton(onClick = { passwordVisible = !passwordVisible }) {
                                            Icon(
                                                imageVector = if (passwordVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                                contentDescription = "نمایش یا مخفی‌سازی رمز",
                                            )
                                        }
                                    },
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("vps_pass_input"),
                                )
                            }

                            if (status.isTunnelActive && status.localTunnelPort > 0) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = EmeraldConnected.copy(alpha = 0.14f),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.CloudDone,
                                            contentDescription = null,
                                            tint = EmeraldConnected,
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = "تونل فعال روی پورت محلی ${status.localTunnelPort} (${status.remoteIpCountry})",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = EmeraldConnected,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                    }
                                }
                            }

                            if (status.lastError != null) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.errorContainer,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(
                                        text = status.lastError,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer,
                                        modifier = Modifier.padding(12.dp),
                                    )
                                }
                            }

                            if (status.progressLogs.isNotEmpty()) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(
                                        modifier = Modifier.padding(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(
                                                imageVector = Icons.Rounded.Terminal,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp),
                                                tint = IndigoSecondary,
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(
                                                text = "گزارش مراحل نصب و اتصال سرور:",
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.Bold,
                                            )
                                        }
                                        status.progressLogs.takeLast(8).forEach { line ->
                                            Text(
                                                text = line,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                }
                            }

                            Button(
                                onClick = {
                                    val portInt = sshPortText.toIntOrNull()?.coerceIn(1, 65535) ?: 22
                                    onSetupPersonalServer(sshHost, portInt, sshUsername, sshPassword)
                                },
                                enabled = !status.isConnecting && sshHost.isNotBlank() && sshPassword.isNotBlank(),
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = EmeraldConnected,
                                    contentColor = Color.White,
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(52.dp)
                                    .testTag("vps_install_connect_button"),
                            ) {
                                if (status.isConnecting) {
                                    CircularProgressIndicator(
                                        color = Color.White,
                                        strokeWidth = 2.dp,
                                        modifier = Modifier.size(20.dp),
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Text(status.currentStepTitle.ifBlank { "در حال نصب و اتصال به سرور…" })
                                } else {
                                    Icon(
                                        imageVector = Icons.Rounded.Lock,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("نصب، کامپایل و اتصال خودکار به سرور شخصی")
                                }
                            }
                        }
                    }
                }

                // Option 2: Direct Device Mode
                ModeOptionCard(
                    title = "۲. نسخه بدون سرور شخصی (اتصال مستقیم گوشی)",
                    subtitle = "درخواست‌ها مستقیم از اینترنت گوشی (یا VPN روشن گوشی) ارسال می‌شوند بدون نیاز به سرور VPS",
                    selected = !selectedPersonal,
                    icon = Icons.Rounded.PhoneAndroid,
                    accent = IndigoSecondary,
                    onClick = { if (!status.isConnecting) selectedPersonal = false },
                    testTag = "mode_direct_device_card",
                )

                if (!selectedPersonal) {
                    Button(
                        onClick = onSelectDirectMode,
                        enabled = !status.isConnecting,
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = IndigoSecondary,
                            contentColor = Color.White,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .testTag("confirm_direct_mode_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("ورود با نسخه بدون سرور شخصی (مستقیم)")
                    }
                } else if (allowBackDismiss && status.isTunnelActive) {
                    OutlinedButton(
                        onClick = onDismiss,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("بازگشت و ادامه با تونل فعال سرور")
                    }
                }

                Text(
                    text = "رمز سرور SSH به‌صورت رمزنگاری‌شده با Android Keystore فقط روی دستگاه خودتان نگهداری می‌شود.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun ModeOptionCard(
    title: String,
    subtitle: String,
    selected: Boolean,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    accent: Color,
    onClick: () -> Unit,
    testTag: String,
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = if (selected) accent.copy(alpha = 0.12f) else MaterialTheme.colorScheme.surface,
        tonalElevation = if (selected) 3.dp else 1.dp,
        border = if (selected) androidx.compose.foundation.BorderStroke(1.8.dp, accent) else null,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
            .testTag(testTag),
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(accent.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = accent,
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (selected) accent else MaterialTheme.colorScheme.onSurface,
                )
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
