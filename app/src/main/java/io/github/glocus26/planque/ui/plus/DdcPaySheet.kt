package io.github.glocus26.planque.ui.plus

import android.content.Context
import android.view.LayoutInflater
import android.view.animation.OvershootInterpolator
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import io.github.glocus26.planque.R
import io.github.glocus26.planque.databinding.ViewDdcPayBinding
import io.github.glocus26.planque.ui.common.Popup
import io.github.glocus26.planque.ui.plus.PlusUiState.Payment

/**
 * Le ticket de Ddc Pay. Le geste d'un vrai paiement, avec un solde offert : il ne demande jamais ni
 * carte ni mot de passe.
 */
class DdcPaySheet(context: Context, account: String, onPay: () -> Unit) {

    private val binding = ViewDdcPayBinding.inflate(LayoutInflater.from(context))
    private val haptics = PlusHaptics(context)
    private val popup = Popup(
        context, binding.root, binding.payVeil, binding.payFrame, binding.payCard,
        cancelable = true, fromBottom = true,
    )
    private var shown = Payment.NONE

    val closed: Boolean get() = popup.closed

    init {
        binding.payAccount.text = account
        binding.payHold.onHeld = onPay
        popup.show(context.getString(R.string.pay_name))
    }

    fun render(payment: Payment) {
        if (payment == shown) return
        shown = payment
        val idle = payment == Payment.NONE || payment == Payment.FAILED
        popup.cancelable = idle
        if (idle) binding.payHold.reset()
        // Garde sa place : le ticket ne change pas de taille pendant le paiement.
        binding.payHold.isInvisible = !idle
        binding.payProgress.isVisible = payment == Payment.PROCESSING
        binding.payDone.isVisible = payment == Payment.ACCEPTED
        binding.payStatus.setText(
            when (payment) {
                Payment.NONE -> R.string.pay_ready
                Payment.PROCESSING -> R.string.pay_processing
                Payment.ACCEPTED -> R.string.pay_accepted
                Payment.FAILED -> R.string.pay_failed
            },
        )
        binding.payStatus.setTextColor(
            binding.root.context.getColor(
                when (payment) {
                    Payment.ACCEPTED -> R.color.ready
                    Payment.FAILED -> R.color.danger
                    else -> R.color.text_secondary
                },
            ),
        )
        if (payment == Payment.ACCEPTED) {
            haptics.accepted()
            binding.payLeft.setText(R.string.pay_balance_empty)
            binding.payLeft.setTextColor(binding.root.context.getColor(R.color.text_secondary))
            binding.payDone.scaleX = 0f
            binding.payDone.scaleY = 0f
            binding.payDone.animate().scaleX(1f).scaleY(1f).setDuration(380)
                .setInterpolator(OvershootInterpolator(2.5f)).start()
        }
    }

    fun dismiss(then: () -> Unit = {}) = popup.dismiss(then)
}
