package io.github.kosni68.scannerip

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.kosni68.scannerip.core.DeviceKind
import io.github.kosni68.scannerip.core.Host
import io.github.kosni68.scannerip.core.Ipv4
import io.github.kosni68.scannerip.core.NetworkScanner
import io.github.kosni68.scannerip.core.ScanOptions
import io.github.kosni68.scannerip.core.ScanSnapshot
import io.github.kosni68.scannerip.core.ScanState
import io.github.kosni68.scannerip.core.TargetException
import io.github.kosni68.scannerip.core.parseTarget
import io.github.kosni68.scannerip.core.suggestedTarget
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Ordre d'affichage des appareils. */
enum class SortOrder { ADDRESS, NAME, LATENCY, PORTS }

data class ScannerUiState(
    /** Adresses à analyser, telles que saisies. */
    val target: String = "",
    val network: LocalNetwork? = null,
    val scan: ScanSnapshot? = null,
    /** Cible refusée. */
    val error: String? = null,
    val filter: String = "",
    /** Famille d'appareils affichée ; `null` : toutes. */
    val kind: DeviceKind? = null,
    val sort: SortOrder = SortOrder.ADDRESS,
    /** Appareil dont la fiche est ouverte. */
    val selected: Ipv4? = null,
) {
    val running: Boolean get() = scan?.state == ScanState.RUNNING

    /** Réseau du téléphone proposé, s'il diffère de la cible saisie. */
    val suggestion: String?
        get() = network?.let { suggestedTarget(it.address, it.prefix) }?.takeIf { it != target.trim() }

    /** Famille d'un appareil ; la passerelle et le téléphone sont reconnus d'office. */
    fun kindOf(host: Host): DeviceKind = when (host.ip) {
        network?.gateway -> DeviceKind.ROUTER
        network?.address -> DeviceKind.PHONE
        else -> host.hint?.kind ?: DeviceKind.OTHER
    }

    /** Appareils affichés : filtrés puis triés. */
    fun shownHosts(): List<Host> {
        val hosts = scan?.hosts.orEmpty().filter { it.matches(filter) && (kind == null || kindOf(it) == kind) }
        return when (sort) {
            SortOrder.ADDRESS -> hosts
            SortOrder.NAME -> hosts.sortedWith(compareBy(nullsLast<String>()) { it.displayName?.lowercase() })
            SortOrder.LATENCY -> hosts.sortedWith(compareBy(nullsLast<Double>()) { it.latencyMs })
            SortOrder.PORTS -> hosts.sortedByDescending { it.openPorts.size }
        }
    }

    /** Nombre d'appareils par famille, dans l'ordre des familles. */
    fun kindCounts(): List<Pair<DeviceKind, Int>> =
        scan?.hosts.orEmpty().groupingBy { kindOf(it) }.eachCount().toList().sortedBy { it.first.ordinal }

    val selectedHost: Host? get() = selected?.let { ip -> scan?.hosts?.firstOrNull { it.ip == ip } }
}

class ScannerViewModel(application: Application) : AndroidViewModel(application) {
    private val scanner = NetworkScanner(ScanOptions(userAgent = "ScannerIP-Android"))
    private val _state = MutableStateFlow(ScannerUiState())
    val state: StateFlow<ScannerUiState> = _state.asStateFlow()
    private var job: Job? = null

    init {
        refreshNetwork()
    }

    /** Relit le réseau du téléphone ; la cible vide reçoit le réseau proposé. */
    fun refreshNetwork() {
        val network = getApplication<Application>().localNetwork()
        _state.update { state ->
            val target = state.target.ifBlank { network?.let { suggestedTarget(it.address, it.prefix) }.orEmpty() }
            state.copy(network = network, target = target)
        }
    }

    fun setTarget(value: String) = _state.update { it.copy(target = value, error = null) }

    fun setFilter(value: String) = _state.update { it.copy(filter = value) }

    fun setKind(value: DeviceKind?) = _state.update { it.copy(kind = value) }

    fun setSort(value: SortOrder) = _state.update { it.copy(sort = value) }

    fun select(host: Host) = _state.update { it.copy(selected = host.ip) }

    fun dismissDetails() = _state.update { it.copy(selected = null) }

    fun start() {
        if (job?.isActive == true) return
        refreshNetwork()
        val target = state.value.target.trim()
        val addresses = try {
            parseTarget(target)
        } catch (e: TargetException) {
            _state.update { it.copy(error = e.message) }
            return
        }
        val network = state.value.network
        // Serveurs DNS annoncés par le Wi-Fi, puis la passerelle (la box).
        val dnsServers = (network?.dnsServers.orEmpty() + listOfNotNull(network?.gateway)).distinct()
        _state.update {
            it.copy(error = null, filter = "", kind = null, selected = null, scan = ScanSnapshot.starting(target, addresses.size))
        }
        job = viewModelScope.launch {
            try {
                scanner.scan(target, addresses, dnsServers, localAddress = network?.address) { snapshot ->
                    // Après l'arrêt, les dernières sondes en cours ne publient plus rien.
                    if (isActive) _state.update { it.copy(scan = snapshot) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val message = getApplication<Application>().getString(R.string.scan_failed, e.message ?: e.javaClass.simpleName)
                _state.update { it.copy(error = message, scan = it.scan?.interrupted()) }
            }
        }
    }

    /** Arrête le scan ; l'écran l'indique tout de suite, sans attendre la fin des sondes en cours. */
    fun stop() {
        val job = job?.takeIf { it.isActive } ?: return
        job.cancel()
        _state.update { it.copy(scan = it.scan?.interrupted()) }
    }

    fun permissionDenied() {
        _state.update { it.copy(error = getApplication<Application>().getString(R.string.permission_denied)) }
    }
}

private fun ScanSnapshot.interrupted(): ScanSnapshot =
    if (state == ScanState.RUNNING) copy(state = ScanState.CANCELLED, finishedAtMillis = System.currentTimeMillis()) else this
