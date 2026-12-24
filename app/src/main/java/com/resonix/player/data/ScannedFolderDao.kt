package com.resonix.player.data

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface ScannedFolderDao {

    @Query("SELECT * FROM scanned_folders ORDER BY displayName ASC")
    fun getAllFolders(): Flow<List<ScannedFolder>>

    /** The folders once, not as a stream — for the check that runs whenever the app comes forward. */
    @Query("SELECT * FROM scanned_folders ORDER BY displayName ASC")
    suspend fun getFoldersOnce(): List<ScannedFolder>

    @Upsert
    suspend fun upsert(folder: ScannedFolder)

    @Query("DELETE FROM scanned_folders WHERE rootUri = :rootUri")
    suspend fun delete(rootUri: String)
}
