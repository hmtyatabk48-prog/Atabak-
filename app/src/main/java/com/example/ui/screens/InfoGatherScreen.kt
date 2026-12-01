package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PersonSearch
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.ThumbUp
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.domain.model.ActivityGatherItem
import com.example.domain.model.ActivityGatherKind
import com.example.domain.model.InstagramProfileInfo
import com.example.ui.theme.AmberAccent
import com.example.ui.theme.CoralPrimary
import com.example.ui.theme.EmeraldConnected
import com.example.ui.theme.IndigoSecondary
import com.example.ui.theme.PlusJakartaFontFamily
import com.example.ui.viewmodel.InfoGatherUiState
import com.example.util.InstagramUrlParser
import com.example.util.PersianDateFormatter

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun InfoGatherScreen(
    state: InfoGatherUiState,
    onQueryChange: (String) -> Unit,
    onExtraScopesChange: (String) -> Unit,
    onFilterChange: (ActivityGatherKind?) -> Unit,
    onStartGather: () -> Unit,
    onStopGather: () -> Unit,
    onInspectProfile: (String) -> Unit,
    onOpenLogs: () -> Unit = {},
    onNavigateBack: () -> Unit,
) {
    BackHandler { onNavigateBack() }
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    var showExtraScopes by remember { mutableStateOf(false) }

    val filteredItems = remember(state.items, state.selectedFilter) {
        if (state.selectedFilter == null) {
            state.items
        } else {
            state.items.filter { it.kind == state.selectedFilter }
        }
    }

    val likesCount = remember(state.items) {
        state.items.count { it.kind == ActivityGatherKind.LIKED_POST }
    }
    val commentsCount = remember(state.items) {
        state.items.count { it.kind == ActivityGatherKind.COMMENT_MADE }
    }
    val commentLikesCount = remember(state.items) {
        state.items.count { it.kind == ActivityGatherKind.COMMENT_LIKE_MADE }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "کسب اطلاعات",
                            style = MaterialTheme.typography.titleLarge,
                        )
                        Text(
                            text = "ردیابی پست‌های لایک‌شده و کامنت‌های کاربر هدف",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = onNavigateBack,
                        modifier = Modifier.testTag("info_gather_back_button"),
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
                    .widthIn(max = 700.dp)
                    .fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // Input & Controls Card
                item(key = "input_card") {
                    Surface(
                        shape = RoundedCornerShape(22.dp),
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 2.dp,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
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
                                        imageVector = Icons.Rounded.Radar,
                                        contentDescription = null,
                                        tint = CoralPrimary,
                                    )
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "شناسه یا آیدی کاربر هدف",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    Text(
                                        text = "نام کاربری (@username)، لینک پروفایل یا آیدی عددی را وارد کنید",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }

                            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                OutlinedTextField(
                                    value = state.queryInput,
                                    onValueChange = onQueryChange,
                                    placeholder = {
                                        Text(
                                            text = "username یا 123456789 یا لینک پروفایل",
                                            fontFamily = PlusJakartaFontFamily,
                                        )
                                    },
                                    isError = state.error != null,
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                    keyboardActions = KeyboardActions(onSearch = { onStartGather() }),
                                    trailingIcon = {
                                        if (state.queryInput.isNotEmpty()) {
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
                                        .testTag("info_gather_query_input"),
                                )
                            }

                            // Collapsible optional extra target pages/posts
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable { showExtraScopes = !showExtraScopes },
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = "پست‌ها یا پیج‌های هدف تکمیلی (اختیاری)",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    Icon(
                                        imageVector = if (showExtraScopes) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                        contentDescription = "باز یا بسته کردن بخش تکمیلی",
                                    )
                                }
                            }

                            AnimatedVisibility(visible = showExtraScopes) {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        text = "اگر پیج‌ها یا پست‌های خاصی مدنظر دارید، لینک پست یا نام کاربری پیج‌ها را (با خط جدید یا کاما جدا کنید) وارد کنید تا زنده بررسی شوند:",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                        OutlinedTextField(
                                            value = state.extraScopesInput,
                                            onValueChange = onExtraScopesChange,
                                            placeholder = {
                                                Text(
                                                    text = "@page1, https://www.instagram.com/p/...",
                                                    fontFamily = PlusJakartaFontFamily,
                                                )
                                            },
                                            minLines = 2,
                                            maxLines = 4,
                                            shape = RoundedCornerShape(14.dp),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("info_gather_extra_scopes_input"),
                                        )
                                    }
                                }
                            }

                            // Honest Scope Note
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = IndigoSecondary.copy(alpha = 0.08f),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    verticalAlignment = Alignment.Top,
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Info,
                                        contentDescription = null,
                                        tint = IndigoSecondary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = "برای اکانت متصل خودتان، فهرست کامل پست‌های لایک‌شده مستقیماً دریافت می‌شود. برای سایر کاربران، پست‌های عمومی و تگ‌شدهٔ کاربر، سوابق دیتابیس برنامه و پیج‌های تکمیلی به‌صورت زنده اسکن می‌شوند.",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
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
                                FilledTonalButton(
                                    onClick = {
                                        val clip = clipboard.getText()?.text.orEmpty().trim()
                                        if (clip.isNotEmpty()) onQueryChange(clip)
                                    },
                                    enabled = !state.isLoading,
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
                                    onClick = onStartGather,
                                    enabled = !state.isLoading,
                                    shape = RoundedCornerShape(14.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = CoralPrimary,
                                        contentColor = Color.White,
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(50.dp)
                                        .testTag("info_gather_start_button"),
                                ) {
                                    if (state.isLoading) {
                                        CircularProgressIndicator(
                                            color = Color.White,
                                            strokeWidth = 2.dp,
                                            modifier = Modifier.size(20.dp),
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text("در حال بررسی…")
                                    } else {
                                        Icon(
                                            imageVector = Icons.Rounded.Radar,
                                            contentDescription = null,
                                            modifier = Modifier.size(20.dp),
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text("شروع کسب اطلاعات")
                                    }
                                }
                            }
                        }
                    }
                }

                // Live Progress Card
                if (state.isLoading && state.progress != null) {
                    item(key = "progress_card") {
                        val p = state.progress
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
                                    text = p.phaseTitle,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = CoralPrimary,
                                )
                                Text(
                                    text = p.detailText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                if (p.totalPosts > 0) {
                                    LinearProgressIndicator(
                                        progress = { (p.scannedPosts.toFloat() / p.totalPosts.toFloat()).coerceIn(0f, 1f) },
                                        color = CoralPrimary,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(6.dp)
                                            .clip(RoundedCornerShape(50)),
                                    )
                                } else {
                                    LinearProgressIndicator(
                                        color = CoralPrimary,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(6.dp)
                                            .clip(RoundedCornerShape(50)),
                                    )
                                }
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    GatherStatPill("پست اسکن‌شده", state.scannedPostsCount, IndigoSecondary)
                                    GatherStatPill("لایک یافت‌شده", likesCount, CoralPrimary)
                                    GatherStatPill("کامنت یافت‌شده", commentsCount, EmeraldConnected)
                                }
                                OutlinedButton(
                                    onClick = onStopGather,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("info_gather_stop_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Stop,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("توقف و نمایش نتایج فعلی")
                                }
                            }
                        }
                    }
                }

                // Target Profile Summary Card
                state.targetProfile?.let { profile ->
                    item(key = "target_profile") {
                        TargetProfileHeaderCard(
                            profile = profile,
                            isOwnAccount = state.isOwnAccount,
                            likesCount = likesCount,
                            commentsCount = commentsCount,
                            commentLikesCount = commentLikesCount,
                            onInspectProfile = {
                                onInspectProfile(profile.username.ifBlank { profile.userId })
                            },
                        )
                    }
                }

                // Filter Chips
                if (state.items.isNotEmpty()) {
                    item(key = "filter_chips") {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            item {
                                FilterChip(
                                    selected = state.selectedFilter == null,
                                    onClick = { onFilterChange(null) },
                                    label = { Text("همه (${state.items.size})") },
                                )
                            }
                            item {
                                FilterChip(
                                    selected = state.selectedFilter == ActivityGatherKind.LIKED_POST,
                                    onClick = {
                                        onFilterChange(
                                            if (state.selectedFilter == ActivityGatherKind.LIKED_POST) null
                                            else ActivityGatherKind.LIKED_POST,
                                        )
                                    },
                                    label = { Text("پست‌های لایک‌شده ($likesCount)") },
                                )
                            }
                            item {
                                FilterChip(
                                    selected = state.selectedFilter == ActivityGatherKind.COMMENT_MADE,
                                    onClick = {
                                        onFilterChange(
                                            if (state.selectedFilter == ActivityGatherKind.COMMENT_MADE) null
                                            else ActivityGatherKind.COMMENT_MADE,
                                        )
                                    },
                                    label = { Text("کامنت‌های گذاشته‌شده ($commentsCount)") },
                                )
                            }
                            if (commentLikesCount > 0) {
                                item {
                                    FilterChip(
                                        selected = state.selectedFilter == ActivityGatherKind.COMMENT_LIKE_MADE,
                                        onClick = {
                                            onFilterChange(
                                                if (state.selectedFilter == ActivityGatherKind.COMMENT_LIKE_MADE) null
                                                else ActivityGatherKind.COMMENT_LIKE_MADE,
                                            )
                                        },
                                        label = { Text("لایک کامنت ($commentLikesCount)") },
                                    )
                                }
                            }
                        }
                    }
                }

                // Results or Empty State
                if (!state.isLoading && state.targetProfile != null && filteredItems.isEmpty()) {
                    item(key = "empty_results") {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.surface,
                            tonalElevation = 1.dp,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(22.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Radar,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                                    modifier = Modifier.size(36.dp),
                                )
                                Text(
                                    text = "فعلاً لایک یا کامنتی برای این کاربر یافت نشد",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    text = if (state.targetProfile.isPrivate) {
                                        "این پیج خصوصی است؛ اگر آدرس پست‌ها یا پیج‌های دیگری را که کاربر در آن‌ها تعامل داشته در بخش «پست‌ها یا پیج‌های تکمیلی» وارد کنید، آن‌ها نیز بررسی می‌شوند."
                                    } else {
                                        "در ${state.scannedPostsCount} پست بررسی‌شده موردی ثبت نشده بود. می‌توانید پیج‌ها یا پست‌های هدف بیشتری در بخش تکمیلی اضافه کنید."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                } else {
                    items(
                        items = filteredItems,
                        key = { it.uniqueKey },
                    ) { item ->
                        ActivityGatherItemCard(
                            item = item,
                            onCopyLink = {
                                val target = item.referenceUrl.ifBlank { item.postUrl }
                                clipboard.setText(AnnotatedString(target))
                                Toast.makeText(context, "لینک مستقیم کپی شد", Toast.LENGTH_SHORT).show()
                            },
                            onOpenExternal = {
                                val target = item.referenceUrl.ifBlank { item.postUrl }
                                if (InstagramUrlParser.isSafeInstagramHttpsUrl(target)) {
                                    runCatching {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(target)))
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TargetProfileHeaderCard(
    profile: InstagramProfileInfo,
    isOwnAccount: Boolean,
    likesCount: Int,
    commentsCount: Int,
    commentLikesCount: Int,
    onInspectProfile: () -> Unit,
) {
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
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                ThumbnailAvatar(profile.profilePicUrlHd, profile.username, 52.dp)
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "@${profile.username}",
                        style = MaterialTheme.typography.titleMedium,
                        fontFamily = PlusJakartaFontFamily,
                        fontWeight = FontWeight.Bold,
                    )
                    if (profile.fullName.isNotBlank()) {
                        Text(
                            text = profile.fullName,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        text = "آیدی عددی: ${profile.userId.ifBlank { "نامشخص" }}" +
                            if (isOwnAccount) " • اکانت متصل خودتان" else "",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                GatherStatPill("پست لایک‌شده", likesCount, CoralPrimary)
                GatherStatPill("کامنت ثبت‌شده", commentsCount, IndigoSecondary)
                if (commentLikesCount > 0) {
                    GatherStatPill("لایک کامنت", commentLikesCount, Color(0xFF9333EA))
                }
            }

            OutlinedButton(
                onClick = onInspectProfile,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("info_gather_inspect_profile_button"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.PersonSearch,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("استخراج اطلاعات کامل پیج")
            }
        }
    }
}

@Composable
private fun GatherStatPill(label: String, count: Int, accent: Color) {
    Surface(
        shape = RoundedCornerShape(50),
        color = accent.copy(alpha = 0.12f),
    ) {
        Text(
            text = "$label: ${PersianDateFormatter.formatCount(count)}",
            style = MaterialTheme.typography.labelSmall,
            color = accent,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
        )
    }
}

@Composable
private fun ActivityGatherItemCard(
    item: ActivityGatherItem,
    onCopyLink: () -> Unit,
    onOpenExternal: () -> Unit,
) {
    val (kindAccent, kindIcon) = when (item.kind) {
        ActivityGatherKind.LIKED_POST -> CoralPrimary to Icons.Rounded.Favorite
        ActivityGatherKind.COMMENT_MADE -> IndigoSecondary to Icons.Rounded.Forum
        ActivityGatherKind.COMMENT_LIKE_MADE -> Color(0xFF9333EA) to Icons.Rounded.ThumbUp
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
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (item.postThumbnailUrl.isNotBlank()) {
                    AsyncImage(
                        model = item.postThumbnailUrl,
                        contentDescription = "تصویر پست ${item.postShortcode}",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant),
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                }
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = kindAccent.copy(alpha = 0.14f),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = kindIcon,
                                    contentDescription = null,
                                    tint = kindAccent,
                                    modifier = Modifier.size(13.dp),
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = item.kind.labelFa,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = kindAccent,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                        if (item.postOwnerUsername.isNotBlank()) {
                            Text(
                                text = "@${item.postOwnerUsername}",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = PlusJakartaFontFamily,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = buildString {
                            append("/${item.postShortcode}")
                            if (item.timestampUtc > 0L) {
                                append(" • ").append(PersianDateFormatter.formatCompactJalali(item.timestampUtc))
                            }
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (item.commentText.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = item.commentText,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(10.dp),
                    )
                }
            } else if (item.postCaptionSnippet.isNotBlank()) {
                Text(
                    text = item.postCaptionSnippet,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                ) {
                    Text(
                        text = item.sourceLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }

                Row {
                    TextButton(onClick = onCopyLink) {
                        Icon(
                            imageVector = Icons.Rounded.ContentCopy,
                            contentDescription = "کپی لینک",
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("کپی لینک", style = MaterialTheme.typography.labelMedium)
                    }
                    IconButton(onClick = onOpenExternal) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                            contentDescription = "باز کردن در اینستاگرام",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}
