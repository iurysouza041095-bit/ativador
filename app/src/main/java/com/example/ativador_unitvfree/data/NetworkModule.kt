package com.example.ativador_unitvfree.data

import io.ktor.client.HttpClient
import io.ktor.client.engine.android.Android
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.json.Json

/**
 * Configurações centralizadas do aplicativo.
 * As URLs ficam aqui para facilitar a manutenção.
 */
object AppConfig {
    const val UPDATE_JSON_URL = "https://raw.githubusercontent.com/iurysouza041095-bit/ativador/main/update.json"
    const val CONFIGS_JSON_URL = "https://raw.githubusercontent.com/iurysouza041095-bit/sorteio/main/ids.json"

    val json: Json = Json { ignoreUnknownKeys = true; isLenient = true }

    // Versões do UNITV disponíveis para instalação
    data class UnitvVersion(val versionName: String, val url: String, val fileName: String, val isBase: Boolean = false)

    val UNITV_VERSIONS: List<UnitvVersion> = listOf(
        UnitvVersion("UNITVFREE 4.21.0", "https://github.com/iurysouza041095-bit/versoes/releases/download/unitv/4.21.0.apk", "4.21.0.apk", isBase = true),
        UnitvVersion("UNITVFREE 5.1.0", "https://github.com/iurysouza041095-bit/versoes/releases/download/unitv/5.1.0.apk", "5.1.0.apk", isBase = true),
        UnitvVersion("UNITVFREE 5.3.1", "https://github.com/iurysouza041095-bit/versoes/releases/download/unitv/5.3.1.apk", "5.3.1.apk"),
        UnitvVersion("UNITVFREE 5.4.0", "https://github.com/iurysouza041095-bit/versoes/releases/download/unitv/5.4.0.apk", "5.4.0.apk"),
        UnitvVersion("UNITVFREE 5.4.1", "https://github.com/iurysouza041095-bit/versoes/releases/download/unitv/5.4.1.apk", "5.4.1.apk")
    )

    const val UNITV_PACKAGE = "com.integration.unitvsiptv"
}

/**
 * Provedor de HttpClient singleton para evitar criação repetida.
 */
object NetworkClient {
    @Volatile
    private var instance: HttpClient? = null

    val client: HttpClient
        get() = instance ?: synchronized(this) {
            instance ?: createClient().also { instance = it }
        }

    private fun createClient(): HttpClient = HttpClient(Android) {
        install(ContentNegotiation) {
            json(AppConfig.json)
        }
        install(HttpTimeout) {
            connectTimeoutMillis = 15_000
            socketTimeoutMillis = 30_000
        }
        followRedirects = true
    }
}
