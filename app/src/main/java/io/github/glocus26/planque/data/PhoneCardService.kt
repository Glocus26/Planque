package io.github.glocus26.planque.data

import android.nfc.cardemulation.HostApduService
import android.os.Bundle
import dagger.hilt.android.AndroidEntryPoint
import io.github.glocus26.planque.domain.GameItems
import io.github.glocus26.planque.domain.GameRepository
import io.github.glocus26.planque.domain.PhoneCard
import io.github.glocus26.planque.domain.ServerClock
import javax.inject.Inject

/** Ce téléphone se présente comme une carte, pour inviter au salon ou se faire capturer en jeu. */
@AndroidEntryPoint
class PhoneCardService : HostApduService() {

    @Inject lateinit var games: GameRepository
    @Inject lateinit var items: GameItems
    @Inject lateinit var clock: ServerClock

    override fun processCommandApdu(command: ByteArray, extras: Bundle?): ByteArray {
        val encounters = items.state.value.items?.encounters.orEmpty()
        return PhoneCard.answer(command, PhoneCard.content(games.state.value, encounters, clock.now()))
    }

    override fun onDeactivated(reason: Int) = Unit
}
