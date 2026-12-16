package io.github.glocus26.planque.ui.agent

import android.os.Bundle
import android.view.View
import androidx.core.text.bold
import androidx.core.text.buildSpannedString
import androidx.core.text.color
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import dagger.hilt.android.AndroidEntryPoint
import io.github.glocus26.planque.R
import io.github.glocus26.planque.databinding.FragmentAgentBinding
import io.github.glocus26.planque.databinding.ItemAgentBinding
import io.github.glocus26.planque.domain.Agent
import io.github.glocus26.planque.domain.GameMode
import io.github.glocus26.planque.domain.Role
import io.github.glocus26.planque.ui.common.collectWhileStarted
import io.github.glocus26.planque.ui.common.facts
import io.github.glocus26.planque.ui.common.messageRes
import io.github.glocus26.planque.ui.common.padForSystemBars
import io.github.glocus26.planque.ui.common.setUpHeader
import io.github.glocus26.planque.ui.lobby.LobbyUiState
import io.github.glocus26.planque.ui.lobby.LobbyViewModel

/** Les agents, leurs pouvoirs, et le choix du joueur. */
@AndroidEntryPoint
class AgentFragment : Fragment(R.layout.fragment_agent) {

    private val viewModel: LobbyViewModel by viewModels()

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val binding = FragmentAgentBinding.bind(view)
        binding.content.padForSystemBars()
        setUpHeader(binding.header, R.string.agent_title)
        val cards = Agent.entries.associateWith { agent ->
            ItemAgentBinding.inflate(layoutInflater, binding.agents, true).apply {
                name.setText(agent.nameRes)
                icon.setImageResource(agent.iconRes)
                style.setText(agent.styleRes)
                choose.setOnClickListener { viewModel.chooseAgent(agent) }
            }
        }
        binding.random.setOnClickListener { viewModel.chooseAgent(null) }
        collectWhileStarted(viewModel.state) { render(binding, cards, it) }
    }

    private fun render(binding: FragmentAgentBinding, cards: Map<Agent, ItemAgentBinding>, state: LobbyUiState) {
        if (state.closed) {
            findNavController().popBackStack(R.id.homeFragment, false)
            return
        }
        if (state.started) {
            findNavController().popBackStack(R.id.lobbyFragment, false)
            return
        }
        val game = state.game
        binding.content.isInvisible = game == null
        val self = game?.self ?: return
        binding.message.isVisible = state.error != null
        state.error?.let { binding.message.setText(it.messageRes) }

        // Ailleurs qu'en Classique, le rôle est tiré au sort au lancement : les deux comptent.
        val roles = if (game.lobby.settings.mode == GameMode.CLASSIC) listOfNotNull(self.role) else Role.entries
        for ((agent, card) in cards) {
            card.fugitive.isVisible = Role.FUGITIVE in roles
            card.fugitive.text = describe(agent, Role.FUGITIVE)
            card.hunter.isVisible = Role.HUNTER in roles
            card.hunter.text = describe(agent, Role.HUNTER)
            card.choose.setText(if (self.agent == agent) R.string.agent_chosen else R.string.agent_choose)
            card.choose.isEnabled = !state.busy && self.agent != agent
        }
        binding.random.isVisible = self.agent != null
        binding.random.isEnabled = !state.busy
    }

    private fun describe(agent: Agent, role: Role): CharSequence = buildSpannedString {
        val hunter = role == Role.HUNTER
        color(requireContext().getColor(if (hunter) R.color.hunter else R.color.fugitive)) {
            append(getString(if (hunter) R.string.agent_as_hunter else R.string.agent_as_fugitive))
        }
        for (ultimate in listOf(false, true)) {
            val power = agent.powerText(role, ultimate)
            val name = getString(power.name)
            append("\n")
            color(requireContext().getColor(R.color.text_primary)) {
                bold { append(if (ultimate) getString(R.string.agent_ultimate, name) else name) }
            }
            append("\n")
            append(getString(power.effect))
            val facts = requireContext().facts(power.facts)
            if (facts.isNotEmpty()) append("\n").append(facts.joinToString(" · "))
        }
    }
}
