package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ConnectionHistoryDao {
    @Query("SELECT * FROM connection_history ORDER BY timestampMs DESC")
    fun observeAll(): Flow<List<ConnectionHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entry: ConnectionHistoryEntity)

    @Query("DELETE FROM connection_history WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM connection_history")
    suspend fun clearAll()
}
