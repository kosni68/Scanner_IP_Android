package io.github.kosni68.scannerip.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.Toast
import androidx.core.net.toUri
import io.github.kosni68.scannerip.R

/** Taille maximale d'un texte partagé (les données d'un Intent sont limitées). */
private const val SHARE_MAX_CHARS = 200_000

fun Context.openUrl(url: String) {
    try {
        startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(this, getString(R.string.open_failed, url), Toast.LENGTH_SHORT).show()
    }
}

fun Context.copyText(label: String, text: String) {
    val clipboard = getSystemService(ClipboardManager::class.java) ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
    // Android 13 et suivants confirment eux-mêmes la copie.
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
        Toast.makeText(this, getString(R.string.copied, text.take(40)), Toast.LENGTH_SHORT).show()
    }
}

fun Context.shareText(subject: String, text: String) {
    val send = Intent(Intent.ACTION_SEND)
        .setType("text/plain")
        .putExtra(Intent.EXTRA_SUBJECT, subject)
        .putExtra(Intent.EXTRA_TEXT, text.take(SHARE_MAX_CHARS))
    try {
        startActivity(Intent.createChooser(send, subject))
    } catch (e: ActivityNotFoundException) {
        // Aucune application de partage : rien à faire.
    }
}
