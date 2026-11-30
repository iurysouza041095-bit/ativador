package com.example.ativador_unitvfree

import android.app.Application
import com.example.ativador_unitvfree.data.AppConfig
import com.onesignal.OneSignal
import com.onesignal.debug.LogLevel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class AtivadorApplication : Application() {
    override fun onCreate() {
        super.onCreate()

        // OneSignal: ativa logs verbosos em debug (remover em produção se quiser)
        OneSignal.Debug.logLevel = LogLevel.VERBOSE

        // Inicializa com o App ID do dashboard (Settings > Keys & IDs)
        OneSignal.initWithContext(this, AppConfig.ONESIGNAL_APP_ID)

        // Pedir permissão de notificação ao iniciar (Android 13+)
        CoroutineScope(Dispatchers.IO).launch {
            OneSignal.Notifications.requestPermission(false)
        }
    }
}