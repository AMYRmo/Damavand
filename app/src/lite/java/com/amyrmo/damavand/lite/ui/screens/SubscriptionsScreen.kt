package com.amyrmo.damavand.lite.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.amyrmo.damavand.lite.AppNotificationManager
import com.amyrmo.damavand.lite.R
import com.amyrmo.damavand.lite.Subscription
import com.amyrmo.damavand.lite.SubscriptionPreset
import com.amyrmo.damavand.lite.SubscriptionUserAgents
import com.amyrmo.damavand.lite.ui.LiteViewModel
import com.amyrmo.damavand.lite.ui.components.ChevronDownVector
import com.amyrmo.damavand.lite.ui.components.ChevronUpVector
import com.amyrmo.damavand.lite.ui.components.CircleIconButton
import com.amyrmo.damavand.lite.ui.components.EditVector
import com.amyrmo.damavand.lite.ui.components.RefreshVector
import com.amyrmo.damavand.lite.ui.components.ShareVector
import com.amyrmo.damavand.lite.ui.components.TrashVector
import com.amyrmo.damavand.lite.ui.subscriptionUsageMath
import com.amyrmo.damavand.lite.ui.subscriptionUsageTexts
import com.amyrmo.damavand.lite.ui.theme.LiteColors
import com.amyrmo.damavand.lite.ui.theme.LiteFormat
import com.amyrmo.damavand.lite.ui.theme.Vazirmatn
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Subscriptions manager (rewritten 1.0.9 from ZedSecure 3.2.0
 * `SubscriptionsSheet`, as a Damavand full screen): an add form
 * (name / URL / User-Agent picker), a group form, and the list —
 * each row with reorder chevrons, an auto-update Switch, refresh /
 * share / edit / delete, and the usage block (bar, usage + expiry,
 * Support / Website chips). The look stays Damavand's (surface
 * cards, Damavand Red accent, Vazirmatn); only the logic and the
 * content come from ZedSecure.
 */
