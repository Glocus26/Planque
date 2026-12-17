package io.github.glocus26.planque.ui.lobby

import android.animation.ValueAnimator
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.animation.LinearInterpolator
import androidx.core.animation.doOnEnd
import androidx.core.view.isVisible
import io.github.glocus26.planque.R
import io.github.glocus26.planque.databinding.ItemMemberBinding
import io.github.glocus26.planque.databinding.ViewTeamDrawBinding
import io.github.glocus26.planque.domain.GameMode
import io.github.glocus26.planque.domain.GameState
import io.github.glocus26.planque.domain.Player
import io.github.glocus26.planque.domain.Role
import io.github.glocus26.planque.domain.TeamDraw
import io.github.glocus26.planque.ui.common.CenteredRowsLayout
import io.github.glocus26.planque.ui.common.HexagonDrawable

/** Le tirage au sort en plein écran : les camps se disputent le joueur, puis le sien s'affiche. */
class TeamDrawOverlay(private val binding: ViewTeamDrawBinding, private val onDone: () -> Unit) {

    private var animator: ValueAnimator? = null
    private var shown: Long? = null
    private val others = mutableListOf<ItemMemberBinding>()

    val isVisible: Boolean get() = binding.root.isVisible

    init {
        binding.drawResult.setOnClickListener { onDone() }
        // Rien derrière ne doit réagir pendant l'animation.
        binding.root.setOnClickListener {}
    }

    /** [draw] : heure du tirage ; null pour fermer. [elapsed] : temps écoulé depuis. */
    fun show(draw: Long?, elapsed: Long, game: GameState.Joined) {
        if (draw == shown) return
        stop()
        shown = draw
        binding.root.isVisible = draw != null
        val self = game.self
        if (draw == null || self == null) return
        prepare(self, game)
        if (elapsed >= TeamDraw.DURATION || !ValueAnimator.areAnimatorsEnabled()) {
            reveal(self, game, flash = false)
            return
        }
        binding.drawSpin.isVisible = true
        binding.drawResult.isVisible = false
        animator = ValueAnimator.ofFloat(elapsed.toFloat(), TeamDraw.DURATION.toFloat()).apply {
            duration = TeamDraw.DURATION - elapsed.coerceAtLeast(0)
            interpolator = LinearInterpolator()
            addUpdateListener { spin((it.animatedValue as Float).toLong()) }
            doOnEnd { if (shown == draw) reveal(self, game, flash = true) }
            start()
        }
    }

    /** À appeler quand l'écran disparaît. */
    fun stop() {
        shown = null
        animator?.cancel()
        animator = null
        binding.drawFlash.animate().cancel()
    }

    private fun prepare(self: Player, game: GameState.Joined) {
        binding.drawSelf.showPlayer(self, null)
        binding.drawSelf.badge.isVisible = false
        binding.drawSelf.name.setText(R.string.lobby_you)
        binding.drawSelf.name.setTextColor(binding.root.context.getColor(R.color.night))
        others.clear()
        others += binding.drawOthers.fill(game.lobby.players.filter { it.id != self.id })
    }

    private var flips = -1

    private fun spin(elapsed: Long) {
        binding.drawSplit.split = TeamDraw.split(elapsed)
        val now = TeamDraw.flips(elapsed)
        if (now == flips) return
        flips = now
        val context = binding.root.context
        (listOf(binding.drawSelf) + others).forEachIndexed { index, member ->
            val role = if ((now + index) % 2 == 0) Role.HUNTER else Role.FUGITIVE
            member.hexagon.background =
                HexagonDrawable(context, context.getColor(R.color.night), context.getColor(role.colorRes), borderDp = 4f)
        }
    }

    private fun reveal(self: Player, game: GameState.Joined, flash: Boolean) {
        val role = self.role ?: return
        val context = binding.root.context
        val hunter = role == Role.HUNTER
        val mates = game.lobby.players.filter { it.id != self.id && it.role == role }
        binding.drawSpin.isVisible = false
        binding.drawResult.isVisible = true
        binding.drawResult.setBackgroundColor(context.getColor(role.colorRes))
        binding.drawIcon.setImageResource(if (hunter) R.drawable.ic_target else R.drawable.ic_runner)
        binding.drawTitle.setText(
            when {
                !hunter -> R.string.draw_fugitive
                game.lobby.settings.mode == GameMode.INFECTED -> R.string.draw_infected
                else -> R.string.draw_hunter
            },
        )
        binding.drawWith.setText(if (mates.isEmpty()) R.string.draw_alone else R.string.draw_with)
        binding.drawMates.fill(mates)
        if (!flash) return
        binding.root.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        binding.drawFlash.alpha = 1f
        binding.drawFlash.animate().alpha(0f).setDuration(FLASH_MILLIS)
    }

    /** Au-delà d'une ligne ou deux, les autres se comptent. */
    private fun CenteredRowsLayout.fill(players: List<Player>): List<ItemMemberBinding> {
        removeAllViews()
        val context = context
        val named = if (players.size > MAX_SHOWN) players.take(MAX_SHOWN - 1) else players
        val members = named.map { player ->
            ItemMemberBinding.inflate(LayoutInflater.from(context), this, true).apply {
                showPlayer(player, null)
                badge.isVisible = false
                status.isVisible = false
                name.setTextColor(context.getColor(R.color.night))
                hexagon.background = HexagonDrawable(context, context.getColor(R.color.night))
                hexagon.setTextColor(context.getColor(R.color.text_primary))
            }
        }
        if (named.size == players.size) return members
        return members + ItemMemberBinding.inflate(LayoutInflater.from(context), this, true).apply {
            hexagon.text = context.getString(R.string.draw_more, players.size - named.size)
            hexagon.setTextColor(context.getColor(R.color.text_primary))
            hexagon.background = HexagonDrawable(context, context.getColor(R.color.night))
            badge.isVisible = false
            status.isVisible = false
            name.text = null
        }
    }

    private companion object {
        const val MAX_SHOWN = 8
        const val FLASH_MILLIS = 450L
    }
}
