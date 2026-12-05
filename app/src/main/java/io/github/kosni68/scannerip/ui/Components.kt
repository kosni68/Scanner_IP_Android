package io.github.kosni68.scannerip.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.kosni68.scannerip.LocalNetwork
import io.github.kosni68.scannerip.R
import io.github.kosni68.scannerip.ScannerUiState
import io.github.kosni68.scannerip.SortOrder
import io.github.kosni68.scannerip.core.DeviceKind
import io.github.kosni68.scannerip.core.Ipv4Net
import io.github.kosni68.scannerip.core.ScanPhase
import io.github.kosni68.scannerip.core.ScanSnapshot
import io.github.kosni68.scannerip.core.ScanState
import kotlinx.coroutines.delay

/** En-tête : réseau du téléphone sur un dégradé, radar animé pendant le scan. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NetworkHero(network: LocalNetwork?, running: Boolean, found: Int) {
    val extra = LocalScannerColors.current
    val onHero = extra.onHero
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.extraLarge)
            .background(Brush.linearGradient(extra.hero)),
    ) {
        Row(
            modifier = Modifier.padding(20.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Radar(active = running, blips = found, color = onHero, modifier = Modifier.size(88.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (network == null) {
                    Text(stringResource(R.string.network_none), style = MaterialTheme.typography.titleMedium, color = onHero)
                    Text(
                        stringResource(R.string.network_none_help),
                        style = MaterialTheme.typography.bodyMedium,
                        color = onHero.copy(alpha = 0.85f),
                    )
                    return@Column
                }
                Text(
                    stringResource(if (network.lan) R.string.network_wifi else R.string.network_not_lan_title),
                    style = MaterialTheme.typography.labelLarge,
                    color = onHero.copy(alpha = 0.8f),
                )
                Text(
                    network.address.toString(),
                    style = MaterialTheme.typography.headlineSmall,
                    fontFamily = FontFamily.Monospace,
                    color = onHero,
                )
                Text(
                    stringResource(R.string.network_range, Ipv4Net(network.address, network.prefix).toString()),
                    style = MaterialTheme.typography.bodyMedium,
                    color = onHero.copy(alpha = 0.9f),
                )
                FlowRow(
                    modifier = Modifier.padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    network.gateway?.let { HeroChip(stringResource(R.string.network_gateway, it.toString())) }
                    network.dnsServers.filter { it != network.gateway }.take(2).forEach {
                        HeroChip(stringResource(R.string.network_dns, it.toString()))
                    }
                }
                if (!network.lan) {
                    Text(
                        stringResource(R.string.network_not_lan),
                        style = MaterialTheme.typography.bodySmall,
                        color = onHero.copy(alpha = 0.9f),
                    )
                }
            }
        }
    }
}

@Composable
private fun HeroChip(text: String) {
    Surface(shape = CircleShape, color = Color.White.copy(alpha = 0.16f), contentColor = LocalScannerColors.current.onHero) {
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

/** Cible du scan et bouton de lancement. */
@Composable
fun TargetCard(state: ScannerUiState, onStart: () -> Unit, onStop: () -> Unit, onTarget: (String) -> Unit) {
    val keyboard = LocalSoftwareKeyboardController.current
    val start = {
        keyboard?.hide()
        onStart()
    }
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(
                value = state.target,
                onValueChange = onTarget,
                label = { Text(stringResource(R.string.target_label)) },
                supportingText = { Text(state.error ?: stringResource(R.string.target_help)) },
                isError = state.error != null,
                leadingIcon = { Icon(painterResource(R.drawable.ic_lan), contentDescription = null) },
                singleLine = true,
                enabled = !state.running,
                shape = MaterialTheme.shapes.medium,
                textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { start() }),
                modifier = Modifier.fillMaxWidth(),
            )
            val suggestion = state.suggestion
            if (suggestion != null && !state.running) {
                AssistChip(
                    onClick = { onTarget(suggestion) },
                    label = { Text(stringResource(R.string.suggestion, suggestion)) },
                    leadingIcon = {
                        Icon(painterResource(R.drawable.ic_wifi), contentDescription = null, modifier = Modifier.size(18.dp))
                    },
                )
            }
            if (state.running) {
                Button(
                    onClick = onStop,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                ) {
                    ButtonContent(R.drawable.ic_stop, stringResource(R.string.scan_stop))
                }
            } else {
                Button(
                    onClick = start,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                ) {
                    val label = if (state.scan == null) R.string.scan_start else R.string.scan_again
                    ButtonContent(R.drawable.ic_play, stringResource(label))
                }
            }
        }
    }
}

@Composable
fun RowScope.ButtonContent(icon: Int, label: String) {
    Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
    Spacer(Modifier.width(ButtonDefaults.IconSpacing))
    Text(label)
}

