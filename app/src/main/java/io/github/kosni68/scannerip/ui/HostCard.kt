package io.github.kosni68.scannerip.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.kosni68.scannerip.R
import io.github.kosni68.scannerip.core.DeviceKind
import io.github.kosni68.scannerip.core.Host
import io.github.kosni68.scannerip.core.formatLatency

/** Nombre de ports montrés sur la carte ; les autres sont dans la fiche. */
private const val CARD_PORTS = 5

/** Carte d'un appareil : type, nom, adresse, modèle, système, temps de réponse et ports. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HostCard(
    host: Host,
    kind: DeviceKind,
    isSelf: Boolean,
    isGateway: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val name = host.displayName
    Card(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Row(Modifier.padding(14.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            DeviceAvatar(kind)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        name ?: host.ip.toString(),
                        style = MaterialTheme.typography.titleMedium,
                        fontFamily = if (name == null) FontFamily.Monospace else null,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    LatencyPill(host.latencyMs)
                }
                if (name != null) {
                    Text(
                        host.ip.toString(),
                        style = MaterialTheme.typography.bodyMedium,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                val summary = listOfNotNull(
                    host.hint?.label ?: kind.takeIf { isGateway || isSelf }?.label,
                    host.model,
                    host.os?.name,
                ).distinct().joinToString(" · ")
                if (summary.isNotEmpty()) {
                    Text(
                        summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val hidden = (host.openPorts.size - CARD_PORTS).coerceAtLeast(0)
                if (isSelf || isGateway || host.openPorts.isNotEmpty()) {
                    FlowRow(
                        modifier = Modifier.padding(top = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (isSelf) Tag(stringResource(R.string.badge_self), highlighted = true)
                        if (isGateway) Tag(stringResource(R.string.badge_gateway), highlighted = true)
                        host.openPorts.take(CARD_PORTS).forEach { Tag("${it.service} ${it.port}", highlighted = false) }
                        if (hidden > 0) Tag(stringResource(R.string.more_ports, hidden), highlighted = false)
                    }
                }
            }
        }
    }
}

/** Temps de réponse sur une pastille colorée : vert, orange ou rouge. */
@Composable
fun LatencyPill(ms: Double?) {
    val extra = LocalScannerColors.current
    val color = when {
        ms == null -> MaterialTheme.colorScheme.outline
        ms < 20 -> extra.good
        ms < 100 -> extra.fair
        else -> extra.poor
    }
    Surface(shape = CircleShape, color = color.copy(alpha = 0.14f)) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Box(
                Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(color),
            )
            Text(
                ms?.let(::formatLatency) ?: stringResource(R.string.latency_none),
                style = MaterialTheme.typography.labelSmall,
                color = color,
            )
        }
    }
}

@Composable
fun Tag(text: String, highlighted: Boolean, color: Color? = null) {
    Surface(
        shape = MaterialTheme.shapes.extraSmall,
        color = color ?: if (highlighted) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = if (highlighted) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}
