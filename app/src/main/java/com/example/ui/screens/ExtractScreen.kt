package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AllInclusive
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Comment
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Recommend
import androidx.compose.material.icons.rounded.StopCircle
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import android.widget.Toast
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import com.example.domain.model.ExtractionType
import com.example.ui.components.PostMetadataCard
import com.example.ui.theme.AmberAccent
import com.example.ui.theme.CoralPrimary
import com.example.ui.theme.IndigoSecondary
import com.example.ui.theme.PlusJakartaFontFamily
import com.example.ui.viewmodel.ExtractStep
import com.example.ui.viewmodel.ExtractUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExtractScreen(
    state: ExtractUiState,
    onUrlChange: (String) -> Unit,
    onContinueUrl: () -> Unit,
    onSelectMode: (ExtractionType) -> Unit,
    onBackToUrl: () -> Unit,
    onStopAndShowPartial: () -> Unit,
    onRetry: () -> Unit,
    onReconnect: () -> Unit,
    onInspectProfile: (String) -> Unit,
    onOpenLogs: () -> Unit = {},
    onNavigateBack: () -> Unit,
) {
    BackHandler {
        when (state.step) {
            ExtractStep.ENTER_URL -> onNavigateBack()
            ExtractStep.CHOOSE_MODE -> onBackToUrl()
            ExtractStep.LOADING -> onStopAndShowPartial()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = when (state.step) {
                            ExtractStep.ENTER_URL -> "استخراج اطلاعات پست"
                            ExtractStep.CHOOSE_MODE -> "انتخاب نوع استخراج"
                            ExtractStep.LOADING -> "در حال استخراج ۰ تا ۱۰۰"
                        },
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = {
                            when (state.step) {
                                ExtractStep.ENTER_URL -> onNavigateBack()
                                ExtractStep.CHOOSE_MODE -> onBackToUrl()
                                ExtractStep.LOADING -> onStopAndShowPartial()
                            }
                        },
                        modifier = Modifier.testTag("extract_back_button"),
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
            AnimatedContent(
                targetState = state.step,
                label = "extract_step_transition",
                modifier = Modifier
                    .widthIn(max = 640.dp)
                    .fillMaxSize(),
            ) { step ->
                when (step) {
                    ExtractStep.ENTER_URL -> EnterUrlStep(
                        state = state,
                        onUrlChange = onUrlChange,
                        onContinueUrl = onContinueUrl,
                    )

                    ExtractStep.CHOOSE_MODE -> ChooseExtractionModeStep(
                        state = state,
                        onSelectMode = onSelectMode,
                        onChangeUrl = onBackToUrl,
                        onInspectProfile = onInspectProfile,
                    )

                    ExtractStep.LOADING -> LoadingExtractionStep(
                        state = state,
                        onStopAndShowPartial = onStopAndShowPartial,
                        onRetry = onRetry,
                        onReconnect = onReconnect,
                        onOpenLogs = onOpenLogs,
                    )
                }
            }
        }
    }
}

