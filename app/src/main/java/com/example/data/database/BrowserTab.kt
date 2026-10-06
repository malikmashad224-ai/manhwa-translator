package com.example.data.database

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "browser_tabs")
data class BrowserTab(
    @PrimaryKey
    val id: String,
    val title: String,
    val url: String,
    val groupId: String? = null,
    val lastAccessed: Long = System.currentTimeMillis(),
    val orderIndex: Int = 0
)
