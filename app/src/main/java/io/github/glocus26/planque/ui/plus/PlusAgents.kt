package io.github.glocus26.planque.ui.plus

import android.content.Context
import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.graphics.ColorUtils
import io.github.glocus26.planque.R
import io.github.glocus26.planque.databinding.ViewPlusAgentBinding
import io.github.glocus26.planque.domain.Agent
import io.github.glocus26.planque.domain.Role
import io.github.glocus26.planque.ui.agent.colorRes
import io.github.glocus26.planque.ui.agent.iconRes
import io.github.glocus26.planque.ui.agent.nameRes
import io.github.glocus26.planque.ui.agent.powerText
import io.github.glocus26.planque.ui.agent.styleRes
import io.github.glocus26.planque.ui.common.CardButton
import io.github.glocus26.planque.ui.common.CardLine
import io.github.glocus26.planque.ui.common.HexagonDrawable
import io.github.glocus26.planque.ui.common.irisColors
import io.github.glocus26.planque.ui.common.showCard
import io.github.glocus26.planque.ui.lobby.colorRes

/** Les agents réservés, côte à côte. */
fun ViewGroup.addPlusAgents(onClick: ((Agent) -> Unit)? = null) {
    for (agent in Agent.entries.filter { it.plus }) {
        val cell = ViewPlusAgentBinding.inflate(LayoutInflater.from(context), this, true)
        val color = context.getColor(agent.colorRes)
        cell.agentFace.setImageResource(agent.iconRes)
        cell.agentFace.imageTintList = ColorStateList.valueOf(color)
        cell.agentFace.background = HexagonDrawable(
            context,
            ColorUtils.setAlphaComponent(color, 0x30),
            color,
            borderColors = context.irisColors(),
        )
        cell.agentName.setText(agent.nameRes)
        cell.agentStyle.setText(agent.styleRes)
        if (onClick != null) cell.root.setOnClickListener { onClick(agent) }
    }
}

/** Ses quatre pouvoirs, avant de se décider. */
fun Context.showPowers(agent: Agent) = showCard(
    icon = agent.iconRes,
    title = getString(agent.nameRes),
    text = getString(agent.styleRes),
    lines = Role.entries.flatMap { role ->
        listOf(false, true).map { ultimate ->
            val power = agent.powerText(role, ultimate)
            CardLine(
                icon = if (ultimate) R.drawable.ic_bolt else agent.iconRes,
                text = getString(power.name),
                detail = getString(power.effect),
                color = role.colorRes,
            )
        }
    },
    color = agent.colorRes,
    cancel = CardButton(R.string.result_close),
)
