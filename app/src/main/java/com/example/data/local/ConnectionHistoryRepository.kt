package com.example.data.local

import kotlinx.coroutines.flow.Flow

class ConnectionHistoryRepository(
    private val dao: ConnectionHistoryDao
) {
    val history: Flow<List<ConnectionHistoryEntity>> = dao.observeAll()

    suspend fun recordSession(entry: ConnectionHistoryEntity) {
        dao.insert(entry)
    }

    suspend fun deleteEntry(id: Long) {
        dao.deleteById(id)
    }

    suspend fun clearAll() {
        dao.clearAll()
    }
}
