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

    /**
     * Padrão de URL dos APKs do uvFree no servidor original.
     * {ver} deve ser substituído pela versão (ex.: "5.9.0").
     */
    const val VERSIONS_BASE_URL = "http://dghw.yxmnklqbu.space/marketdatas/apk/uvFree/{ver}/uvFree_{ver}.apk"

    /**
     * Versão inicial de referência usada quando não há nenhuma versão conhecida gravada.
     */
    const val FALLBACK_VERSION = "5.9.0"

    // Limites da busca automática de versões (0.0.0 .. 20.20.20)
    const val MAX_MAJOR = 20
    const val MAX_MINOR = 20
    const val MAX_PATCH = 20

    /** Tempo entre as verificações de existência (evita rate-limit do servidor). */
    const val VERSION_PROBE_SLEEP_MS = 200L

    /**
     * Monta a URL de download de uma versão específica.
     */
    fun versionUrl(version: String): String =
        VERSIONS_BASE_URL.replace("{ver}", version)

    /**
     * App ID do OneSignal (Settings > Keys & IDs no dashboard).
     */
    const val ONESIGNAL_APP_ID = "a733b717-0843-4eb4-86a2-1ab49b88a384"

    val json: Json = Json { ignoreUnknownKeys = true; isLenient = true }

    // Versões do UNITV disponíveis para instalação
    data class UnitvVersion(
        val versionName: String,
        val url: String,
        val fileName: String,
        val isBase: Boolean = false,
        // Hash SHA-256 do APK para validação de integridade. Preencha para habilitar a verificação.
        val sha256: String? = null
    )

    val UNITV_VERSIONS: List<UnitvVersion> = listOf(
        // "Última Versão" é resolvida com a descoberta automática no servidor original
        UnitvVersion("Última Versão", "", "uvfree_ultima.apk", isBase = true),
        UnitvVersion("UniTV Free 5.4.1", "https://github.com/iurysouza041095-bit/versoes/releases/download/unitv/5.4.1.apk", "5.4.1.apk")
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
