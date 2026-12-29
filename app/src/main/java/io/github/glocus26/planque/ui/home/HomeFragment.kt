package io.github.glocus26.planque.ui.home

import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import dagger.hilt.android.AndroidEntryPoint
import io.github.glocus26.planque.R
import io.github.glocus26.planque.databinding.FragmentHomeBinding
import io.github.glocus26.planque.ui.common.CardButton
import io.github.glocus26.planque.ui.common.HexagonDrawable
import io.github.glocus26.planque.ui.common.MapBackdropView
import io.github.glocus26.planque.ui.common.collectWhileStarted
import io.github.glocus26.planque.ui.common.irisColors
import io.github.glocus26.planque.ui.common.messageRes
import io.github.glocus26.planque.ui.common.navigateFrom
import io.github.glocus26.planque.ui.common.padForSystemBars
import io.github.glocus26.planque.ui.common.setIris
import io.github.glocus26.planque.ui.common.showCard

@AndroidEntryPoint
class HomeFragment : Fragment(R.layout.fragment_home) {

    private val viewModel: HomeViewModel by viewModels()

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val binding = FragmentHomeBinding.bind(view)
        binding.content.padForSystemBars()
        binding.player.setOnClickListener { open(R.id.action_home_to_profile) }
        binding.update.setOnClickListener { open(R.id.action_home_to_settings) }
        binding.settings.setOnClickListener { open(R.id.action_home_to_settings) }
        binding.plus.setOnClickListener { open(R.id.action_home_to_plus) }
        binding.rules.setOnClickListener { open(R.id.action_home_to_rules) }
        binding.join.setOnClickListener {
            // Une version sortie entre-temps est vérifiée à l'envoi du code.
            if (viewModel.state.value.update != null) askUpdate() else enter { open(R.id.action_home_to_join) }
        }
        binding.scene.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> placeArrow(binding) }
        collectWhileStarted(viewModel.state) { render(binding, it) }
    }

    /** Au milieu de la zone du décor, ou nulle part si le titre prend sa place. */
    private fun placeArrow(binding: FragmentHomeBinding) {
        val root = binding.root
        val center = MapBackdropView.zoneCenter(root.width, root.height)
        val top = center.y - binding.content.top - binding.scene.top - binding.here.height / 2f
        binding.here.translationX = center.x - binding.scene.left - binding.here.width / 2f
        binding.here.translationY = top
        binding.here.isInvisible = top < 0 || top + binding.here.height > binding.scene.height
    }

    private fun render(binding: FragmentHomeBinding, state: HomeUiState) {
        binding.content.isInvisible = state.player !is HomeUiState.Player.Named
        when (val player = state.player) {
            HomeUiState.Player.Loading -> Unit
            HomeUiState.Player.Unnamed -> open(R.id.action_home_to_nickname)
            is HomeUiState.Player.Named -> {
                showFace(binding.face, player, state.plus)
                binding.nickname.text = player.nickname.value
                binding.player.contentDescription =
                    getString(R.string.home_player_description, player.nickname.value)
            }
        }
        if (state.currentGame == null) {
            binding.create.setText(if (state.creating) R.string.home_creating else R.string.home_create)
            binding.create.setOnClickListener { enter { viewModel.createGame() } }
        } else {
            binding.create.text = getString(R.string.home_resume, state.currentGame.value)
            binding.create.setOnClickListener {
                // La partie lancée vérifie elle-même la localisation.
                if (state.started) open(R.id.action_home_to_game) else enter { openLobby(state) }
            }
        }
        binding.create.isEnabled = !state.creating
        binding.appTitle.setText(if (state.plus) R.string.plus_name else R.string.app_name)
        binding.appTitle.setIris(state.plus)
        binding.plus.setText(if (state.plus) R.string.plus_home_member else R.string.plus_home)
        binding.plus.isVisible = !state.started
        binding.update.isVisible = state.update != null
        state.update?.let { binding.update.text = getString(R.string.update_home, it) }
        binding.message.isVisible = state.error != null
        state.error?.let { binding.message.setText(it.messageRes) }
        if (state.askUpdate) {
            viewModel.onUpdateAsked()
            askUpdate()
        }
        if (state.openLobby) {
            viewModel.onLobbyOpened()
            openLobby(state)
        }
        if (state.offerPlus) {
            viewModel.onPlusOffered()
            open(R.id.action_home_to_plus)
        }
    }

    private fun showFace(face: TextView, player: HomeUiState.Player.Named, plus: Boolean) {
        val context = face.context
        face.text = player.avatar?.emoji ?: player.nickname.initials
        face.textSize = if (player.avatar != null) 28f else 19f
        face.background = HexagonDrawable(
            context,
            context.getColor(R.color.night),
            context.getColor(R.color.fugitive),
            borderDp = 2.5f,
            borderColors = context.irisColors().takeIf { plus },
        )
    }

    /** L'avancement s'affiche dans les réglages. */
    private fun askUpdate() {
        val version = viewModel.state.value.update ?: return
        requireContext().showCard(
            icon = R.drawable.ic_download,
            title = getString(R.string.update_required),
            text = getString(R.string.update_required_text, version),
            cancel = CardButton(R.string.update_later),
            confirm = CardButton(R.string.update_install) {
                viewModel.installUpdate()
                open(R.id.action_home_to_settings)
            },
        )
    }

    /** Rien ne se joue sans les autorisations obligatoires. */
    private fun enter(action: () -> Unit) {
        if (viewModel.state.value.canJoin) action() else open(R.id.action_home_to_access)
    }

    private fun openLobby(state: HomeUiState) =
        open(if (state.toPrepare) R.id.action_home_to_prepare else R.id.action_home_to_lobby)

    private fun open(action: Int) {
        viewModel.clearError()
        navigateFrom(R.id.homeFragment, action)
    }
}
