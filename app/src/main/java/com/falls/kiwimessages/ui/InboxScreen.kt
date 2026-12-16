package com.falls.kiwimessages.ui

import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MarkEmailRead
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.falls.kiwimessages.data.AppPrefs
import com.falls.kiwimessages.data.SmsItem
import com.falls.kiwimessages.domain.SmsCategory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.abs

private val SoftNeutralChip = Color(0xFFF1F5F9)
private val AvatarBg = Color(0xFFE2E8F0)

private object ContactBitmapCache {
    private val cache = object : LruCache<String, ImageBitmap>(64) {}
    fun get(uri: String): ImageBitmap? = cache.get(uri)
    fun put(uri: String, bitmap: ImageBitmap) {
        cache.put(uri, bitmap)
    }
}

enum class InboxFilter(val key: String, val label: String, val category: SmsCategory?) {
    ALL("ALL", "All", null),
    UNREAD("UNREAD", "Unread", null),
    PERSONAL("PERSONAL", "Personal", SmsCategory.PERSONAL),
    TRANSACTIONS("TRANSACTIONS", "Transactions", SmsCategory.TRANSACTION),
    OTP("OTP", "OTP", SmsCategory.OTP),
    PROMOS("PROMOS", "Promos", SmsCategory.PROMOTION);

    companion object {
        fun fromKey(key: String?): InboxFilter =
            entries.firstOrNull { it.key == key } ?: ALL
    }
}

private enum class InboxSubView {
    MAIN,
    ARCHIVED,
    BLOCKED
}

private data class PendingBatchConfirm(
    val targets: List<ConversationSummary>,
    val action: ActionType
) {
    enum class ActionType {
        ARCHIVE,
        BLOCK,
        DELETE
    }
}

data class ConversationSummary(
    val threadId: Long,
    val title: String,
    val latestMessage: SmsItem,
    val unreadCount: Int,
    val photoUri: String? = null
)

private fun swipeActionIcon(action: ChatSwipeAction): ImageVector? = when (action) {
    ChatSwipeAction.DELETE -> Icons.Default.Delete
    ChatSwipeAction.ARCHIVE -> Icons.Default.Archive
    ChatSwipeAction.MARK_READ -> Icons.Default.MarkEmailRead
    ChatSwipeAction.TAB_CHANGE -> Icons.Default.SwapHoriz
    ChatSwipeAction.NONE -> null
}

private fun swipeActionColor(action: ChatSwipeAction, accentColor: Color): Color = when (action) {
    ChatSwipeAction.DELETE -> Color(0xFFDC2626)
    ChatSwipeAction.ARCHIVE -> Color(0xFF0284C7)
    ChatSwipeAction.MARK_READ -> accentColor
    ChatSwipeAction.TAB_CHANGE -> Color(0xFF8B5CF6)
    ChatSwipeAction.NONE -> Color.Transparent
}

@Composable
private fun rememberContactBitmap(photoUri: String?): ImageBitmap? {
    val context = LocalContext.current
    val cached = remember(photoUri) {
        photoUri?.takeIf { it.isNotBlank() }?.let { ContactBitmapCache.get(it) }
    }
    val bitmapState by produceState<ImageBitmap?>(initialValue = cached, key1 = photoUri) {
        if (photoUri.isNullOrBlank()) {
            value = null
            return@produceState
        }
        ContactBitmapCache.get(photoUri)?.let {
            value = it
            return@produceState
        }
        value = withContext(Dispatchers.IO) {
            runCatching {
                context.contentResolver.openInputStream(Uri.parse(photoUri))?.use { stream ->
                    BitmapFactory.decodeStream(stream)?.asImageBitmap()?.also { decoded ->
                        ContactBitmapCache.put(photoUri, decoded)
                    }
                }
            }.getOrNull()
        }
    }
    return bitmapState
}

