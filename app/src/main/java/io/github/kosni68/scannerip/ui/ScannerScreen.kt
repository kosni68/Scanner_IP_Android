package io.github.kosni68.scannerip.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.kosni68.scannerip.LocalNetwork
import io.github.kosni68.scannerip.R
import io.github.kosni68.scannerip.ScannerUiState
import io.github.kosni68.scannerip.ScannerViewModel
import io.github.kosni68.scannerip.core.Host
import io.github.kosni68.scannerip.core.ScanPhase
import io.github.kosni68.scannerip.core.ScanSnapshot
import io.github.kosni68.scannerip.core.ScanState
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScannerScreen(viewModel: ScannerViewModel, onStart: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    // Le Wi-Fi a pu changer pendant que l'application était en arrière-plan.
    LifecycleResumeEffect(Unit) {
        viewModel.refreshNetwork()
        onPauseOrDispose { }
    }
    // L'écran reste allumé pendant le scan.
    val view = LocalView.current
    DisposableEffect(state.running) {
        view.keepScreenOn = state.running
        onDispose { view.keepScreenOn = false }
    }
    Scaffold(topBar = { TopAppBar(title = { Text(stringResource(R.string.app_name)) }) }) { padding ->
        ScannerContent(
            state = state,
            padding = padding,
            onStart = onStart,
            onStop = viewModel::stop,
            onTarget = viewModel::setTarget,
            onFilter = viewModel::setFilter,
        )
    }
}

@Composable
private fun ScannerContent(
    state: ScannerUiState,
    padding: PaddingValues,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onTarget: (String) -> Unit,
    onFilter: (String) -> Unit,
) {
    val scan = state.scan
    val found = scan?.hosts.orEmpty()
    val shown = found.filter { it.matches(state.filter) }
    val direction = LocalLayoutDirection.current
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .consumeWindowInsets(padding)
            .imePadding(),
        contentPadding = PaddingValues(
            start = padding.calculateStartPadding(direction) + 16.dp,
            top = padding.calculateTopPadding() + 8.dp,
            end = padding.calculateEndPadding(direction) + 16.dp,
            bottom = padding.calculateBottomPadding() + 16.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "network") { NetworkCard(state.network) }
        item(key = "target") { TargetForm(state, onStart, onStop, onTarget) }
        if (scan == null) {
            item(key = "help") { HelpText(stringResource(R.string.idle_help)) }
        } else {
            item(key = "progress") { ScanProgress(scan) }
            if (found.isNotEmpty()) {
                item(key = "filter") { FilterField(state.filter, onFilter) }
            } else if (scan.state == ScanState.DONE) {
                item(key = "empty") { HelpText(stringResource(R.string.no_hosts)) }
            }
            items(shown, key = { it.ip.bits }) { host -> HostCard(host, state.network) }
            if (found.isNotEmpty() && shown.isEmpty()) {
                item(key = "no-match") { HelpText(stringResource(R.string.filter_empty)) }
            }
        }
    }
}