@Composable
private fun EnterUrlStep(
    state: ExtractUiState,
    onUrlChange: (String) -> Unit,
    onContinueUrl: () -> Unit,
) {
    val clipboard = LocalClipboardManager.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 2.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(CoralPrimary.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Link,
                            contentDescription = null,
                            tint = CoralPrimary,
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Text(
                            text = "لینک پست یا ریلز را وارد کنید",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "پشتیبانی از پست‌ها (/p/)، ریلز (/reel/) و ویدیوها (/tv/)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                Spacer(modifier = Modifier.height(18.dp))

                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    OutlinedTextField(
                        value = state.urlInput,
                        onValueChange = onUrlChange,
                        placeholder = {
                            Text(
                                text = "https://www.instagram.com/p/DdURPsZsMYj/",
                                fontFamily = PlusJakartaFontFamily,
                            )
                        },
                        isError = state.urlError != null,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Uri,
                            imeAction = ImeAction.Done,
                        ),
                        keyboardActions = KeyboardActions(onDone = { onContinueUrl() }),
                        trailingIcon = {
                            if (state.urlInput.isNotEmpty()) {
                                IconButton(onClick = { onUrlChange("") }) {
                                    Icon(
                                        imageVector = Icons.Rounded.Clear,
                                        contentDescription = "پاک کردن لینک",
                                    )
                                }
                            }
                        },
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("extract_url_input"),
                    )
                }

                AnimatedVisibility(visible = state.urlError != null) {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 10.dp),
                    ) {
                        Text(
                            text = state.urlError.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    FilledTonalButton(
                        onClick = {
                            val clipText = clipboard.getText()?.text.orEmpty().trim()
                            if (clipText.isNotEmpty()) {
                                onUrlChange(clipText)
                            }
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.height(50.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ContentPaste,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("چسباندن")
                    }

                    Button(
                        onClick = onContinueUrl,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = CoralPrimary,
                            contentColor = Color.White,
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                            .testTag("extract_continue_button"),
                    ) {
                        Text(
                            text = "بررسی لینک و ادامه",
                            style = MaterialTheme.typography.titleSmall,
                        )
                    }
                }
            }
        }

        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = "نمونه لینک‌های قابل قبول:",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Text(
                        text = "• https://www.instagram.com/p/DdURPsZsMYj/\n• https://www.instagram.com/reel/C8xYzAb1234/",
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = PlusJakartaFontFamily,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun ChooseExtractionModeStep(
    state: ExtractUiState,
    onSelectMode: (ExtractionType) -> Unit,
    onChangeUrl: () -> Unit,
    onInspectProfile: (String) -> Unit,
) {
    val parsed = state.parsedUrl
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (parsed != null) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "پست شناسایی‌شده",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        Text(
                            text = "/${parsed.postType}/${parsed.shortcode}",
                            style = MaterialTheme.typography.titleSmall,
                            fontFamily = PlusJakartaFontFamily,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                    OutlinedButton(onClick = onChangeUrl) {
                        Text("تغییر لینک", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }

        if (state.isLoadingPreviewMeta) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                Text(
                    text = "در حال دریافت اطلاعات خود پست…",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else if (state.previewPostMetadata != null) {
            PostMetadataCard(
                meta = state.previewPostMetadata,
                onInspectOwner = onInspectProfile,
                onCopyPostUrl = { url ->
                    clipboard.setText(AnnotatedString(url))
                    Toast.makeText(context, "لینک پست کپی شد", Toast.LENGTH_SHORT).show()
                },
            )
        }

        Text(
            text = "کدام اطلاعات را می‌خواهید استخراج کنید؟",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(top = 4.dp),
        )
        Text(
            text = "یکی از ۵ حالت زیر را انتخاب کنید تا استخراج ۰ تا ۱۰۰ آغاز شود:",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        val options = listOf(
            Triple(ExtractionType.COMMENTS_ONLY, Icons.Rounded.Forum, CoralPrimary),
            Triple(ExtractionType.POST_LIKES_ONLY, Icons.Rounded.Favorite, AmberAccent),
            Triple(ExtractionType.COMMENT_LIKES_ONLY, Icons.Rounded.ThumbUp, IndigoSecondary),
            Triple(ExtractionType.POST_LIKES_AND_COMMENTS, Icons.Rounded.Recommend, CoralPrimary),
            Triple(ExtractionType.ALL, Icons.Rounded.AllInclusive, Color(0xFF9333EA)),
        )

        options.forEach { (type, icon, accent) ->
            ExtractionOptionCard(
                type = type,
                icon = icon,
                accentColor = accent,
                onClick = { onSelectMode(type) },
            )
        }
    }
}

@Composable
private fun ExtractionOptionCard(
    type: ExtractionType,
    icon: ImageVector,
    accentColor: Color,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
        shadowElevation = 2.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .testTag("extract_option_${type.name}"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(accentColor.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = type.titleFa,
                    tint = accentColor,
                    modifier = Modifier.size(24.dp),
                )
            }
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = type.titleFa,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = type.subtitleFa,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun LoadingExtractionStep(
    state: ExtractUiState,
    onStopAndShowPartial: () -> Unit,
    onRetry: () -> Unit,
    onReconnect: () -> Unit,
    onOpenLogs: () -> Unit,
) {
    val infiniteTransition = rememberInfiniteTransition(label = "pulse")
    val pulseScale by infiniteTransition.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "pulse_scale",
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        if (state.extractionError == null) {
            Box(
                modifier = Modifier
                    .size(110.dp)
                    .scale(pulseScale)
                    .clip(CircleShape)
                    .background(
                        Brush.linearGradient(
                            colors = listOf(
                                CoralPrimary.copy(alpha = 0.18f),
                                AmberAccent.copy(alpha = 0.18f),
                            ),
                        ),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(
                    color = CoralPrimary,
                    strokeWidth = 4.dp,
                    modifier = Modifier.size(64.dp),
                )
            }
        }

        Spacer(modifier = Modifier.height(20.dp))

        Text(
            text = if (state.extractionError == null) state.progress.phaseTitle else "توقف در استخراج",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
        )

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = state.extractionError ?: state.progress.detailText,
            style = MaterialTheme.typography.bodyMedium,
            color = if (state.extractionError != null) {
                MaterialTheme.colorScheme.error
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            textAlign = TextAlign.Center,
        )

        Spacer(modifier = Modifier.height(16.dp))

        if (state.extractionError == null) {
            val fraction = state.progress.fraction
            if (fraction != null) {
                LinearProgressIndicator(
                    progress = { fraction.coerceIn(0f, 1f) },
                    color = CoralPrimary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(50)),
                )
            } else {
                LinearProgressIndicator(
                    color = CoralPrimary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(50)),
                )
            }
        }

        Spacer(modifier = Modifier.height(22.dp))

        // Live Counters Grid
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            CounterStatBox(
                label = "کامنت اصلی",
                value = state.progress.fetchedComments,
                icon = Icons.Rounded.Comment,
                modifier = Modifier.weight(1f),
            )
            CounterStatBox(
                label = "پاسخ (زیرمجموعه)",
                value = state.progress.fetchedReplies,
                icon = Icons.Rounded.Forum,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(modifier = Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            CounterStatBox(
                label = "لایک پست",
                value = state.progress.fetchedPostLikes,
                icon = Icons.Rounded.Favorite,
                modifier = Modifier.weight(1f),
            )
            CounterStatBox(
                label = "لایک کامنت",
                value = state.progress.fetchedCommentLikes,
                icon = Icons.Rounded.ThumbUp,
                modifier = Modifier.weight(1f),
            )
        }

        Spacer(modifier = Modifier.height(26.dp))

        if (state.extractionError != null) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (state.sessionExpired) {
                        Button(
                            onClick = onReconnect,
                            colors = ButtonDefaults.buttonColors(containerColor = CoralPrimary),
                            modifier = Modifier
                                .weight(1f)
                                .height(50.dp),
                        ) {
                            Text("اتصال مجدد به اینستاگرام")
                        }
                    } else {
                        Button(
                            onClick = onRetry,
                            colors = ButtonDefaults.buttonColors(containerColor = CoralPrimary),
                            modifier = Modifier
                                .weight(1f)
                                .height(50.dp),
                        ) {
                            Text("تلاش مجدد")
                        }
                    }
                    if (state.hasPartialItems) {
                        FilledTonalButton(
                            onClick = onStopAndShowPartial,
                            modifier = Modifier
                                .weight(1f)
                                .height(50.dp),
                        ) {
                            Text("مشاهده نتایج فعلی")
                        }
                    }
                }
                TextButton(onClick = onOpenLogs) {
                    Text("مشاهده لاگر (دلیل دقیق خطا)")
                }
            }
        } else {
            OutlinedButton(
                onClick = onStopAndShowPartial,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("stop_extraction_button"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.StopCircle,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (state.hasPartialItems) "توقف و نمایش جدول نتایج فعلی" else "لغو استخراج",
                )
            }
        }
    }
}

@Composable
private fun CounterStatBox(
    label: String,
    value: Int,
    icon: ImageVector,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = CoralPrimary,
                modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = value.toString(),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                fontFamily = PlusJakartaFontFamily,
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
