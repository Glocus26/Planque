package io.github.glocus26.planque.ui

import android.media.AudioManager
import android.media.MediaPlayer
import android.view.LayoutInflater
import android.view.View
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.OnBackPressedDispatcher
import androidx.core.net.toUri
import androidx.core.view.isVisible
import io.github.glocus26.planque.R
import io.github.glocus26.planque.databinding.DialogAdAppBinding
import io.github.glocus26.planque.databinding.ViewAdBinding
import io.github.glocus26.planque.databinding.ViewFactBinding
import io.github.glocus26.planque.domain.AdBreak
import io.github.glocus26.planque.ui.common.Popup
import io.github.glocus26.planque.ui.common.facts
import io.github.glocus26.planque.ui.common.padForSystemBars

/** La pub en plein écran, au même instant sur tous les téléphones. */
class AdOverlay(
    private val binding: ViewAdBinding,
    private val backs: OnBackPressedDispatcher,
    private val now: () -> Long,
    private val download: () -> Boolean,
) {
    private var shown: Long? = null
    private var offer: Popup? = null

    /** Sans lui, le retour quitterait le salon caché derrière. */
    private val back = object : OnBackPressedCallback(true) {
        override fun handleOnBackPressed() = Unit
    }
    private val play = Runnable { binding.adVideo.start() }
    private val countDown = object : Runnable {
        override fun run() {
            val left = (shown ?: return) + AdBreak.DURATION - now()
            val context = binding.root.context
            if (left <= 0) {
                binding.adCountdown.setText(R.string.ad_over)
                return
            }
            binding.adCountdown.text = context.getString(R.string.ad_countdown, (left + 999) / 1_000)
            binding.root.postDelayed(this, (left - 1) % 1_000 + 1)
        }
    }

    init {
        binding.adCaption.padForSystemBars()
        binding.adVideo.setAudioFocusRequest(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        // Une vidéo illisible laisse le compte à rebours seul, au lieu de la fenêtre d'erreur d'Android.
        binding.adVideo.setOnErrorListener { _, _, _ -> true }
        binding.adVideo.setOnPreparedListener(::startOnTime)
        binding.root.setOnClickListener { offerApp() }
    }

    /** [ad] : heure de début ; null pour fermer. */
    fun show(ad: Long?) {
        if (ad == shown) return
        hide()
        shown = ad ?: return
        // Une fenêtre déjà ouverte passe dessous ; celle de l'app vantée repasse devant.
        binding.root.bringToFront()
        binding.root.isVisible = true
        backs.addCallback(back)
        countDown.run()
        val context = binding.root.context
        binding.adVideo.setVideoURI("android.resource://${context.packageName}/${R.raw.ad_ddc_chat}".toUri())
    }

    /** Aussi quand l'app quitte l'écran : la pub ne doit pas continuer à parler. */
    fun hide() {
        if (shown == null) return
        shown = null
        offer?.dismiss()
        offer = null
        back.remove()
        binding.root.removeCallbacks(countDown)
        binding.root.removeCallbacks(play)
        binding.adVideo.stopPlayback()
        binding.root.isVisible = false
    }

    /** Une vitrine plutôt qu'une carte ordinaire : c'est la suite de la pub. */
    private fun offerApp() {
        val context = binding.root.context
        binding.root.rootView.findViewById<View>(R.id.popups).bringToFront()
        val inflater = LayoutInflater.from(context)
        val card = DialogAdAppBinding.inflate(inflater)
        val popup = Popup(context, card.root, card.veil, card.frame, card.card, cancelable = true)
        context.facts(R.string.ad_app_facts).forEach {
            ViewFactBinding.inflate(inflater, card.adAppFacts, true).root.text = it
        }
        card.adAppLater.setOnClickListener { popup.dismiss() }
        card.adAppDownload.setOnClickListener {
            if (!download()) {
                popup.dismiss { Toast.makeText(context, R.string.ad_app_failed, Toast.LENGTH_LONG).show() }
                return@setOnClickListener
            }
            card.adAppDownload.isClickable = false
            card.adAppDownload.setText(R.string.ad_app_started)
            card.adAppDownload.setIconResource(R.drawable.ic_check)
            card.root.postDelayed({ popup.dismiss() }, THANKS)
        }
        offer = popup
        popup.show(context.getString(R.string.ad_app))
    }

    private fun startOnTime(player: MediaPlayer) {
        val elapsed = now() - (shown ?: return)
        when {
            elapsed < 0 -> binding.root.postDelayed(play, -elapsed)
            elapsed >= AdBreak.DURATION -> Unit
            else -> {
                if (elapsed > LATE) player.seekTo(elapsed, MediaPlayer.SEEK_CLOSEST)
                binding.adVideo.start()
            }
        }
    }

    private companion object {
        /** En dessous, un petit retard se voit moins qu'un début coupé. */
        const val LATE = 300L

        /** Le temps de lire que c'est parti. */
        const val THANKS = 1_400L
    }
}
