package com.example.data.database

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "saved_words")
data class SavedWord(
    @PrimaryKey(autoGenerate = true)
    val id: Int = 0,
    val sourceText: String,
    val translation: String,
    val definition: String? = null,
    val sourceLang: String = "ko",
    val targetLang: String = "en",
    val dateAdded: Long = System.currentTimeMillis(),
    val nextReviewDate: Long = System.currentTimeMillis(),
    val easeFactor: Float = 2.5f,
    val reviewCount: Int = 0
)