@Composable
fun SubscriptionsScreen(vm: LiteViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    val subscriptions by vm.subscriptions.collectAsState()
    val profiles by vm.profiles.collectAsState()
    val updatingSubs by vm.updatingSubs.collectAsState()
    val subErrors by vm.subErrors.collectAsState()
    var editSub by remember { mutableStateOf<Subscription?>(null) }
    var deleteSub by remember { mutableStateOf<Subscription?>(null) }

    var addName by rememberSaveable { mutableStateOf("") }
    var addUrl by rememberSaveable { mutableStateOf("") }
    var addUa by rememberSaveable { mutableStateOf<String?>(null) }
    var addedUrl by remember { mutableStateOf<String?>(null) }
    val subImport by vm.subImport.collectAsState()
    val adding = subImport == LiteViewModel.SubImportState.Adding
    LaunchedEffect(subImport) {
        when (val st = subImport) {
            is LiteViewModel.SubImportState.Added -> {
                val url = addedUrl
                addedUrl = null
                vm.resetSubImport()
                val sub = subscriptions.firstOrNull { it.url == url }
                val count = profiles.count { it.subscriptionUrl == url }
                AppNotificationManager.show(
                    context.getString(
                        R.string.subs_imported,
                        sub?.let { it.title.ifBlank { it.displayName } }.orEmpty(),
                        count
                    )
                )
                addName = ""
                addUrl = ""
                addUa = null
            }
            is LiteViewModel.SubImportState.Failed -> {
                vm.resetSubImport()
                AppNotificationManager.show(
                    if (st.count > 0) context.getString(st.resId, st.count)
                    else context.getString(st.resId)
                )
            }
            else -> Unit
        }
    }

    var groupName by rememberSaveable { mutableStateOf("") }

    fun shareText(text: String) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        context.startActivity(Intent.createChooser(intent, null))
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp)
    ) {
        item {
            Spacer(Modifier.height(24.dp))
            SubScreenHeader(titleRes = R.string.subs_title, onBack = onBack)
            Spacer(Modifier.height(16.dp))
        }
        // ---- add subscription ----
        item {
            Text(
                text = stringResource(R.string.subs_add),
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = LiteColors.text,
                fontFamily = Vazirmatn
            )
            Spacer(Modifier.height(8.dp))
            SubTextField(
                value = addName,
                onValueChange = { addName = it },
                placeholderRes = R.string.subs_name,
                enabled = !adding
            )
            Spacer(Modifier.height(8.dp))
            SubTextField(
                value = addUrl,
                onValueChange = { addUrl = it },
                placeholderRes = R.string.subs_url,
                enabled = !adding,
                ltr = true,
                keyboardType = KeyboardType.Uri
            )
            Spacer(Modifier.height(8.dp))
            UserAgentPicker(
                selected = addUa,
                onSelected = { addUa = it },
                enabled = !adding
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.subs_ua_hint),
                fontSize = 12.sp,
                color = LiteColors.textSecondary,
                fontFamily = Vazirmatn
            )
            Spacer(Modifier.height(12.dp))
            AddFetchButton(
                enabled = addUrl.isNotBlank() && !adding,
                adding = adding,
                onClick = {
                    addedUrl = addUrl.trim()
                    vm.addSubscription(addUrl.trim(), addName.trim(), addUa)
                }
            )
            Spacer(Modifier.height(24.dp))
        }
        // ---- add group ----
        item {
            Text(
                text = stringResource(R.string.groups_add),
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = LiteColors.text,
                fontFamily = Vazirmatn
            )
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                SubTextField(
                    value = groupName,
                    onValueChange = { groupName = it },
                    placeholderRes = R.string.groups_name,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                TextButton(
                    enabled = groupName.isNotBlank(),
                    onClick = {
                        vm.addGroup(groupName.trim())
                        groupName = ""
                    }
                ) {
                    Text(
                        text = stringResource(R.string.subs_add),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (groupName.isNotBlank()) LiteColors.accent else LiteColors.textMuted,
                        fontFamily = Vazirmatn
                    )
                }
            }
            Spacer(Modifier.height(24.dp))
        }
        // ---- existing list ----
        item {
            Text(
                text = stringResource(R.string.subs_existing),
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = LiteColors.text,
                fontFamily = Vazirmatn
            )
            Spacer(Modifier.height(8.dp))
        }
        if (subscriptions.isEmpty()) {
            item {
                Text(
                    text = stringResource(R.string.subs_empty),
                    fontSize = 14.sp,
                    color = LiteColors.textSecondary,
                    fontFamily = Vazirmatn,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 32.dp, bottom = 32.dp)
                )
            }
        } else {
            itemsIndexed(subscriptions, key = { _, sub -> sub.id.ifBlank { sub.url } }) { index, sub ->
                val count = sub.serverCount.takeIf { it > 0 }
                    ?: profiles.count { it.subscriptionUrl == sub.url }
                SubscriptionRow(
                    sub = sub,
                    profileCount = count,
                    canMoveUp = index > 0,
                    canMoveDown = index < subscriptions.lastIndex,
                    updating = sub.id in updatingSubs,
                    errorRes = subErrors[sub.id]?.let { err ->
                        if (err.arg != null) context.getString(err.resId, err.arg)
                        else context.getString(err.resId)
                    },
                    onMoveUp = {
                        if (index > 0) vm.moveSubscription(sub.id, subscriptions[index - 1].id)
                    },
                    onMoveDown = {
                        if (index < subscriptions.lastIndex) {
                            vm.moveSubscription(sub.id, subscriptions[index + 1].id)
                        }
                    },
                    onAutoUpdate = { vm.setSubscriptionAutoUpdate(sub.id, it) },
                    onRefresh = { vm.updateSubscription(sub.id) },
                    onShare = { shareText(sub.url) },
                    onEdit = { editSub = sub },
                    onDelete = { deleteSub = sub }
                )
                Spacer(Modifier.height(12.dp))
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }

    val editing = editSub
    if (editing != null) {
        EditSubscriptionDialog(
            sub = editing,
            onDismiss = { editSub = null },
            onSave = { name, ua, url, preset ->
                vm.editSubscription(editing.id, name, ua, url, preset)
                editSub = null
            }
        )
    }

    val deleting = deleteSub
    if (deleting != null) {
        AlertDialog(
            onDismissRequest = { deleteSub = null },
            title = {
                Text(
                    text = stringResource(R.string.sub_delete_title),
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = LiteColors.text,
                    fontFamily = Vazirmatn
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.sub_delete_body, deleting.displayName),
                    fontSize = 14.sp,
                    color = LiteColors.textSecondary,
                    fontFamily = Vazirmatn
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        vm.deleteSubscription(deleting.id)
                        deleteSub = null
                    }
                ) {
                    Text(
                        text = stringResource(R.string.server_delete_confirm),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = LiteColors.error,
                        fontFamily = Vazirmatn
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteSub = null }) {
                    Text(
                        text = stringResource(R.string.sub_import_cancel),
                        fontSize = 14.sp,
                        color = LiteColors.textSecondary,
                        fontFamily = Vazirmatn
                    )
                }
            },
            containerColor = LiteColors.surface,
            shape = RoundedCornerShape(20.dp)
        )
    }
}

