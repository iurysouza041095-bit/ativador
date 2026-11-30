package com.example.ativador_unitvfree.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ExitToApp
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.content.Context
import android.content.ClipData
import android.content.res.Configuration
import android.graphics.Typeface
import android.widget.Toast
import com.example.ativador_unitvfree.R
import com.example.ativador_unitvfree.ui.theme.AccentGreen
import com.example.ativador_unitvfree.ui.theme.AccentRed
import com.example.ativador_unitvfree.ui.theme.DarkBackground
import com.example.ativador_unitvfree.ui.theme.DarkSurface
import com.example.ativador_unitvfree.ui.theme.DarkSurfaceVariant
import com.example.ativador_unitvfree.ui.theme.PrimaryBlue
import com.example.ativador_unitvfree.ui.theme.PrimaryTeal
import com.example.ativador_unitvfree.ui.theme.TextMuted
import com.example.ativador_unitvfree.ui.theme.TextPrimary
import com.example.ativador_unitvfree.ui.theme.TextSecondary
import kotlinx.coroutines.launch

@Composable
fun Modifier.focusableScale(): Modifier {
    var isFocused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (isFocused) 1.05f else 1.0f, label = "")
    return this.onFocusChanged { isFocused = it.isFocused }.scale(scale)
}

@Composable
fun CustomFontText(
    text: String,
    color: Color,
    modifier: Modifier = Modifier,
    fontSize: androidx.compose.ui.unit.TextUnit = androidx.compose.ui.unit.TextUnit.Unspecified,
    fontWeight: FontWeight = FontWeight.Normal
) {
    val context = LocalContext.current
    val customFontFamily = remember(context) {
        try { FontFamily(Typeface.createFromAsset(context.assets, "pantalone.ttf")) } catch (_: Exception) { FontFamily.Default }
    }
    Text(
        text = text,
        color = color,
        fontSize = fontSize,
        fontWeight = fontWeight,
        fontFamily = customFontFamily,
        modifier = modifier
    )
}

