package io.github.glocus26.planque.ui.access

import android.os.Bundle
import android.view.View
import androidx.activity.addCallback
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import dagger.hilt.android.AndroidEntryPoint
import io.github.glocus26.planque.R
import io.github.glocus26.planque.databinding.FragmentAccessBinding
import io.github.glocus26.planque.ui.common.collectWhileStarted
import io.github.glocus26.planque.ui.common.padForSystemBars
import io.github.glocus26.planque.ui.common.setUpHeader

/**
 * Bloque l'entrée en partie, ou la partie elle-même. En partie, il se ferme dès que la position revient ;
 * avant, il laisse le temps d'accorder aussi le micro et la caméra.
 */
@AndroidEntryPoint
class AccessFragment : Fragment(R.layout.fragment_access) {

    private val viewModel: AccessViewModel by viewModels()
    private val panel = AccessPanel(this)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val binding = FragmentAccessBinding.bind(view)
        val playing = arguments?.getBoolean(PLAYING) == true
        binding.content.padForSystemBars()
        setUpHeader(binding.header, R.string.access_title)
        // Revenir à la partie ramènerait aussitôt ici.
        binding.header.back.setOnClickListener { goHome() }
        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner) { goHome() }
        binding.detail.setText(if (playing) R.string.access_detail_playing else R.string.access_detail)
        binding.resume.isVisible = !playing
        binding.resume.setOnClickListener { close() }
        collectWhileStarted(viewModel.state) { access ->
            panel.show(binding.access, access, installs = !playing, optional = !playing)
            binding.resume.isEnabled = access.canJoin
            if (playing && access.canPlay) close()
        }
    }

    private fun close() {
        findNavController().popBackStack(R.id.accessFragment, true)
    }

    private fun goHome() {
        findNavController().popBackStack(R.id.homeFragment, false)
    }

    companion object {
        /** La partie est lancée : seule la localisation compte. */
        const val PLAYING = "playing"
    }
}
