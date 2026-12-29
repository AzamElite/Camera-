package com.example.di

import android.content.Context
import androidx.room.Room
import com.example.data.local.AppDatabase
import com.example.data.local.ConnectionHistoryRepository
import com.example.data.settings.SettingsRepository
import com.example.service.StreamController
import com.example.signaling.LocalNsdHelper
import com.example.webrtc.WebRtcEngine

class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val database: AppDatabase by lazy {
        Room.databaseBuilder(
            appContext,
            AppDatabase::class.java,
            "elite_camera.db"
        ).build()
    }

    val historyRepository: ConnectionHistoryRepository by lazy {
        ConnectionHistoryRepository(database.connectionHistoryDao())
    }

    val settingsRepository: SettingsRepository by lazy {
        SettingsRepository(appContext)
    }

    val nsdHelper: LocalNsdHelper by lazy {
        LocalNsdHelper(appContext)
    }

    val webRtcEngine: WebRtcEngine by lazy {
        WebRtcEngine(appContext)
    }

    val streamController: StreamController by lazy {
        StreamController(
            context = appContext,
            settingsRepository = settingsRepository,
            historyRepository = historyRepository,
            nsdHelper = nsdHelper,
            webRtcEngine = webRtcEngine
        )
    }
}
