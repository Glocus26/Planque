package io.github.glocus26.planque.ui.game

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.text.format.DateUtils
import androidx.core.os.bundleOf
import androidx.fragment.app.Fragment
import io.github.glocus26.planque.R
import io.github.glocus26.planque.domain.Agent
import io.github.glocus26.planque.domain.GameState
import io.github.glocus26.planque.domain.Item
import io.github.glocus26.planque.domain.Mission
import io.github.glocus26.planque.domain.Player
import io.github.glocus26.planque.domain.Role
import io.github.glocus26.planque.ui.agent.iconRes
import io.github.glocus26.planque.ui.agent.powerText
import io.github.glocus26.planque.ui.common.CardButton
import io.github.glocus26.planque.ui.common.CardLine
import io.github.glocus26.planque.ui.common.facts
import io.github.glocus26.planque.ui.common.navigateFrom
import io.github.glocus26.planque.ui.common.showCard
import io.github.glocus26.planque.ui.mission.MissionFragment
import io.github.glocus26.planque.ui.mission.MissionViewModel
import io.github.glocus26.planque.ui.voice.VoiceDock

/** Ce qui s'ouvre par-dessus la partie : fenêtres et autres écrans. */
class GameDialogs(
    private val fragment: Fragment,
    private val viewModel: GameViewModel,
    private val voice: VoiceDock,
) {
    private val context: Context get() = fragment.requireContext()

    fun menu(game: GameState.Joined, over: Boolean, hint: String) {
        val voiceLine = CardLine(R.drawable.ic_mic_off, text(R.string.voice_leave)) { voice.setJoined(false) }
        val pauseLine = CardLine(
            R.drawable.ic_pause,
            text(R.string.pause_menu),
            text(R.string.pause_menu_detail),
            onClick = viewModel::pause,
        )
        val captureLine = CardLine(
            R.drawable.ic_lock,
            text(R.string.force_capture),
            text(R.string.force_capture_menu),
        ) { chooseSuspect(game) }
        val leaveLine = if (game.isHost) {
            CardLine(R.drawable.ic_stop, text(R.string.game_stop), text(R.string.game_stop_menu), R.color.danger) { confirmStop() }
        } else {
            CardLine(R.drawable.ic_exit, text(R.string.lobby_leave), color = R.color.danger) { confirmLeave() }
        }
        context.showCard(
            icon = R.drawable.ic_info,
            title = text(R.string.game_hint_show),
            text = hint,
            lines = listOfNotNull(
                voiceLine.takeIf { voice.isJoined && !over },
                pauseLine.takeUnless { over },
                captureLine.takeIf { game.isHost && !over && game.suspects.isNotEmpty() },
                // À la fin, l'hôte a déjà le bouton de retour au salon.
                leaveLine.takeUnless { over && game.isHost },
            ),
        )
    }

    private fun chooseSuspect(game: GameState.Joined) = context.showCard(
        icon = R.drawable.ic_lock,
        title = text(R.string.force_capture),
        text = text(R.string.force_capture_choose),
        lines = game.suspects.map { player ->
            CardLine(R.drawable.ic_person, player.nickname) { confirmCapture(player) }
        },
        cancel = CardButton(R.string.force_capture_cancel),
    )

    private fun confirmCapture(player: Player) = context.showCard(
        icon = R.drawable.ic_lock,
        title = fragment.getString(R.string.force_capture_title, player.nickname),
        text = text(R.string.force_capture_detail),
        color = R.color.danger,
        cancel = CardButton(R.string.force_capture_cancel),
        confirm = CardButton(R.string.force_capture_confirm) { viewModel.forceCapture(player.id) },
    )

    fun safety() = context.showCard(
        icon = R.drawable.ic_shield,
        title = text(R.string.rules_safety_title),
        lines = listOf(
            CardLine(R.drawable.ic_eye, text(R.string.safety_road), text(R.string.safety_road_detail)),
            CardLine(R.drawable.ic_house, text(R.string.safety_private), text(R.string.safety_private_detail)),
            CardLine(R.drawable.ic_pause, text(R.string.safety_pause), text(R.string.safety_pause_detail)),
        ),
        confirm = CardButton(R.string.safety_read, viewModel::onSafetyRead),
        cancelable = false,
    )

    fun power(agent: Agent, role: Role, ultimate: Boolean) {
        val power = agent.powerText(role, ultimate)
        context.showCard(
            icon = if (ultimate) R.drawable.ic_bolt else agent.iconRes,
            title = text(power.name),
            text = text(power.effect),
            facts = context.facts(power.facts),
            cancel = CardButton(R.string.item_keep),
            confirm = CardButton(R.string.item_use) { viewModel.usePower(ultimate) },
        )
    }

    fun items(owned: List<Item>) {
        if (owned.size == 1) {
            item(owned.single())
            return
        }
        context.showCard(
            icon = R.drawable.ic_bag,
            title = text(R.string.items_title),
            color = R.color.item,
            lines = owned.map { item ->
                CardLine(item.kind.iconRes, text(item.kind.nameRes), text(item.kind.effectRes), R.color.item) { item(item) }
            },
        )
    }

    private fun item(item: Item) = context.showCard(
        icon = item.kind.iconRes,
        title = text(item.kind.nameRes),
        text = text(item.kind.effectRes),
        facts = context.facts(item.kind.factsRes),
        color = R.color.item,
        cancel = CardButton(R.string.item_keep),
        confirm = CardButton(R.string.item_use) { viewModel.use(item) },
    )

    fun confirmSkip() = context.showCard(
        icon = R.drawable.ic_release,
        title = text(R.string.game_skip_title),
        text = text(R.string.game_skip_detail),
        cancel = CardButton(R.string.game_skip_wait),
        confirm = CardButton(R.string.game_skip_short, viewModel::skipHeadStart),
    )

    fun stopOrLeave(isHost: Boolean) = if (isHost) confirmStop() else confirmLeave()

    private fun confirmStop() = context.showCard(
        icon = R.drawable.ic_stop,
        title = text(R.string.game_stop_title),
        text = text(R.string.game_stop_detail),
        color = R.color.danger,
        cancel = CardButton(R.string.game_continue),
        confirm = CardButton(R.string.game_stop_short, viewModel::stop),
    )

    private fun confirmLeave() = context.showCard(
        icon = R.drawable.ic_exit,
        title = text(R.string.lobby_leave_title),
        text = text(R.string.game_leave_detail),
        color = R.color.danger,
        cancel = CardButton(R.string.lobby_stay),
        confirm = CardButton(R.string.game_leave_short, viewModel::leave),
    )

    fun results(game: GameState.Joined) {
        val lobby = game.lobby
        val release = lobby.timeline?.releaseAt ?: return
        // Les meilleurs chasseurs, puis les fugitifs restés libres le plus longtemps.
        val players = lobby.players
            .sortedWith(compareByDescending<Player> { it.catches }.thenByDescending { it.capturedAt ?: Long.MAX_VALUE })
        context.showCard(
            icon = R.drawable.ic_trophy,
            title = text(R.string.result_title),
            lines = players.map { player ->
                CardLine(
                    icon = when {
                        player.role == Role.HUNTER -> R.drawable.ic_target
                        player.capturedAt != null -> R.drawable.ic_lock
                        else -> R.drawable.ic_exit
                    },
                    text = player.nickname,
                    detail = outcome(player, release),
                    color = if (player.role == Role.HUNTER) R.color.hunter else R.color.fugitive,
                )
            },
            cancel = CardButton(R.string.result_close),
            confirm = CardButton(R.string.replay_short) {
                fragment.navigateFrom(R.id.gameFragment, R.id.action_game_to_replay)
            },
        )
    }

    private fun outcome(player: Player, release: Long): String {
        val captured = player.capturedAt?.let {
            val after = ((it - release) / 1000).coerceAtLeast(0)
            fragment.getString(R.string.result_captured, DateUtils.formatElapsedTime(after))
        }
        val free = text(R.string.result_free).takeIf { player.role == Role.FUGITIVE && captured == null }
        val catches = fragment.resources.getQuantityString(R.plurals.result_catches, player.catches, player.catches)
            .takeIf { player.catches > 0 || (captured == null && free == null) }
        return listOfNotNull(captured, free, catches).joinToString()
    }

    /** Ouvre le clavier d'appel, numéro prêt : c'est le joueur qui appelle. */
    fun callForHelp() {
        try {
            fragment.startActivity(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", EMERGENCY, null)))
        } catch (_: ActivityNotFoundException) {
            context.showCard(
                icon = R.drawable.ic_warning,
                title = text(R.string.pause_call),
                text = text(R.string.pause_no_phone),
                color = R.color.danger,
                cancel = CardButton(R.string.result_close),
            )
        }
    }

    fun openCapture() = fragment.navigateFrom(R.id.gameFragment, R.id.action_game_to_capture)

    fun openMission(mission: Mission, hunter: Boolean) = fragment.navigateFrom(
        R.id.gameFragment,
        R.id.action_game_to_mission,
        bundleOf(MissionViewModel.MISSION_ID to mission.id, MissionFragment.HUNTER to hunter),
    )

    private fun text(id: Int): String = fragment.getString(id)

    private companion object {
        /** Numéro d'urgence européen. */
        const val EMERGENCY = "112"
    }
}
