package io.github.glocus26.planque.ui.common

import android.content.Context
import android.content.res.ColorStateList
import android.view.LayoutInflater
import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.core.view.isVisible
import io.github.glocus26.planque.R
import io.github.glocus26.planque.databinding.DialogCardBinding
import io.github.glocus26.planque.databinding.ViewCardLineBinding
import io.github.glocus26.planque.databinding.ViewFactBinding

/** Ligne d'une fenêtre. Avec [onClick], toucher la ligne ferme la fenêtre et agit. */
class CardLine(
    @param:DrawableRes val icon: Int,
    val text: CharSequence,
    val detail: CharSequence? = null,
    @param:ColorRes val color: Int = R.color.text_primary,
    val onClick: (() -> Unit)? = null,
)

class CardButton(@param:StringRes val text: Int, val onClick: () -> Unit = {})

/** Les chiffres d'un effet, séparés par des barres dans les textes. */
fun Context.facts(@StringRes text: Int): List<String> = getString(text).split('|').filter { it.isNotEmpty() }

/**
 * Fenêtre courte, à lire en marchant : une icône, une phrase, et les chiffres en pastilles ([facts]).
 * Les consignes à suivre et les choix vont dans [lines].
 */
fun Context.showCard(
    @DrawableRes icon: Int,
    title: CharSequence,
    text: CharSequence? = null,
    facts: List<CharSequence> = emptyList(),
    lines: List<CardLine> = emptyList(),
    /** null : l'icône est une image, qui garde ses couleurs et remplit son cadre. */
    @ColorRes color: Int? = R.color.hunter,
    cancel: CardButton? = null,
    confirm: CardButton? = null,
    cancelable: Boolean = true,
): Popup {
    val inflater = LayoutInflater.from(this)
    val binding = DialogCardBinding.inflate(inflater)
    val popup = Popup(this, binding.root, binding.veil, binding.frame, binding.card, cancelable)

    binding.cardIcon.setImageResource(icon)
    if (color == null) {
        binding.cardIcon.background = null
        binding.cardIcon.setPadding(0, 0, 0, 0)
    } else {
        binding.cardIcon.imageTintList = ColorStateList.valueOf(getColor(color))
    }
    binding.cardTitle.text = title
    binding.cardText.isVisible = text != null
    binding.cardText.text = text
    binding.cardFacts.isVisible = facts.isNotEmpty()
    facts.forEach { ViewFactBinding.inflate(inflater, binding.cardFacts, true).root.text = it }
    binding.cardLines.isVisible = lines.isNotEmpty()
    lines.forEach { line ->
        ViewCardLineBinding.inflate(inflater, binding.cardLines, true).apply {
            lineIcon.setImageResource(line.icon)
            lineIcon.imageTintList = ColorStateList.valueOf(getColor(line.color))
            lineText.text = line.text
            lineDetail.isVisible = line.detail != null
            lineDetail.text = line.detail
            line.onClick?.let { action ->
                root.setOnClickListener { popup.dismiss(action) }
            }
        }
    }
    binding.cardButtons.isVisible = cancel != null || confirm != null
    for ((view, button) in listOf(binding.cardCancel to cancel, binding.cardConfirm to confirm)) {
        view.isVisible = button != null
        if (button == null) continue
        view.setText(button.text)
        view.setOnClickListener { popup.dismiss(button.onClick) }
    }
    popup.show(title)
    return popup
}