/** Avancement du scan, puis son bilan. */
@Composable
fun ScanStatusCard(scan: ScanSnapshot) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier.animateContentSize(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val found = pluralStringResource(R.plurals.hosts_found, scan.hosts.size, scan.hosts.size)
            val addresses = pluralStringResource(R.plurals.addresses, scan.total, scan.total)
            if (scan.state == ScanState.RUNNING) {
                // Durée écoulée, mise à jour chaque seconde.
                val now by produceState(System.currentTimeMillis(), scan.startedAtMillis) {
                    while (true) {
                        value = System.currentTimeMillis()
                        delay(1000)
                    }
                }
                PhaseStepper(scan.phase)
                Text(
                    when (scan.phase) {
                        ScanPhase.PING -> stringResource(R.string.phase_ping)
                        ScanPhase.PORTS -> stringResource(R.string.phase_ports, scan.scanned, addresses)
                        ScanPhase.DETAILS -> stringResource(R.string.phase_details)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
                val progressModifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(CircleShape)
                if (scan.phase == ScanPhase.PORTS && scan.total > 0) {
                    LinearProgressIndicator(
                        progress = { scan.scanned.toFloat() / scan.total },
                        modifier = progressModifier,
                        strokeCap = StrokeCap.Round,
                        gapSize = 0.dp,
                        drawStopIndicator = {},
                    )
                } else {
                    LinearProgressIndicator(modifier = progressModifier, strokeCap = StrokeCap.Round, gapSize = 0.dp)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        found,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        duration(now - scan.startedAtMillis),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                val done = scan.state == ScanState.DONE
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(
                                if (done) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.errorContainer,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painterResource(if (done) R.drawable.ic_check else R.drawable.ic_stop),
                            contentDescription = null,
                            tint = if (done) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onErrorContainer,
                        )
                    }
                    Column {
                        Text(
                            stringResource(if (done) R.string.scan_done else R.string.scan_cancelled),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            stringResource(R.string.scan_summary, found, addresses),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val finished = scan.finishedAtMillis ?: scan.startedAtMillis
                    StatTile(scan.hosts.size.toString(), stringResource(R.string.stat_devices), Modifier.weight(1f))
                    StatTile(scan.hosts.sumOf { it.openPorts.size }.toString(), stringResource(R.string.stat_ports), Modifier.weight(1f))
                    StatTile(duration(finished - scan.startedAtMillis), stringResource(R.string.stat_duration), Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun duration(millis: Long): String {
    val seconds = (millis / 1000).toInt().coerceAtLeast(0)
    return if (seconds < 60) {
        stringResource(R.string.duration_seconds, seconds)
    } else {
        stringResource(R.string.duration_minutes, seconds / 60, seconds % 60)
    }
}

/** Étapes du scan : faites, en cours, à venir. */
@Composable
private fun PhaseStepper(phase: ScanPhase) {
    val steps = listOf(R.string.step_ping, R.string.step_ports, R.string.step_details)
    Row(verticalAlignment = Alignment.CenterVertically) {
        steps.forEachIndexed { index, label ->
            val done = index < phase.ordinal
            val current = index == phase.ordinal
            val colors = MaterialTheme.colorScheme
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(if (done || current) colors.primary else Color.Transparent)
                    .border(2.dp, if (done || current) colors.primary else colors.outlineVariant, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                if (done) {
                    Icon(painterResource(R.drawable.ic_check), null, tint = colors.onPrimary, modifier = Modifier.size(16.dp))
                } else {
                    Text(
                        "${index + 1}",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (current) colors.onPrimary else colors.onSurfaceVariant,
                    )
                }
            }
            Text(
                stringResource(label),
                style = MaterialTheme.typography.labelMedium,
                color = if (current) colors.onSurface else colors.onSurfaceVariant,
                modifier = Modifier.padding(start = 6.dp),
            )
            if (index < steps.lastIndex) {
                HorizontalDivider(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 8.dp),
                    thickness = 2.dp,
                    color = if (done) colors.primary else colors.outlineVariant,
                )
            }
        }
    }
}

@Composable
private fun StatTile(value: String, label: String, modifier: Modifier = Modifier) {
    Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainer, modifier = modifier) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text(value, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary, maxLines = 1)
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
    }
}

/** Titre des résultats, tri, filtre et familles d'appareils. */
@Composable
fun ResultsToolbar(
    state: ScannerUiState,
    shown: Int,
    kinds: List<Pair<DeviceKind, Int>>,
    onFilter: (String) -> Unit,
    onKind: (DeviceKind?) -> Unit,
    onSort: (SortOrder) -> Unit,
) {
    val total = state.scan?.hosts?.size ?: 0
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                pluralStringResource(R.plurals.hosts_count, shown, shown),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f),
            )
            SortButton(state.sort, onSort)
        }
        FilterField(state.filter, onFilter)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item(key = "all") {
                FilterChip(
                    selected = state.kind == null,
                    onClick = { onKind(null) },
                    label = { Text("${stringResource(R.string.filter_all)} · $total") },
                )
            }
            items(kinds, key = { it.first.name }) { (kind, count) ->
                FilterChip(
                    selected = state.kind == kind,
                    onClick = { onKind(if (state.kind == kind) null else kind) },
                    label = { Text("${kind.label} · $count") },
                    leadingIcon = {
                        Icon(painterResource(kind.icon), contentDescription = null, modifier = Modifier.size(18.dp))
                    },
                )
            }
        }
    }
}

@Composable
private fun SortButton(sort: SortOrder, onSort: (SortOrder) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { expanded = true }) {
            ButtonContent(R.drawable.ic_sort, stringResource(sort.label))
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            SortOrder.entries.forEach { order ->
                DropdownMenuItem(
                    text = { Text(stringResource(order.label)) },
                    onClick = {
                        onSort(order)
                        expanded = false
                    },
                    trailingIcon = {
                        if (order == sort) Icon(painterResource(R.drawable.ic_check), contentDescription = null)
                    },
                )
            }
        }
    }
}

private val SortOrder.label: Int
    get() = when (this) {
        SortOrder.ADDRESS -> R.string.sort_address
        SortOrder.NAME -> R.string.sort_name
        SortOrder.LATENCY -> R.string.sort_latency
        SortOrder.PORTS -> R.string.sort_ports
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
        shape = CircleShape,
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
        ),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
        modifier = Modifier.fillMaxWidth(),
    )
}

/** Accueil avant le premier scan. */
@Composable
fun IdleCard() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Radar(active = false, blips = 7, color = MaterialTheme.colorScheme.primary, modifier = Modifier.size(132.dp))
        Text(stringResource(R.string.idle_title), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Text(
            stringResource(R.string.idle_help),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
fun HelpText(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 16.dp),
    )
}