@Composable
fun AvatarCircle(
    title: String,
    photoUri: String?,
    accentColor: Color,
    sizeDp: Int = 48
) {
    val photoBitmap = rememberContactBitmap(photoUri)
    Box(
        modifier = Modifier
            .size(sizeDp.dp)
            .clip(CircleShape)
            .background(AvatarBg),
        contentAlignment = Alignment.Center
    ) {
        if (photoBitmap != null) {
            Image(
                bitmap = photoBitmap,
                contentDescription = title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Text(
                text = title.firstOrNull()?.uppercaseChar()?.toString() ?: "#",
                fontWeight = FontWeight.Bold,
                color = accentColor,
                fontSize = (sizeDp * 0.38f).sp
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun InboxScreen(
    messages: List<SmsItem>,
    isDefaultSms: Boolean,
    accentColor: Color = Color(0xFF16A34A),
    initialFilterKey: String = "ALL",
    filterOrderKeys: List<String> = AppPrefs.defaultOrder,
    onReorderFilters: (List<String>) -> Unit = {},
    folderRules: List<SmsFolderRule> = emptyList(),
    swipeLeftAction: ChatSwipeAction = ChatSwipeAction.ARCHIVE,
    swipeRightAction: ChatSwipeAction = ChatSwipeAction.DELETE,
    pinnedThreadIds: Set<Long> = emptySet(),
    archivedThreadIds: Set<Long> = emptySet(),
    mutedSenders: Set<String> = emptySet(),
    blockedSenders: Set<String> = emptySet(),
    listState: LazyListState = rememberLazyListState(),
    onRequestDefaultSms: () -> Unit,
    onComposeClick: () -> Unit,
    onSettingsClick: () -> Unit,
    onOpenThread: (SmsItem) -> Unit,
    onMarkAllRead: () -> Unit = {},
    onRefreshClick: () -> Unit = {},
    onMarkConversationsRead: (List<ConversationSummary>) -> Unit = {},
    onTogglePinConversation: (ConversationSummary) -> Unit = {},
    onArchiveConversations: (List<ConversationSummary>) -> Unit = {},
    onUnarchiveThread: (Long) -> Unit = {},
    onBlockSenders: (List<ConversationSummary>) -> Unit = {},
    onUnblockSender: (String) -> Unit = {},
    onMuteSenders: (List<ConversationSummary>) -> Unit = {},
    onDeleteConversations: (List<ConversationSummary>) -> Unit = {}
) {
    val softAccentBg = accentColor.copy(alpha = 0.16f)
    var subView by remember { mutableStateOf(InboxSubView.MAIN) }
    var isSearchOpen by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var menuExpanded by remember { mutableStateOf(false) }

    var selectedTabKey by remember(initialFilterKey) { mutableStateOf(initialFilterKey) }
    var selectedThreadIds by remember { mutableStateOf(setOf<Long>()) }
    var pendingConfirm by remember { mutableStateOf<PendingBatchConfirm?>(null) }
    val keyboardController = LocalSoftwareKeyboardController.current
    val searchFocusRequester = remember { FocusRequester() }

    val selectionMode = selectedThreadIds.isNotEmpty()

    LaunchedEffect(isSearchOpen) {
        if (isSearchOpen) {
            searchFocusRequester.requestFocus()
            keyboardController?.show()
        }
    }

    val customFolderKeys = remember(folderRules) {
        folderRules.map { it.folderName.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .map { "FOLDER:$it" }
    }

    val orderedTabKeys = remember { mutableStateListOf<String>() }
    LaunchedEffect(filterOrderKeys, customFolderKeys) {
        val base = filterOrderKeys.filter { key ->
            InboxFilter.entries.any { it.key == key } || key.startsWith("FOLDER:")
        }
        val missingBuiltIns = InboxFilter.entries.map { it.key }.filter { it !in base }
        val missingCustom = customFolderKeys.filter { it !in base }
        orderedTabKeys.clear()
        orderedTabKeys.addAll(base + missingBuiltIns + missingCustom)
    }

    var draggedFilterIndex by remember { mutableStateOf<Int?>(null) }
    var dragAccumulatedX by remember { mutableFloatStateOf(0f) }

    BackHandler(enabled = selectionMode || subView != InboxSubView.MAIN || isSearchOpen) {
        when {
            selectionMode -> selectedThreadIds = emptySet()
            subView != InboxSubView.MAIN -> subView = InboxSubView.MAIN
            isSearchOpen -> {
                isSearchOpen = false
                query = ""
                keyboardController?.hide()
            }
        }
    }

    val allConversations = remember(messages) {
        messages
            .groupBy { it.threadId }
            .mapNotNull { (threadId, threadMsgs) ->
                val sorted = threadMsgs.sortedByDescending { it.timestamp }
                val latest = sorted.firstOrNull() ?: return@mapNotNull null
                val unread = sorted.count { !it.isRead && !it.isSentByUser }
                val resolvedContact = latest.contactName
                    ?: sorted.firstNotNullOfOrNull { it.contactName }
                val resolvedPhoto = latest.contactPhotoUri
                    ?: sorted.firstNotNullOfOrNull { it.contactPhotoUri }
                val title = resolvedContact ?: latest.meta.merchantOrSender ?: latest.sender
                ConversationSummary(
                    threadId = threadId,
                    title = title,
                    latestMessage = latest,
                    unreadCount = unread,
                    photoUri = resolvedPhoto
                )
            }
    }

    val activeConversations = remember(allConversations, pinnedThreadIds, archivedThreadIds, blockedSenders) {
        allConversations
            .filter { convo ->
                convo.threadId !in archivedThreadIds &&
                        convo.latestMessage.sender !in blockedSenders &&
                        (convo.latestMessage.contactName == null || convo.latestMessage.contactName !in blockedSenders)
            }
            .sortedWith(
                compareByDescending<ConversationSummary> { it.threadId in pinnedThreadIds }
                    .thenByDescending { it.latestMessage.timestamp }
            )
    }

    val selectedConversations = remember(activeConversations, selectedThreadIds) {
        activeConversations.filter { it.threadId in selectedThreadIds }
    }

    val archivedConversations = remember(allConversations, archivedThreadIds) {
        allConversations
            .filter { convo -> convo.threadId in archivedThreadIds }
            .sortedByDescending { it.latestMessage.timestamp }
    }

    val filteredConversations = remember(activeConversations, query, selectedTabKey, isSearchOpen, folderRules) {
        val activeQuery = if (isSearchOpen) query.trim() else ""
        activeConversations.filter { convo ->
            val matchesFilter = when {
                selectedTabKey == InboxFilter.ALL.key -> true
                selectedTabKey == InboxFilter.UNREAD.key -> convo.unreadCount > 0
                selectedTabKey.startsWith("FOLDER:") -> {
                    val targetFolder = selectedTabKey.removePrefix("FOLDER:")
                    matchingCustomFolder(convo.latestMessage.body, convo.latestMessage.sender, folderRules)
                        ?.equals(targetFolder, ignoreCase = true) == true
                }
                else -> {
                    val builtIn = InboxFilter.fromKey(selectedTabKey)
                    convo.latestMessage.meta.category == builtIn.category ||
                            (builtIn == InboxFilter.OTP && extractOtpCode(convo.latestMessage.body) != null)
                }
            }
            val matchesQuery = activeQuery.isEmpty() ||
                    convo.title.contains(activeQuery, ignoreCase = true) ||
                    convo.latestMessage.sender.contains(activeQuery, ignoreCase = true) ||
                    (convo.latestMessage.contactName?.contains(activeQuery, ignoreCase = true) == true) ||
                    convo.latestMessage.body.contains(activeQuery, ignoreCase = true)
            matchesFilter && matchesQuery
        }
    }

    fun stepTab(delta: Int) {
        if (orderedTabKeys.isEmpty()) return
        val curIdx = orderedTabKeys.indexOf(selectedTabKey).coerceAtLeast(0)
        val nextIdx = (curIdx + delta + orderedTabKeys.size) % orderedTabKeys.size
        selectedTabKey = orderedTabKeys[nextIdx]
    }

    fun executeSwipeAction(action: ChatSwipeAction, convo: ConversationSummary, deltaX: Float) {
        when (action) {
            ChatSwipeAction.DELETE -> {
                pendingConfirm = PendingBatchConfirm(listOf(convo), PendingBatchConfirm.ActionType.DELETE)
            }
            ChatSwipeAction.ARCHIVE -> {
                pendingConfirm = PendingBatchConfirm(listOf(convo), PendingBatchConfirm.ActionType.ARCHIVE)
            }
            ChatSwipeAction.MARK_READ -> {
                if (convo.unreadCount > 0) {
                    onMarkConversationsRead(listOf(convo))
                }
            }
            ChatSwipeAction.TAB_CHANGE -> {
                if (deltaX < 0f) stepTab(+1) else stepTab(-1)
            }
            ChatSwipeAction.NONE -> Unit
        }
    }

    pendingConfirm?.let { pending ->
        val count = pending.targets.size
        val label = if (count == 1) pending.targets.first().title else "$count chats"
        val (title, message, confirmText) = when (pending.action) {
            PendingBatchConfirm.ActionType.ARCHIVE -> Triple(
                "Archive $label?",
                "Move $label to Archive?",
                "Archive"
            )
            PendingBatchConfirm.ActionType.BLOCK -> Triple(
                "Block $label?",
                "Block messages from $label?",
                "Block"
            )
            PendingBatchConfirm.ActionType.DELETE -> Triple(
                "Delete $label?",
                "Delete $label? You can undo for 5 seconds.",
                "Delete"
            )
        }

        AlertDialog(
            onDismissRequest = { pendingConfirm = null },
            shape = RoundedCornerShape(16.dp),
            title = { Text(title, fontWeight = FontWeight.Bold) },
            text = { Text(message) },
            confirmButton = {
                TextButton(
                    onClick = {
                        val targets = pending.targets
                        val action = pending.action
                        pendingConfirm = null
                        selectedThreadIds = emptySet()
                        when (action) {
                            PendingBatchConfirm.ActionType.ARCHIVE -> onArchiveConversations(targets)
                            PendingBatchConfirm.ActionType.BLOCK -> onBlockSenders(targets)
                            PendingBatchConfirm.ActionType.DELETE -> onDeleteConversations(targets)
                        }
                    }
                ) {
                    Text(
                        text = confirmText,
                        color = if (pending.action == PendingBatchConfirm.ActionType.DELETE) {
                            Color(0xFFDC2626)
                        } else {
                            accentColor
                        },
                        fontWeight = FontWeight.SemiBold
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingConfirm = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (subView == InboxSubView.ARCHIVED) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 2.dp) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = { subView = InboxSubView.MAIN }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                        Text(
                            text = "Archived",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        ) { innerPadding ->
            if (archivedConversations.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                    contentAlignment = Alignment.Center
                ) {
                    Text("No archived chats", color = Color(0xFF64748B))
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(archivedConversations, key = { it.threadId }) { convo ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .animateItem(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(convo.title, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                Text(
                                    text = convo.latestMessage.body,
                                    fontSize = 13.sp,
                                    color = Color(0xFF64748B),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            OutlinedButton(onClick = { onUnarchiveThread(convo.threadId) }) {
                                Text("Unarchive")
                            }
                        }
                    }
                }
            }
        }
        return
    }

    if (subView == InboxSubView.BLOCKED) {
        val sortedBlocked = remember(blockedSenders) { blockedSenders.toList().sorted() }
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 2.dp) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = { subView = InboxSubView.MAIN }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                        Text(
                            text = "Blocked",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        ) { innerPadding ->
            if (sortedBlocked.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                    contentAlignment = Alignment.Center
                ) {
                    Text("No blocked senders", color = Color(0xFF64748B))
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(sortedBlocked, key = { it }) { sender ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .animateItem(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = sender,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            OutlinedButton(onClick = { onUnblockSender(sender) }) {
                                Text("Unblock")
                            }
                        }
                    }
                }
            }
        }
        return
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        floatingActionButton = {
            if (!selectionMode) {
                FloatingActionButton(
                    onClick = onComposeClick,
                    shape = CircleShape,
                    containerColor = accentColor,
                    contentColor = Color.White,
                    modifier = Modifier.size(62.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = "New message",
                        modifier = Modifier.size(28.dp)
                    )
                }
            }
        },
        bottomBar = {
            if (selectionMode) {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shadowElevation = 6.dp,
                    tonalElevation = 3.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (selectedConversations.size == 1) {
                            val single = selectedConversations.first()
                            val isPinned = single.threadId in pinnedThreadIds
                            BottomSelectionAction(
                                icon = Icons.Default.PushPin,
                                label = if (isPinned) "Unpin" else "Pin",
                                tint = accentColor,
                                onClick = {
                                    onTogglePinConversation(single)
                                    selectedThreadIds = emptySet()
                                }
                            )
                        }
                        BottomSelectionAction(
                            icon = Icons.Default.MarkEmailRead,
                            label = "Read",
                            tint = MaterialTheme.colorScheme.onSurface,
                            onClick = {
                                onMarkConversationsRead(selectedConversations)
                                selectedThreadIds = emptySet()
                            }
                        )
                        BottomSelectionAction(
                            icon = Icons.Default.Archive,
                            label = "Archive",
                            tint = MaterialTheme.colorScheme.onSurface,
                            onClick = {
                                pendingConfirm = PendingBatchConfirm(
                                    selectedConversations,
                                    PendingBatchConfirm.ActionType.ARCHIVE
                                )
                            }
                        )
                        BottomSelectionAction(
                            icon = Icons.AutoMirrored.Filled.VolumeOff,
                            label = "Mute",
                            tint = MaterialTheme.colorScheme.onSurface,
                            onClick = {
                                onMuteSenders(selectedConversations)
                                selectedThreadIds = emptySet()
                            }
                        )
                        BottomSelectionAction(
                            icon = Icons.Default.Block,
                            label = "Block",
                            tint = MaterialTheme.colorScheme.onSurface,
                            onClick = {
                                pendingConfirm = PendingBatchConfirm(
                                    selectedConversations,
                                    PendingBatchConfirm.ActionType.BLOCK
                                )
                            }
                        )
                        BottomSelectionAction(
                            icon = Icons.Default.Delete,
                            label = "Delete",
                            tint = Color(0xFFDC2626),
                            onClick = {
                                pendingConfirm = PendingBatchConfirm(
                                    selectedConversations,
                                    PendingBatchConfirm.ActionType.DELETE
                                )
                            }
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp)
        ) {
            if (selectionMode) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 14.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { selectedThreadIds = emptySet() }) {
                        Icon(Icons.Default.Close, contentDescription = "Clear selection")
                    }
                    Text(
                        text = "${selectedThreadIds.size} selected",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = {
                            selectedThreadIds = if (selectedThreadIds.size == filteredConversations.size) {
                                emptySet()
                            } else {
                                filteredConversations.map { it.threadId }.toSet()
                            }
                        }
                    ) {
                        Text(
                            text = if (selectedThreadIds.size == filteredConversations.size) "Deselect all" else "Select all",
                            color = accentColor,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 14.dp, bottom = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Messages",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold
                    )

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = {
                                isSearchOpen = !isSearchOpen
                                if (!isSearchOpen) {
                                    query = ""
                                    keyboardController?.hide()
                                }
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Default.Search,
                                contentDescription = "Search",
                                tint = if (isSearchOpen) accentColor else MaterialTheme.colorScheme.onBackground
                            )
                        }

                        Box {
                            IconButton(onClick = { menuExpanded = true }) {
                                Icon(
                                    imageVector = Icons.Default.MoreVert,
                                    contentDescription = "More options"
                                )
                            }
                            DropdownMenu(
                                expanded = menuExpanded,
                                onDismissRequest = { menuExpanded = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Mark all as read") },
                                    onClick = {
                                        menuExpanded = false
                                        onMarkAllRead()
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Refresh") },
                                    onClick = {
                                        menuExpanded = false
                                        onRefreshClick()
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Archive") },
                                    onClick = {
                                        menuExpanded = false
                                        subView = InboxSubView.ARCHIVED
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Blocked") },
                                    onClick = {
                                        menuExpanded = false
                                        subView = InboxSubView.BLOCKED
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Settings") },
                                    onClick = {
                                        menuExpanded = false
                                        onSettingsClick()
                                    }
                                )
                            }
                        }
                    }
                }
            }

            if (isSearchOpen && !selectionMode) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Search messages or senders", color = Color(0xFF94A3B8)) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = accentColor
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(searchFocusRequester)
                        .padding(bottom = 4.dp)
                )
            }

            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(vertical = 8.dp)
            ) {
                itemsIndexed(orderedTabKeys, key = { _, key -> key }) { index, tabKey ->
                    val builtIn = InboxFilter.entries.firstOrNull { it.key == tabKey }
                    val tabLabel = builtIn?.label ?: tabKey.removePrefix("FOLDER:")
                    val isSelected = selectedTabKey == tabKey
                    val isDragging = draggedFilterIndex == index
                    Box(
                        modifier = Modifier
                            .animateItem()
                            .pointerInput(tabKey, orderedTabKeys.size) {
                                detectDragGesturesAfterLongPress(
                                    onDragStart = {
                                        draggedFilterIndex = index
                                        dragAccumulatedX = 0f
                                    },
                                    onDragEnd = {
                                        draggedFilterIndex = null
                                        dragAccumulatedX = 0f
                                        onReorderFilters(orderedTabKeys.toList())
                                    },
                                    onDragCancel = {
                                        draggedFilterIndex = null
                                        dragAccumulatedX = 0f
                                    },
                                    onDrag = { change, dragAmount ->
                                        change.consume()
                                        dragAccumulatedX += dragAmount.x
                                        val threshold = 70f
                                        val currentIdx = draggedFilterIndex ?: return@detectDragGesturesAfterLongPress
                                        if (dragAccumulatedX > threshold && currentIdx < orderedTabKeys.lastIndex) {
                                            val item = orderedTabKeys.removeAt(currentIdx)
                                            orderedTabKeys.add(currentIdx + 1, item)
                                            draggedFilterIndex = currentIdx + 1
                                            dragAccumulatedX = 0f
                                        } else if (dragAccumulatedX < -threshold && currentIdx > 0) {
                                            val item = orderedTabKeys.removeAt(currentIdx)
                                            orderedTabKeys.add(currentIdx - 1, item)
                                            draggedFilterIndex = currentIdx - 1
                                            dragAccumulatedX = 0f
                                        }
                                    }
                                )
                            }
                    ) {
                        FilterChip(
                            selected = isSelected,
                            onClick = { selectedTabKey = tabKey },
                            shape = RoundedCornerShape(20.dp),
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = softAccentBg,
                                selectedLabelColor = accentColor,
                                containerColor = if (isDragging) softAccentBg else SoftNeutralChip,
                                labelColor = Color(0xFF475569)
                            ),
                            border = if (isDragging) BorderStroke(1.5.dp, accentColor) else null,
                            label = {
                                val labelText = if (tabKey == InboxFilter.UNREAD.key) {
                                    val unreadTotal = activeConversations.sumOf { it.unreadCount }
                                    if (unreadTotal > 0) "Unread $unreadTotal" else "Unread"
                                } else {
                                    tabLabel
                                }
                                Text(
                                    text = labelText,
                                    fontWeight = if (isSelected || isDragging) FontWeight.SemiBold else FontWeight.Normal
                                )
                            }
                        )
                    }
                }
            }

            if (!isDefaultSms) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Set as default SMS app for live inbox & replies",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(
                            onClick = onRequestDefaultSms,
                            colors = ButtonDefaults.buttonColors(containerColor = accentColor),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text("Set Default", fontSize = 12.sp)
                        }
                    }
                }
            }

            val swipeThresholdPx = with(LocalDensity.current) { 84.dp.toPx() }
            val maxVisualOffsetPx = with(LocalDensity.current) { 128.dp.toPx() }
            val density = LocalDensity.current

            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 88.dp)
            ) {
                items(filteredConversations, key = { it.threadId }) { convo ->
                    val isPinned = convo.threadId in pinnedThreadIds
                    val isMuted = convo.latestMessage.sender in mutedSenders
                    val isSelected = convo.threadId in selectedThreadIds
                    var rawSwipeX by remember(convo.threadId) { mutableFloatStateOf(0f) }
                    var isSwipingRow by remember(convo.threadId) { mutableStateOf(false) }

                    val animatedSwipeX by animateFloatAsState(
                        targetValue = rawSwipeX,
                        animationSpec = if (isSwipingRow) {
                            spring(stiffness = Spring.StiffnessHigh)
                        } else {
                            spring(
                                dampingRatio = Spring.DampingRatioNoBouncy,
                                stiffness = Spring.StiffnessMediumLow
                            )
                        },
                        label = "RowSwipeOffset"
                    )

                    val activeSwipeAction = when {
                        animatedSwipeX < -4f -> swipeLeftAction
                        animatedSwipeX > 4f -> swipeRightAction
                        else -> ChatSwipeAction.NONE
                    }
                    val activeSwipeIcon = swipeActionIcon(activeSwipeAction)
                    val thresholdReached = abs(animatedSwipeX) >= swipeThresholdPx
                    val iconScale by animateFloatAsState(
                        targetValue = if (thresholdReached) 1.24f else 0.9f,
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioMediumBouncy,
                            stiffness = Spring.StiffnessMedium
                        ),
                        label = "SwipeIconScale"
                    )

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .animateItem()
                            .clip(RoundedCornerShape(12.dp))
                    ) {
                        val exposedWidthDp = with(density) { abs(animatedSwipeX).toDp() }
                        if (abs(animatedSwipeX) > 4f && activeSwipeIcon != null && activeSwipeAction != ChatSwipeAction.NONE) {
                            val indicatorColor = swipeActionColor(activeSwipeAction, accentColor)
                            val swipingLeft = animatedSwipeX < 0f
                            Box(
                                modifier = Modifier
                                    .align(if (swipingLeft) Alignment.CenterEnd else Alignment.CenterStart)
                                    .width(exposedWidthDp)
                                    .fillMaxHeight()
                                    .background(
                                        indicatorColor.copy(alpha = if (thresholdReached) 0.28f else 0.14f)
                                    )
                                    .padding(horizontal = 12.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .graphicsLayer {
                                            scaleX = iconScale
                                            scaleY = iconScale
                                        }
                                        .clip(CircleShape)
                                        .background(
                                            if (thresholdReached) indicatorColor else indicatorColor.copy(alpha = 0.82f)
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = activeSwipeIcon,
                                        contentDescription = activeSwipeAction.label,
                                        tint = Color.White,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .graphicsLayer {
                                    translationX = animatedSwipeX
                                }
                                .background(
                                    if (isSelected) accentColor.copy(alpha = 0.14f)
                                    else MaterialTheme.colorScheme.background
                                )
                                .pointerInput(convo.threadId, swipeLeftAction, swipeRightAction, orderedTabKeys.size, selectionMode) {
                                    if (selectionMode) return@pointerInput
                                    detectHorizontalDragGestures(
                                        onDragStart = {
                                            isSwipingRow = true
                                            rawSwipeX = 0f
                                        },
                                        onHorizontalDrag = { change, dragAmount ->
                                            change.consume()
                                            val next = rawSwipeX + dragAmount
                                            val minBound = if (swipeLeftAction == ChatSwipeAction.NONE) 0f else -maxVisualOffsetPx
                                            val maxBound = if (swipeRightAction == ChatSwipeAction.NONE) 0f else maxVisualOffsetPx
                                            rawSwipeX = next.coerceIn(minBound, maxBound)
                                        },
                                        onDragEnd = {
                                            val finalDelta = rawSwipeX
                                            isSwipingRow = false
                                            rawSwipeX = 0f
                                            if (abs(finalDelta) >= swipeThresholdPx) {
                                                val chosenAction = if (finalDelta < 0f) swipeLeftAction else swipeRightAction
                                                executeSwipeAction(chosenAction, convo, finalDelta)
                                            }
                                        },
                                        onDragCancel = {
                                            isSwipingRow = false
                                            rawSwipeX = 0f
                                        }
                                    )
                                }
                                .combinedClickable(
                                    onClick = {
                                        if (selectionMode) {
                                            selectedThreadIds = if (isSelected) {
                                                selectedThreadIds - convo.threadId
                                            } else {
                                                selectedThreadIds + convo.threadId
                                            }
                                        } else {
                                            onOpenThread(convo.latestMessage)
                                        }
                                    },
                                    onLongClick = {
                                        selectedThreadIds = if (isSelected) {
                                            selectedThreadIds - convo.threadId
                                        } else {
                                            selectedThreadIds + convo.threadId
                                        }
                                    }
                                )
                                .padding(horizontal = 4.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (isSelected) {
                                Box(
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(CircleShape)
                                        .background(accentColor),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.CheckCircle,
                                        contentDescription = "Selected",
                                        tint = Color.White,
                                        modifier = Modifier.size(26.dp)
                                    )
                                }
                            } else {
                                AvatarCircle(
                                    title = convo.title,
                                    photoUri = convo.photoUri,
                                    accentColor = accentColor,
                                    sizeDp = 48
                                )
                            }

                            Spacer(modifier = Modifier.width(12.dp))

                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        if (isPinned) {
                                            Icon(
                                                imageVector = Icons.Default.PushPin,
                                                contentDescription = "Pinned",
                                                tint = MaterialTheme.colorScheme.onBackground,
                                                modifier = Modifier
                                                    .size(15.dp)
                                                    .padding(end = 4.dp)
                                            )
                                        }
                                        Text(
                                            text = convo.title,
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 15.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        if (isMuted) {
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Filled.VolumeOff,
                                                contentDescription = "Muted",
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier
                                                    .padding(start = 6.dp)
                                                    .size(15.dp)
                                            )
                                        }
                                    }
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = formatTime(convo.latestMessage.timestamp),
                                        fontSize = 12.sp,
                                        color = if (convo.unreadCount > 0) accentColor else Color(0xFF94A3B8)
                                    )
                                }

                                Spacer(modifier = Modifier.height(3.dp))

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = convo.latestMessage.body,
                                        fontSize = 13.sp,
                                        color = Color(0xFF64748B),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )

                                    if (convo.unreadCount > 0) {
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Box(
                                            modifier = Modifier
                                                .size(22.dp)
                                                .clip(CircleShape)
                                                .background(accentColor),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = convo.unreadCount.toString(),
                                                color = Color.White,
                                                fontSize = 11.sp,
                                                lineHeight = 12.sp,
                                                fontWeight = FontWeight.Bold,
                                                textAlign = TextAlign.Center
                                            )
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
}

@Composable
private fun BottomSelectionAction(
    icon: ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(22.dp)
        )
        Text(
            text = label,
            fontSize = 11.sp,
            color = tint,
            fontWeight = FontWeight.Medium
        )
    }
}

private fun formatTime(millis: Long): String {
    val msgCal = Calendar.getInstance().apply { timeInMillis = millis }
    val todayStart = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }
    val yesterdayStart = (todayStart.clone() as Calendar).apply {
        add(Calendar.DAY_OF_YEAR, -1)
    }

    val timePart = SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(millis))
    return when {
        !msgCal.before(todayStart) -> timePart
        !msgCal.before(yesterdayStart) -> "Yesterday · $timePart"
        else -> {
            val datePart = SimpleDateFormat("dd MMM", Locale.getDefault()).format(Date(millis))
            "$datePart · $timePart"
        }
    }
}