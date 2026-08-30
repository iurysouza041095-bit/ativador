package com.example.ativador_unitvfree

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.emoji2.text.EmojiCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ativador_unitvfree.data.AppConfig
import com.example.ativador_unitvfree.ui.MainViewModel
import com.example.ativador_unitvfree.ui.components.AtivadorScreen
import com.example.ativador_unitvfree.ui.components.CleanupConfirmDialog
import com.example.ativador_unitvfree.ui.components.ConfigSourceDialog
import com.example.ativador_unitvfree.ui.components.HelpDialog
import com.example.ativador_unitvfree.ui.components.InstallDialog
import com.example.ativador_unitvfree.ui.components.PermissionRequestUI
import com.example.ativador_unitvfree.ui.components.SuccessDialog
import com.example.ativador_unitvfree.ui.components.UpdateDialog
import com.example.ativador_unitvfree.ui.components.isNetworkAvailable
import com.example.ativador_unitvfree.ui.theme.Ativador_unitvfreeTheme
import com.example.ativador_unitvfree.data.ThemeDataStore
import kotlinx.coroutines.launch
import androidx.lifecycle.lifecycleScope
import java.io.File

class MainActivity : ComponentActivity() {
    private lateinit var themeDataStore: ThemeDataStore

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setupCrashLogger()
        themeDataStore = ThemeDataStore(this)
        EmojiCompat.init(this)

        setContent {
            val isSystemInDarkTheme = isSystemInDarkTheme()
            val isDarkTheme by themeDataStore.isDarkTheme.collectAsState(initial = isSystemInDarkTheme)
            val context = LocalContext.current

            Ativador_unitvfreeTheme(darkTheme = isDarkTheme ?: isSystemInDarkTheme) {
                val viewModel: MainViewModel = viewModel()
                val uiState by viewModel.uiState.collectAsState()

                // Ações
                val onThemeToggle: () -> Unit = {
                    lifecycleScope.launch {
                        themeDataStore.saveThemePreference(!(isDarkTheme ?: isSystemInDarkTheme))
                    }
                    Unit
                }

                val filePickerLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
                    viewModel.selectFile(uri)
                }

                val onSpecialAccess = {
                    val targetPackage = AppConfig.UNITV_PACKAGE
                    val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                            data = Uri.parse("package:$targetPackage")
                        }
                    } else {
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                            data = Uri.parse("package:$targetPackage")
                        }
                    }
                    try {
                        context.startActivity(intent)
                    } catch (e: Exception) {
                        Toast.makeText(context, "App não instalado ou erro ao abrir config.", Toast.LENGTH_SHORT).show()
                    }
                }

                // Verificação de atualização ao iniciar
                LaunchedEffect(Unit) {
                    if (isNetworkAvailable(context)) {
                        viewModel.checkForUpdates()
                    }
                }

                // Permissões
                val settingsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
                    viewModel.setHasPermission(hasStoragePermission(context))
                }
                val legacyPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
                    viewModel.setHasPermission(it)
                }

                LaunchedEffect(Unit) {
                    viewModel.setHasPermission(hasStoragePermission(context))
                }


                if (uiState.hasPermission) {
                    AtivadorScreen(
                        logMessages = uiState.logMessages,
                        isProcessing = uiState.isProcessing,
                        isDarkTheme = isDarkTheme ?: isSystemInDarkTheme,
                        onThemeToggle = onThemeToggle,
                        onInstallUnitvFree = { viewModel.showDialog(MainViewModel.DialogType.Install) },
                        onActivate = { viewModel.onActivateRequested() },
                        onSpecialAccess = { onSpecialAccess() },
                        onDeleteRequest = { viewModel.showDialog(MainViewModel.DialogType.Cleanup) },
                        onExit = { finishAffinity() },
                        onHelpClick = { viewModel.showDialog(MainViewModel.DialogType.Help) }
                    )
                } else {
                    PermissionRequestUI {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply { data = "package:${context.packageName}".toUri() }
                            settingsLauncher.launch(intent)
                        } else {
                            legacyPermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                        }
                    }
                }

                // Dialogs
                if (uiState.showUpdateDialog) {
                    uiState.updateInfo?.let { info ->
                        UpdateDialog(
                            updateInfo = info,
                            onDismiss = { viewModel.dismissAllDialogs() },
                            onUpdate = {
                                viewModel.dismissAllDialogs()
                                viewModel.installUnitv(info.apkUrl, "update.apk")
                            }
                        )
                    }
                }
                if (uiState.showSuccessDialog) {
                    SuccessDialog(onDismiss = { viewModel.dismissAllDialogs() })
                }
                if (uiState.showHelpDialog) {
                    HelpDialog(onDismiss = { viewModel.dismissAllDialogs() })
                }
                if (uiState.showInstallDialog) {
                    InstallDialog(
                        onDismiss = { viewModel.dismissAllDialogs() },
                        onInstallRequest = { versionName, url, fileName ->
                            viewModel.dismissAllDialogs()
                            viewModel.installUnitv(url, fileName)
                        }
                    )
                }
                if (uiState.showCleanupConfirmDialog) {
                    CleanupConfirmDialog(
                        onDismiss = { viewModel.dismissAllDialogs() },
                        onConfirm = {
                            viewModel.dismissAllDialogs()
                            viewModel.cleanup()
                        }
                    )
                }
                if (uiState.showConfigSourceDialog) {
                    ConfigSourceDialog(
                        onDismiss = { viewModel.dismissAllDialogs() },
                        onDownload = {
                            viewModel.dismissAllDialogs()
                            viewModel.downloadConfigAndActivate()
                        },
                        onSelect = {
                            viewModel.dismissAllDialogs()
                            filePickerLauncher.launch("*/*")
                        }
                    )
                }
            }
        }
    }

    private fun setupCrashLogger() {
        val defaultHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                val stack = Log.getStackTraceString(throwable)
                val file: File = getExternalFilesDir(null)?.let { File(it, "crash.log") } ?: return@runCatching
                val entry = "\n=== CRASH ${System.currentTimeMillis()} ===\n$stack\n"
                if (file.exists()) file.appendText(entry) else file.writeText(entry)
                Log.e("AtivadorCrash", "Crash capturado", throwable)
            }
            defaultHandler?.uncaughtException(thread, throwable)
        }
    }
}

private fun hasStoragePermission(context: Context): Boolean {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        Environment.isExternalStorageManager()
    } else {
        ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
    }
}
