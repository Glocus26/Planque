package io.github.glocus26.planque.ui.plus

import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import androidx.core.view.children
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import io.github.glocus26.planque.R
import io.github.glocus26.planque.databinding.ViewPlusUnlockBinding
import io.github.glocus26.planque.ui.common.HexagonDrawable
import io.github.glocus26.planque.ui.common.irisColors
import io.github.glocus26.planque.ui.common.setIris

/** La fête du déblocage : le badge éclate, puis les trois agents se retournent un par un. */
class PlusUnlock(private val binding: ViewPlusUnlockBinding, private val behind: View) {

    private val context = binding.root.context
    private val haptics = PlusHaptics(context)

    fun show(onShown: () -> Unit, onContinue: () -> Unit) {
        binding.root.isVisible = true
        behind.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        binding.unlockAgents.removeAllViews()
        binding.unlockAgents.addPlusAgents()
        binding.unlockTitle.setIris(true)
        binding.unlockBadge.background = HexagonDrawable(
            context,
            context.getColor(R.color.surface),
            context.getColor(R.color.iris_violet),
            borderDp = 5f,
            borderColors = context.irisColors(),
        )
        binding.unlockContinue.setOnClickListener { onContinue() }

        binding.root.alpha = 0f
        binding.root.animate().alpha(1f).setDuration(180).withEndAction(onShown).start()
        binding.unlockBurst.play(BADGE_AT)
        binding.unlockBadge.scaleX = 0f
        binding.unlockBadge.scaleY = 0f
        binding.unlockBadge.animate().scaleX(1f).scaleY(1f).setStartDelay(BADGE_AT).setDuration(520)
            .setInterpolator(OvershootInterpolator(2.4f)).withStartAction { haptics.accepted() }.start()
        for (text in listOf(binding.unlockTitle, binding.unlockDetail)) appear(text, TITLE_AT)
        binding.unlockAgents.children.forEachIndexed { index, card ->
            card.rotationY = -90f
            card.alpha = 0f
            card.animate().rotationY(0f).alpha(1f).setStartDelay(AGENTS_AT + index * AGENT_MILLIS).setDuration(420)
                .setInterpolator(OvershootInterpolator(1.6f)).withStartAction { haptics.tick() }.start()
        }
        binding.unlockContinue.isInvisible = true
        appear(binding.unlockContinue, AGENTS_AT + 3 * AGENT_MILLIS + 200)
    }

    fun hide() {
        behind.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
        binding.root.animate().alpha(0f).setDuration(220).withEndAction { binding.root.isVisible = false }.start()
    }

    private fun appear(view: View, delay: Long) {
        view.alpha = 0f
        view.translationY = 14 * context.resources.displayMetrics.density
        view.animate().alpha(1f).translationY(0f).setStartDelay(delay).setDuration(320)
            .setInterpolator(DecelerateInterpolator()).withStartAction { view.isInvisible = false }.start()
    }

    private companion object {
        const val BADGE_AT = 150L
        const val TITLE_AT = 650L
        const val AGENTS_AT = 1_100L
        const val AGENT_MILLIS = 380L
    }
}
