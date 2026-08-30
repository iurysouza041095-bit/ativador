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
import androidx.compose.material3.LocalTextStyle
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.content.Context
import android.content.ClipData
import android.content.res.Configuration
import android.graphics.Typeface
import android.widget.Toast
import com.example.ativador_unitvfree.R
import com.example.ativador_unitvfree.ui.theme.DeepSpace
import com.example.ativador_unitvfree.ui.theme.DeepSpace2
import com.example.ativador_unitvfree.ui.theme.DeepSpace3
import com.example.ativador_unitvfree.ui.theme.LogSurface
import com.example.ativador_unitvfree.ui.theme.NeonCyan
import com.example.ativador_unitvfree.ui.theme.NeonGreen
import com.example.ativador_unitvfree.ui.theme.NeonMagenta
import com.example.ativador_unitvfree.ui.theme.NeonMuted
import com.example.ativador_unitvfree.ui.theme.NeonText
import com.example.ativador_unitvfree.ui.theme.NeonViolet
import kotlinx.coroutines.launch

@Composable
fun Modifier.focusableScale(): Modifier {
    var isFocused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (isFocused) 1.1f else 1.0f, label = "")
    return this.onFocusChanged { isFocused = it.isFocused }.scale(scale)
}

@Composable
fun CustomFontText(
    text: String,
    color: Color,
    modifier: Modifier = Modifier,
    fontSize: androidx.compose.ui.unit.TextUnit = LocalTextStyle.current.fontSize,
    glow: Color = Color.Transparent
) {
    val context = LocalContext.current
    val customFontFamily = remember(context) {
        try { FontFamily(Typeface.createFromAsset(context.assets, "pantalone.ttf")) } catch (_: Exception) { FontFamily.Default }
    }
    Text(
        text = text,
        color = color,
        style = TextStyle(
            fontFamily = customFontFamily,
            fontSize = fontSize,
            shadow = if (glow != Color.Transparent) {
                Shadow(color = glow.copy(alpha = 0.8f), offset = Offset.Zero, blurRadius = 24f)
            } else {
                Shadow.None
            }
        ),
        modifier = modifier
    )
}

@Composable
fun AtivadorButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    gradient: List<Color> = listOf(NeonCyan, NeonViolet),
    neon: Color = NeonCyan
) {
    val shape = RoundedCornerShape(28.dp)
    val borderColor = neon.copy(alpha = if (enabled) 0.7f else 0.25f)
    val glow = if (enabled) Modifier.shadow(18.dp, shape, ambientColor = neon.copy(alpha = 0.45f), spotColor = neon.copy(alpha = 0.45f)) else Modifier

    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier
            .height(54.dp)
            .focusableScale()
            .then(glow),
        shape = shape,
        color = Color.Transparent,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(gradient.map { it.copy(alpha = if (enabled) 1f else 0.35f) }),
                    shape
                )
                .padding(horizontal = 24.dp, vertical = 12.dp),
            contentAlignment = Alignment.Center
        ) {
            CustomFontText(
                text = text,
                color = if (enabled) Color.White else Color.White.copy(alpha = 0.5f),
                fontSize = 18.sp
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

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(DeepSpace, DeepSpace2, DeepSpace3)))
    ) {
        Scaffold(
            containerColor = Color.Transparent,
            topBar = {
                CenterAlignedTopAppBar(
                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                        containerColor = Color.Transparent,
                        titleContentColor = NeonText,
                        actionIconContentColor = NeonText,
                        navigationIconContentColor = NeonText
                    ),
                    title = {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CustomFontText(
                                text = "ATIVADOR UNITV FREE",
                                color = NeonText,
                                fontSize = 22.sp,
                                glow = NeonCyan
                            )
                            CustomFontText(
                                text = "CYBER UNITV SYSTEM",
                                color = NeonCyan.copy(alpha = 0.8f),
                                fontSize = 9.sp,
                                glow = NeonCyan
                            )
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = onThemeToggle) {
                            Icon(
                                if (isDarkTheme) Icons.Outlined.Lightbulb else Icons.Filled.Lightbulb,
                                contentDescription = stringResource(R.string.mudar_tema),
                                tint = NeonCyan
                            )
                        }
                    },
                    actions = {
                        IconButton(onClick = onDeleteRequest) {
                            Icon(Icons.Outlined.Delete, contentDescription = stringResource(R.string.delete_all), tint = NeonMagenta)
                        }
                        IconButton(onClick = onExit) {
                            Icon(Icons.AutoMirrored.Outlined.ExitToApp, contentDescription = stringResource(R.string.exit_app), tint = NeonText)
                        }
                        IconButton(onClick = onHelpClick) {
                            Icon(Icons.AutoMirrored.Outlined.HelpOutline, contentDescription = stringResource(R.string.help), tint = NeonCyan)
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
                                Modifier.wrapContentWidth(),
                                enabled = !isProcessing
                            )
                            AtivadorButton(
                                stringResource(R.string.activate_unitv_free),
                                onActivate,
                                Modifier.wrapContentWidth(),
                                enabled = !isProcessing,
                                gradient = listOf(NeonGreen, NeonCyan),
                                neon = NeonGreen
                            )
                            AtivadorButton(
                                stringResource(R.string.permission_request),
                                onSpecialAccess,
                                Modifier.wrapContentWidth(),
                                enabled = !isProcessing,
                                gradient = listOf(NeonMagenta, NeonViolet),
                                neon = NeonMagenta
                            )
                        }
                    } else {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            AtivadorButton(
                                stringResource(R.string.install_unitv),
                                onInstallUnitvFree,
                                Modifier.fillMaxWidth(0.75f),
                                enabled = !isProcessing
                            )
                            Spacer(modifier = Modifier.height(14.dp))
                            AtivadorButton(
                                stringResource(R.string.activate_unitv_free),
                                onActivate,
                                Modifier.fillMaxWidth(0.75f),
                                enabled = !isProcessing,
                                gradient = listOf(NeonGreen, NeonCyan),
                                neon = NeonGreen
                            )
                            Spacer(modifier = Modifier.height(14.dp))
                            AtivadorButton(
                                stringResource(R.string.permission_request),
                                onSpecialAccess,
                                Modifier.fillMaxWidth(0.75f),
                                enabled = !isProcessing,
                                gradient = listOf(NeonMagenta, NeonViolet),
                                neon = NeonMagenta
                            )
                        }
                    }
                }

                val listState = rememberLazyListState()
                LaunchedEffect(logMessages.size) { if (logMessages.isNotEmpty()) listState.animateScrollToItem(logMessages.size - 1) }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 16.dp)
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
                            .width(if (isLandscape) 420.dp else 320.dp)
                            .height(if (isLandscape) 44.dp else 72.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(LogSurface)
                            .border(1.dp, NeonCyan.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        items(logMessages) { msg ->
                            Text(text = msg, color = NeonMuted, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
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
            .background(Brush.verticalGradient(listOf(DeepSpace, DeepSpace2, DeepSpace3)))
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            CustomFontText(
                text = stringResource(R.string.permission_request_text),
                color = NeonText,
                fontSize = 18.sp,
                glow = NeonCyan,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(24.dp))
            AtivadorButton(
                text = stringResource(R.string.grant_permission),
                onClick = onGrantPermissionClick,
                modifier = Modifier.fillMaxWidth(0.75f),
                gradient = listOf(NeonCyan, NeonViolet)
            )
        }
    }
}