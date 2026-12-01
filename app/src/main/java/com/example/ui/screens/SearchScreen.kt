package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.PersonSearch
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SubdirectoryArrowLeft
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.model.ExtractedRecord
import com.example.domain.model.HistoricalCommentMatch
import com.example.domain.model.SearchCommentResult
import com.example.ui.components.PostMetadataCard
import com.example.ui.theme.AmberAccent
import com.example.ui.theme.CoralPrimary
import com.example.ui.theme.EmeraldConnected
import com.example.ui.theme.IndigoSecondary
import com.example.ui.theme.PlusJakartaFontFamily
import com.example.ui.viewmodel.SearchUiState
import com.example.util.InstagramUrlParser
import com.example.util.PersianDateFormatter

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(
    state: SearchUiState,
    onQueryChange: (String) -> Unit,
    onSearchSubmit: (String?) -> Unit,
    onInspectProfile: (String) -> Unit,
    onOpenBatch: (String) -> Unit,
    onOpenLogs: () -> Unit = {},
    onNavigateBack: () -> Unit,
) {
    BackHandler { onNavigateBack() }

    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "جستجوی کامنت و پست",
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onNavigateBack,
                        modifier = Modifier.testTag("search_back_button"),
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
            Column(
                modifier = Modifier
                    .widthIn(max = 680.dp)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 2.dp,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(18.dp)) {
                        Text(
                            text = "لینک پست، لینک کامنت یا شناسه کامنت را وارد کنید",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "نتیجه کامنت به همراه مشخصات خود پست استخراج می‌شود و تمام سوابق موجود در دیتابیس نیز نمایش داده می‌شوند.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(modifier = Modifier.height(14.dp))

                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            OutlinedTextField(
                                value = state.query,
                                onValueChange = onQueryChange,
                                placeholder = {
                                    Text(
                                        text = "https://www.instagram.com/p/DdURPsZsMYj/c/18116096213055905",
                                        fontFamily = PlusJakartaFontFamily,
                                    )
                                },
                                isError = state.error != null,
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(onSearch = { onSearchSubmit(null) }),
                                trailingIcon = {
                                    if (state.query.isNotEmpty()) {
                                        IconButton(onClick = { onQueryChange("") }) {
                                            Icon(
                                                imageVector = Icons.Rounded.Clear,
                                                contentDescription = "پاک کردن",
                                            )
                                        }
                                    }
                                },
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("search_comment_input"),
                            )
                        }

                        AnimatedVisibility(visible = state.error != null) {
                            Surface(
                                color = MaterialTheme.colorScheme.errorContainer,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 10.dp),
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

                        Spacer(modifier = Modifier.height(14.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            FilledTonalButton(
                                onClick = {
                                    val clip = clipboard.getText()?.text.orEmpty().trim()
                                    if (clip.isNotEmpty()) onQueryChange(clip)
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
                                onClick = { onSearchSubmit(null) },
                                enabled = !state.isSearching,
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = IndigoSecondary,
                                    contentColor = Color.White,
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(50.dp)
                                    .testTag("search_submit_button"),
                            ) {
                                if (state.isSearching) {
                                    CircularProgressIndicator(
                                        color = Color.White,
                                        strokeWidth = 2.dp,
                                        modifier = Modifier.size(20.dp),
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("در حال جستجو…")
                                } else {
                                    Icon(
                                        imageVector = Icons.Rounded.Search,
                                        contentDescription = null,
                                        modifier = Modifier.size(20.dp),
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("جستجو و بررسی")
                                }
                            }
                        }
                    }
                }

                if (state.recentQueries.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "جستجوهای اخیر",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            state.recentQueries.forEach { q ->
                                AssistChip(
                                    onClick = { onSearchSubmit(q) },
                                    label = {
                                        Text(
                                            text = q.takeLast(28),
                                            fontFamily = PlusJakartaFontFamily,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    },
                                )
                            }
                        }
                    }
                }

                val postMeta = state.postOnlyMetadata
                val result = state.result
                if (postMeta != null) {
                    PostMetadataCard(
                        meta = postMeta,
                        onInspectOwner = onInspectProfile,
                        onCopyPostUrl = { url ->
                            clipboard.setText(AnnotatedString(url))
                            Toast.makeText(context, "لینک پست کپی شد", Toast.LENGTH_SHORT).show()
                        },
                    )
                    if (state.postDbBatchCount > 0) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = EmeraldConnected.copy(alpha = 0.14f),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = "این پست قبلاً ${state.postDbBatchCount} بار در دیتابیس استخراج و ذخیره شده است.",
                                style = MaterialTheme.typography.bodySmall,
                                color = EmeraldConnected,
                                modifier = Modifier.padding(12.dp),
                            )
                        }
                    }
                } else if (result != null) {
                    result.postMetadata?.let { meta ->
                        PostMetadataCard(
                            meta = meta,
                            onInspectOwner = onInspectProfile,
                            onCopyPostUrl = { url ->
                                clipboard.setText(AnnotatedString(url))
                                Toast.makeText(context, "لینک پست کپی شد", Toast.LENGTH_SHORT).show()
                            },
                        )
                    }

                    SearchResultCard(
                        result = result,
                        onCopy = { url ->
                            clipboard.setText(AnnotatedString(url))
                            Toast.makeText(context, "لینک کامنت کپی شد", Toast.LENGTH_SHORT).show()
                        },
                        onInspectProfile = onInspectProfile,
                        onOpenExternal = { url ->
                            if (InstagramUrlParser.isSafeInstagramHttpsUrl(url)) {
                                runCatching {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                }
                            }
                        },
                    )

                    DatabaseHistoryCheckCard(
                        exactMatches = result.databaseMatches,
                        userMatches = result.userHistoryMatches,
                        targetUsername = result.targetComment.username,
                        onOpenBatch = onOpenBatch,
                    )
                } else if (!state.isSearching) {
                    Surface(
                        shape = RoundedCornerShape(22.dp),
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 1.dp,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(22.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Image(
                                painter = painterResource(id = R.drawable.img_empty_search),
                                contentDescription = "تصویر جستجوی کامنت",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(170.dp)
                                    .clip(RoundedCornerShape(16.dp)),
                            )
                            Spacer(modifier = Modifier.height(14.dp))
                            Text(
                                text = "جستجوی دقیق بر اساس لینک پست، کامنت یا شناسه",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center,
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "علاوه بر نمایش کامنت و مشخصات خود پست، دیتابیس برنامه برای سوابق قبلی همین شناسه و کاربر بررسی می‌شود.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchResultCard(
    result: SearchCommentResult,
    onCopy: (String) -> Unit,
    onInspectProfile: (String) -> Unit,
    onOpenExternal: (String) -> Unit,
) {
    val target = result.targetComment

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 3.dp,
        shadowElevation = 4.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("search_result_card"),
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Surface(
                color = EmeraldConnected.copy(alpha = 0.14f),
                shape = RoundedCornerShape(50),
            ) {
                Text(
                    text = result.sourceLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = EmeraldConnected,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }

            result.parentComment?.let { parent ->
                Spacer(modifier = Modifier.height(12.dp))
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "در پاسخ به کامنت @${parent.username}:",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            TextButton(onClick = { onInspectProfile(parent.username.ifBlank { parent.userId }) }) {
                                Text("استخراج اطلاعات", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                        Text(
                            text = parent.text,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                ThumbnailAvatar(target.profilePicUrl, target.username, 48.dp)
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "@${target.username}",
                            style = MaterialTheme.typography.titleMedium,
                            fontFamily = PlusJakartaFontFamily,
                            fontWeight = FontWeight.Bold,
                        )
                        if (target.isVerified) {
                            Spacer(modifier = Modifier.width(4.dp))
                            Icon(
                                imageVector = Icons.Rounded.Verified,
                                contentDescription = "تأییدشده",
                                tint = Color(0xFF3897F0),
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                    if (target.fullName.isNotBlank()) {
                        Text(
                            text = target.fullName,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                FilledTonalButton(
                    onClick = { onInspectProfile(target.username.ifBlank { target.userId }) },
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PersonSearch,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("استخراج اطلاعات", style = MaterialTheme.typography.labelSmall)
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = target.text,
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.padding(14.dp),
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.Favorite,
                        contentDescription = null,
                        tint = CoralPrimary,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "${target.likeCount} لایک",
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.Forum,
                        contentDescription = null,
                        tint = IndigoSecondary,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "${target.replyCount} پاسخ",
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
                Spacer(modifier = Modifier.weight(1f))
                Text(
                    text = PersianDateFormatter.formatCompactJalali(target.createdAtUtc),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onCopy(target.referenceUrl) },
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Text(
                            text = target.referenceUrl,
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = PlusJakartaFontFamily,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = "کپی لینک",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = { onCopy(target.referenceUrl) },
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("کپی لینک")
                }
                Button(
                    onClick = { onOpenExternal(target.referenceUrl) },
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("باز کردن در اینستاگرام")
                }
            }

            if (result.replies.isNotEmpty()) {
                Spacer(modifier = Modifier.height(16.dp))
                HorizontalDivider()
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "زیرمجموعه پاسخ‌ها (${result.replies.size})",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    result.replies.forEach { reply ->
                        ReplyMiniRow(
                            reply = reply,
                            onInspectProfile = { onInspectProfile(reply.username.ifBlank { reply.userId }) },
                            onCopyLink = { onCopy(reply.referenceUrl) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DatabaseHistoryCheckCard(
    exactMatches: List<HistoricalCommentMatch>,
    userMatches: List<HistoricalCommentMatch>,
    targetUsername: String,
    onOpenBatch: (String) -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("search_db_history_card"),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.History,
                    contentDescription = null,
                    tint = AmberAccent,
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "بررسی سوابق در دیتابیس برنامه",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
            }

            if (exactMatches.isEmpty() && userMatches.isEmpty()) {
                Text(
                    text = "سابقه‌ای برای این شناسه کامنت یا کاربر @$targetUsername در استخراج‌های قبلی دیتابیس یافت نشد.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (exactMatches.isNotEmpty()) {
                Text(
                    text = "سوابق دقیق همین شناسه کامنت (${exactMatches.size} مورد):",
                    style = MaterialTheme.typography.labelLarge,
                    color = EmeraldConnected,
                )
                exactMatches.forEach { match ->
                    HistoricalMatchRow(match = match, onOpenBatch = { onOpenBatch(match.batchId) })
                }
            }

            if (userMatches.isNotEmpty()) {
                if (exactMatches.isNotEmpty()) HorizontalDivider()
                Text(
                    text = "سایر کامنت‌های قبلی از @$targetUsername در دیتابیس (${userMatches.size} مورد):",
                    style = MaterialTheme.typography.labelLarge,
                    color = IndigoSecondary,
                )
                userMatches.forEach { match ->
                    HistoricalMatchRow(match = match, onOpenBatch = { onOpenBatch(match.batchId) })
                }
            }
        }
    }
}

@Composable
private fun HistoricalMatchRow(
    match: HistoricalCommentMatch,
    onOpenBatch: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onOpenBatch),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "پست /${match.shortcode}",
                    style = MaterialTheme.typography.labelMedium,
                    fontFamily = PlusJakartaFontFamily,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = PersianDateFormatter.formatJalaliMonthDay(match.extractedAtMillis),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (match.record.text.isNotBlank()) {
                Text(
                    text = match.record.text,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun ReplyMiniRow(
    reply: ExtractedRecord,
    onInspectProfile: () -> Unit,
    onCopyLink: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.2f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Icon(
                imageVector = Icons.Rounded.SubdirectoryArrowLeft,
                contentDescription = null,
                tint = CoralPrimary,
                modifier = Modifier
                    .padding(top = 4.dp)
                    .size(16.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            ThumbnailAvatar(reply.profilePicUrl, reply.username, 30.dp)
            Spacer(modifier = Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "@${reply.username}",
                        style = MaterialTheme.typography.labelMedium,
                        fontFamily = PlusJakartaFontFamily,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "استخراج اطلاعات",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.clickable(onClick = onInspectProfile),
                    )
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = reply.text,
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "${reply.likeCount} لایک • ${PersianDateFormatter.formatCompactJalali(reply.createdAtUtc)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (reply.referenceUrl.isNotBlank()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.8f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(onClick = onCopyLink),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                Text(
                                    text = reply.referenceUrl,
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
                                contentDescription = "کپی لینک پاسخ",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}
