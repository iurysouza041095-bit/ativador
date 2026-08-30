package com.example.ativador_unitvfree.data

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

/**
 * Repositório central que concentra toda a lógica de rede, download, ativação e limpeza.
 */
class AtivadorRepository(private val context: Context) {

    private val client = NetworkClient.client

    /**
     * Verifica se há atualização disponível comparando o versionCode.
     */
    suspend fun checkForUpdates(): UpdateResult {
        return try {
            val response = client.get(AppConfig.UPDATE_JSON_URL)
            if (!response.status.isSuccess()) {
                return UpdateResult.Error("Servidor indisponível (HTTP ${response.status.value})")
            }
            val updateInfo: UpdateInfo = AppConfig.json.decodeFromString(response.bodyAsText())
            if (updateInfo.latestVersionCode > getAppVersionCode()) {
                UpdateResult.UpdateAvailable(updateInfo)
            } else {
                UpdateResult.NoUpdate
            }
        } catch (e: Exception) {
            UpdateResult.Error(e.message ?: "Erro")
        }
    }

    /**
     * Baixa um arquivo .config sorteado aleatoriamente do Google Drive.
     */
    suspend fun downloadRandomConfig(onLog: (String) -> Unit): Uri? {
        return try {
            val responseText = client.get(AppConfig.CONFIGS_JSON_URL).bodyAsText()
            val idList: List<String> = try {
                AppConfig.json.decodeFromString<ConfigIds>(responseText).arquivos
            } catch (e: Exception) {
                AppConfig.json.decodeFromString<List<String>>(responseText)
            }

            if (idList.isEmpty()) {
                onLog("Erro: Nenhuma configuração encontrada.")
                return null
            }

            val sorteadoId = idList.random()
            val driveUrl = "https://drive.google.com/uc?export=download&id=$sorteadoId"

            var response = client.get(driveUrl)

            // Bypass do aviso de segurança do Drive
            if (response.contentType()?.match(ContentType.Text.Html) == true) {
                val bodyText = response.bodyAsText()
                val confirmToken = """confirm=([^&"]+)""".toRegex().find(bodyText)?.groupValues?.get(1)
                if (confirmToken != null) {
                    response = client.get("$driveUrl&confirm=$confirmToken")
                }
            }

            if (!response.status.isSuccess()) {
                onLog("Erro no download.")
                return null
            }

            var fileName = response.headers[HttpHeaders.ContentDisposition]?.let { disposition ->
                val filenameRegex = """filename\*?=['"]?(?:UTF-8'')?([^'";]+)['"]?""".toRegex(RegexOption.IGNORE_CASE)
                filenameRegex.find(disposition)?.groupValues?.get(1)?.let { Uri.decode(it) }
            }

            if (fileName.isNullOrBlank()) {
                fileName = "config_${sorteadoId.take(5)}.config"
            }

            val bytes = response.body<ByteArray>()
            val fileUri = saveConfigToInternalStorage(fileName, bytes)

            if (fileUri != null) {
                onLog("Arquivo identificado: $fileName")
            }
            fileUri
        } catch (e: Exception) {
            onLog("Erro: ${e.message}")
            null
        }
    }

    /**
     * Baixa e instala um APK, validando seu checksum SHA-256 antes de instalar.
     */
    suspend fun downloadAndInstall(apkUrl: String, fileName: String, expectedSha256: String? = null, onLog: (String) -> Unit) {
        cleanupOldDownloads()
        onLog("Iniciando Download...")
        try {
            val response = client.get(apkUrl)
            val bytes = response.body<ByteArray>()

            if (expectedSha256 != null && !verifySha256(bytes, expectedSha256)) {
                onLog("Erro: Checksum do arquivo não confere. Download abortado.")
                return
            }

            val installUri = saveToDownloads(fileName, bytes)
            if (installUri != null) {
                val installIntent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(installUri, "application/vnd.android.package-archive")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(installIntent)
            }
        } catch (e: Exception) {
            onLog("Erro: ${e.message}")
        }
    }

