package com.example.data.database

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "tab_groups")
data class TabGroup(
    @PrimaryKey
    val id: String,
    val title: String,
    val colorHex: String = "#3B82F6",
    val isCollapsed: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)
