package io.github.kosni68.scannerip

import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import io.github.kosni68.scannerip.ui.ScannerScreen
import io.github.kosni68.scannerip.ui.ScannerTheme

/** Autorisation d'accès aux appareils du réseau local, exigée depuis Android 17 (API 37). */
private const val LOCAL_NETWORK_PERMISSION = "android.permission.ACCESS_LOCAL_NETWORK"
private const val LOCAL_NETWORK_PERMISSION_SDK = 37

class MainActivity : ComponentActivity() {
    private val viewModel: ScannerViewModel by viewModels()

    private val localNetworkPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) viewModel.start() else viewModel.permissionDenied()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            ScannerTheme {
                ScannerScreen(viewModel, onStart = ::startScan)
            }
        }
    }

    private fun startScan() {
        val needsPermission = Build.VERSION.SDK_INT >= LOCAL_NETWORK_PERMISSION_SDK &&
            checkSelfPermission(LOCAL_NETWORK_PERMISSION) != PackageManager.PERMISSION_GRANTED
        if (needsPermission) localNetworkPermission.launch(LOCAL_NETWORK_PERMISSION) else viewModel.start()
    }
}
