package com.example.data.database

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface BrowserDao {
    // Tabs
    @Query("SELECT * FROM browser_tabs ORDER BY orderIndex ASC, lastAccessed DESC")
    fun getAllTabs(): Flow<List<BrowserTab>>

    @Query("SELECT * FROM browser_tabs WHERE id = :id LIMIT 1")
    suspend fun getTabById(id: String): BrowserTab?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTab(tab: BrowserTab)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTabs(tabs: List<BrowserTab>)

    @Update
    suspend fun updateTab(tab: BrowserTab)

    @Delete
    suspend fun deleteTab(tab: BrowserTab)

    @Query("DELETE FROM browser_tabs WHERE id = :id")
    suspend fun deleteTabById(id: String)

    @Query("DELETE FROM browser_tabs")
    suspend fun clearAllTabs()

    @Query("UPDATE browser_tabs SET groupId = :groupId WHERE id = :tabId")
    suspend fun setTabGroup(tabId: String, groupId: String?)

    // Groups
    @Query("SELECT * FROM tab_groups ORDER BY createdAt ASC")
    fun getAllGroups(): Flow<List<TabGroup>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertGroup(group: TabGroup)

    @Update
    suspend fun updateGroup(group: TabGroup)

    @Delete
    suspend fun deleteGroup(group: TabGroup)

    @Query("DELETE FROM tab_groups WHERE id = :groupId")
    suspend fun deleteGroupById(groupId: String)

    @Query("UPDATE browser_tabs SET groupId = null WHERE groupId = :groupId")
    suspend fun removeTabsFromGroup(groupId: String)
}
