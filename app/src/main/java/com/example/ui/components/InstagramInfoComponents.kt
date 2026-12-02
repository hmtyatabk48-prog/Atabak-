package com.example.ui.components

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AlternateEmail
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PersonSearch
import androidx.compose.material.icons.rounded.Phone
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.domain.model.InstagramProfileInfo
import com.example.domain.model.PostMetadata
import com.example.ui.screens.ThumbnailAvatar
import com.example.ui.theme.AmberAccent
import com.example.ui.theme.CoralPrimary
import com.example.ui.theme.EmeraldConnected
import com.example.ui.theme.IndigoSecondary
import com.example.ui.theme.PlusJakartaFontFamily
import com.example.ui.viewmodel.ProfileSheetUiState
import com.example.util.InstagramUrlParser
import com.example.util.PersianDateFormatter

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PostMetadataCard(
    meta: PostMetadata,
    onInspectOwner: (String) -> Unit,
    onCopyPostUrl: (String) -> Unit,
    onWatchMedia: ((PostMetadata) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
        shadowElevation = 2.dp,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (meta.thumbnailUrl.isNotBlank()) {
                    AsyncImage(
                        model = meta.thumbnailUrl,
                        contentDescription = "تصویر پست ${meta.shortcode}",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(64.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant),
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                }
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (meta.ownerAvatarUrl.isNotBlank()) {
                            ThumbnailAvatar(meta.ownerAvatarUrl, meta.ownerUsername, 24.dp)
                            Spacer(modifier = Modifier.width(6.dp))
                        }
                        Text(
                            text = if (meta.ownerUsername.isNotBlank()) "@${meta.ownerUsername}" else "/${meta.postType}/${meta.shortcode}",
                            style = MaterialTheme.typography.titleSmall,
                            fontFamily = PlusJakartaFontFamily,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (meta.ownerIsVerified) {
                            Spacer(modifier = Modifier.width(4.dp))
                            Icon(
                                imageVector = Icons.Rounded.Verified,
                                contentDescription = "تأییدشده",
                                tint = Color(0xFF3897F0),
                                modifier = Modifier.size(15.dp),
                            )
                        }
                    }
                    if (meta.ownerFullName.isNotBlank()) {
                        Text(
                            text = meta.ownerFullName,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        text = if (meta.takenAtUtc > 0L) {
                            "انتشار: ${PersianDateFormatter.formatCompactJalali(meta.takenAtUtc)}"
                        } else {
                            "شناسه مدیا: ${meta.mediaId}"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (meta.caption.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = meta.caption,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(10.dp),
                    )
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                MetaCountChip(Icons.Rounded.Favorite, "${PersianDateFormatter.formatCount(meta.likeCount)} لایک", CoralPrimary)
                MetaCountChip(Icons.Rounded.Forum, "${PersianDateFormatter.formatCount(meta.commentCount)} کامنت", IndigoSecondary)
                if (meta.viewOrPlayCount > 0) {
                    MetaCountChip(Icons.Rounded.Visibility, "${PersianDateFormatter.formatCount(meta.viewOrPlayCount)} بازدید", AmberAccent)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val ownerTarget = meta.ownerUsername.ifBlank { meta.ownerUserId }
                if (ownerTarget.isNotBlank()) {
                    FilledTonalButton(
                        onClick = { onInspectOwner(ownerTarget) },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("extract_post_owner_info_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PersonSearch,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("استخراج اطلاعات پیج", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                OutlinedButton(
                    onClick = { onCopyPostUrl(meta.postUrl) },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("کپی لینک پست", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (onWatchMedia != null) {
                FilledTonalButton(
                    onClick = { onWatchMedia(meta) },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(
                        imageVector = if (meta.isVideo) Icons.Rounded.PlayCircle else Icons.Rounded.Image,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (meta.isVideo) "پخش ویدیو / ریلز در برنامه" else "مشاهده کامل تصویر پست")
                }
            }
        }
    }
}

@Composable
private fun MetaCountChip(icon: ImageVector, label: String, accent: Color) {
    Surface(
        shape = RoundedCornerShape(50),
        color = accent.copy(alpha = 0.12f),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(14.dp),
            )
            Spacer(modifier = Modifier.width(5.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = accent,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
fun ProfileInfoDialog(
    state: ProfileSheetUiState,
    onDismiss: () -> Unit,
) {
    if (!state.isVisible) return

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.PersonSearch,
                    contentDescription = null,
                    tint = CoralPrimary,
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "استخراج اطلاعات پیج",
                    style = MaterialTheme.typography.titleLarge,
                )
            }
        },
        text = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 120.dp, max = 460.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                when {
                    state.isLoading -> {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            CircularProgressIndicator(color = CoralPrimary)
                            Text(
                                text = "در حال دریافت مشخصات کامل ${state.targetLabel}…",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    state.error != null -> {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = state.error,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(14.dp),
                            )
                        }
                    }

                    state.profile != null -> {
                        ProfileInfoDetailsCard(profile = state.profile)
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProfileInfoDetailsCard(
    profile: InstagramProfileInfo,
    modifier: Modifier = Modifier,
) {
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current

    fun copyText(label: String, value: String) {
        if (value.isBlank()) return
        clipboard.setText(AnnotatedString(value))
        Toast.makeText(context, "$label کپی شد", Toast.LENGTH_SHORT).show()
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Header: Avatar + Username + Full Name
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            ThumbnailAvatar(profile.profilePicUrlHd, profile.username, 62.dp)
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "@${profile.username}",
                        style = MaterialTheme.typography.titleMedium,
                        fontFamily = PlusJakartaFontFamily,
                        fontWeight = FontWeight.Bold,
                    )
                    if (profile.isVerified) {
                        Spacer(modifier = Modifier.width(4.dp))
                        Icon(
                            imageVector = Icons.Rounded.Verified,
                            contentDescription = "تأییدشده",
                            tint = Color(0xFF3897F0),
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
                if (profile.fullName.isNotBlank()) {
                    Text(
                        text = profile.fullName,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (profile.categoryName.isNotBlank()) {
                    Text(
                        text = profile.categoryName,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }

        // Status Badges
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            StatusChip(
                icon = if (profile.isPrivate) Icons.Rounded.Lock else Icons.Rounded.Public,
                label = if (profile.isPrivate) "پیج خصوصی (Private)" else "پیج عمومی (Public)",
                accent = if (profile.isPrivate) AmberAccent else EmeraldConnected,
            )
            if (profile.isBusiness) {
                StatusChip(
                    icon = Icons.Rounded.Category,
                    label = "حساب تجاری / حرفه‌ای",
                    accent = IndigoSecondary,
                )
            }
            if (profile.isVerified) {
                StatusChip(
                    icon = Icons.Rounded.Verified,
                    label = "تیک آبی",
                    accent = Color(0xFF3897F0),
                )
            }
        }

        // Counts Strip
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ProfileCountBox("پست", profile.postCount, Modifier.weight(1f))
            ProfileCountBox("فالوور", profile.followerCount, Modifier.weight(1f))
            ProfileCountBox("فالوینگ", profile.followingCount, Modifier.weight(1f))
        }

        // Key Fields (Numeric ID, Creation Year, Bio, Contact, Links)
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                CopyableInfoRow(
                    icon = Icons.Rounded.Badge,
                    label = "آیدی عددی (User ID)",
                    value = profile.userId.ifBlank { "نامشخص" },
                    isLtr = true,
                    onCopy = { copyText("آیدی عددی", profile.userId) },
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                CopyableInfoRow(
                    icon = Icons.Rounded.AlternateEmail,
                    label = "نام کاربری",
                    value = "@${profile.username}",
                    isLtr = true,
                    onCopy = { copyText("نام کاربری", profile.username) },
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                CopyableInfoRow(
                    icon = Icons.Rounded.CalendarMonth,
                    label = "سال ساخت / تاریخ پیوستن",
                    value = profile.dateJoinedLabel,
                    isLtr = false,
                    onCopy = { copyText("تاریخ پیوستن", profile.dateJoinedLabel) },
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                CopyableInfoRow(
                    icon = Icons.Rounded.History,
                    label = "تعداد تغییر نام کاربری (آیدی)",
                    value = profile.formerUsernamesCountLabel,
                    isLtr = false,
                    onCopy = { copyText("تعداد تغییر آیدی", profile.formerUsernamesCountLabel) },
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                val countryText = profile.accountCountryLabel.ifBlank { "توسط اینستاگرام منتشر نشده" }
                CopyableInfoRow(
                    icon = Icons.Rounded.LocationOn,
                    label = "کشور مدیریت‌کننده پیج",
                    value = countryText,
                    isLtr = false,
                    onCopy = { copyText("کشور مدیریت‌کننده پیج", countryText) },
                )

                if (profile.publicPhone.isNotBlank()) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    CopyableInfoRow(
                        icon = Icons.Rounded.Phone,
                        label = "شماره تماس عمومی پیج",
                        value = profile.publicPhone,
                        isLtr = true,
                        onCopy = { copyText("شماره تماس", profile.publicPhone) },
                    )
                }

                if (profile.publicEmail.isNotBlank()) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    CopyableInfoRow(
                        icon = Icons.Rounded.Info,
                        label = "ایمیل عمومی پیج",
                        value = profile.publicEmail,
                        isLtr = true,
                        onCopy = { copyText("ایمیل", profile.publicEmail) },
                    )
                }
            }
        }

        // Biography
        if (profile.biography.isNotBlank()) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .clickable { copyText("بیوگرافی", profile.biography) },
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "بیوگرافی (برای کپی لمس کنید)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Icon(
                            imageVector = Icons.Rounded.ContentCopy,
                            contentDescription = "کپی بیوگرافی",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = profile.biography,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }

        // Bio Links
        if (profile.bioLinks.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "لینک‌های داخل بیو (${profile.bioLinks.size})",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                )
                profile.bioLinks.forEach { link ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { copyText("لینک بیو", link.url) },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Link,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                if (link.title.isNotBlank() && link.title != link.url) {
                                    Text(
                                        text = link.title,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                    Text(
                                        text = link.url,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = PlusJakartaFontFamily,
                                        color = MaterialTheme.colorScheme.primary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            Icon(
                                imageVector = Icons.Rounded.ContentCopy,
                                contentDescription = "کپی لینک",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(15.dp),
                            )
                        }
                    }
                }
            }
        }

        // Open Profile in Instagram
        val profileUrl = "https://www.instagram.com/${profile.username}/"
        OutlinedButton(
            onClick = {
                if (InstagramUrlParser.isSafeInstagramHttpsUrl(profileUrl)) {
                    runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(profileUrl)))
                    }
                }
            },
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text("مشاهده صفحه در اینستاگرام")
        }
    }
}

@Composable
private fun StatusChip(icon: ImageVector, label: String, accent: Color) {
    Surface(
        shape = RoundedCornerShape(50),
        color = accent.copy(alpha = 0.14f),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(14.dp),
            )
            Spacer(modifier = Modifier.width(5.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = accent,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
private fun ProfileCountBox(label: String, value: Int, modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(vertical = 10.dp, horizontal = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = PersianDateFormatter.formatCount(value),
                style = MaterialTheme.typography.titleMedium,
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

@Composable
private fun CopyableInfoRow(
    icon: ImageVector,
    label: String,
    value: String,
    isLtr: Boolean,
    onCopy: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onCopy)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(18.dp),
        )
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            CompositionLocalProvider(
                LocalLayoutDirection provides if (isLtr) LayoutDirection.Ltr else LayoutDirection.Rtl,
            ) {
                Text(
                    text = value,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = if (isLtr) PlusJakartaFontFamily else MaterialTheme.typography.bodyMedium.fontFamily,
                )
            }
        }
        Icon(
            imageVector = Icons.Rounded.ContentCopy,
            contentDescription = "کپی $label",
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(16.dp),
        )
    }
}