@Composable
private fun NetworkCard(network: LocalNetwork?) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(painterResource(R.drawable.ic_wifi), contentDescription = null)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (network == null) {
                    Text(stringResource(R.string.network_none), style = MaterialTheme.typography.bodyMedium)
                    return@Column
                }
                Text(
                    stringResource(R.string.network_address, "${network.address}/${network.prefix}"),
                    style = MaterialTheme.typography.titleSmall,
                )
                val details = listOfNotNull(
                    network.gateway?.let { stringResource(R.string.network_gateway, it.toString()) },
                    network.dnsServers.takeIf { it.isNotEmpty() }
                        ?.let { stringResource(R.string.network_dns, it.joinToString(", ")) },
                )
                if (details.isNotEmpty()) {
                    Text(details.joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                }
                if (!network.lan) {
                    Text(stringResource(R.string.network_not_lan), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun TargetForm(state: ScannerUiState, onStart: () -> Unit, onStop: () -> Unit, onTarget: (String) -> Unit) {
    val keyboard = LocalSoftwareKeyboardController.current
    val start = {
        keyboard?.hide()
        onStart()
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = state.target,
            onValueChange = onTarget,
            label = { Text(stringResource(R.string.target_label)) },
            supportingText = { Text(state.error ?: stringResource(R.string.target_help)) },
            isError = state.error != null,
            singleLine = true,
            enabled = !state.running,
            textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { start() }),
            modifier = Modifier.fillMaxWidth(),
        )
        val suggestion = state.suggestion
        if (suggestion != null && !state.running) {
            SuggestionChip(
                onClick = { onTarget(suggestion) },
                label = { Text(stringResource(R.string.suggestion, suggestion)) },
            )
        }
        if (state.running) {
            OutlinedButton(onClick = onStop, modifier = Modifier.fillMaxWidth()) {
                ButtonContent(R.drawable.ic_stop, stringResource(R.string.scan_stop))
            }
        } else {
            Button(onClick = start, modifier = Modifier.fillMaxWidth()) {
                ButtonContent(R.drawable.ic_play, stringResource(R.string.scan_start))
            }
        }
    }
}

@Composable
private fun ButtonContent(icon: Int, label: String) {
    Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
    Spacer(Modifier.width(ButtonDefaults.IconSpacing))
    Text(label)
}

@Composable
private fun ScanProgress(scan: ScanSnapshot) {
    val found = pluralStringResource(R.plurals.hosts_found, scan.hosts.size, scan.hosts.size)
    val addresses = pluralStringResource(R.plurals.addresses, scan.total, scan.total)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        when (scan.state) {
            ScanState.RUNNING -> {
                val phase = when (scan.phase) {
                    ScanPhase.PING -> stringResource(R.string.phase_ping)
                    ScanPhase.PORTS -> stringResource(R.string.phase_ports, scan.scanned, addresses)
                    ScanPhase.DETAILS -> stringResource(R.string.phase_details)
                }
                Text(phase, style = MaterialTheme.typography.bodyMedium)
                if (scan.phase == ScanPhase.PORTS && scan.total > 0) {
                    LinearProgressIndicator(
                        progress = { scan.scanned.toFloat() / scan.total },
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                Text(found, style = MaterialTheme.typography.bodySmall)
            }
            ScanState.DONE -> {
                val finishedAt = scan.finishedAtMillis ?: scan.startedAtMillis
                val seconds = ((finishedAt - scan.startedAtMillis) / 1000.0).roundToInt()
                Text(stringResource(R.string.scan_done, seconds, found, addresses), style = MaterialTheme.typography.bodyMedium)
            }
            ScanState.CANCELLED -> {
                Text(stringResource(R.string.scan_cancelled, found), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun FilterField(filter: String, onFilter: (String) -> Unit) {
    val keyboard = LocalSoftwareKeyboardController.current
    OutlinedTextField(
        value = filter,
        onValueChange = onFilter,
        placeholder = { Text(stringResource(R.string.filter_label)) },
        leadingIcon = { Icon(painterResource(R.drawable.ic_search), contentDescription = null) },
        trailingIcon = {
            if (filter.isNotEmpty()) {
                IconButton(onClick = { onFilter("") }) {
                    Icon(painterResource(R.drawable.ic_close), contentDescription = stringResource(R.string.filter_clear))
                }
            }
        },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
        modifier = Modifier.fillMaxWidth(),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HostCard(host: Host, network: LocalNetwork?) {
    val context = LocalContext.current
    val badges = listOfNotNull(
        stringResource(R.string.badge_self).takeIf { host.ip == network?.address },
        stringResource(R.string.badge_gateway).takeIf { host.ip == network?.gateway },
        host.hint,
    )
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    host.ip.toString(),
                    style = MaterialTheme.typography.titleMedium,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    latency(host.latencyMs),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            host.displayName?.let { name ->
                Text(name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
            }
            host.details().takeIf { it.isNotEmpty() }?.let { details ->
                Text(details, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (badges.isNotEmpty() || host.openPorts.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    badges.forEach { Tag(it, highlighted = true) }
                    host.openPorts.forEach { Tag("${it.service} ${it.port}", highlighted = false) }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                host.webUrl?.let { url ->
                    TextButton(onClick = { context.openUrl(url) }) {
                        ButtonContent(R.drawable.ic_open, stringResource(R.string.action_open))
                    }
                }
                TextButton(onClick = { context.copyAddress(host.ip.toString()) }) {
                    ButtonContent(R.drawable.ic_copy, stringResource(R.string.action_copy))
                }
            }
        }
    }
}

@Composable
private fun latency(ms: Double): String =
    if (ms < 1) stringResource(R.string.latency_sub_ms) else stringResource(R.string.latency_ms, ms.roundToInt())

@Composable
private fun Tag(text: String, highlighted: Boolean) {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = if (highlighted) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun HelpText(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

private fun Context.openUrl(url: String) {
    try {
        startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(this, getString(R.string.open_failed, url), Toast.LENGTH_SHORT).show()
    }
}

private fun Context.copyAddress(ip: String) {
    val clipboard = getSystemService(ClipboardManager::class.java) ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText(getString(R.string.clip_label), ip))
    // Android 13 et suivants confirment eux-mêmes la copie.
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
        Toast.makeText(this, getString(R.string.copied, ip), Toast.LENGTH_SHORT).show()
    }
}
