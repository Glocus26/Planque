package io.github.glocus26.planque.ui.agent

import android.content.res.ColorStateList
import android.os.Bundle
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.core.graphics.ColorUtils
import androidx.core.os.bundleOf
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.core.view.setPadding
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import dagger.hilt.android.AndroidEntryPoint
import io.github.glocus26.planque.R
import io.github.glocus26.planque.databinding.FragmentAgentBinding
import io.github.glocus26.planque.databinding.ViewFactBinding
import io.github.glocus26.planque.databinding.ViewPowerBinding
import io.github.glocus26.planque.domain.Agent
import io.github.glocus26.planque.domain.Role
import io.github.glocus26.planque.ui.common.HexagonDrawable
import io.github.glocus26.planque.ui.common.collectWhileStarted
import io.github.glocus26.planque.ui.common.facts
import io.github.glocus26.planque.ui.common.messageRes
import io.github.glocus26.planque.ui.common.padForSystemBars
import io.github.glocus26.planque.ui.common.setLeadingIcon
import io.github.glocus26.planque.ui.common.setUpHeader
import io.github.glocus26.planque.ui.lobby.LobbyUiState
import io.github.glocus26.planque.ui.lobby.LobbyViewModel
import io.github.glocus26.planque.ui.lobby.colorRes

/** Un agent à la fois, en grand, et les six en bas pour passer de l'un à l'autre. */
@AndroidEntryPoint
class AgentFragment : Fragment(R.layout.fragment_agent) {

    private val viewModel: LobbyViewModel by viewModels()

    /** L'agent à l'écran ; null jusqu'au premier état reçu. */
    private var shown: Agent? = null

    /** Camp dont on lit les pouvoirs, tant que celui du joueur n'est pas connu. */
    private var side = Role.FUGITIVE

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        savedInstanceState?.getString(SHOWN)?.let { shown = Agent.valueOf(it) }
        savedInstanceState?.getString(SIDE)?.let { side = Role.valueOf(it) }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putAll(bundleOf(SHOWN to shown?.name, SIDE to side.name))
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val binding = FragmentAgentBinding.bind(view)
        binding.content.padForSystemBars()
        setUpHeader(binding.header, R.string.agent_title)
        val faces = Agent.entries.associateWith { addFace(binding, it) }
        for ((agent, face) in faces) {
            face.setOnClickListener {
                shown = agent
                render(binding, faces, viewModel.state.value)
            }
        }
        binding.side.setOnClickListener {
            side = if (side == Role.HUNTER) Role.FUGITIVE else Role.HUNTER
            render(binding, faces, viewModel.state.value)
        }
        binding.choose.setOnClickListener { viewModel.chooseAgent(shown) }
        binding.random.setOnClickListener { viewModel.chooseAgent(null) }
        collectWhileStarted(viewModel.state) { render(binding, faces, it) }
    }

    private fun addFace(binding: FragmentAgentBinding, agent: Agent): ImageView = ImageView(requireContext()).apply {
        setImageResource(agent.iconRes)
        imageTintList = ColorStateList.valueOf(context.getColor(agent.colorRes))
        contentDescription = getString(agent.nameRes)
        setPadding((FACE_PADDING_DP * resources.displayMetrics.density).toInt())
        val margin = (FACE_MARGIN_DP * resources.displayMetrics.density).toInt()
        val size = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
        size.setMargins(margin, 0, margin, 0)
        binding.agents.addView(this, size)
    }

    private fun render(binding: FragmentAgentBinding, faces: Map<Agent, ImageView>, state: LobbyUiState) {
        if (state.closed) {
            findNavController().popBackStack(R.id.homeFragment, false)
            return
        }
        // Agent choisi, partie lancée ou nouveau tirage : la suite se passe au salon.
        if (state.started || state.saved || state.draw != null) {
            findNavController().popBackStack(R.id.lobbyFragment, false)
            return
        }
        val game = state.game
        binding.content.isInvisible = game == null
        val self = game?.self ?: return
        binding.message.isVisible = state.error != null
        state.error?.let { binding.message.setText(it.messageRes) }

        val agent = shown ?: (self.agent ?: Agent.entries.first()).also { shown = it }
        val known = game.lobby.decidedRole(self)
        val role = known ?: side
        showSide(binding, role, fixed = known != null)
        showAgent(binding, agent, role)
        for ((other, face) in faces) face.showFace(other, selected = other == agent)
        binding.choose.isEnabled = !state.busy
        binding.random.isEnabled = !state.busy
    }

    private fun showSide(binding: FragmentAgentBinding, role: Role, fixed: Boolean) {
        val hunter = role == Role.HUNTER
        binding.side.setText(if (hunter) R.string.agent_as_hunter else R.string.agent_as_fugitive)
        binding.side.setTextColor(requireContext().getColor(role.colorRes))
        binding.side.setLeadingIcon(if (hunter) R.drawable.ic_target else R.drawable.ic_runner, SIDE_ICON_DP)
        binding.side.isClickable = !fixed
        binding.side.isEnabled = !fixed
    }

    private fun showAgent(binding: FragmentAgentBinding, agent: Agent, role: Role) {
        val context = requireContext()
        val color = context.getColor(agent.colorRes)
        binding.portrait.setImageResource(agent.iconRes)
        binding.portrait.imageTintList = ColorStateList.valueOf(color)
        binding.portrait.background = HexagonDrawable(context, ColorUtils.setAlphaComponent(color, 0x2E), color, 4f)
        binding.name.setText(agent.nameRes)
        binding.name.setTextColor(color)
        binding.style.setText(agent.styleRes)
        binding.powers.removeAllViews()
        for (ultimate in listOf(false, true)) {
            val power = agent.powerText(role, ultimate)
            val card = ViewPowerBinding.inflate(layoutInflater, binding.powers, true)
            card.powerIcon.setImageResource(if (ultimate) R.drawable.ic_bolt else agent.iconRes)
            card.powerIcon.imageTintList = ColorStateList.valueOf(if (ultimate) context.getColor(R.color.night) else color)
            card.powerIcon.background = if (ultimate) HexagonDrawable(context, color) else
                HexagonDrawable(context, ColorUtils.setAlphaComponent(color, 0x1F), color, 2f)
            card.powerName.setText(power.name)
            card.powerEffect.setText(power.effect)
            val facts = context.facts(power.facts) +
                listOfNotNull(getString(R.string.agent_ultimate_fact).takeIf { ultimate })
            card.powerFacts.isVisible = facts.isNotEmpty()
            facts.forEach { ViewFactBinding.inflate(layoutInflater, card.powerFacts, true).root.text = it }
        }
    }

    private fun ImageView.showFace(agent: Agent, selected: Boolean) {
        val color = context.getColor(agent.colorRes)
        isSelected = selected
        alpha = if (selected) 1f else 0.55f
        background = HexagonDrawable(
            context,
            ColorUtils.setAlphaComponent(color, if (selected) 0x40 else 0x14),
            color,
            if (selected) 3f else 1.5f,
        )
    }

    private companion object {
        const val SHOWN = "shown"
        const val SIDE = "side"
        const val FACE_PADDING_DP = 13
        const val FACE_MARGIN_DP = 3
        const val SIDE_ICON_DP = 18
    }
}
