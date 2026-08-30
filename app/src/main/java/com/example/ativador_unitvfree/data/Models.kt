package com.example.ativador_unitvfree.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

@Serializable
data class UpdateInfo(
    val latestVersionCode: Int,
    val latestVersionName: JsonElement,
    val apkUrl: String,
    val changelog: String
)

@Serializable
data class ConfigIds(
    val arquivos: List<String> = emptyList()
)

sealed class UpdateResult {
    data class UpdateAvailable(val info: UpdateInfo) : UpdateResult()
    object NoUpdate : UpdateResult()
    data class Error(val message: String) : UpdateResult()
}
