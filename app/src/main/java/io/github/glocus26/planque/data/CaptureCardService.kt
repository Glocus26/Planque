package io.github.glocus26.planque.data

import android.nfc.cardemulation.HostApduService
import android.os.Bundle
import dagger.hilt.android.AndroidEntryPoint
import io.github.glocus26.planque.domain.CaptureApdu
import io.github.glocus26.planque.domain.GameItems
import io.github.glocus26.planque.domain.ServerClock
import javax.inject.Inject

/** Le téléphone du fugitif se présente comme une carte, et ne répond que pendant un contact. */
@AndroidEntryPoint
class CaptureCardService : HostApduService() {

    @Inject lateinit var items: GameItems
    @Inject lateinit var clock: ServerClock

    override fun processCommandApdu(command: ByteArray, extras: Bundle?): ByteArray {
        val code = items.state.value.items?.encounters.orEmpty()
            .filter { it.expiresAt > clock.now() }
            .firstNotNullOfOrNull { it.code }
        return if (code != null && CaptureApdu.isRequest(command)) CaptureApdu.answer(code) else CaptureApdu.refusal
    }

    override fun onDeactivated(reason: Int) = Unit
}
