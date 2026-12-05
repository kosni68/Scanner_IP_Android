package io.github.kosni68.scannerip.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.kosni68.scannerip.R
import io.github.kosni68.scannerip.ScannerUiState
import io.github.kosni68.scannerip.ScannerViewModel
import io.github.kosni68.scannerip.core.ScanState
import io.github.kosni68.scannerip.core.report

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
    val context = LocalContext.current
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleLarge)
                        Text(
                            stringResource(R.string.app_tagline),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                actions = {
                    val scan = state.scan
                    if (scan != null && scan.hosts.isNotEmpty() && !state.running) {
                        val subject = stringResource(R.string.share_subject, scan.target)
                        IconButton(onClick = { context.shareText(subject, scan.report()) }) {
                            Icon(painterResource(R.drawable.ic_share), contentDescription = stringResource(R.string.share_results))
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                ),
                scrollBehavior = scrollBehavior,
            )
        },
    ) { padding ->
        ScannerContent(state, padding, viewModel, onStart)
    }
    state.selectedHost?.let { host ->
        HostDetailsSheet(
            host = host,
            kind = state.kindOf(host),
            isSelf = host.ip == state.network?.address,
            isGateway = host.ip == state.network?.gateway,
            onDismiss = viewModel::dismissDetails,
        )
    }
}

@Composable
private fun ScannerContent(state: ScannerUiState, padding: PaddingValues, viewModel: ScannerViewModel, onStart: () -> Unit) {
    val scan = state.scan
    val found = scan?.hosts.orEmpty()
    val shown = remember(state) { state.shownHosts() }
    val kinds = remember(state.scan, state.network) { state.kindCounts() }
    val direction = LocalLayoutDirection.current
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .consumeWindowInsets(padding)
            .imePadding(),
        contentPadding = PaddingValues(
            start = padding.calculateStartPadding(direction) + 16.dp,
            top = padding.calculateTopPadding() + 4.dp,
            end = padding.calculateEndPadding(direction) + 16.dp,
            bottom = padding.calculateBottomPadding() + 24.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "network") { NetworkHero(state.network, state.running, found.size) }
        item(key = "target") { TargetCard(state, onStart, viewModel::stop, viewModel::setTarget) }
        if (scan == null) {
            item(key = "idle") { IdleCard() }
            return@LazyColumn
        }
        item(key = "status") { ScanStatusCard(scan) }
        if (found.isNotEmpty()) {
            item(key = "toolbar") {
                ResultsToolbar(state, shown.size, kinds, viewModel::setFilter, viewModel::setKind, viewModel::setSort)
            }
        } else if (scan.state == ScanState.DONE) {
            item(key = "empty") { HelpText(stringResource(R.string.no_hosts)) }
        }
        items(shown, key = { it.ip.bits }) { host ->
            HostCard(
                host = host,
                kind = state.kindOf(host),
                isSelf = host.ip == state.network?.address,
                isGateway = host.ip == state.network?.gateway,
                onClick = { viewModel.select(host) },
                modifier = Modifier.animateItem(),
            )
        }
        if (found.isNotEmpty() && shown.isEmpty()) {
            item(key = "no-match") { HelpText(stringResource(R.string.filter_empty)) }
        }
    }
}
