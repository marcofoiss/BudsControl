package dev.budsctl.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Hearing
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.budsctl.MainViewModel
import dev.budsctl.PairedDevice
import dev.budsctl.controller.BudsState
import dev.budsctl.controller.ConnectionState
import dev.budsctl.controller.WearState
import dev.budsctl.protocol.AncMode
import dev.budsctl.protocol.Feature

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BudsApp(vm: MainViewModel, hasPermission: Boolean, requestPermission: () -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    val log by vm.log.collectAsStateWithLifecycle()
    val demo by vm.isDemo.collectAsStateWithLifecycle()
    var showLog by rememberSaveable { mutableStateOf(false) }

    BackHandler(enabled = showLog) { showLog = false }
    if (showLog) {
        LogScreen(lines = log, onBack = { showLog = false }, onClear = vm::clearLog)
        return
    }

    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(state.notice) {
        state.notice?.let {
            snackbar.showSnackbar(it)
            vm.clearNotice()
        }
    }

    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            LargeTopAppBar(
                title = { Text(state.deviceName ?: "Buds Control") },
                scrollBehavior = scroll,
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            when {
                !hasPermission -> PermissionCard(requestPermission)
                state.connection is ConnectionState.Connected -> ConnectedContent(
                    state = state,
                    demo = demo,
                    onAnc = vm::setAnc,
                    onEq = vm::setEq,
                    onFeature = vm::setFeature,
                    onFind = vm::findEarbuds,
                    onOpenLog = { showLog = true },
                    onDisconnect = vm::disconnect,
                )
                state.connection is ConnectionState.Connecting -> {
                    HeroCard(title = state.deviceName ?: "Cuffie", status = "Connessione in corso…", loading = true)
                    TextButton(onClick = vm::disconnect, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                        Text("Annulla")
                    }
                    TextButton(onClick = { showLog = true }, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                        Text("Mostra log")
                    }
                }
                else -> {
                    val failed = (state.connection as? ConnectionState.Failed)?.reason
                    val devices = remember(hasPermission, state.connection) { vm.pairedDevices() }
                    DevicePicker(
                        devices = devices,
                        failure = failed,
                        onPick = vm::connect,
                        onDemo = vm::startDemo,
                        onOpenLog = { showLog = true },
                    )
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

// ---- states ---------------------------------------------------------------------------------

@Composable
private fun PermissionCard(onRequest: () -> Unit) {
    Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Serve il permesso Bluetooth", style = MaterialTheme.typography.headlineSmall)
            Text(
                "Per parlare con le cuffie l'app deve poter connettersi ai dispositivi Bluetooth vicini.",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(onClick = onRequest) { Text("Concedi permesso") }
        }
    }
}

@Composable
private fun ColumnScope.DevicePicker(
    devices: List<PairedDevice>,
    failure: String?,
    onPick: (PairedDevice) -> Unit,
    onDemo: () -> Unit,
    onOpenLog: () -> Unit,
) {
    HeroCard(
        title = "Scegli le cuffie",
        status = failure ?: "Abbinale prima dalle impostazioni Bluetooth del telefono.",
        loading = false,
    )
    if (devices.isEmpty()) {
        Text(
            "Nessun dispositivo abbinato trovato.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
    } else {
        SectionTitle("Dispositivi abbinati")
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            devices.forEachIndexed { i, d ->
                ActionRow(
                    shape = groupShape(i, devices.size),
                    icon = Icons.Rounded.Headphones,
                    title = d.name,
                    subtitle = d.address,
                    onClick = { onPick(d) },
                )
            }
        }
    }
    FilledTonalButton(onClick = onDemo, modifier = Modifier.fillMaxWidth()) { Text("Prova la modalità demo") }
    TextButton(onClick = onOpenLog, modifier = Modifier.align(Alignment.CenterHorizontally)) { Text("Mostra log") }
}

// ---- connected ------------------------------------------------------------------------------

private val ancOptions: List<Triple<AncMode, String, ImageVector>> = listOf(
    Triple(AncMode.Off, "Off", Icons.Rounded.Block),
    Triple(AncMode.Anc, "Riduzione", Icons.Rounded.VolumeOff),
    Triple(AncMode.Transparency, "Trasparenza", Icons.Rounded.Hearing),
)

// ID -> name guesses taken from the Buds 4 / Nord Buds 2r tables: verify on the Nord Buds 3.
private val eqOptions = listOf(0 to "Bilanciato", 1 to "Voci", 2 to "Bassi")

private data class FeatureRow(val id: Int, val icon: ImageVector, val title: String, val subtitle: String)

private val featureRows = listOf(
    FeatureRow(Feature.WEAR_DETECTION, Icons.Rounded.PlayArrow, "Pausa automatica", "Ferma la musica quando togli un auricolare"),
    FeatureRow(Feature.GAME_MODE, Icons.Rounded.SportsEsports, "Modalità gioco", "Latenza ridotta per giochi e video"),
    FeatureRow(Feature.DUAL_CONNECTION, Icons.Rounded.Devices, "Doppia connessione", "Resta collegato a due dispositivi"),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ColumnScope.ConnectedContent(
    state: BudsState,
    demo: Boolean,
    onAnc: (AncMode) -> Unit,
    onEq: (Int) -> Unit,
    onFeature: (Int, Boolean) -> Unit,
    onFind: (Boolean) -> Unit,
    onOpenLog: () -> Unit,
    onDisconnect: () -> Unit,
) {
    var confirmFind by rememberSaveable { mutableStateOf(false) }

    HeroCard(
        title = state.deviceName ?: "Cuffie",
        status = if (demo) "Modalità demo" else "Connesso",
        loading = false,
    )

    // Battery
    Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(
            Modifier.fillMaxWidth().padding(vertical = 20.dp, horizontal = 8.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            BatteryTile("Sinistro", state.left, wearCaption(state, 1), Modifier.weight(1f))
            BatteryTile("Destro", state.right, wearCaption(state, 2), Modifier.weight(1f))
            BatteryTile("Case", state.caseBattery, null, Modifier.weight(1f))
        }
    }

    // Noise control
    if (state.supportsAnc) {
        SectionTitle("Controllo del rumore")
        Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainer) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    ancOptions.forEachIndexed { i, (mode, label, icon) ->
                        SegmentedButton(
                            selected = state.anc == mode,
                            onClick = { onAnc(mode) },
                            shape = SegmentedButtonDefaults.itemShape(i, ancOptions.size),
                            icon = { Icon(icon, null, Modifier.size(18.dp)) },
                            label = { Text(label, maxLines = 1) },
                        )
                    }
                }
                if (state.anc == null) {
                    Text(
                        "Lettura della modalità in corso…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }

    // Equalizer
    if (state.supportsEq && state.eqId != null) {
        SectionTitle("Equalizzatore")
        Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainer) {
            Column(Modifier.padding(16.dp)) {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    eqOptions.forEachIndexed { i, (id, label) ->
                        SegmentedButton(
                            selected = state.eqId == id,
                            onClick = { onEq(id) },
                            shape = SegmentedButtonDefaults.itemShape(i, eqOptions.size),
                            label = { Text(label, maxLines = 1) },
                        )
                    }
                }
            }
        }
    }

    // Feature switches (only the ones the buds answered)
    val rows = featureRows.filter { it.id in state.features }
    if (rows.isNotEmpty()) {
        SectionTitle("Funzioni")
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            rows.forEachIndexed { i, row ->
                SwitchRow(
                    shape = groupShape(i, rows.size),
                    icon = row.icon,
                    title = row.title,
                    subtitle = row.subtitle,
                    checked = state.features[row.id] == true,
                    onCheckedChange = { onFeature(row.id, it) },
                )
            }
        }
    }

    // Tools
    SectionTitle("Strumenti")
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        val tools = buildList {
            if (state.supportsFind) add(0)
            add(1)
        }
        tools.forEachIndexed { i, tool ->
            val shape = groupShape(i, tools.size)
            if (tool == 0) {
                ActionRow(
                    shape = shape,
                    icon = Icons.Rounded.Search,
                    title = if (state.finding) "Interrompi la ricerca" else "Trova le cuffie",
                    subtitle = if (state.finding) "Gli auricolari stanno suonando" else "Fa suonare gli auricolari",
                    onClick = { if (state.finding) onFind(false) else confirmFind = true },
                )
            } else {
                ActionRow(
                    shape = shape,
                    icon = Icons.Rounded.BugReport,
                    title = "Log del protocollo",
                    subtitle = "Frame inviati e ricevuti, utile per la diagnostica",
                    onClick = onOpenLog,
                )
            }
        }
    }

    // Info
    val info = listOfNotNull(
        state.productId?.let { "ID prodotto" to it },
        state.firmware?.let { "Firmware" to it },
    )
    if (info.isNotEmpty()) {
        SectionTitle("Informazioni")
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            info.forEachIndexed { i, (label, value) -> InfoRow(groupShape(i, info.size), label, value) }
        }
    }

    TextButton(onClick = onDisconnect, modifier = Modifier.align(Alignment.CenterHorizontally)) {
        Text("Disconnetti")
    }

    if (confirmFind) {
        AlertDialog(
            onDismissRequest = { confirmFind = false },
            title = { Text("Trova le cuffie") },
            text = { Text("Gli auricolari suoneranno a volume alto. Assicurati di non averli nelle orecchie.") },
            confirmButton = {
                TextButton(onClick = { confirmFind = false; onFind(true) }) { Text("Fai suonare") }
            },
            dismissButton = { TextButton(onClick = { confirmFind = false }) { Text("Annulla") } },
        )
    }
}

private fun wearCaption(state: BudsState, part: Int): String? {
    val w = state.wear[part] ?: return null
    return when {
        w == WearState.InEar -> "Indossato"
        w == WearState.InCase -> "Nel case"
        // Some models never report "in ear": a bare "out" says nothing until it has been seen once.
        w == WearState.Out && state.seenInEar -> "Fuori"
        else -> null
    }
}

// ---- hero -----------------------------------------------------------------------------------

@Composable
private fun HeroCard(title: String, status: String, loading: Boolean) {
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.primaryContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                Modifier
                    .size(96.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.10f)),
                contentAlignment = Alignment.Center,
            ) {
                if (loading) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.onPrimaryContainer)
                } else {
                    Icon(
                        Icons.Rounded.Headphones,
                        contentDescription = null,
                        modifier = Modifier.size(52.dp),
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
            Text(title, style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
            Text(status, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onPrimaryContainer)
        }
    }
}
