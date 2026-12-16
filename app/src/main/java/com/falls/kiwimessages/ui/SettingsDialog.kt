package com.falls.kiwimessages.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Rule
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Swipe
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.falls.kiwimessages.data.AccentOption
import com.falls.kiwimessages.data.DriveBackupEntry
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

private enum class SettingsSubPage {
    ROOT,
    THEME,
    DEFAULT_HOMESCREEN,
    BACKUP,
    RULES,
    OTP_AUTO_DELETE,
    PROMO_AUTO_DELETE,
    SORT_FOLDERS,
    SWIPE
}

private data class HomePageOption(val key: String, val label: String)

private val homePageOptions = listOf(
    HomePageOption("ALL", "All"),
    HomePageOption("UNREAD", "Unread"),
    HomePageOption("PERSONAL", "Personal"),
    HomePageOption("TRANSACTIONS", "Transactions"),
    HomePageOption("OTP", "OTP"),
    HomePageOption("PROMOS", "Promos")
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsDialog(
    isDarkTheme: Boolean,
    isDefaultSms: Boolean = true,
    accentOption: AccentOption,
    defaultFilterKey: String,
    filterOrderKeys: List<String> = emptyList(),
    folderRules: List<SmsFolderRule> = emptyList(),
    otpRetention: OtpRetention = OtpRetention.OFF,
    promoRetention: OtpRetention = OtpRetention.OFF,
    swipeLeftAction: ChatSwipeAction = ChatSwipeAction.ARCHIVE,
    swipeRightAction: ChatSwipeAction = ChatSwipeAction.DELETE,
    onRequestDefaultSms: () -> Unit = {},
    onToggleDarkTheme: (Boolean) -> Unit,
    onSelectAccent: (AccentOption) -> Unit,
    onSelectDefaultFilter: (String) -> Unit,
    onReorderFilters: (List<String>) -> Unit = {},
    onUpdateFolderRules: (List<SmsFolderRule>) -> Unit = {},
    onSelectOtpRetention: (OtpRetention) -> Unit = {},
    onSelectPromoRetention: (OtpRetention) -> Unit = {},
    onSelectSwipeLeftAction: (ChatSwipeAction) -> Unit = {},
    onSelectSwipeRightAction: (ChatSwipeAction) -> Unit = {},
    backups: List<DriveBackupEntry>,
    isBackupBusy: Boolean,
    backupStatusMessage: String?,
    onBackupNowClick: () -> Unit,
    onRefreshBackupsClick: () -> Unit,
    onRestoreBackupClick: (DriveBackupEntry) -> Unit,
    onOpenBackupSection: () -> Unit = {},
    onDismiss: () -> Unit
) {
    val accentColor = accentOption.color
    val colorScheme = MaterialTheme.colorScheme
    var subPage by remember { mutableStateOf(SettingsSubPage.ROOT) }

    LaunchedEffect(subPage) {
        if (subPage == SettingsSubPage.BACKUP) {
            onOpenBackupSection()
        }
    }

    BackHandler {
        when (subPage) {
            SettingsSubPage.ROOT -> onDismiss()
            SettingsSubPage.OTP_AUTO_DELETE,
            SettingsSubPage.PROMO_AUTO_DELETE -> subPage = SettingsSubPage.RULES
            else -> subPage = SettingsSubPage.ROOT
        }
    }

    val pageTitle = when (subPage) {
        SettingsSubPage.ROOT -> "Settings"
        SettingsSubPage.THEME -> "Theme"
        SettingsSubPage.DEFAULT_HOMESCREEN -> "Default homescreen page"
        SettingsSubPage.BACKUP -> "Backup & restore"
        SettingsSubPage.RULES -> "Message rules"
        SettingsSubPage.OTP_AUTO_DELETE -> "Auto-delete OTP"
        SettingsSubPage.PROMO_AUTO_DELETE -> "Auto-delete promos"
        SettingsSubPage.SORT_FOLDERS -> "Sort folders"
        SettingsSubPage.SWIPE -> "Swipe actions"
    }

    val defaultHomeLabel = remember(defaultFilterKey) {
        homePageOptions.firstOrNull { it.key == defaultFilterKey }?.label
            ?: defaultFilterKey.removePrefix("FOLDER:")
    }

    val isDraggingFolder = remember { mutableStateOf(false) }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = colorScheme.background
    ) {
        Scaffold(
            containerColor = colorScheme.background,
            topBar = {
                Surface(
                    color = colorScheme.surface,
                    shadowElevation = 1.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = {
                                when (subPage) {
                                    SettingsSubPage.ROOT -> onDismiss()
                                    SettingsSubPage.OTP_AUTO_DELETE,
                                    SettingsSubPage.PROMO_AUTO_DELETE -> subPage = SettingsSubPage.RULES
                                    else -> subPage = SettingsSubPage.ROOT
                                }
                            }
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Back",
                                tint = colorScheme.onSurface
                            )
                        }
                        Text(
                            text = pageTitle,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = colorScheme.onSurface
                        )
                    }
                }
            }
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .verticalScroll(rememberScrollState(), enabled = !isDraggingFolder.value)
            ) {
                when (subPage) {
                    SettingsSubPage.ROOT -> {
                        SettingsRowItem(
                            icon = Icons.Default.Flag,
                            iconTint = Color(0xFF16A34A),
                            title = "App status",
                            subtitle = if (isDefaultSms) "Default SMS app" else "Tap to make default SMS app",
                            onClick = { if (!isDefaultSms) onRequestDefaultSms() }
                        )
                        HorizontalDivider(color = colorScheme.outlineVariant.copy(alpha = 0.5f))

                        SettingsRowItem(
                            icon = Icons.Default.Palette,
                            iconTint = Color(0xFF0284C7),
                            title = "Theme",
                            subtitle = "${if (isDarkTheme) "Dark" else "Light"} · ${accentOption.name}",
                            onClick = { subPage = SettingsSubPage.THEME }
                        )
                        HorizontalDivider(color = colorScheme.outlineVariant.copy(alpha = 0.5f))

                        SettingsRowItem(
                            icon = Icons.Default.Home,
                            iconTint = Color(0xFF10B981),
                            title = "Default homescreen page",
                            subtitle = defaultHomeLabel,
                            onClick = { subPage = SettingsSubPage.DEFAULT_HOMESCREEN }
                        )
                        HorizontalDivider(color = colorScheme.outlineVariant.copy(alpha = 0.5f))

                        SettingsRowItem(
                            icon = Icons.Default.SwapVert,
                            iconTint = Color(0xFF38BDF8),
                            title = "Sort folders",
                            subtitle = "${filterOrderKeys.size} folder(s) · Drag or create",
                            onClick = { subPage = SettingsSubPage.SORT_FOLDERS }
                        )
                        HorizontalDivider(color = colorScheme.outlineVariant.copy(alpha = 0.5f))

                        SettingsRowItem(
                            icon = Icons.AutoMirrored.Filled.Rule,
                            iconTint = Color(0xFF94A3B8),
                            title = "Message rules",
                            subtitle = "${folderRules.size} rule(s) · OTP: ${otpRetention.label} · Promos: ${promoRetention.label}",
                            onClick = { subPage = SettingsSubPage.RULES }
                        )
                        HorizontalDivider(color = colorScheme.outlineVariant.copy(alpha = 0.5f))

                        SettingsRowItem(
                            icon = Icons.Default.Swipe,
                            iconTint = Color(0xFFEC4899),
                            title = "Swipe actions",
                            subtitle = "Left: ${swipeLeftAction.label} · Right: ${swipeRightAction.label}",
                            onClick = { subPage = SettingsSubPage.SWIPE }
                        )
                        HorizontalDivider(color = colorScheme.outlineVariant.copy(alpha = 0.5f))

                        SettingsRowItem(
                            icon = Icons.Default.CloudUpload,
                            iconTint = Color(0xFF8B5CF6),
                            title = "Backup & restore",
                            subtitle = "Google Drive",
                            onClick = { subPage = SettingsSubPage.BACKUP }
                        )
                    }

                    SettingsSubPage.THEME -> {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(18.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Dark theme", fontWeight = FontWeight.Medium)
                                Switch(
                                    checked = isDarkTheme,
                                    onCheckedChange = onToggleDarkTheme,
                                    colors = SwitchDefaults.colors(checkedTrackColor = accentColor)
                                )
                            }

                            HorizontalDivider(color = colorScheme.outlineVariant)

                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("Accent color", fontWeight = FontWeight.Medium)
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    AccentOption.entries.forEach { option ->
                                        val selected = option == accentOption
                                        Box(
                                            modifier = Modifier
                                                .size(32.dp)
                                                .clip(CircleShape)
                                                .background(option.color)
                                                .border(
                                                    width = if (selected) 3.dp else 1.dp,
                                                    color = if (selected) colorScheme.onSurface else Color.Transparent,
                                                    shape = CircleShape
                                                )
                                                .clickable { onSelectAccent(option) }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    SettingsSubPage.DEFAULT_HOMESCREEN -> {
                        val customFolderOptions = remember(filterOrderKeys) {
                            filterOrderKeys
                                .filter { it.startsWith("FOLDER:") }
                                .map { key -> HomePageOption(key = key, label = key.removePrefix("FOLDER:")) }
                        }
                        val allHomeOptions = remember(customFolderOptions) {
                            homePageOptions + customFolderOptions
                        }

                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "Choose which tab opens first on the homescreen:",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colorScheme.onSurfaceVariant
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                allHomeOptions.forEach { option ->
                                    val selected = defaultFilterKey == option.key
                                    FilterChip(
                                        selected = selected,
                                        onClick = { onSelectDefaultFilter(option.key) },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = accentColor.copy(alpha = 0.18f),
                                            selectedLabelColor = accentColor
                                        ),
                                        label = { Text(option.label, fontSize = 12.sp) }
                                    )
                                }
                            }
                        }
                    }

                    SettingsSubPage.SORT_FOLDERS -> {
                        var newFolderName by remember { mutableStateOf("") }
                        var dragFromIndex by remember { mutableIntStateOf(-1) }
                        var dragToIndex by remember { mutableIntStateOf(-1) }
                        var totalDragY by remember { mutableFloatStateOf(0f) }
                        val itemHeightsPx = remember { mutableStateMapOf<String, Float>() }
                        val spacingPx = with(LocalDensity.current) { 14.dp.toPx() }
                        val fallbackHeightPx = with(LocalDensity.current) { 64.dp.toPx() }

                        fun heightForKey(key: String): Float = itemHeightsPx[key] ?: fallbackHeightPx

                        fun computeTargetSlot(fromIdx: Int, deltaY: Float): Int {
                            if (fromIdx < 0 || filterOrderKeys.isEmpty()) return fromIdx
                            var slot = fromIdx
                            if (deltaY > 0f) {
                                var accumulated = 0f
                                while (slot < filterOrderKeys.lastIndex) {
                                    val step = heightForKey(filterOrderKeys[slot + 1]) + spacingPx
                                    if (deltaY >= accumulated + step * 0.5f) {
                                        accumulated += step
                                        slot++
                                    } else {
                                        break
                                    }
                                }
                            } else if (deltaY < 0f) {
                                var accumulated = 0f
                                while (slot > 0) {
                                    val step = heightForKey(filterOrderKeys[slot - 1]) + spacingPx
                                    if (deltaY <= -(accumulated + step * 0.5f)) {
                                        accumulated += step
                                        slot--
                                    } else {
                                        break
                                    }
                                }
                            }
                            return slot
                        }

                        fun displacementForIndex(idx: Int): Float {
                            if (dragFromIndex < 0 || dragToIndex < 0 || idx == dragFromIndex) return 0f
                            val draggedHeight = heightForKey(filterOrderKeys[dragFromIndex]) + spacingPx
                            return when {
                                dragFromIndex < dragToIndex && idx in (dragFromIndex + 1)..dragToIndex -> -draggedHeight
                                dragFromIndex > dragToIndex && idx in dragToIndex until dragFromIndex -> draggedHeight
                                else -> 0f
                            }
                        }

                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Text(
                                text = "Create New Folder",
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 16.sp
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedTextField(
                                    value = newFolderName,
                                    onValueChange = { newFolderName = it },
                                    placeholder = { Text("Folder name (e.g. Travel, Work)") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                Button(
                                    onClick = {
                                        val clean = newFolderName.trim()
                                        if (clean.isNotEmpty()) {
                                            val key = "FOLDER:$clean"
                                            if (key !in filterOrderKeys) {
                                                onReorderFilters(filterOrderKeys + key)
                                            }
                                            newFolderName = ""
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = accentColor)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.CreateNewFolder,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Add")
                                }
                            }

                            HorizontalDivider(color = colorScheme.outlineVariant)

                            Text(
                                text = "Drag to Sort Folders",
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 16.sp
                            )
                            Text(
                                text = "Hold and drag the handle to reorder how folders appear.",
                                style = MaterialTheme.typography.bodySmall,
                                color = colorScheme.onSurfaceVariant
                            )

                            filterOrderKeys.forEachIndexed { idx, key ->
                                val label = InboxFilter.entries.firstOrNull { it.key == key }?.label
                                    ?: key.removePrefix("FOLDER:")
                                val isDraggingThis = dragFromIndex == idx
                                val siblingShiftY by animateFloatAsState(
                                    targetValue = displacementForIndex(idx),
                                    animationSpec = spring(
                                        dampingRatio = Spring.DampingRatioNoBouncy,
                                        stiffness = Spring.StiffnessMediumLow
                                    ),
                                    label = "SiblingSlotShift"
                                )
                                val rowTranslationY = if (isDraggingThis) totalDragY else siblingShiftY

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .zIndex(if (isDraggingThis) 3f else 0f)
                                        .onSizeChanged { size ->
                                            itemHeightsPx[key] = size.height.toFloat()
                                        }
                                        .graphicsLayer {
                                            translationY = rowTranslationY
                                            scaleX = if (isDraggingThis) 1.02f else 1f
                                            scaleY = if (isDraggingThis) 1.02f else 1f
                                            shadowElevation = if (isDraggingThis) 10.dp.toPx() else 0f
                                        }
                                        .background(
                                            if (isDraggingThis) accentColor.copy(alpha = 0.22f)
                                            else colorScheme.surfaceVariant.copy(alpha = 0.65f),
                                            RoundedCornerShape(10.dp)
                                        )
                                        .then(
                                            if (isDraggingThis) {
                                                Modifier.border(
                                                    width = 1.dp,
                                                    color = accentColor.copy(alpha = 0.7f),
                                                    shape = RoundedCornerShape(10.dp)
                                                )
                                            } else {
                                                Modifier
                                            }
                                        )
                                        .pointerInput(key, filterOrderKeys) {
                                            detectDragGestures(
                                                onDragStart = {
                                                    val startIdx = filterOrderKeys.indexOf(key)
                                                    dragFromIndex = startIdx
                                                    dragToIndex = startIdx
                                                    totalDragY = 0f
                                                    isDraggingFolder.value = true
                                                },
                                                onDragEnd = {
                                                    val from = dragFromIndex
                                                    val to = dragToIndex
                                                    dragFromIndex = -1
                                                    dragToIndex = -1
                                                    totalDragY = 0f
                                                    isDraggingFolder.value = false
                                                    if (from in filterOrderKeys.indices &&
                                                        to in filterOrderKeys.indices &&
                                                        from != to
                                                    ) {
                                                        val updated = filterOrderKeys.toMutableList()
                                                        val moved = updated.removeAt(from)
                                                        updated.add(to, moved)
                                                        onReorderFilters(updated)
                                                    }
                                                },
                                                onDragCancel = {
                                                    dragFromIndex = -1
                                                    dragToIndex = -1
                                                    totalDragY = 0f
                                                    isDraggingFolder.value = false
                                                },
                                                onDrag = { change, dragAmount ->
                                                    change.consume()
                                                    totalDragY += dragAmount.y
                                                    if (dragFromIndex >= 0) {
                                                        dragToIndex = computeTargetSlot(dragFromIndex, totalDragY)
                                                    }
                                                }
                                            )
                                        }
                                        .padding(horizontal = 12.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.DragHandle,
                                        contentDescription = "Drag to reorder $label",
                                        tint = if (isDraggingThis) accentColor else colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(24.dp)
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Icon(
                                        imageVector = Icons.Default.Folder,
                                        contentDescription = null,
                                        tint = accentColor,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Text(
                                        text = label,
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = "#${idx + 1}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    SettingsSubPage.RULES -> {
                        var keywordInput by remember { mutableStateOf("") }
                        var folderInput by remember { mutableStateOf("") }

                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            SettingsRowItem(
                                icon = Icons.Default.DeleteOutline,
                                iconTint = Color(0xFFF59E0B),
                                title = "Auto-delete OTP",
                                subtitle = otpRetention.label,
                                onClick = { subPage = SettingsSubPage.OTP_AUTO_DELETE }
                            )
                            HorizontalDivider(color = colorScheme.outlineVariant.copy(alpha = 0.5f))

                            SettingsRowItem(
                                icon = Icons.Default.DeleteOutline,
                                iconTint = Color(0xFFEF4444),
                                title = "Auto-delete promotional messages",
                                subtitle = promoRetention.label,
                                onClick = { subPage = SettingsSubPage.PROMO_AUTO_DELETE }
                            )
                            HorizontalDivider(color = colorScheme.outlineVariant)

                            Text("Add Folder Rule", fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                            Text(
                                text = "If an SMS contains \"keyword\", add it to \"Folder\".",
                                style = MaterialTheme.typography.bodySmall,
                                color = colorScheme.onSurfaceVariant
                            )

                            OutlinedTextField(
                                value = keywordInput,
                                onValueChange = { keywordInput = it },
                                label = { Text("If an SMS contains") },
                                placeholder = { Text("e.g. electricity, bill, amazon") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )

                            OutlinedTextField(
                                value = folderInput,
                                onValueChange = { folderInput = it },
                                label = { Text("Add it to folder") },
                                placeholder = { Text("e.g. Bills, Shopping, Work") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )

                            Button(
                                onClick = {
                                    val kw = keywordInput.trim()
                                    val folder = folderInput.trim()
                                    if (kw.isNotEmpty() && folder.isNotEmpty()) {
                                        val nextRules = folderRules + SmsFolderRule(
                                            id = UUID.randomUUID().toString(),
                                            keyword = kw,
                                            folderName = folder
                                        )
                                        onUpdateFolderRules(nextRules)
                                        val folderKey = "FOLDER:$folder"
                                        if (folderKey !in filterOrderKeys) {
                                            onReorderFilters(filterOrderKeys + folderKey)
                                        }
                                        keywordInput = ""
                                        folderInput = ""
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = accentColor)
                            ) {
                                Text("Add Rule")
                            }

                            folderRules.forEach { rule ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(colorScheme.surfaceVariant, RoundedCornerShape(10.dp))
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Contains \"${rule.keyword}\" -> \"${rule.folderName}\"",
                                        fontSize = 13.sp,
                                        modifier = Modifier.weight(1f)
                                    )
                                    TextButton(
                                        onClick = {
                                            onUpdateFolderRules(folderRules.filterNot { it.id == rule.id })
                                        }
                                    ) {
                                        Text("Remove", color = Color(0xFFDC2626), fontSize = 12.sp)
                                    }
                                }
                            }
                        }
                    }

                    SettingsSubPage.OTP_AUTO_DELETE -> {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "Automatically delete OTP messages after:",
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 16.sp
                            )
                            OtpRetention.entries.forEach { option ->
                                val selected = option == otpRetention
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(
                                            if (selected) accentColor.copy(alpha = 0.16f)
                                            else colorScheme.surfaceVariant.copy(alpha = 0.5f)
                                        )
                                        .clickable { onSelectOtpRetention(option) }
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = option.label,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (selected) accentColor else colorScheme.onSurface
                                    )
                                    if (selected) {
                                        Text("Active", color = accentColor, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                        }
                    }

                    SettingsSubPage.PROMO_AUTO_DELETE -> {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "Automatically delete promotional messages after:",
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 16.sp
                            )
                            OtpRetention.entries.forEach { option ->
                                val selected = option == promoRetention
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(
                                            if (selected) accentColor.copy(alpha = 0.16f)
                                            else colorScheme.surfaceVariant.copy(alpha = 0.5f)
                                        )
                                        .clickable { onSelectPromoRetention(option) }
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = option.label,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (selected) accentColor else colorScheme.onSurface
                                    )
                                    if (selected) {
                                        Text("Active", color = accentColor, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                        }
                    }

                    SettingsSubPage.SWIPE -> {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(18.dp)
                        ) {
                            SwipeActionDropdownBox(
                                label = "Swipe right:",
                                selectedAction = swipeRightAction,
                                accentColor = accentColor,
                                onSelect = onSelectSwipeRightAction
                            )

                            SwipeActionDropdownBox(
                                label = "Swipe left:",
                                selectedAction = swipeLeftAction,
                                accentColor = accentColor,
                                onSelect = onSelectSwipeLeftAction
                            )
                        }
                    }

                    SettingsSubPage.BACKUP -> {
                        var pendingRestoreEntry by remember { mutableStateOf<DriveBackupEntry?>(null) }
                        val dateFormat = remember {
                            SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.getDefault())
                        }

                        pendingRestoreEntry?.let { target ->
                            AlertDialog(
                                onDismissRequest = { pendingRestoreEntry = null },
                                title = { Text("Restore backup?") },
                                text = {
                                    Text("Restore from \"${target.name}\"? This will replace your current loaded messages and theme override.")
                                },
                                confirmButton = {
                                    TextButton(
                                        onClick = {
                                            pendingRestoreEntry = null
                                            onRestoreBackupClick(target)
                                        }
                                    ) {
                                        Text("Restore", color = accentColor)
                                    }
                                },
                                dismissButton = {
                                    TextButton(onClick = { pendingRestoreEntry = null }) {
                                        Text("Cancel")
                                    }
                                }
                            )
                        }

                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text("Google Drive Backup", fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                            Text(
                                text = "Keeps up to 5 recent backups. Select one below to restore.",
                                style = MaterialTheme.typography.bodySmall,
                                color = colorScheme.onSurfaceVariant
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = onBackupNowClick,
                                    enabled = !isBackupBusy,
                                    colors = ButtonDefaults.buttonColors(containerColor = accentColor)
                                ) {
                                    Text(if (isBackupBusy) "Working..." else "Backup Now", fontSize = 12.sp)
                                }
                                OutlinedButton(
                                    onClick = onRefreshBackupsClick,
                                    enabled = !isBackupBusy
                                ) {
                                    Text("Refresh", fontSize = 12.sp)
                                }
                            }
                            backupStatusMessage?.let { status ->
                                Text(
                                    text = status,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colorScheme.onSurfaceVariant
                                )
                            }

                            HorizontalDivider(color = colorScheme.outlineVariant)
                            Text(
                                text = "Last ${backups.take(5).size} backups",
                                fontWeight = FontWeight.Medium,
                                fontSize = 14.sp
                            )

                            if (backups.isEmpty() && !isBackupBusy) {
                                Text(
                                    text = "No backups available yet.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colorScheme.onSurfaceVariant
                                )
                            }

                            backups.take(5).forEachIndexed { index, entry ->
                                val formattedDate = if (entry.createdTimeMillis > 0L) {
                                    dateFormat.format(Date(entry.createdTimeMillis))
                                } else {
                                    "Unknown date"
                                }
                                val sizeKb = (entry.sizeBytes / 1024L).coerceAtLeast(1L)

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(colorScheme.surfaceVariant.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
                                        .clickable(enabled = !isBackupBusy) { pendingRestoreEntry = entry }
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "#${index + 1} · $formattedDate",
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium
                                        )
                                        Text(
                                            text = "${entry.name} · $sizeKb KB",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(8.dp))
                                    TextButton(
                                        onClick = { pendingRestoreEntry = entry },
                                        enabled = !isBackupBusy
                                    ) {
                                        Text("Restore", color = accentColor, fontSize = 12.sp)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SwipeActionDropdownBox(
    label: String,
    selectedAction: ChatSwipeAction,
    accentColor: Color,
    onSelect: (ChatSwipeAction) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val colorScheme = MaterialTheme.colorScheme

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = colorScheme.onSurface
        )

        Box(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(colorScheme.surfaceVariant.copy(alpha = 0.75f))
                    .border(
                        width = 1.dp,
                        color = if (expanded) accentColor else colorScheme.outlineVariant,
                        shape = RoundedCornerShape(12.dp)
                    )
                    .clickable { expanded = true }
                    .padding(horizontal = 14.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = selectedAction.label,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    color = colorScheme.onSurface
                )
                Icon(
                    imageVector = Icons.Default.ArrowDropDown,
                    contentDescription = "Choose $label action",
                    tint = colorScheme.onSurfaceVariant
                )
            }

            DropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false },
                modifier = Modifier.fillMaxWidth(0.9f)
            ) {
                ChatSwipeAction.entries.forEach { option ->
                    val isSelected = option == selectedAction
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = option.label,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                color = if (isSelected) accentColor else colorScheme.onSurface
                            )
                        },
                        trailingIcon = if (isSelected) {
                            {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = null,
                                    tint = accentColor
                                )
                            }
                        } else {
                            null
                        },
                        onClick = {
                            expanded = false
                            onSelect(option)
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsRowItem(
    icon: ImageVector,
    iconTint: Color,
    title: String,
    subtitle: String?,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(24.dp)
        )
        Spacer(modifier = Modifier.width(20.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Normal,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (subtitle != null) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}