@Composable
private fun SubTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholderRes: Int,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    ltr: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text,
    minLines: Int = 1,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        placeholder = {
            Text(
                text = stringResource(placeholderRes),
                fontSize = 14.sp,
                color = LiteColors.textMuted,
                fontFamily = Vazirmatn
            )
        },
        singleLine = minLines == 1,
        minLines = minLines,
        enabled = enabled,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        textStyle = TextStyle(
            fontFamily = Vazirmatn,
            fontSize = 14.sp,
            color = LiteColors.text,
            textDirection = if (ltr) TextDirection.Ltr else TextDirection.Content
        ),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = LiteColors.hairlineStrong,
            unfocusedBorderColor = LiteColors.hairline,
            cursorColor = LiteColors.accent,
            focusedContainerColor = Color.Transparent,
            unfocusedContainerColor = Color.Transparent
        ),
        shape = RoundedCornerShape(10.dp),
        modifier = modifier.fillMaxWidth()
    )
}

@Composable
private fun AddFetchButton(enabled: Boolean, adding: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(50.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(if (enabled) LiteColors.accent else LiteColors.surface2)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (adding) {
            CircularProgressIndicator(
                modifier = Modifier.size(20.dp),
                color = Color.White,
                strokeWidth = 2.dp
            )
            Spacer(Modifier.width(8.dp))
        }
        Text(
            text = stringResource(R.string.subs_add_and_fetch),
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            color = if (enabled) Color.White else LiteColors.textMuted,
            fontFamily = Vazirmatn
        )
    }
}

