package io.github.kosni68.scannerip.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import io.github.kosni68.scannerip.R
import io.github.kosni68.scannerip.core.DeviceKind
import io.github.kosni68.scannerip.core.Fact
import io.github.kosni68.scannerip.core.FactGroup
import io.github.kosni68.scannerip.core.FactSection
import io.github.kosni68.scannerip.core.Host
import io.github.kosni68.scannerip.core.factSections
import io.github.kosni68.scannerip.core.report

/** Fiche complète d'un appareil, mise à jour au fil de l'identification. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun HostDetailsSheet(host: Host, kind: DeviceKind, isSelf: Boolean, isGateway: Boolean, onDismiss: () -> Unit) {
    val context = LocalContext.current
    // Fiche ouverte en entier, sans état intermédiaire.
    val sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))
    val sections = remember(host) { host.factSections() }
    val ip = host.ip.toString()
    val clipLabel = stringResource(R.string.clip_label)
    val shareSubject = stringResource(R.string.share_host_subject, ip)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        LazyColumn(
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "header") {
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    DeviceAvatar(kind, size = 64.dp)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            host.displayName ?: stringResource(R.string.unknown_device),
                            style = MaterialTheme.typography.headlineSmall,
                        )
                        Text(
                            ip,
                            style = MaterialTheme.typography.bodyLarge,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        FlowRow(
                            modifier = Modifier.padding(top = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (isSelf) Tag(stringResource(R.string.badge_self), highlighted = true)
                            if (isGateway) Tag(stringResource(R.string.badge_gateway), highlighted = true)
                            (host.hint?.label ?: kind.label).let {
                                val colors = kind.colors(LocalScannerColors.current.dark)
                                Tag(it, highlighted = false, color = colors.container)
                            }
                            LatencyPill(host.latencyMs)
                        }
                    }
                }
            }
            item(key = "actions") {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    host.webUrl?.let { url ->
                        Button(onClick = { context.openUrl(url) }) {
                            ButtonContent(R.drawable.ic_open, stringResource(R.string.action_open))
                        }
                    }
                    FilledTonalButton(onClick = { context.copyText(clipLabel, ip) }) {
                        ButtonContent(R.drawable.ic_copy, stringResource(R.string.action_copy))
                    }
                    OutlinedButton(
                        onClick = { context.shareText(shareSubject, host.report()) },
                    ) {
                        ButtonContent(R.drawable.ic_share, stringResource(R.string.action_share))
                    }
                }
            }
            items(sections) { section -> SectionCard(section) }
            item(key = "hint") {
                Text(
                    stringResource(R.string.details_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun SectionCard(section: FactSection) {
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(bottom = 4.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painterResource(section.group.icon),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Text(section.title, style = MaterialTheme.typography.titleSmall)
            }
            section.facts.forEach { fact -> FactRow(fact, port = section.group == FactGroup.SERVICES) }
        }
    }
}

/** Libellé et valeur ; un appui copie la valeur. */
@Composable
private fun FactRow(fact: Fact, port: Boolean) {
    val context = LocalContext.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.small)
            .clickable { context.copyText(fact.label, fact.value) }
            .padding(vertical = 4.dp, horizontal = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = if (port) Alignment.CenterVertically else Alignment.Top,
    ) {
        if (port) {
            Box(Modifier.width(64.dp)) {
                Surface(shape = MaterialTheme.shapes.extraSmall, color = MaterialTheme.colorScheme.secondaryContainer) {
                    Text(
                        fact.label,
                        style = MaterialTheme.typography.labelMedium,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            }
        } else {
            Text(
                fact.label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .width(112.dp)
                    .padding(top = 2.dp),
            )
        }
        Text(
            fact.value,
            style = MaterialTheme.typography.bodyMedium,
            fontFamily = if (fact.monospace) FontFamily.Monospace else null,
            modifier = Modifier.weight(1f),
        )
    }
}
