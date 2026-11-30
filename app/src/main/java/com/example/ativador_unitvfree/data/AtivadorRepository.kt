package com.example.ativador_unitvfree.data

import android.content.ContentValues
import android.content.Context
import android.text.format.Formatter
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import io.ktor.client.call.body
import io.ktor.client.request.prepareGet
import io.ktor.client.request.get
import io.ktor.client.request.head
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.utils.io.readAvailable
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

private const val SHARED_FOLDER = "Ativador/Dados"

data class BackupEntry(
    val name: String,
    val path: String,
    val sizeLabel: String,
    val dateLabel: String
)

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

    /**
     * Baixa um APK em streaming (sem carregar tudo na memória), validando o SHA-256
     * enquanto grava o arquivo. Retorna a URI de instalação ou null em caso de falha.
     */
    suspend fun downloadApkStreaming(apkUrl: String, fileName: String, expectedSha256: String?, onLog: (String) -> Unit): Uri? {
        return withContext(Dispatchers.IO) {
            try {
                val statement = client.prepareGet(apkUrl)

                // Usa o nome do arquivo original quando o servidor fornece Content-Disposition
                val resolvedFileName = fileName
                val tempFile = File(context.cacheDir, "$resolvedFileName.tmp")
                tempFile.parentFile?.mkdirs()

                val digest = MessageDigest.getInstance("SHA-256")
                var totalBytes = 0L

                statement.execute { response ->
                    if (!response.status.isSuccess()) {
                        onLog("Erro no download (HTTP ${response.status.value}).")
                        return@execute
                    }
                    val channel = response.bodyAsChannel()
                    val output = FileOutputStream(tempFile)
                    val buffer = ByteArray(64 * 1024)
                    output.use {
                        while (true) {
                            val read = channel.readAvailable(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            digest.update(buffer, 0, read)
                            totalBytes += read
                            onLog("Baixando... ${formatBytes(totalBytes)}")
                        }
                    }
                }

                if (!tempFile.exists() || tempFile.length() == 0L) {
                    onLog("Erro: Download vazio.")
                    tempFile.delete()
                    return@withContext null
                }

                if (expectedSha256 != null) {
                    val actual = digest.digest().joinToString("") { "%02x".format(it) }
                    if (!actual.equals(expectedSha256, ignoreCase = true)) {
                        onLog("Erro: Checksum não confere. Download abortado.")
                        tempFile.delete()
                        return@withContext null
                    }
                }

                onLog("Download concluído (${formatBytes(totalBytes)}).")
                val uri = saveToDownloads(resolvedFileName, tempFile)
                tempFile.delete()
                uri
            } catch (e: Exception) {
                onLog("Erro: ${e.message}")
                null
            }
        }
    }

    /**
     * Baixa e instala um APK de uma versão, validando o checksum (quando informado).
     */
    suspend fun installApkViaStreaming(version: AppConfig.UnitvVersion, onLog: (String) -> Unit) {
        val url = if (version.isBase) {
            // "Última Versão": descobre a versão mais recente disponível no servidor.
            onLog("Buscando a versão mais recente no servidor...")
            val latest = discoverLatestVersion(onLog)
            onLog("Versão mais recente encontrada: $latest")
            AppConfig.versionUrl(latest)
        } else {
            version.url
        }

        cleanupOldDownloads()
        val uri = downloadApkStreaming(url, version.fileName, version.sha256, onLog)
        if (uri != null) {
            installFromUri(uri)
        }
    }

    private data class Version(val major: Int, val minor: Int, val patch: Int) {
        override fun toString() = "$major.$minor.$patch"
    }

    /**
     * Descobre a versão mais recente do APK disponível no servidor original,
     * escalando a partir da última versão conhecida (gravada em preferências,
     * ou do fallback). Não depende de cache externo.
     */
    private suspend fun discoverLatestVersion(onLog: (String) -> Unit): String {
        val prefs = context.getSharedPreferences("uvfree_versions", Context.MODE_PRIVATE)

        var seed: String? = prefs.getString("last_version", null)
            ?.takeIf { it.matches(Regex("""\d+\.\d+\.\d+""")) }
        if (seed == null) {
            seed = AppConfig.FALLBACK_VERSION
        }

        val base = parseVersion(seed) ?: parseVersion(AppConfig.FALLBACK_VERSION)!!
        var found = base

        // Sobe patches: 5.9.0 -> 5.9.1, 5.9.2, ...
        var p = found.patch + 1
        while (p <= AppConfig.MAX_PATCH) {
            if (versionExists(found.major, found.minor, p)) {
                found = Version(found.major, found.minor, p)
                p++
            } else {
                break
            }
        }

        // Sobe minors: 5.10.0, 5.10.1, ...
        var minor = found.minor + 1
        while (minor <= AppConfig.MAX_MINOR) {
            var advanced = false
            var pp = 0
            while (pp <= AppConfig.MAX_PATCH) {
                if (versionExists(found.major, minor, pp)) {
                    found = Version(found.major, minor, pp)
                    advanced = true
                    pp++
                } else {
                    break
                }
            }
            if (!advanced) break
            minor = found.minor + 1
        }

        // Sobe majors: 6.0.0, 6.0.1, ...
        var major = found.major + 1
        while (major <= AppConfig.MAX_MAJOR) {
            var advanced = false
            var mm = 0
            while (mm <= AppConfig.MAX_MINOR) {
                var gotPatch = false
                var pp2 = 0
                while (pp2 <= AppConfig.MAX_PATCH) {
                    if (versionExists(major, mm, pp2)) {
                        found = Version(major, mm, pp2)
                        gotPatch = true
                        advanced = true
                        pp2++
                    } else {
                        break
                    }
                }
                if (!gotPatch) break
                mm = found.minor + 1
            }
            if (!advanced) break
            major = found.major + 1
        }

        val result = found.toString()
        if (result != seed) {
            prefs.edit().putString("last_version", result).apply()
            onLog("Nova versão detectada no servidor: $result")
        }
        return result
    }

    /**
     * Verifica se um APK de determinada versão existe no servidor.
     */
    private suspend fun versionExists(major: Int, minor: Int, patch: Int): Boolean {
        val url = AppConfig.versionUrl("$major.$minor.$patch")
        for (attempt in 0 until 2) {
            try {
                val response = client.head(url)
                if (response.status.isSuccess()) return true
                if (response.status.value == 404) return false
            } catch (_: Exception) {
                // tenta de novo (rede instável)
            }
            delay(AppConfig.VERSION_PROBE_SLEEP_MS)
        }
        return false
    }

    private fun parseVersion(version: String): Version? {
        val parts = version.split(".").mapNotNull { it.toIntOrNull() }.filter { it >= 0 }
        if (parts.size != 3) return null
        return Version(parts[0], parts[1], parts[2])
    }

    /**
     * Abre a tela de instalação para uma URI de APK já baixado.
     */
    fun installFromUri(uri: Uri) {
        try {
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(installIntent)
        } catch (e: Exception) {
            // Falha ao abrir a tela de instalação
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
                deleteApkFromDownloads("uvfree_ultima.apk", onLog)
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
            (listOf(
                File(rootDir, ".config"),
                File(rootDir, "Android/.config"),
                File(rootDir, ".properties")
            ) + wavSources.map { File(rootDir, it) }).forEach {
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

    /**
     * Copia o .config ativo para Ativador/Dados/<pin>.config.
     */
    suspend fun extractConfigToPinFolder(pinName: String, onLog: (String) -> Unit): Boolean {
        return withContext(Dispatchers.IO) {
            try {
                val rootDir = Environment.getExternalStorageDirectory()
                val source = listOf(File(rootDir, ".config"), File(rootDir, "Android/.config"))
                    .firstOrNull { it.exists() && it.isFile }

                if (source == null) {
                    onLog("⚠️ Nenhum .config ativo encontrado para extrair.")
                    return@withContext false
                }

                val cleanName = pinName.trim()
                    .replace(Regex("""[/\\:*?"<>|]"""), "_")
                    .removeSuffix(".config")
                if (cleanName.isBlank()) {
                    onLog("Erro: informe o número do PIN.")
                    return@withContext false
                }

                val targetDir = File(rootDir, SHARED_FOLDER)
                if (!targetDir.exists() && !targetDir.mkdirs()) {
                    onLog("Erro: não foi possível criar a pasta $SHARED_FOLDER.")
                    return@withContext false
                }

                val target = File(targetDir, "$cleanName.config")
                if (target.exists()) {
                    onLog("Erro: já existe um arquivo com esse nome em $SHARED_FOLDER.")
                    return@withContext false
                }

                source.inputStream().use { input ->
                    FileOutputStream(target).use { output -> input.copyTo(output) }
                }
                onLog("✅ Config salvo: ${target.path}")
                true
            } catch (e: Exception) {
                onLog("Erro ao extrair config: ${e.message}")
                false
            }
        }
    }

    /** Nome canônico do arquivo dentro do ZIP e no destino da restauração. */
    private val wavEntry = "Alarms/system_uf/google.wav"

    /** Locais onde o arquivo pode existir no armazenamento compartilhado. */
    private val wavSources = listOf(
        wavEntry,
        "Alarms/Alarms/system_uf/google.wav"
    )

    private val backupsDir: File
        get() = File(Environment.getExternalStorageDirectory(), SHARED_FOLDER)

    /**
     * Lista os backups .zip disponíveis, do mais recente para o mais antigo.
     */
    fun listBackups(): List<BackupEntry> {
        val dir = backupsDir
        if (!dir.isDirectory) return emptyList()
        val dateFormat = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault())
        return dir.listFiles { file -> file.isFile && file.name.endsWith(".zip", ignoreCase = true) }
            .orEmpty()
            .sortedByDescending { it.lastModified() }
            .map { file ->
                BackupEntry(
                    name = file.name,
                    path = file.path,
                    sizeLabel = Formatter.formatFileSize(context, file.length()),
                    dateLabel = dateFormat.format(Date(file.lastModified()))
                )
            }
    }

    /**
     * Cria backup_yyyyMMdd_HHmmss.zip com configs ativos e PINs salvos.
     */
    suspend fun createBackup(onLog: (String) -> Unit): Boolean {
        return withContext(Dispatchers.IO) {
            try {
                val rootDir = Environment.getExternalStorageDirectory()
                val dir = backupsDir
                if (!dir.isDirectory && !dir.mkdirs()) {
                    onLog("Erro: não foi possível criar a pasta ${dir.path}.")
                    return@withContext false
                }

                val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
                var target = File(dir, "backup_$stamp.zip")
                var counter = 1
                while (target.exists()) {
                    target = File(dir, "backup_${stamp}_$counter.zip")
                    counter++
                }

                val sources = LinkedHashMap<String, File>()
                fun addSource(relativePath: String) {
                    val file = File(rootDir, relativePath)
                    if (file.isFile) {
                        sources[relativePath] = file
                    } else {
                        onLog("⚠️ Ausente: $relativePath")
                    }
                }

                addSource(".config")
                addSource("Android/.config")
                addSource(".properties")
                wavSources.firstOrNull { File(rootDir, it).isFile }?.let { source ->
                    sources[wavEntry] = File(rootDir, source)
                } ?: onLog("⚠️ Ausente: $wavEntry")

                if (sources.isEmpty()) {
                    onLog("⚠️ Nenhum arquivo para incluir no backup.")
                    return@withContext false
                }

                ZipOutputStream(target.outputStream().buffered()).use { zip ->
                    sources.forEach { (relativePath, source) ->
                        zip.putNextEntry(ZipEntry(relativePath))
                        source.inputStream().use { it.copyTo(zip) }
                        zip.closeEntry()
                        onLog("Copiando: $relativePath")
                    }
                }

                onLog("✅ Backup salvo: ${target.path} (${Formatter.formatFileSize(context, target.length())})")
                true
            } catch (e: Exception) {
                onLog("Erro ao criar backup: ${e.message}")
                false
            }
        }
    }

    /**
     * Restaura um backup. Os arquivos são primeiro lidos para o cache; se o ZIP
     * estiver corrompido, nada é sobrescrito.
     */
    suspend fun restoreBackup(backup: BackupEntry, onLog: (String) -> Unit): Boolean {
        return withContext(Dispatchers.IO) {
            val stagingDir = File(context.cacheDir, "restore_${System.currentTimeMillis()}_${(0..999999).random()}")
            try {
                val zipFile = ZipFile(backup.path)
                val staged = LinkedHashMap<String, File>()
                var skipped = 0
                try {
                    zipFile.entries().toList().forEach { entry ->
                        if (entry.isDirectory || !isRestorableEntry(entry.name)) {
                            if (!entry.isDirectory) skipped++
                            return@forEach
                        }
                        if (!stagingDir.isDirectory && !stagingDir.mkdirs()) {
                            onLog("Erro: não foi possível preparar a restauração.")
                            return@withContext false
                        }
                        val temp = File(stagingDir, "${staged.size}.tmp")
                        zipFile.getInputStream(entry).use { input ->
                            temp.outputStream().buffered().use { output -> input.copyTo(output) }
                        }
                        val relativePath = if (entry.name in wavSources) wavEntry else entry.name
                        staged[relativePath] = temp
                    }
                } finally {
                    zipFile.close()
                }

                if (staged.isEmpty()) {
                    onLog("⚠️ Nenhum arquivo restaurável em ${backup.name}.")
                    return@withContext false
                }

                val rootDir = Environment.getExternalStorageDirectory()
                staged.forEach { (relativePath, temp) ->
                    val destination = File(rootDir, relativePath)
                    destination.parentFile?.mkdirs()
                    temp.inputStream().use { input ->
                        FileOutputStream(destination).use { output -> input.copyTo(output) }
                    }
                    onLog("Restaurando: $relativePath")
                }
                if (skipped > 0) onLog("⚠️ $skipped entrada(s) ignorada(s) por segurança.")
                onLog("✅ Restauração concluída: ${backup.name}")
                true
            } catch (e: Exception) {
                onLog("Erro ao restaurar backup: ${e.message}")
                false
            } finally {
                stagingDir.deleteRecursively()
            }
        }
    }

    private fun isRestorableEntry(name: String): Boolean {
        return name in setOf(".config", "Android/.config", ".properties", wavEntry) || name in wavSources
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

    private suspend fun saveToDownloads(fileName: String, source: File): Uri? {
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
                    resolver.openOutputStream(uri)?.use { output ->
                        source.inputStream().use { it.copyTo(output) }
                    }
                    uri
                } else null
            } else {
                val downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                val outputFile = File(downloadsDir, fileName)
                source.inputStream().use { input -> FileOutputStream(outputFile).use { output -> input.copyTo(output) } }
                FileProvider.getUriForFile(context, "${context.packageName}.provider", outputFile)
            }
        }
    }

    private fun formatBytes(bytes: Long): String {
        return when {
            bytes >= 1024L * 1024 * 1024 -> "%.2f GB".format(bytes / (1024.0 * 1024 * 1024))
            bytes >= 1024L * 1024 -> "%.2f MB".format(bytes / (1024.0 * 1024))
            bytes >= 1024L -> "%.1f KB".format(bytes / 1024.0)
            else -> "$bytes B"
        }
    }

    private fun deleteApkFromDownloads(fileName: String, onLog: (String) -> Unit) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val resolver = context.contentResolver
                val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL)
                val selection = "${MediaStore.MediaColumns.DISPLAY_NAME} = ?"
                val deleted = resolver.delete(collection, selection, arrayOf(fileName))
                if (deleted > 0) onLog("Arquivo removido da pasta Downloads: $fileName")
            } else {
                val downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                val file = File(downloadsDir, fileName)
                if (file.exists() && file.delete()) onLog("Arquivo removido da pasta Downloads: $fileName")
            }
        } catch (_: Exception) {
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
}