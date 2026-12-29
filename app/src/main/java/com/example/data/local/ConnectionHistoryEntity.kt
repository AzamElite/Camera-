package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "connection_history")
data class ConnectionHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val role: String,
    val peerName: String,
    val transportMode: String,
    val pairingCodeMasked: String,
    val endpointSummary: String,
    val statusOutcome: String,
    val durationSeconds: Long,
    val avgBitrateKbps: Int,
    val avgLatencyMs: Int,
    val timestampMs: Long = System.currentTimeMillis()
)
