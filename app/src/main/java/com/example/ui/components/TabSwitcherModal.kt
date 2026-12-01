package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.database.BrowserTab
import com.example.data.database.TabGroup
import com.example.ui.theme.MangaAccent
import com.example.ui.theme.MangaBackground
import com.example.ui.theme.MangaCardBorder
import com.example.ui.theme.MangaDark
import com.example.ui.theme.MangaPrimary
import com.example.ui.theme.MangaSecondary
import com.example.ui.theme.MangaSurface
import com.example.ui.theme.MangaSurfaceVariant
import com.example.ui.theme.MangaTextPrimary
import com.example.ui.theme.MangaTextSecondary
import java.util.UUID

val TAB_GROUP_COLORS = listOf(
    "#3B82F6", // Blue
    "#10B981", // Emerald
    "#F59E0B", // Amber
    "#EC4899", // Pink
    "#8B5CF6", // Purple
    "#EF4444", // Red
    "#06B6D4"  // Cyan
)

fun parseHexColor(hex: String): Color {
    return try {
        Color(android.graphics.Color.parseColor(hex))
    } catch (_: Exception) {
        MangaPrimary
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TabSwitcherModal(
    tabs: List<BrowserTab>,
    groups: List<TabGroup>,
    activeTabId: String,
    onSelectTab: (String) -> Unit,
    onCloseTab: (String) -> Unit,
    onNewTab: () -> Unit,
    onCreateGroup: (title: String, colorHex: String, tabId: String?) -> Unit,
    onAssignTabToGroup: (tabId: String, groupId: String?) -> Unit,
    onDeleteGroup: (groupId: String) -> Unit,
    onToggleGroupCollapse: (groupId: String) -> Unit,
    onSaveTabsToDatabase: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showCreateGroupDialog by remember { mutableStateOf(false) }
    var targetTabForNewGroup by remember { mutableStateOf<String?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MangaSurface,
        dragHandle = null
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 20.dp)
        ) {
            // Header Bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Tabs & Tab Groups",
                        color = MangaTextPrimary,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${tabs.size} open tabs • ${groups.size} groups",
                        color = MangaTextSecondary,
                        fontSize = 12.sp
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onSaveTabsToDatabase,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(MangaSurfaceVariant)
                    ) {
                        Icon(Icons.Default.Save, contentDescription = "Save Tabs", tint = MangaSecondary)
                    }

                    Spacer(modifier = Modifier.width(8.dp))

                    IconButton(
                        onClick = {
                            targetTabForNewGroup = null
                            showCreateGroupDialog = true
                        },
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(MangaSurfaceVariant)
                    ) {
                        Icon(Icons.Default.CreateNewFolder, contentDescription = "New Tab Group", tint = MangaAccent)
                    }

                    Spacer(modifier = Modifier.width(8.dp))

                    Button(
                        onClick = {
                            onNewTab()
                            onDismiss()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = MangaPrimary),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.height(36.dp)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("New Tab", fontSize = 12.sp, color = Color.White, fontWeight = FontWeight.Bold)
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Main Tab List & Groups
            val ungroupedTabs = tabs.filter { it.groupId == null }

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Tab Groups Section
                items(groups, key = { it.id }) { group ->
                    val groupTabs = tabs.filter { it.groupId == group.id }
                    val groupColor = parseHexColor(group.colorHex)

                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MangaSurfaceVariant.copy(alpha = 0.7f)),
                        shape = RoundedCornerShape(14.dp),
                        border = androidx.compose.foundation.BorderStroke(1.5.dp, groupColor.copy(alpha = 0.5f))
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            // Group Header
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onToggleGroupCollapse(group.id) },
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(
                                        modifier = Modifier
                                            .size(14.dp)
                                            .clip(CircleShape)
                                            .background(groupColor)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = group.title,
                                        color = MangaTextPrimary,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 14.sp
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = groupColor.copy(alpha = 0.2f)
                                    ) {
                                        Text(
                                            text = "${groupTabs.size}",
                                            color = groupColor,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }

                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(
                                        onClick = { onDeleteGroup(group.id) },
                                        modifier = Modifier.size(28.dp)
                                    ) {
                                        Icon(Icons.Default.Delete, contentDescription = "Delete Group", tint = MangaTextSecondary, modifier = Modifier.size(16.dp))
                                    }
                                    Icon(
                                        if (group.isCollapsed) Icons.Default.KeyboardArrowDown else Icons.Default.KeyboardArrowUp,
                                        contentDescription = "Expand/Collapse",
                                        tint = MangaTextSecondary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }

                            // Group Tabs
                            AnimatedVisibility(visible = !group.isCollapsed) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    if (groupTabs.isEmpty()) {
                                        Text(
                                            text = "No tabs in this group. Move a tab here via tab menu.",
                                            color = MangaTextSecondary,
                                            fontSize = 11.sp,
                                            modifier = Modifier.padding(8.dp)
                                        )
                                    } else {
                                        groupTabs.forEach { tab ->
                                            TabCardItem(
                                                tab = tab,
                                                isActive = tab.id == activeTabId,
                                                groups = groups,
                                                accentColor = groupColor,
                                                onSelect = {
                                                    onSelectTab(tab.id)
                                                    onDismiss()
                                                },
                                                onClose = { onCloseTab(tab.id) },
                                                onMoveToGroup = { newGroupId -> onAssignTabToGroup(tab.id, newGroupId) },
                                                onCreateNewGroupWithTab = {
                                                    targetTabForNewGroup = tab.id
                                                    showCreateGroupDialog = true
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Ungrouped Tabs Section
                if (ungroupedTabs.isNotEmpty()) {
                    item {
                        if (groups.isNotEmpty()) {
                            Text(
                                text = "Ungrouped Tabs (${ungroupedTabs.size})",
                                color = MangaTextSecondary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(top = 4.dp, bottom = 4.dp)
                            )
                        }
                    }

                    items(ungroupedTabs, key = { it.id }) { tab ->
                        TabCardItem(
                            tab = tab,
                            isActive = tab.id == activeTabId,
                            groups = groups,
                            accentColor = MangaPrimary,
                            onSelect = {
                                onSelectTab(tab.id)
                                onDismiss()
                            },
                            onClose = { onCloseTab(tab.id) },
                            onMoveToGroup = { newGroupId -> onAssignTabToGroup(tab.id, newGroupId) },
                            onCreateNewGroupWithTab = {
                                targetTabForNewGroup = tab.id
                                showCreateGroupDialog = true
                            }
                        )
                    }
                }
            }
        }
    }

    if (showCreateGroupDialog) {
        CreateTabGroupDialog(
            onConfirm = { title, colorHex ->
                onCreateGroup(title, colorHex, targetTabForNewGroup)
                showCreateGroupDialog = false
            },
            onDismiss = { showCreateGroupDialog = false }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TabCardItem(
    tab: BrowserTab,
    isActive: Boolean,
    groups: List<TabGroup>,
    accentColor: Color,
    onSelect: () -> Unit,
    onClose: () -> Unit,
    onMoveToGroup: (String?) -> Unit,
    onCreateNewGroupWithTab: () -> Unit
) {
    var showMenu by remember { mutableStateOf(false) }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (isActive) accentColor.copy(alpha = 0.15f) else MangaSurface
        ),
        shape = RoundedCornerShape(10.dp),
        border = androidx.compose.foundation.BorderStroke(
            if (isActive) 1.5.dp else 1.dp,
            if (isActive) accentColor else MangaCardBorder
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { onSelect() }
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(accentColor.copy(alpha = 0.2f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Default.Language,
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(16.dp)
                    )
                }

                Spacer(modifier = Modifier.width(10.dp))

                Column {
                    Text(
                        text = tab.title.ifBlank { "New Tab" },
                        color = MangaTextPrimary,
                        fontWeight = if (isActive) FontWeight.Bold else FontWeight.Normal,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = tab.url.ifBlank { "about:blank" },
                        color = MangaTextSecondary,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Box {
                    IconButton(
                        onClick = { showMenu = true },
                        modifier = Modifier
                            .size(44.dp)
                            .testTag("tab_group_menu_button_${tab.id}")
                    ) {
                        Icon(Icons.Default.Folder, contentDescription = "Group", tint = MangaTextSecondary, modifier = Modifier.size(18.dp))
                    }

                    DropdownMenu(
                        expanded = showMenu,
                        onDismissRequest = { showMenu = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("New Tab Group...", fontSize = 12.sp) },
                            onClick = {
                                showMenu = false
                                onCreateNewGroupWithTab()
                            }
                        )

                        if (tab.groupId != null) {
                            DropdownMenuItem(
                                text = { Text("Remove from Group", fontSize = 12.sp) },
                                onClick = {
                                    showMenu = false
                                    onMoveToGroup(null)
                                }
                            )
                        }

                        groups.filter { it.id != tab.groupId }.forEach { group ->
                            DropdownMenuItem(
                                text = {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Box(
                                            modifier = Modifier
                                                .size(8.dp)
                                                .clip(CircleShape)
                                                .background(parseHexColor(group.colorHex))
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Add to ${group.title}", fontSize = 12.sp)
                                    }
                                },
                                onClick = {
                                    showMenu = false
                                    onMoveToGroup(group.id)
                                }
                            )
                        }
                    }
                }

                IconButton(
                    onClick = onClose,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("close_tab_button_${tab.id}")
                ) {
                    Icon(Icons.Default.Close, contentDescription = "Close tab", tint = MangaTextSecondary, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

@Composable
fun CreateTabGroupDialog(
    onConfirm: (title: String, colorHex: String) -> Unit,
    onDismiss: () -> Unit
) {
    var title by remember { mutableStateOf("") }
    var selectedColor by remember { mutableStateOf(TAB_GROUP_COLORS[0]) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Create Tab Group", color = MangaTextPrimary, fontWeight = FontWeight.Bold, fontSize = 18.sp) },
        containerColor = MangaSurface,
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Group Name (e.g. Comics, Research)") },
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = MangaPrimary,
                        unfocusedBorderColor = MangaCardBorder,
                        focusedTextColor = MangaTextPrimary,
                        unfocusedTextColor = MangaTextPrimary
                    ),
                    singleLine = true
                )

                Text("Choose Group Color:", color = MangaTextSecondary, fontSize = 12.sp)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TAB_GROUP_COLORS.forEach { colorHex ->
                        val color = parseHexColor(colorHex)
                        val isSelected = selectedColor == colorHex

                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(color)
                                .border(
                                    width = if (isSelected) 2.5.dp else 0.dp,
                                    color = if (isSelected) Color.White else Color.Transparent,
                                    shape = CircleShape
                                )
                                .clickable { selectedColor = colorHex },
                            contentAlignment = Alignment.Center
                        ) {
                            if (isSelected) {
                                Icon(Icons.Default.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (title.isNotBlank()) {
                        onConfirm(title.trim(), selectedColor)
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = MangaPrimary)
            ) {
                Text("Create Group", color = Color.White)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = MangaTextSecondary)
            }
        }
    )
}
