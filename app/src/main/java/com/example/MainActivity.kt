package com.example

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.MainViewModel
import com.example.ui.components.DspSignalChainBadges
import com.example.ui.components.DspSlidersCard
import com.example.ui.components.LyricsTeleprompterCard
import com.example.ui.components.PresetRack
import com.example.ui.components.SoundcardStatusBanner
import com.example.ui.components.StudioStereoMeter
import com.example.ui.theme.LiveRspTheme
import com.example.ui.theme.StudioCrimson
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.StudioEmerald
import com.example.ui.theme.StudioMagenta
import com.example.ui.theme.StudioObsidian
import com.example.ui.theme.StudioRackSurface
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            LiveRspTheme {
                LiveRspStudioScreen()
            }
        }
    }
}

@Composable
fun LiveRspStudioScreen(
    viewModel: MainViewModel = viewModel()
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val parameters by viewModel.parameters.collectAsStateWithLifecycle()
    val metrics by viewModel.metrics.collectAsStateWithLifecycle()
    val soundcardStatus by viewModel.soundcardStatus.collectAsStateWithLifecycle()
    val isFloatingVisible by viewModel.isFloatingVisible.collectAsStateWithLifecycle()
    val lyrics by viewModel.lyrics.collectAsStateWithLifecycle()

    var pendingStartFloating = remember { false }

    val overlaySettingsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        if (Settings.canDrawOverlays(context)) {
            viewModel.showFloatingWindow()
        } else {
            scope.launch {
                snackbarHostState.showSnackbar("Izin 'Tampilkan di atas aplikasi lain' diperlukan untuk Floating Mode.")
            }
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        if (pendingStartFloating) {
            pendingStartFloating = false
            if (Settings.canDrawOverlays(context)) {
                viewModel.showFloatingWindow()
            } else {
                val intent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:${context.packageName}")
                )
                overlaySettingsLauncher.launch(intent)
            }
        } else {
            viewModel.startDspEngine()
        }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted) {
            pendingStartFloating = false
            scope.launch {
                snackbarHostState.showSnackbar("Izin mikrofon diperlukan agar liveRSP dapat memproses audio.")
            }
            return@rememberLauncherForActivityResult
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else if (pendingStartFloating) {
            pendingStartFloating = false
            if (Settings.canDrawOverlays(context)) {
                viewModel.showFloatingWindow()
            } else {
                val intent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:${context.packageName}")
                )
                overlaySettingsLauncher.launch(intent)
            }
        } else {
            viewModel.startDspEngine()
        }
    }

    val lyricsPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.loadLyricsFromUri(uri)
        }
    }

    fun requestEngineStart(launchFloating: Boolean) {
        pendingStartFloating = launchFloating
        val hasMic = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        if (!hasMic) {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            return
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            return
        }

        if (launchFloating) {
            if (Settings.canDrawOverlays(context)) {
                viewModel.showFloatingWindow()
            } else {
                val intent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:${context.packageName}")
                )
                overlaySettingsLauncher.launch(intent)
            }
        } else {
            viewModel.startDspEngine()
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = StudioObsidian,
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        bottomBar = {
            StudioTransportBar(
                isEngineRunning = metrics.isEngineRunning,
                isFloatingVisible = isFloatingVisible,
                onToggleEngine = {
                    if (metrics.isEngineRunning) {
                        viewModel.stopDspEngine()
                    } else {
                        requestEngineStart(launchFloating = false)
                    }
                },
                onToggleFloating = {
                    if (isFloatingVisible) {
                        viewModel.hideFloatingWindow()
                    } else {
                        requestEngineStart(launchFloating = true)
                    }
                }
            )
        }
    ) { innerPadding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            StudioObsidian,
                            StudioRackSurface.copy(alpha = 0.45f),
                            StudioObsidian
                        )
                    )
                )
                .padding(innerPadding)
        ) {
            val isWideLayout = maxWidth >= 840.dp
            val scrollState = rememberScrollState()

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(scrollState)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Column(
                    modifier = Modifier.widthIn(max = if (isWideLayout) 1120.dp else 640.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    StudioHeader(
                        isEngineRunning = metrics.isEngineRunning,
                        isNativeAvailable = viewModel.isNativeAvailable
                    )

                    SoundcardStatusBanner(
                        status = soundcardStatus,
                        isEngineRunning = metrics.isEngineRunning,
                        onRefresh = viewModel::refreshSoundcards
                    )

                    StudioStereoMeter(
                        metrics = metrics,
                        bypass = parameters.bypass
                    )

                    PresetRack(
                        activePreset = parameters.activePreset,
                        onSelectPreset = viewModel::applyPreset
                    )

                    DspSignalChainBadges(
                        noiseGateEnabled = parameters.noiseGateEnabled,
                        bypass = parameters.bypass,
                        onToggleNoiseGate = viewModel::toggleNoiseGate,
                        onToggleBypass = viewModel::toggleBypass
                    )

                    DspSlidersCard(
                        parameters = parameters,
                        onMasterGainChange = viewModel::updateMasterGain,
                        onEqBandChange = viewModel::updateEqBand,
                        onResetEqFlat = viewModel::resetEqFlat,
                        onReverbMixChange = viewModel::updateReverbMix,
                        onStereoWidthChange = viewModel::updateStereoWidth
                    )

                    LyricsTeleprompterCard(
                        lyrics = lyrics,
                        onPickFile = {
                            lyricsPickerLauncher.launch(arrayOf("text/*", "*/*"))
                        },
                        onTogglePlay = viewModel::toggleLyricsPlayPause,
                        onPrevLine = viewModel::previousLyricLine,
                        onNextLine = viewModel::nextLyricLine,
                        onRestart = viewModel::restartLyrics
                    )

                    Spacer(modifier = Modifier.height(8.dp))
                }
            }
        }
    }
}