@Composable
fun AtivadorButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    containerColor: Color = PrimaryBlue
) {
    val shape = RoundedCornerShape(14.dp)
    val alpha = if (enabled) 1f else 0.4f

    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier
            .height(52.dp)
            .focusableScale(),
        shape = shape,
        color = containerColor.copy(alpha = alpha),
        border = BorderStroke(1.dp, containerColor.copy(alpha = alpha * 0.5f))
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = text,
                color = Color.White.copy(alpha = alpha),
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

fun isNetworkAvailable(context: Context): Boolean {
    val connectivityManager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
    val network = connectivityManager.activeNetwork ?: return false
    val activeNetwork = connectivityManager.getNetworkCapabilities(network) ?: return false
    return activeNetwork.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) ||
        activeNetwork.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR) ||
        activeNetwork.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET)
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
fun AtivadorScreen(
    logMessages: List<String>,
    isProcessing: Boolean,
    isDarkTheme: Boolean,
    onThemeToggle: () -> Unit,
    onInstallUnitvFree: () -> Unit,
    onActivate: () -> Unit,
    onExtractConfig: () -> Unit,
    onBackup: () -> Unit,
    onRemoteManager: () -> Unit,
    onSpecialAccess: () -> Unit,
    onDeleteRequest: () -> Unit,
    onExit: () -> Unit,
    onHelpClick: () -> Unit
) {
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val logCopiedMessage = stringResource(R.string.log_copied)

    val topBarColor = if (isDarkTheme) DarkSurface else Color(0xFFFFFFFF)
    val iconColor = if (isDarkTheme) TextSecondary else Color(0xFF475569)
    val titleColor = if (isDarkTheme) TextPrimary else Color(0xFF0F172A)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(if (isDarkTheme) DarkBackground else Color(0xFFF8FAFC))
    ) {
        Scaffold(
            containerColor = Color.Transparent,
            topBar = {
                CenterAlignedTopAppBar(
                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                        containerColor = topBarColor,
                        titleContentColor = titleColor,
                        actionIconContentColor = iconColor,
                        navigationIconContentColor = iconColor
                    ),
                    title = {
                        CustomFontText(
                            text = "UNITV FREE",
                            color = titleColor,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = onThemeToggle) {
                            Icon(
                                if (isDarkTheme) Icons.Outlined.Lightbulb else Icons.Filled.Lightbulb,
                                contentDescription = stringResource(R.string.mudar_tema),
                                tint = iconColor
                            )
                        }
                    },
                    actions = {
                        IconButton(onClick = onDeleteRequest) {
                            Icon(Icons.Outlined.Delete, contentDescription = stringResource(R.string.delete_all), tint = AccentRed)
                        }
                        IconButton(onClick = onExit) {
                            Icon(Icons.AutoMirrored.Outlined.ExitToApp, contentDescription = stringResource(R.string.exit_app), tint = iconColor)
                        }
                        IconButton(onClick = onHelpClick) {
                            Icon(Icons.AutoMirrored.Outlined.HelpOutline, contentDescription = stringResource(R.string.help), tint = iconColor)
                        }
                    }
                )
            }
        ) { paddingValues ->
            Column(modifier = Modifier.fillMaxSize().padding(paddingValues)) {
                Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    if (isLandscape) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AtivadorButton(
                                stringResource(R.string.install_unitv),
                                onInstallUnitvFree,
                                Modifier.weight(1f),
                                enabled = !isProcessing
                            )
                            AtivadorButton(
                                stringResource(R.string.activate_unitv_free),
                                onActivate,
                                Modifier.weight(1f),
                                enabled = !isProcessing,
                                containerColor = AccentGreen
                            )
                            AtivadorButton(
                                stringResource(R.string.extract_config),
                                onExtractConfig,
                                Modifier.weight(1f),
                                enabled = !isProcessing,
                                containerColor = Color(0xFF7C3AED)
                            )
                            AtivadorButton(
                                stringResource(R.string.backup),
                                onBackup,
                                Modifier.weight(1f),
                                enabled = !isProcessing,
                                containerColor = Color(0xFFF59E0B)
                            )
                            AtivadorButton(
                                stringResource(R.string.remote_manager),
                                onRemoteManager,
                                Modifier.weight(1f),
                                enabled = !isProcessing,
                                containerColor = Color(0xFF0EA5E9)
                            )
                            AtivadorButton(
                                stringResource(R.string.permission_request),
                                onSpecialAccess,
                                Modifier.weight(1f),
                                enabled = !isProcessing,
                                containerColor = PrimaryTeal
                            )
                        }
                    } else {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            AtivadorButton(
                                stringResource(R.string.install_unitv),
                                onInstallUnitvFree,
                                Modifier.wrapContentWidth(),
                                enabled = !isProcessing
                            )
                            AtivadorButton(
                                stringResource(R.string.activate_unitv_free),
                                onActivate,
                                Modifier.wrapContentWidth(),
                                enabled = !isProcessing,
                                containerColor = AccentGreen
                            )
                            AtivadorButton(
                                stringResource(R.string.extract_config),
                                onExtractConfig,
                                Modifier.wrapContentWidth(),
                                enabled = !isProcessing,
                                containerColor = Color(0xFF7C3AED)
                            )
                            AtivadorButton(
                                stringResource(R.string.backup),
                                onBackup,
                                Modifier.wrapContentWidth(),
                                enabled = !isProcessing,
                                containerColor = Color(0xFFF59E0B)
                            )
                            AtivadorButton(
                                stringResource(R.string.remote_manager),
                                onRemoteManager,
                                Modifier.wrapContentWidth(),
                                enabled = !isProcessing,
                                containerColor = Color(0xFF0EA5E9)
                            )
                            AtivadorButton(
                                stringResource(R.string.permission_request),
                                onSpecialAccess,
                                Modifier.wrapContentWidth(),
                                enabled = !isProcessing,
                                containerColor = PrimaryTeal
                            )
                        }
                    }
                }

                val listState = rememberLazyListState()
                LaunchedEffect(logMessages.size) { if (logMessages.isNotEmpty()) listState.animateScrollToItem(logMessages.size - 1) }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, bottom = 16.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (isDarkTheme) DarkSurface else Color(0xFFF1F5F9))
                        .border(1.dp, if (isDarkTheme) DarkSurfaceVariant else Color(0xFFE2E8F0), RoundedCornerShape(12.dp))
                        .clickable {
                            val fullLog = logMessages.joinToString("\n")
                            if (fullLog.isNotEmpty()) {
                                scope.launch {
                                    clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("unitv_log", fullLog)))
                                }
                                Toast.makeText(context, logCopiedMessage, Toast.LENGTH_SHORT).show()
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(if (isLandscape) 48.dp else 80.dp)
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        items(logMessages) { msg ->
                            Text(
                                text = msg,
                                color = if (isDarkTheme) TextMuted else Color(0xFF64748B),
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                lineHeight = 16.sp
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun PermissionRequestUI(onGrantPermissionClick: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(DarkBackground)
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = stringResource(R.string.permission_request_text),
                color = TextPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(24.dp))
            AtivadorButton(
                text = stringResource(R.string.grant_permission),
                onClick = onGrantPermissionClick,
                modifier = Modifier.fillMaxWidth(0.8f),
                containerColor = PrimaryBlue
            )
        }
    }
}
