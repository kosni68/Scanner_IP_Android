package io.github.kosni68.scannerip.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.kosni68.scannerip.R
import io.github.kosni68.scannerip.core.DeviceKind
import io.github.kosni68.scannerip.core.FactGroup

/** Couleurs d'une famille d'appareils : fond de la pastille et icône. */
data class KindColors(val container: Color, val content: Color)

@get:DrawableRes
val DeviceKind.icon: Int
    get() = when (this) {
        DeviceKind.ROUTER -> R.drawable.ic_router
        DeviceKind.COMPUTER -> R.drawable.ic_computer
        DeviceKind.PHONE -> R.drawable.ic_phone
        DeviceKind.PRINTER -> R.drawable.ic_print
        DeviceKind.CAMERA -> R.drawable.ic_videocam
        DeviceKind.TV -> R.drawable.ic_tv
        DeviceKind.SPEAKER -> R.drawable.ic_speaker
        DeviceKind.NAS -> R.drawable.ic_storage
        DeviceKind.SERVER -> R.drawable.ic_dns
        DeviceKind.SMART_HOME -> R.drawable.ic_home
        DeviceKind.IOT -> R.drawable.ic_memory
        DeviceKind.OTHER -> R.drawable.ic_devices
    }

@get:DrawableRes
val FactGroup.icon: Int
    get() = when (this) {
        FactGroup.IDENTITY -> R.drawable.ic_devices
        FactGroup.NETWORK -> R.drawable.ic_lan
        FactGroup.SERVICES -> R.drawable.ic_dns
        FactGroup.WEB -> R.drawable.ic_language
        FactGroup.MDNS -> R.drawable.ic_wifi
        FactGroup.UPNP -> R.drawable.ic_device_hub
    }

/** Teinte de chaque famille : (fond clair, icône claire, fond sombre, icône sombre). */
private fun DeviceKind.palette(): List<Long> = when (this) {
    DeviceKind.ROUTER -> listOf(0xFFDCE4FF, 0xFF1D3F94, 0xFF203A75, 0xFFB7C8FF)
    DeviceKind.COMPUTER -> listOf(0xFFE4E0FF, 0xFF3D3191, 0xFF35306B, 0xFFCBC3FF)
    DeviceKind.PHONE -> listOf(0xFFC9F1EA, 0xFF00594F, 0xFF0F4A43, 0xFF8FE6D8)
    DeviceKind.PRINTER -> listOf(0xFFFFDFC7, 0xFF7A3B00, 0xFF5A3415, 0xFFFFB98A)
    DeviceKind.CAMERA -> listOf(0xFFFFDAD6, 0xFF8C1D18, 0xFF66201B, 0xFFFFB4AB)
    DeviceKind.TV -> listOf(0xFFF3DCFF, 0xFF62248A, 0xFF4E2766, 0xFFE7B8FF)
    DeviceKind.SPEAKER -> listOf(0xFFFFD9E7, 0xFF8A1C52, 0xFF63233F, 0xFFFFB1CE)
    DeviceKind.NAS -> listOf(0xFFCDEBFF, 0xFF00557A, 0xFF0F4057, 0xFF8ED0FF)
    DeviceKind.SERVER -> listOf(0xFFDFE4EB, 0xFF37474F, 0xFF333C44, 0xFFC4CDD7)
    DeviceKind.SMART_HOME -> listOf(0xFFD0F0C9, 0xFF1F5F1C, 0xFF24461F, 0xFFA8DC9E)
    DeviceKind.IOT -> listOf(0xFFFFE8B3, 0xFF6B4E00, 0xFF4F3D0D, 0xFFF5C84F)
    DeviceKind.OTHER -> listOf(0xFFE4E3E8, 0xFF46464F, 0xFF393A40, 0xFFC8C7CF)
}

fun DeviceKind.colors(dark: Boolean): KindColors {
    val (lightBg, lightFg, darkBg, darkFg) = palette()
    return if (dark) KindColors(Color(darkBg), Color(darkFg)) else KindColors(Color(lightBg), Color(lightFg))
}

/** Pastille arrondie de la famille d'appareils. */
@Composable
fun DeviceAvatar(kind: DeviceKind, size: Dp = 48.dp) {
    val colors = kind.colors(LocalScannerColors.current.dark)
    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(size * 0.32f))
            .background(colors.container),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painterResource(kind.icon),
            contentDescription = kind.label,
            tint = colors.content,
            modifier = Modifier.size(size * 0.52f),
        )
    }
}
