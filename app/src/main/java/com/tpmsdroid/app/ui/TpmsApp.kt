@file:Suppress("DEPRECATION")

package com.tpmsdroid.app.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tpmsdroid.app.TpmsViewModel
import com.tpmsdroid.app.model.LinkState
import com.tpmsdroid.app.model.ReceiverType
import com.tpmsdroid.app.ui.theme.BackgroundBottom
import com.tpmsdroid.app.ui.theme.BackgroundTop
import com.tpmsdroid.app.ui.theme.CardHigh
import com.tpmsdroid.app.ui.theme.Ink
import com.tpmsdroid.app.ui.theme.Live
import com.tpmsdroid.app.ui.theme.Muted
import com.tpmsdroid.app.ui.theme.Paper
import com.tpmsdroid.app.ui.theme.Signal
import com.tpmsdroid.app.ui.theme.TpmsText
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun TpmsApp(viewModel: TpmsViewModel = viewModel()) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current

    var pendingBluetoothFind by rememberSaveable { mutableStateOf(false) }
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { results ->
        if (pendingBluetoothFind) {
            pendingBluetoothFind = false
            if (results.isNotEmpty() && results.values.all { granted -> granted }) {
                viewModel.findReceivers(ReceiverType.BLUETOOTH)
            } else {
                viewModel.showMessage("Bluetooth permission is needed to find the receiver.")
            }
        }
    }

    LaunchedEffect(state.sensors.isNotEmpty()) {
        if (state.sensors.isEmpty()) return@LaunchedEffect
        while (true) {
            nowMs = System.currentTimeMillis()
            delay(1_000L)
        }
    }

    val onFind: () -> Unit = {
        val type = state.selectedType
        if (type == ReceiverType.BLUETOOTH) {
            val missing = missingBluetoothPermissions(context)
            if (missing.isNotEmpty()) {
                pendingBluetoothFind = true
                permissionLauncher.launch(missing.toTypedArray())
            } else {
                viewModel.findReceivers(ReceiverType.BLUETOOTH)
            }
        } else {
            viewModel.findReceivers(ReceiverType.USB)
        }
    }

    val onCopy: (String) -> Unit = { id ->
        clipboard.setText(AnnotatedString(id))
        scope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(
                message = "Sensor ID copied",
                duration = SnackbarDuration.Short,
            )
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(BackgroundTop, Ink, BackgroundBottom)
                )
            ),
    ) {
        // Soft amber glow behind the receiver panel.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(430.dp)
                .align(Alignment.TopCenter)
                .background(
                    Brush.radialGradient(
                        colors = listOf(Signal.copy(alpha = 0.10f), Color.Transparent)
                    )
                )
        )

        Scaffold(
            containerColor = Color.Transparent,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { TpmsSnackbarHost(snackbarHostState) },
        ) { innerPadding ->
            Box(
                modifier = Modifier.fillMaxSize().padding(innerPadding),
                contentAlignment = Alignment.TopCenter,
            ) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize().widthIn(max = 560.dp),
                    contentPadding = PaddingValues(
                        start = 20.dp,
                        end = 20.dp,
                        top = 10.dp,
                        bottom = 28.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    item(key = "top_bar") {
                        TopBar(link = state.link)
                    }

                    item(key = "receiver_panel") {
                        ReceiverPanel(
                            state = state,
                            onSelectTransport = viewModel::selectTransport,
                            onFind = onFind,
                            onDemo = viewModel::startDemo,
                            onCancelConnect = viewModel::disconnect,
                            onToggleScan = viewModel::toggleScan,
                            onDisconnect = viewModel::disconnect,
                            onDismissError = viewModel::dismissError,
                        )
                    }

                    item(key = "sensor_header") {
                        SensorHeader(
                            count = state.sensors.size,
                            onClear = viewModel::clearSensors,
                        )
                    }

                    if (state.sensors.isEmpty()) {
                        item(key = "empty_sensors") {
                            EmptySensorCard(link = state.link)
                        }
                    } else {
                        itemsIndexed(
                            items = state.sensors,
                            key = { _, sensor -> sensor.id },
                        ) { index, sensor ->
                            SensorCard(
                                index = index,
                                sensor = sensor,
                                nowMs = nowMs,
                                onCopy = onCopy,
                            )
                        }
                    }

                    item(key = "footer") {
                        FooterNote()
                    }
                }
            }
        }

        state.discovery?.let { discovery ->
            ReceiverSheet(
                discovery = discovery,
                onSelect = viewModel::connectTo,
                onRetry = { viewModel.findReceivers(discovery.type) },
                onCancel = viewModel::cancelDiscovery,
            )
        }
    }
}

@Composable
private fun TopBar(link: LinkState) {
    val connected = link as? LinkState.Connected
    val badge = when {
        link is LinkState.Connecting -> "LINKING" to Signal
        connected?.device?.type == ReceiverType.DEMO && connected.isScanning -> "DEMO" to Signal
        connected?.isScanning == true -> "LIVE" to Live
        connected != null -> "PAUSED" to Signal
        else -> "IDLE" to Muted
    }

    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TpmsLogo()
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = buildAnnotatedString {
                    append("TPMS")
                    withStyle(SpanStyle(color = Signal)) {
                        append("Droid")
                    }
                },
                style = TpmsText.DisplaySmall.copy(fontSize = 28.sp, letterSpacing = 0.1.sp),
                color = Paper,
                maxLines = 1,
            )
            Text(
                text = "315 MHz · SENSOR ID READER",
                style = TpmsText.Overline.copy(fontSize = 9.sp, letterSpacing = 1.3.sp),
                color = Muted,
                maxLines = 1,
            )
        }
        Spacer(Modifier.width(8.dp))
        StatusBadge(text = badge.first, color = badge.second)
    }
}

@Composable
private fun TpmsSnackbarHost(hostState: SnackbarHostState) {
    SnackbarHost(
        hostState = hostState,
        modifier = Modifier.navigationBarsPadding(),
    ) { data ->
        Snackbar(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            shape = RoundedCornerShape(14.dp),
            containerColor = CardHigh,
            contentColor = Paper,
        ) {
            Text(
                text = data.visuals.message,
                style = TpmsText.BodySmall,
                color = Paper,
            )
        }
    }
}

private fun missingBluetoothPermissions(context: Context): List<String> {
    val required = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        listOf(
            Manifest.permission.BLUETOOTH_SCAN,
            Manifest.permission.BLUETOOTH_CONNECT,
        )
    } else {
        listOf(Manifest.permission.ACCESS_FINE_LOCATION)
    }
    return required.filter { permission ->
        ContextCompat.checkSelfPermission(context, permission) != PackageManager.PERMISSION_GRANTED
    }
}