    /**
     * Ativa a configuração copiando o .config para as pastas do sistema.
     */
    suspend fun ativarConfig(fileUri: Uri?, onLog: (String) -> Unit): Boolean {
        if (fileUri == null) {
            onLog("⚠️ Nenhum arquivo selecionado. Processo cancelado.")
            return false
        }
        if (!apagarTudo(onLog)) return false
        return withContext(Dispatchers.IO) {
            try {
                val rootDir = Environment.getExternalStorageDirectory()
                listOf(File(rootDir, "Android/.config"), File(rootDir, ".config")).forEach { destFile ->
                    onLog("Copiando .config para ${destFile.path}")
                    destFile.parentFile?.mkdirs()
                    context.contentResolver.openInputStream(fileUri)?.use { input ->
                        FileOutputStream(destFile).use { output -> input.copyTo(output) }
                    }
                }
                onLog("✅ Ativação concluída!")
                try { context.contentResolver.delete(fileUri, null, null) } catch (_: Exception) {}
                true
            } catch (e: Exception) {
                onLog("Erro na ativação: ${e.message}")
                false
            }
        }
    }

    /**
     * Limpa todas as configurações e arquivos temporários.
     */
    suspend fun apagarTudo(onLog: (String) -> Unit): Boolean {
        return try {
            val rootDir = Environment.getExternalStorageDirectory()
            listOf(
                File(rootDir, ".config"),
                File(rootDir, "Android/.config"),
                File(rootDir, ".properties"),
                File(rootDir, "Alarms/system_uf/google.wav")
            ).forEach {
                if (it.exists()) {
                    onLog("Excluindo: ${it.name}")
                    if (it.isDirectory) it.deleteRecursively() else it.delete()
                }
            }
            onLog("✅ Limpeza concluída!")
            true
        } catch (e: Exception) {
            onLog("Erro: ${e.message}")
            false
        }
    }

    private suspend fun saveConfigToInternalStorage(fileName: String, data: ByteArray): Uri? {
        return withContext(Dispatchers.IO) {
            try {
                val internalDir = context.filesDir
                val outputFile = File(internalDir, fileName)
                FileOutputStream(outputFile).use { output -> output.write(data) }
                FileProvider.getUriForFile(context, "${context.packageName}.provider", outputFile)
            } catch (e: Exception) {
                null
            }
        }
    }

    private suspend fun saveToDownloads(fileName: String, data: ByteArray): Uri? {
        return withContext(Dispatchers.IO) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val resolver = context.contentResolver
                val contentValues = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                    put(MediaStore.MediaColumns.MIME_TYPE, "application/vnd.android.package-archive")
                    put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                }
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, contentValues)
                if (uri != null) {
                    resolver.openOutputStream(uri)?.use { output -> output.write(data) }
                    uri
                } else null
            } else {
                val downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                val outputFile = File(downloadsDir, fileName)
                FileOutputStream(outputFile).use { output -> output.write(data) }
                FileProvider.getUriForFile(context, "${context.packageName}.provider", outputFile)
            }
        }
    }

    private fun cleanupOldDownloads() {
        val oldFiles = listOf("4.21.0.apk", "5.1.0.apk", "5.3.1.apk", "5.4.0.apk", "5.4.1.apk", "update.apk")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL)
            val selection = "${MediaStore.MediaColumns.DISPLAY_NAME} IN (${"?, ".repeat(oldFiles.size).trimEnd(',', ' ')})"
            try { resolver.delete(collection, selection, oldFiles.toTypedArray()) } catch (_: Exception) {}
        } else {
            val downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            oldFiles.forEach { File(downloadsDir, it).apply { if (exists()) delete() } }
        }
    }

    private fun getAppVersionCode(): Int {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(context.packageName, android.content.pm.PackageManager.PackageInfoFlags.of(0L)).longVersionCode.toInt()
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(context.packageName, 0).versionCode
            }
        } catch (_: Exception) {
            -1
        }
    }

    private fun verifySha256(data: ByteArray, expectedSha256: String): Boolean {
        return try {
            val digest = MessageDigest.getInstance("SHA-256").digest(data)
            val hex = digest.joinToString("") { "%02x".format(it) }
            hex.equals(expectedSha256, ignoreCase = true)
        } catch (_: Exception) {
            false
        }
    }
}
