package com.example.data.database

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface PasswordDao {
    @Query("SELECT * FROM saved_passwords ORDER BY domain ASC, username ASC")
    fun getAllPasswords(): Flow<List<SavedPassword>>

    @Query("SELECT * FROM saved_passwords WHERE domain LIKE '%' || :domainQuery || '%' ORDER BY lastUsedAt DESC")
    fun getPasswordsForDomain(domainQuery: String): Flow<List<SavedPassword>>

    @Query("SELECT * FROM saved_passwords WHERE domain = :domain OR domain LIKE '%' || :domain || '%' ORDER BY lastUsedAt DESC")
    suspend fun findCredentialsForDomain(domain: String): List<SavedPassword>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPassword(item: SavedPassword): Long

    @Update
    suspend fun updatePassword(item: SavedPassword)

    @Delete
    suspend fun deletePassword(item: SavedPassword)

    @Query("DELETE FROM saved_passwords WHERE id = :id")
    suspend fun deletePasswordById(id: Long)

    @Query("UPDATE saved_passwords SET lastUsedAt = :timestamp WHERE id = :id")
    suspend fun updateLastUsed(id: Long, timestamp: Long = System.currentTimeMillis())
}
