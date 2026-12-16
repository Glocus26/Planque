package io.github.glocus26.planque.ui.common

import android.app.Activity
import android.content.ComponentName
import android.content.pm.PackageManager
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.nfc.cardemulation.CardEmulation
import android.nfc.tech.IsoDep
import androidx.fragment.app.Fragment
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import io.github.glocus26.planque.data.PhoneCardService
import io.github.glocus26.planque.domain.PhoneCard
import java.io.IOException

/** Faux sans NFC, ou s'il est éteint. */
val Fragment.isNfcOn: Boolean get() = NfcAdapter.getDefaultAdapter(requireContext())?.isEnabled == true

/** Tant que l'écran est devant, lit les téléphones approchés. [onRead] reçoit ce que montrerait leur QR code. */
fun Fragment.readPhones(onRead: (String) -> Unit) = lifecycle.addObserver(
    object : DefaultLifecycleObserver {
        override fun onResume(owner: LifecycleOwner) {
            val nfc = NfcAdapter.getDefaultAdapter(requireContext())?.takeIf { it.isEnabled } ?: return
            val flags = NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_NFC_B or
                NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK
            nfc.enableReaderMode(
                requireActivity(),
                // Appelé hors du fil principal, pour chaque téléphone ou carte approché.
                { tag -> read(tag)?.let { content -> view?.post { if (isResumed) onRead(content) } } },
                flags,
                null,
            )
        }

        override fun onPause(owner: LifecycleOwner) {
            NfcAdapter.getDefaultAdapter(requireContext())?.disableReaderMode(requireActivity())
        }
    },
)

/** null si ce n'est pas Planque, ou si les téléphones se sont éloignés trop tôt : le joueur recommence. */
private fun read(tag: Tag): String? = try {
    IsoDep.get(tag)?.use { link ->
        link.connect()
        PhoneCard.read(link.transceive(PhoneCard.request))
    }
} catch (_: IOException) {
    null
} catch (_: SecurityException) {
    // Android refuse un téléphone déjà éloigné.
    null
}

/** Planque ouverte répond elle-même, même si une autre version installée connaît la même carte. */
fun Activity.preferPhoneCard(preferred: Boolean) {
    if (!packageManager.hasSystemFeature(PackageManager.FEATURE_NFC_HOST_CARD_EMULATION)) return
    val cards = CardEmulation.getInstance(NfcAdapter.getDefaultAdapter(this) ?: return)
    if (preferred) {
        cards.setPreferredService(this, ComponentName(this, PhoneCardService::class.java))
    } else {
        cards.unsetPreferredService(this)
    }
}