/**
 * The per-subscription User-Agent picker (1.0.9, ZedSecure
 * `UserAgentPicker`): Damavand (the default, stored as ""), v2rayNG,
 * sing-box, Custom (a text field). Any stored value that matches
 * none of the three presets shows as Custom with the value kept.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UserAgentPicker(
    selected: String?,
    onSelected: (String?) -> Unit,
    enabled: Boolean = true,
) {
    val stored = selected?.trim().orEmpty()
    val choice = when (stored) {
        "" -> "damavand"
        SubscriptionUserAgents.V2RAYNG -> "v2rayng"
        SubscriptionUserAgents.SING_BOX -> "singbox"
        else -> "custom"
    }
    var customText by remember(stored) { mutableStateOf(if (choice == "custom") stored else "") }
    // Whether the Custom field is open — kept separate from the
    // stored value, so tapping Custom with an empty field never
    // stores the literal word "custom" as the User-Agent.
    var customOpen by remember { mutableStateOf(choice == "custom") }
    Column {
        Text(
            text = stringResource(R.string.subs_ua_preset),
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = LiteColors.textSecondary,
            fontFamily = Vazirmatn
        )
        Spacer(Modifier.height(6.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            UaChip(
                labelRes = R.string.subs_ua_damavand,
                selected = choice == "damavand" && !customOpen,
                enabled = enabled,
                onClick = { customOpen = false; onSelected(null) }
            )
            UaChip(
                labelRes = R.string.subs_ua_v2rayng,
                selected = choice == "v2rayng",
                enabled = enabled,
                onClick = { customOpen = false; onSelected(SubscriptionUserAgents.V2RAYNG) }
            )
            UaChip(
                labelRes = R.string.subs_ua_singbox,
                selected = choice == "singbox",
                enabled = enabled,
                onClick = { customOpen = false; onSelected(SubscriptionUserAgents.SING_BOX) }
            )
            UaChip(
                labelRes = R.string.subs_ua_custom,
                selected = customOpen,
                enabled = enabled,
                onClick = { customOpen = true; onSelected(customText.ifBlank { null }) }
            )
        }
        if (customOpen) {
            Spacer(Modifier.height(8.dp))
            SubTextField(
                value = customText,
                onValueChange = {
                    customText = it
                    onSelected(it.ifBlank { null })
                },
                placeholderRes = R.string.subs_user_agent,
                enabled = enabled,
                ltr = true
            )
        }
    }
}

@Composable
private fun UaChip(labelRes: Int, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        enabled = enabled,
        label = {
            Text(
                text = stringResource(labelRes),
                fontSize = 13.sp,
                fontFamily = Vazirmatn
            )
        },
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = LiteColors.accent,
            selectedLabelColor = Color.White,
            containerColor = LiteColors.surface2,
            labelColor = LiteColors.text
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled = enabled,
            selected = selected,
            borderColor = LiteColors.hairline,
            selectedBorderColor = Color.Transparent
        )
    )
}

@Composable
private fun SubscriptionRow(
    sub: Subscription,
    profileCount: Int,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    updating: Boolean,
    errorRes: String?,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onAutoUpdate: (Boolean) -> Unit,
    onRefresh: () -> Unit,
    onShare: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val context = LocalContext.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(LiteColors.surface, RoundedCornerShape(20.dp))
            .border(1.dp, LiteColors.hairline, RoundedCornerShape(20.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // Reorder chevrons (1.0.9): Damavand has no reorderable
            // dependency, so rows move with up/down buttons instead
            // of a drag handle (ZedSecure uses sh.calvin.reorderable).
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CircleIconButton(
                    buttonSize = 28.dp,
                    glyphSize = 14.dp,
                    filled = false,
                    onClick = onMoveUp,
                    glyphColor = if (canMoveUp) LiteColors.text else LiteColors.textMuted,
                    icon = ChevronUpVector,
                    contentDescription = null
                )
                CircleIconButton(
                    buttonSize = 28.dp,
                    glyphSize = 14.dp,
                    filled = false,
                    onClick = onMoveDown,
                    glyphColor = if (canMoveDown) LiteColors.text else LiteColors.textMuted,
                    icon = ChevronDownVector,
                    contentDescription = null
                )
            }
            Spacer(Modifier.width(6.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = sub.title.ifBlank { sub.displayName },
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = LiteColors.text,
                    fontFamily = Vazirmatn,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!sub.isGroup) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = sub.url,
                        fontSize = 11.sp,
                        color = LiteColors.textMuted,
                        fontFamily = Vazirmatn,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = TextStyle(textDirection = TextDirection.Ltr)
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = stringResource(
                        R.string.subs_profiles_count,
                        LiteFormat.toPersian(profileCount.toString())
                    ) + " — " + formatLastUpdated(sub.lastUpdated),
                    fontSize = 12.sp,
                    color = LiteColors.textSecondary,
                    fontFamily = Vazirmatn
                )
            }
            if (!sub.isGroup) {
                Switch(
                    checked = sub.autoUpdate,
                    onCheckedChange = onAutoUpdate,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = LiteColors.accent,
                        checkedBorderColor = Color.Transparent,
                        uncheckedThumbColor = LiteColors.text,
                        uncheckedTrackColor = LiteColors.surface2,
                        uncheckedBorderColor = LiteColors.hairlineStrong
                    )
                )
            }
        }
        if (errorRes != null) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = errorRes,
                fontSize = 12.5.sp,
                color = LiteColors.error,
                fontFamily = Vazirmatn,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (!sub.isGroup) {
                if (updating) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(36.dp).padding(8.dp),
                        color = LiteColors.accent,
                        strokeWidth = 2.dp
                    )
                } else {
                    CircleIconButton(
                        buttonSize = 36.dp,
                        glyphSize = 16.dp,
                        filled = false,
                        onClick = onRefresh,
                        glyphColor = LiteColors.text,
                        icon = RefreshVector,
                        contentDescription = stringResource(R.string.subs_update)
                    )
                }
                CircleIconButton(
                    buttonSize = 36.dp,
                    glyphSize = 16.dp,
                    filled = false,
                    onClick = onShare,
                    glyphColor = LiteColors.text,
                    icon = ShareVector,
                    contentDescription = stringResource(R.string.server_menu_share)
                )
            }
            CircleIconButton(
                buttonSize = 36.dp,
                glyphSize = 16.dp,
                filled = false,
                onClick = onEdit,
                glyphColor = LiteColors.text,
                icon = EditVector,
                contentDescription = stringResource(R.string.subs_edit)
            )
            CircleIconButton(
                buttonSize = 36.dp,
                glyphSize = 16.dp,
                filled = false,
                onClick = onDelete,
                glyphColor = LiteColors.error,
                icon = TrashVector,
                contentDescription = stringResource(R.string.sub_menu_delete)
            )
        }
        SubscriptionUsageBlock(sub = sub)
    }
}

/**
 * The usage block under a manager row (1.0.9, ZedSecure
 * `SubscriptionUsage`): the bar, usage + expiry texts, and
 * Support / Website chips. Renders nothing at all when the sub
 * reports no usage, no expiry and no links.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SubscriptionUsageBlock(sub: Subscription) {
    val context = LocalContext.current
    val math = subscriptionUsageMath(sub)
    val (usageText, expiryText) = subscriptionUsageTexts(sub, math)
    val hasLinks = sub.supportUrl.isNotBlank() || sub.websiteUrl.isNotBlank()
    if (usageText == null && expiryText == null && !hasLinks) return
    Spacer(Modifier.height(10.dp))
    if (math.fraction != null) {
        val fill = if (math.exhausted) LiteColors.error
        else if (math.warning) LiteColors.amber else LiteColors.accent
        Box(
            Modifier
                .fillMaxWidth()
                .height(4.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(LiteColors.hairline)
        ) {
            Box(
                Modifier
                    .fillMaxWidth(math.fraction.coerceIn(0f, 1f).coerceAtLeast(0.02f))
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(fill)
            )
        }
        Spacer(Modifier.height(8.dp))
    }
    if (usageText != null || expiryText != null) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = usageText.orEmpty(),
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Medium,
                color = LiteColors.text,
                fontFamily = Vazirmatn,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            if (expiryText != null) {
                Text(
                    text = expiryText,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (math.expired || math.exhausted) LiteColors.error
                    else if (math.warning) LiteColors.amber else LiteColors.text,
                    fontFamily = Vazirmatn,
                    maxLines = 1
                )
            }
        }
    }
    if (hasLinks) {
        Spacer(Modifier.height(10.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (sub.supportUrl.isNotBlank()) {
                SubLinkChip(
                    label = stringResource(R.string.sub_card_support),
                    onClick = { openUrl(context, sub.supportUrl) }
                )
            }
            if (sub.websiteUrl.isNotBlank()) {
                SubLinkChip(
                    label = stringResource(R.string.sub_card_website),
                    onClick = { openUrl(context, sub.websiteUrl) }
                )
            }
        }
    }
}

@Composable
private fun SubLinkChip(label: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .height(34.dp)
            .clip(RoundedCornerShape(17.dp))
            .background(LiteColors.accent.copy(alpha = 0.14f))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            color = LiteColors.accent,
            fontFamily = Vazirmatn
        )
    }
}

/**
 * The edit dialog (1.0.9, ZedSecure `subs_edit`): name, URL,
 * User-Agent picker, and the collapsible preset section — open by
 * default when the preset is non-empty. A group edits its name
 * only. Saving with a changed preset re-fetches the subscription
 * (the ViewModel handles that).
 */
