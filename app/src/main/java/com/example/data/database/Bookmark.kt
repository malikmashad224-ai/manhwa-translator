package com.example.data.database

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "bookmarks")
data class Bookmark(
    @PrimaryKey val id: String,
    val title: String,
    val url: String,
    val category: String = "General",   // "Manhwa", "Manga", "News", etc.
    val orderIndex: Int = 0,
    val createdAt: Long = System.currentTimeMillis()
)
