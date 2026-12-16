package com.falls.kiwimessages.ui

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.falls.kiwimessages.data.SmsItem
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private val ReceivedBubbleDark = Color(0xFF202C33)
private val DatePillBg = Color(0xFF1E293B)

data class ScheduleSendRequest(
    val messages: List<String>,
    val delaySeconds: Int,
    val scheduledAtMillis: Long? // null = send now
)

private enum class PendingThreadAction {
    DELETE_MESSAGES,
    BLOCK_CHAT,
    ARCHIVE_CHAT
}

private sealed interface ChatListEntry {
    val key: String

    data class DateDivider(val dayKey: String, val label: String) : ChatListEntry {
        override val key: String = "date_$dayKey"
    }

    data class MessageRow(val item: SmsItem) : ChatListEntry {
        override val key: String = "msg_${item.id}"
    }
}

private data class SavedThreadScroll(
    val index: Int,
    val scrollOffset: Int
)

private object ThreadScrollMemory {
    private val map = HashMap<Long, SavedThreadScroll>()

    fun get(threadId: Long): SavedThreadScroll? = map[threadId]

    fun save(threadId: Long, index: Int, scrollOffset: Int) {
        map[threadId] = SavedThreadScroll(index = index, scrollOffset = scrollOffset)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ThreadScreen(
    recipient: String,
    displayName: String = recipient,
    contactPhotoUri: String? = null,
    accentColor: Color = Color(0xFF16A34A),
    messages: List<SmsItem>,
    starredIds: Set<Long> = emptySet(),
    pinnedMessageIds: Set<Long> = emptySet(),
    isPinned: Boolean = false,
    isMuted: Boolean = false,
    onBack: () -> Unit,
    onSendMessage: (String) -> Unit,
    onScheduleOrBatchSend: (ScheduleSendRequest) -> Unit = {},
    onDeleteMessages: (List<SmsItem>) -> Unit = {},
    onToggleStarMessages: (List<SmsItem>) -> Unit = {},
    onTogglePinMessages: (List<SmsItem>) -> Unit = {},
    onTogglePinChat: () -> Unit = {},
    onBlockChat: () -> Unit = {},
    onArchiveChat: () -> Unit = {},
    onToggleMuteChat: () -> Unit = {}
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val coroutineScope = rememberCoroutineScope()
    var draft by remember { mutableStateOf("") }
    var selectedIds by remember { mutableStateOf(setOf<Long>()) }
    var menuExpanded by remember { mutableStateOf(false) }
    var confirmAction by remember { mutableStateOf<PendingThreadAction?>(null) }
    var showScheduleDialog by remember { mutableStateOf(false) }

    val selectionMode = selectedIds.isNotEmpty()
    val selectedMessages = remember(messages, selectedIds) {
        messages.filter { it.id in selectedIds }
    }
    val selectedOtp = remember(selectedMessages) {
        selectedMessages.firstNotNullOfOrNull { extractOtpCode(it.body) }
    }
    val pinnedMessagesInThread = remember(messages, pinnedMessageIds) {
        messages.filter { it.id in pinnedMessageIds }.sortedByDescending { it.timestamp }
    }

    val chatEntries = remember(messages) {
        buildChatEntriesWithDates(messages)
    }

    val threadKey = remember(messages, recipient) {
        messages.firstOrNull()?.threadId ?: recipient.hashCode().toLong()
    }
    val savedScroll = remember(threadKey) { ThreadScrollMemory.get(threadKey) }
    val initialIndex = remember(threadKey, chatEntries.size) {
        when {
            chatEntries.isEmpty() -> 0
            savedScroll != null -> savedScroll.index.coerceIn(0, chatEntries.lastIndex)
            else -> chatEntries.lastIndex
        }
    }
    val initialOffset = remember(threadKey) {
        savedScroll?.scrollOffset ?: 0
    }
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = initialIndex,
        initialFirstVisibleItemScrollOffset = initialOffset
    )
    var hasAppliedInitialScroll by remember(threadKey) { mutableStateOf(false) }

    BackHandler {
        if (chatEntries.isNotEmpty()) {
            ThreadScrollMemory.save(
                threadId = threadKey,
                index = listState.firstVisibleItemIndex,
                scrollOffset = listState.firstVisibleItemScrollOffset
            )
        }
        if (selectionMode) {
            selectedIds = emptySet()
        } else {
            onBack()
        }
    }

    LaunchedEffect(chatEntries.size, threadKey) {
        if (chatEntries.isEmpty() || selectionMode) return@LaunchedEffect
        if (!hasAppliedInitialScroll) {
            if (savedScroll != null) {
                listState.scrollToItem(
                    index = savedScroll.index.coerceIn(0, chatEntries.lastIndex),
                    scrollOffset = savedScroll.scrollOffset
                )
            } else {
                listState.scrollToItem(chatEntries.lastIndex)
            }
            hasAppliedInitialScroll = true
        }
    }

    DisposableEffect(threadKey) {
        onDispose {
            if (chatEntries.isNotEmpty()) {
                ThreadScrollMemory.save(
                    threadId = threadKey,
                    index = listState.firstVisibleItemIndex,
                    scrollOffset = listState.firstVisibleItemScrollOffset
                )
            }
        }
    }

    if (showScheduleDialog) {
        ScheduleMessageDialog(
            initialText = draft,
            accentColor = accentColor,
            onDismiss = { showScheduleDialog = false },
            onConfirm = { request ->
                showScheduleDialog = false
                if (request.scheduledAtMillis == null && request.messages.size == 1 && request.delaySeconds == 0) {
                    onSendMessage(request.messages.first())
                } else {
                    onScheduleOrBatchSend(request)
                }
                draft = ""
            }
        )
    }

    confirmAction?.let { action ->
        val (title, body, confirmLabel) = when (action) {
            PendingThreadAction.DELETE_MESSAGES -> Triple(
                "Delete messages?",
                "Delete ${selectedMessages.size} selected message(s)?",
                "Delete"
            )
            PendingThreadAction.BLOCK_CHAT -> Triple(
                "Block $displayName?",
                "Block messages from $recipient?",
                "Block"
            )
            PendingThreadAction.ARCHIVE_CHAT -> Triple(
                "Archive chat?",
                "Move this conversation with $displayName to Archive?",
                "Archive"
            )
        }

        AlertDialog(
            onDismissRequest = { confirmAction = null },
            shape = RoundedCornerShape(16.dp),
            title = { Text(title, fontWeight = FontWeight.Bold) },
            text = { Text(body) },
            confirmButton = {
                TextButton(
                    onClick = {
                        val current = confirmAction
                        confirmAction = null
                        when (current) {
                            PendingThreadAction.DELETE_MESSAGES -> {
                                onDeleteMessages(selectedMessages)
                                selectedIds = emptySet()
                            }
                            PendingThreadAction.BLOCK_CHAT -> onBlockChat()
                            PendingThreadAction.ARCHIVE_CHAT -> onArchiveChat()
                            null -> Unit
                        }
                    }
                ) {
                    Text(confirmLabel, color = accentColor, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmAction = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shadowElevation = 1.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 6.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (selectionMode) {
                            IconButton(onClick = { selectedIds = emptySet() }) {
                                Icon(Icons.Default.Close, contentDescription = "Clear selection")
                            }
                            Text(
                                text = "${selectedIds.size} selected",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f)
                            )
                            if (selectedOtp != null) {
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = accentColor.copy(alpha = 0.16f),
                                    modifier = Modifier
                                        .padding(end = 4.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .clickable {
                                            clipboard.setText(AnnotatedString(selectedOtp))
                                            Toast.makeText(
                                                context,
                                                "Copied OTP: $selectedOtp",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                            selectedIds = emptySet()
                                        }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Key,
                                            contentDescription = null,
                                            tint = accentColor,
                                            modifier = Modifier.size(15.dp)
                                        )
                                        Text(
                                            text = "Copy OTP",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = accentColor
                                        )
                                    }
                                }
                            }
                            IconButton(
                                onClick = {
                                    val combined = selectedMessages.joinToString("\n") { it.body }
                                    clipboard.setText(AnnotatedString(combined))
                                    Toast.makeText(context, "Copied message", Toast.LENGTH_SHORT).show()
                                    selectedIds = emptySet()
                                }
                            ) {
                                Icon(Icons.Default.ContentCopy, contentDescription = "Copy")
                            }
                            IconButton(
                                onClick = {
                                    onTogglePinMessages(selectedMessages)
                                    selectedIds = emptySet()
                                }
                            ) {
                                val allPinned = selectedMessages.all { it.id in pinnedMessageIds }
                                Icon(
                                    imageVector = if (allPinned) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                                    contentDescription = if (allPinned) "Unpin message" else "Pin message",
                                    tint = if (allPinned) accentColor else MaterialTheme.colorScheme.onSurface
                                )
                            }
                            IconButton(
                                onClick = {
                                    onToggleStarMessages(selectedMessages)
                                    selectedIds = emptySet()
                                }
                            ) {
                                val allStarred = selectedMessages.all { it.id in starredIds }
                                Icon(
                                    imageVector = if (allStarred) Icons.Default.Star else Icons.Outlined.StarBorder,
                                    contentDescription = "Star",
                                    tint = if (allStarred) accentColor else MaterialTheme.colorScheme.onSurface
                                )
                            }
                            IconButton(
                                onClick = { confirmAction = PendingThreadAction.DELETE_MESSAGES }
                            ) {
                                Icon(Icons.Default.Delete, contentDescription = "Delete")
                            }
                        } else {
                            IconButton(onClick = onBack) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "Back"
                                )
                            }
                            AvatarCircle(
                                title = displayName,
                                photoUri = contactPhotoUri,
                                accentColor = accentColor,
                                sizeDp = 36
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = displayName,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = if (displayName != recipient) recipient else "SMS",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = accentColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(
                                onClick = {
                                    val dialIntent = Intent(Intent.ACTION_DIAL).apply {
                                        data = Uri.parse("tel:${Uri.encode(recipient)}")
                                    }
                                    context.startActivity(dialIntent)
                                }
                            ) {
                                Icon(Icons.Default.Call, contentDescription = "Call")
                            }
                            Box {
                                IconButton(onClick = { menuExpanded = true }) {
                                    Icon(Icons.Default.MoreVert, contentDescription = "Chat options")
                                }
                                DropdownMenu(
                                    expanded = menuExpanded,
                                    onDismissRequest = { menuExpanded = false }
                                ) {
                                    DropdownMenuItem(
                                        text = { Text(if (isPinned) "Unpin chat" else "Pin chat") },
                                        onClick = {
                                            menuExpanded = false
                                            onTogglePinChat()
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Block") },
                                        onClick = {
                                            menuExpanded = false
                                            confirmAction = PendingThreadAction.BLOCK_CHAT
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Archive") },
                                        onClick = {
                                            menuExpanded = false
                                            confirmAction = PendingThreadAction.ARCHIVE_CHAT
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text(if (isMuted) "Unmute" else "Mute") },
                                        onClick = {
                                            menuExpanded = false
                                            onToggleMuteChat()
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                val latestPinned = pinnedMessagesInThread.firstOrNull()
                if (latestPinned != null) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shadowElevation = 1.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                val targetIndex = chatEntries.indexOfFirst {
                                    it is ChatListEntry.MessageRow && it.item.id == latestPinned.id
                                }
                                if (targetIndex >= 0) {
                                    coroutineScope.launch {
                                        listState.animateScrollToItem(targetIndex)
                                    }
                                }
                            }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.PushPin,
                                contentDescription = "Pinned message",
                                tint = accentColor,
                                modifier = Modifier.size(16.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (pinnedMessagesInThread.size > 1) {
                                        "Pinned (${pinnedMessagesInThread.size})"
                                    } else {
                                        "Pinned message"
                                    },
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = accentColor
                                )
                                Text(
                                    text = latestPinned.body,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            IconButton(
                                onClick = { onTogglePinMessages(listOf(latestPinned)) },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Unpin message",
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }
            }
        },
        bottomBar = {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = 2.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        placeholder = { Text("Message", color = Color(0xFF94A3B8)) },
                        shape = RoundedCornerShape(24.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = accentColor
                        ),
                        modifier = Modifier.weight(1f),
                        maxLines = 4
                    )
                    Box(
                        modifier = Modifier
                            .size(46.dp)
                            .clip(CircleShape)
                            .background(accentColor)
                            .combinedClickable(
                                onClick = {
                                    val text = draft.trim()
                                    if (text.isNotEmpty()) {
                                        onSendMessage(text)
                                        draft = ""
                                    }
                                },
                                onLongClick = {
                                    showScheduleDialog = true
                                }
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Send,
                            contentDescription = "Send or hold to schedule",
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 12.dp),
            contentPadding = PaddingValues(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(chatEntries, key = { it.key }) { entry ->
                when (entry) {
                    is ChatListEntry.DateDivider -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .animateItem()
                                .padding(vertical = 6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = DatePillBg.copy(alpha = 0.88f)
                            ) {
                                Text(
                                    text = entry.label,
                                    color = Color(0xFFE2E8F0),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }

                    is ChatListEntry.MessageRow -> {
                        val msg = entry.item
                        val isSent = msg.isSentByUser
                        val isSelected = msg.id in selectedIds
                        val isStarred = msg.id in starredIds
                        val isMsgPinned = msg.id in pinnedMessageIds
                        val otpCode = remember(msg.body) { extractOtpCode(msg.body) }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .animateItem()
                                .background(
                                    if (isSelected) accentColor.copy(alpha = 0.16f) else Color.Transparent,
                                    RoundedCornerShape(12.dp)
                                )
                                .combinedClickable(
                                    onClick = {
                                        if (selectionMode) {
                                            selectedIds = if (isSelected) {
                                                selectedIds - msg.id
                                            } else {
                                                selectedIds + msg.id
                                            }
                                        }
                                    },
                                    onLongClick = {
                                        selectedIds = selectedIds + msg.id
                                    }
                                )
                                .padding(horizontal = 2.dp, vertical = 1.dp),
                            horizontalArrangement = if (isSent) Arrangement.End else Arrangement.Start
                        ) {
                            Surface(
                                shape = RoundedCornerShape(
                                    topStart = 12.dp,
                                    topEnd = 12.dp,
                                    bottomStart = if (isSent) 12.dp else 4.dp,
                                    bottomEnd = if (isSent) 4.dp else 12.dp
                                ),
                                color = if (isSent) accentColor else ReceivedBubbleDark,
                                modifier = Modifier.widthIn(max = 300.dp)
                            ) {
                                Column(
                                    modifier = Modifier.padding(
                                        start = 12.dp,
                                        end = 12.dp,
                                        top = 8.dp,
                                        bottom = 6.dp
                                    )
                                ) {
                                    Text(
                                        text = msg.body,
                                        color = Color.White,
                                        fontSize = 14.sp,
                                        lineHeight = 19.sp
                                    )

                                    if (otpCode != null) {
                                        Spacer(modifier = Modifier.height(6.dp))
                                        Surface(
                                            shape = RoundedCornerShape(8.dp),
                                            color = Color.White.copy(alpha = 0.14f),
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(8.dp))
                                                .clickable {
                                                    clipboard.setText(AnnotatedString(otpCode))
                                                    Toast.makeText(
                                                        context,
                                                        "Copied OTP: $otpCode",
                                                        Toast.LENGTH_SHORT
                                                    ).show()
                                                }
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(
                                                    horizontal = 8.dp,
                                                    vertical = 5.dp
                                                ),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Key,
                                                    contentDescription = "Copy OTP",
                                                    tint = Color.White,
                                                    modifier = Modifier.size(14.dp)
                                                )
                                                Text(
                                                    text = "Copy OTP · $otpCode",
                                                    color = Color.White,
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                            }
                                        }
                                    }

                                    Spacer(modifier = Modifier.height(3.dp))
                                    Row(
                                        modifier = Modifier.align(Alignment.End),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        if (isMsgPinned) {
                                            Icon(
                                                imageVector = Icons.Filled.PushPin,
                                                contentDescription = "Pinned",
                                                tint = Color.White.copy(alpha = 0.9f),
                                                modifier = Modifier.size(12.dp)
                                            )
                                        }
                                        if (isStarred) {
                                            Icon(
                                                imageVector = Icons.Default.Star,
                                                contentDescription = "Starred",
                                                tint = Color.White.copy(alpha = 0.9f),
                                                modifier = Modifier.size(12.dp)
                                            )
                                        }
                                        Text(
                                            text = formatBubbleTime(msg.timestamp),
                                            fontSize = 10.sp,
                                            color = Color.White.copy(alpha = 0.72f)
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

@Composable
private fun ScheduleMessageDialog(
    initialText: String,
    accentColor: Color,
    onDismiss: () -> Unit,
    onConfirm: (ScheduleSendRequest) -> Unit
) {
    val context = LocalContext.current
    var textInput by remember { mutableStateOf(initialText) }
    var batchMode by remember { mutableStateOf(false) }
    var repeatCount by remember { mutableStateOf(1) }
    var useSeparateLines by remember { mutableStateOf(false) }
    var delaySecondsText by remember { mutableStateOf("0") }
    var scheduleForLater by remember { mutableStateOf(true) }

    val cal = remember {
        Calendar.getInstance().apply { add(Calendar.MINUTE, 5) }
    }
    var scheduledMillis by remember { mutableStateOf(cal.timeInMillis) }

    val dateFormatter = remember { SimpleDateFormat("dd MMM yyyy", Locale.getDefault()) }
    val timeFormatter = remember { SimpleDateFormat("h:mm a", Locale.getDefault()) }

    fun openDateTimePicker() {
        val currentCal = Calendar.getInstance().apply { timeInMillis = scheduledMillis }
        DatePickerDialog(
            context,
            { _, year, month, dayOfMonth ->
                TimePickerDialog(
                    context,
                    { _, hourOfDay, minute ->
                        val picked = Calendar.getInstance().apply {
                            set(Calendar.YEAR, year)
                            set(Calendar.MONTH, month)
                            set(Calendar.DAY_OF_MONTH, dayOfMonth)
                            set(Calendar.HOUR_OF_DAY, hourOfDay)
                            set(Calendar.MINUTE, minute)
                            set(Calendar.SECOND, 0)
                        }
                        scheduledMillis = picked.timeInMillis
                    },
                    currentCal.get(Calendar.HOUR_OF_DAY),
                    currentCal.get(Calendar.MINUTE),
                    false
                ).show()
            },
            currentCal.get(Calendar.YEAR),
            currentCal.get(Calendar.MONTH),
            currentCal.get(Calendar.DAY_OF_MONTH)
        ).show()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(18.dp),
        title = { Text("Schedule / Batch Send", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !batchMode,
                        onClick = { batchMode = false },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = accentColor.copy(alpha = 0.16f),
                            selectedLabelColor = accentColor
                        ),
                        label = { Text("Single", fontSize = 12.sp) }
                    )
                    FilterChip(
                        selected = batchMode,
                        onClick = {
                            batchMode = true
                            if (repeatCount < 2) repeatCount = 2
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = accentColor.copy(alpha = 0.16f),
                            selectedLabelColor = accentColor
                        ),
                        label = { Text("Up to 10 msgs", fontSize = 12.sp) }
                    )
                }

                OutlinedTextField(
                    value = textInput,
                    onValueChange = { textInput = it },
                    placeholder = {
                        Text(
                            if (batchMode && useSeparateLines) {
                                "Enter up to 10 messages (one per line)"
                            } else {
                                "Type message..."
                            }
                        )
                    },
                    maxLines = 5,
                    modifier = Modifier.fillMaxWidth()
                )

                if (batchMode) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Count:", fontSize = 13.sp)
                        OutlinedButton(
                            onClick = { if (repeatCount > 1) repeatCount-- },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                        ) { Text("-") }
                        Text("$repeatCount", fontWeight = FontWeight.Bold)
                        OutlinedButton(
                            onClick = { if (repeatCount < 10) repeatCount++ },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                        ) { Text("+") }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = !useSeparateLines,
                            onClick = { useSeparateLines = false },
                            label = { Text("Same text", fontSize = 12.sp) }
                        )
                        FilterChip(
                            selected = useSeparateLines,
                            onClick = { useSeparateLines = true },
                            label = { Text("Per line", fontSize = 12.sp) }
                        )
                    }

                    OutlinedTextField(
                        value = delaySecondsText,
                        onValueChange = { delaySecondsText = it.filter(Char::isDigit) },
                        label = { Text("Delay between messages (sec)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !scheduleForLater,
                        onClick = { scheduleForLater = false },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = accentColor.copy(alpha = 0.16f),
                            selectedLabelColor = accentColor
                        ),
                        label = { Text("Send now", fontSize = 12.sp) }
                    )
                    FilterChip(
                        selected = scheduleForLater,
                        onClick = { scheduleForLater = true },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = accentColor.copy(alpha = 0.16f),
                            selectedLabelColor = accentColor
                        ),
                        label = { Text("Schedule time", fontSize = 12.sp) }
                    )
                }

                if (scheduleForLater) {
                    OutlinedButton(
                        onClick = { openDateTimePicker() },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "${dateFormatter.format(Date(scheduledMillis))} · ${timeFormatter.format(Date(scheduledMillis))}",
                            fontSize = 13.sp
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val raw = textInput.trim()
                    if (raw.isEmpty()) return@Button

                    val msgList = if (batchMode && useSeparateLines) {
                        raw.lines().map { it.trim() }.filter { it.isNotEmpty() }.take(10)
                    } else if (batchMode) {
                        List(repeatCount.coerceIn(1, 10)) { raw }
                    } else {
                        listOf(raw)
                    }
                    if (msgList.isEmpty()) return@Button

                    val delaySec = delaySecondsText.toIntOrNull()?.coerceAtLeast(0) ?: 0
                    onConfirm(
                        ScheduleSendRequest(
                            messages = msgList,
                            delaySeconds = delaySec,
                            scheduledAtMillis = if (scheduleForLater) scheduledMillis else null
                        )
                    )
                },
                colors = ButtonDefaults.buttonColors(containerColor = accentColor)
            ) {
                Text(if (scheduleForLater) "Schedule" else "Send")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

private fun buildChatEntriesWithDates(messages: List<SmsItem>): List<ChatListEntry> {
    val sorted = messages.sortedBy { it.timestamp }
    val dayKeyFormat = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
    val entries = mutableListOf<ChatListEntry>()
    var lastDayKey: String? = null

    for (msg in sorted) {
        val dayKey = dayKeyFormat.format(Date(msg.timestamp))
        if (dayKey != lastDayKey) {
            entries.add(
                ChatListEntry.DateDivider(
                    dayKey = dayKey,
                    label = formatDateDividerLabel(msg.timestamp)
                )
            )
            lastDayKey = dayKey
        }
        entries.add(ChatListEntry.MessageRow(msg))
    }
    return entries
}

private fun formatDateDividerLabel(millis: Long): String {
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
    return when {
        !msgCal.before(todayStart) -> "Today"
        !msgCal.before(yesterdayStart) -> "Yesterday"
        else -> SimpleDateFormat("d MMMM yyyy", Locale.getDefault()).format(Date(millis))
    }
}

private fun formatBubbleTime(millis: Long): String {
    val formatter = SimpleDateFormat("h:mm a", Locale.getDefault())
    return formatter.format(Date(millis)).lowercase(Locale.getDefault())
}