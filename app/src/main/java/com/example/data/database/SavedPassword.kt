package com.example.data.database

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "saved_passwords")
data class SavedPassword(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val domain: String,
    val username: String,
    val password: String,
    val title: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val lastUsedAt: Long = System.currentTimeMillis()
)