@Composable
private fun EditSubscriptionDialog(
    sub: Subscription,
    onDismiss: () -> Unit,
    onSave: (name: String, ua: String?, url: String, preset: SubscriptionPreset) -> Unit,
) {
    var name by remember(sub.id) { mutableStateOf(sub.name) }
    var url by remember(sub.id) { mutableStateOf(sub.url) }
    var ua by remember(sub.id) { mutableStateOf(sub.userAgent) }
    var presetAddress by remember(sub.id) { mutableStateOf(sub.preset.address) }
    var presetFp by remember(sub.id) { mutableStateOf(sub.preset.fingerprint) }
    var presetAlpn by remember(sub.id) { mutableStateOf(sub.preset.alpn) }
    var presetFm by remember(sub.id) { mutableStateOf(sub.preset.finalMask) }
    var presetCs by remember(sub.id) { mutableStateOf(sub.preset.cipherSuites) }
    var presetEch by remember(sub.id) { mutableStateOf(sub.preset.echConfigList) }
    var presetOpen by remember(sub.id) { mutableStateOf(!sub.preset.isEmpty) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(R.string.subs_edit),
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = LiteColors.text,
                fontFamily = Vazirmatn
            )
        },
        text = {
            Column {
                SubTextField(
                    value = name,
                    onValueChange = { name = it },
                    placeholderRes = R.string.subs_name
                )
                if (!sub.isGroup) {
                    Spacer(Modifier.height(8.dp))
                    SubTextField(
                        value = url,
                        onValueChange = { url = it },
                        placeholderRes = R.string.subs_url,
                        ltr = true,
                        keyboardType = KeyboardType.Uri,
                        minLines = 2
                    )
                    Spacer(Modifier.height(8.dp))
                    UserAgentPicker(selected = ua, onSelected = { ua = it })
                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { presetOpen = !presetOpen }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.subs_preset_title),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = LiteColors.text,
                            fontFamily = Vazirmatn,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = if (presetOpen) "−" else "+",
                            fontSize = 18.sp,
                            color = LiteColors.textSecondary,
                            fontFamily = Vazirmatn
                        )
                    }
                    if (presetOpen) {
                        Text(
                            text = stringResource(R.string.subs_preset_hint),
                            fontSize = 12.sp,
                            color = LiteColors.textSecondary,
                            fontFamily = Vazirmatn
                        )
                        Spacer(Modifier.height(8.dp))
                        SubTextField(
                            value = presetAddress,
                            onValueChange = { presetAddress = it },
                            placeholderRes = R.string.subs_preset_address,
                            ltr = true
                        )
                        Spacer(Modifier.height(8.dp))
                        SubTextField(
                            value = presetFp,
                            onValueChange = { presetFp = it },
                            placeholderRes = R.string.subs_preset_fingerprint,
                            ltr = true
                        )
                        Spacer(Modifier.height(8.dp))
                        SubTextField(
                            value = presetAlpn,
                            onValueChange = { presetAlpn = it },
                            placeholderRes = R.string.subs_preset_alpn,
                            ltr = true
                        )
                        Spacer(Modifier.height(8.dp))
                        SubTextField(
                            value = presetFm,
                            onValueChange = { presetFm = it },
                            placeholderRes = R.string.subs_preset_finalmask,
                            ltr = true,
                            minLines = 2
                        )
                        Spacer(Modifier.height(8.dp))
                        SubTextField(
                            value = presetCs,
                            onValueChange = { presetCs = it },
                            placeholderRes = R.string.subs_preset_ciphers,
                            ltr = true
                        )
                        Spacer(Modifier.height(8.dp))
                        SubTextField(
                            value = presetEch,
                            onValueChange = { presetEch = it },
                            placeholderRes = R.string.subs_preset_ech,
                            ltr = true,
                            minLines = 2
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onSave(
                        name.trim(),
                        ua?.trim()?.takeIf { it.isNotEmpty() },
                        url.trim(),
                        SubscriptionPreset(
                            address = presetAddress.trim(),
                            fingerprint = presetFp.trim(),
                            alpn = presetAlpn.trim(),
                            finalMask = presetFm.trim(),
                            cipherSuites = presetCs.trim(),
                            echConfigList = presetEch.trim(),
                        )
                    )
                }
            ) {
                Text(
                    text = stringResource(R.string.server_edit_save),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = LiteColors.text,
                    fontFamily = Vazirmatn
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(
                    text = stringResource(R.string.sub_import_cancel),
                    fontSize = 14.sp,
                    color = LiteColors.textSecondary,
                    fontFamily = Vazirmatn
                )
            }
        },
        containerColor = LiteColors.surface,
        shape = RoundedCornerShape(20.dp)
    )
}

private fun openUrl(context: android.content.Context, url: String) {
    if (url.isBlank()) return
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    } catch (_: Exception) {
        // No browser / bad URL — the button just does nothing.
    }
}

@Composable
private fun formatLastUpdated(ts: Long): String {
    if (ts <= 0) return stringResource(R.string.subs_updated_never)
    val date = SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.US).format(Date(ts))
    return LiteFormat.toPersian(date)
}
