package com.example.ativador_unitvfree.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.ativador_unitvfree.R
import com.example.ativador_unitvfree.data.AppConfig
import com.example.ativador_unitvfree.data.AtivadorRepository
import com.example.ativador_unitvfree.data.BackupEntry
import com.example.ativador_unitvfree.data.UpdateInfo
import com.example.ativador_unitvfree.data.UpdateResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class MainUiState(
    val selectedFileUri: Uri? = null,
    val logMessages: List<String> = emptyList(),
    val hasPermission: Boolean = false,
    val isProcessing: Boolean = false,
    // Dialogs
    val showSuccessDialog: Boolean = false,
    val showHelpDialog: Boolean = false,
    val showInstallDialog: Boolean = false,
    val showCleanupConfirmDialog: Boolean = false,
    val showConfigSourceDialog: Boolean = false,
    val showRenameDialog: Boolean = false,
    val showBackupMenuDialog: Boolean = false,
    val showRestoreDialog: Boolean = false,
    val backups: List<BackupEntry> = emptyList(),
    // Update
    val updateInfo: UpdateInfo? = null,
    val showUpdateDialog: Boolean = false
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = AtivadorRepository(application)

    private val _uiState = MutableStateFlow(MainUiState())
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    private fun addLog(message: String) {
        _uiState.value = _uiState.value.copy(logMessages = _uiState.value.logMessages + message)
    }

    private fun runTask(block: suspend (onLog: (String) -> Unit) -> Unit) {
        if (_uiState.value.isProcessing) return
        viewModelScope.launch(Dispatchers.IO) {
            _uiState.value = _uiState.value.copy(isProcessing = true, logMessages = emptyList())
            addLog("--- INICIANDO PROCESSO ---")
            block { message -> addLog(message) }
            addLog("--- PROCESSO FINALIZADO ---")
            _uiState.value = _uiState.value.copy(isProcessing = false)
        }
    }

    fun setHasPermission(hasPermission: Boolean) {
        _uiState.value = _uiState.value.copy(hasPermission = hasPermission)
    }

    fun selectFile(uri: Uri?) {
        if (uri != null) {
            _uiState.value = _uiState.value.copy(selectedFileUri = uri)
            addLog("Arquivo selecionado: ${uri.path ?: "N/A"}")
            activate()
        }
    }

    fun checkForUpdates() {
        viewModelScope.launch {
            runCatching { repository.checkForUpdates() }
                .onSuccess { result ->
                    when (result) {
                        is UpdateResult.UpdateAvailable -> {
                            _uiState.value = _uiState.value.copy(updateInfo = result.info, showUpdateDialog = true)
                        }
                        UpdateResult.NoUpdate -> addLog("Aplicativo na versão mais recente.")
                        is UpdateResult.Error -> {
                            addLog("⚠️ Não foi possível verificar atualizações (${result.message}).")
                        }
                    }
                }
                .onFailure { addLog("Erro ao verificar atualizações.") }
        }
    }

    fun onActivateRequested() {
        if (_uiState.value.selectedFileUri != null) {
            activate()
        } else {
            showDialog(DialogType.ConfigSource)
        }
    }

    fun downloadConfigAndActivate() {
        runTask { onLog ->
            repository.downloadRandomConfig(onLog)?.let { uri ->
                _uiState.value = _uiState.value.copy(selectedFileUri = uri)
                val success = repository.ativarConfig(uri, onLog)
                if (success) {
                    _uiState.value = _uiState.value.copy(selectedFileUri = null)
                    withContext(Dispatchers.Main) {
                        android.widget.Toast.makeText(
                            getApplication(),
                            getApplication<Application>().getString(R.string.download_complete),
                            android.widget.Toast.LENGTH_SHORT
                        ).show()
                        _uiState.value = _uiState.value.copy(showSuccessDialog = true)
                    }
                }
            }
        }
    }

    fun activate() {
        runTask { onLog ->
            val success = repository.ativarConfig(_uiState.value.selectedFileUri, onLog)
            if (success) {
                _uiState.value = _uiState.value.copy(selectedFileUri = null)
                withContext(Dispatchers.Main) {
                    _uiState.value = _uiState.value.copy(showSuccessDialog = true)
                }
            }
        }
    }

    fun cleanup() {
        runTask { onLog -> repository.apagarTudo(onLog) }
    }

    /**
     * Abre imediatamente a caixa para o usuário digitar o número do PIN.
     */
    fun onExtractConfigRequested() {
        showDialog(DialogType.Rename)
    }

    /**
     * Copia o .config ativo para Ativador/Dados/<pin>.config com o nome escolhido.
     */
    fun extractConfig(pinName: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val success = repository.extractConfigToPinFolder(pinName) { message -> addLog(message) }
            withContext(Dispatchers.Main) {
                _uiState.value = _uiState.value.copy(showRenameDialog = false)
            }
            if (success) {
                addLog("✅ Config salvo na pasta Ativador/Dados.")
            }
        }
    }

    /**
     * Abre o menu único de BACKUP com as opções FAZER BACKUP e RESTAURAR.
     */
    fun onBackupRequested() {
        showDialog(DialogType.BackupMenu)
    }

    fun createBackup() {
        runTask { onLog -> repository.createBackup(onLog) }
    }

    fun onRestoreRequested() {
        _uiState.value = _uiState.value.copy(showBackupMenuDialog = false)
        viewModelScope.launch(Dispatchers.IO) {
            val backups = repository.listBackups()
            withContext(Dispatchers.Main) {
                if (backups.isEmpty()) {
                    addLog("⚠️ Nenhum backup encontrado em Ativador/Dados.")
                }
                _uiState.value = _uiState.value.copy(
                    backups = backups,
                    showRestoreDialog = backups.isNotEmpty()
                )
            }
        }
    }

    fun restoreBackup(backup: BackupEntry) {
        runTask { onLog -> repository.restoreBackup(backup, onLog) }
    }

    fun installUnitv(version: AppConfig.UnitvVersion) {
        runTask { onLog ->
            repository.installApkViaStreaming(version, onLog)
        }
    }

    fun installUpdate(url: String) {
        runTask { onLog ->
            repository.downloadApkStreaming(url, "update.apk", null, onLog)?.let { uri ->
                repository.installFromUri(uri)
            }
        }
    }

    // Getters para os botões
    fun dismissAllDialogs() {
        _uiState.value = _uiState.value.copy(
            showSuccessDialog = false,
            showHelpDialog = false,
            showInstallDialog = false,
            showCleanupConfirmDialog = false,
            showConfigSourceDialog = false,
            showRenameDialog = false,
            showBackupMenuDialog = false,
            showRestoreDialog = false,
            showUpdateDialog = false
        )
    }

    fun showDialog(dialog: DialogType) {
        _uiState.value = when (dialog) {
            DialogType.Success -> _uiState.value.copy(showSuccessDialog = true)
            DialogType.Help -> _uiState.value.copy(showHelpDialog = true)
            DialogType.Install -> _uiState.value.copy(showInstallDialog = true)
            DialogType.Cleanup -> _uiState.value.copy(showCleanupConfirmDialog = true)
            DialogType.ConfigSource -> _uiState.value.copy(showConfigSourceDialog = true)
            DialogType.Rename -> _uiState.value.copy(showRenameDialog = true)
            DialogType.BackupMenu -> _uiState.value.copy(showBackupMenuDialog = true)
        }
    }

    enum class DialogType { Success, Help, Install, Cleanup, ConfigSource, Rename, BackupMenu }
}
