package io.github.glocus26.planque.ui.rules

import android.content.res.ColorStateList
import android.os.Bundle
import android.view.View
import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.fragment.app.Fragment
import io.github.glocus26.planque.R
import io.github.glocus26.planque.databinding.FragmentRulesBinding
import io.github.glocus26.planque.databinding.ViewRuleBinding
import io.github.glocus26.planque.databinding.ViewRuleSectionBinding
import io.github.glocus26.planque.domain.ItemKind
import io.github.glocus26.planque.ui.common.padForSystemBars
import io.github.glocus26.planque.ui.common.setUpHeader
import io.github.glocus26.planque.ui.game.effectRes
import io.github.glocus26.planque.ui.game.iconRes
import io.github.glocus26.planque.ui.game.nameRes

class RulesFragment : Fragment(R.layout.fragment_rules) {

    private class Rule(
        @param:DrawableRes val icon: Int,
        @param:StringRes val title: Int,
        @param:StringRes val text: Int,
        @param:ColorRes val color: Int = R.color.text_secondary,
    )

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val binding = FragmentRulesBinding.bind(view)
        binding.content.padForSystemBars()
        setUpHeader(binding.header, R.string.rules_title)
        binding.sections.removeAllViews()
        for ((title, rules) in SECTIONS) binding.addSection(title, rules)
    }

    private fun FragmentRulesBinding.addSection(@StringRes title: Int, rules: List<Rule>) {
        val section = ViewRuleSectionBinding.inflate(layoutInflater, sections, true)
        section.sectionTitle.setText(title)
        for (rule in rules) {
            val row = ViewRuleBinding.inflate(layoutInflater, section.sectionRules, true)
            row.ruleIcon.setImageResource(rule.icon)
            row.ruleIcon.imageTintList = ColorStateList.valueOf(requireContext().getColor(rule.color))
            row.ruleTitle.setText(rule.title)
            row.ruleText.setText(rule.text)
        }
    }

    private companion object {
        val SECTIONS = listOf(
            R.string.rules_safety_title to listOf(
                Rule(R.drawable.ic_eye, R.string.rules_street_title, R.string.rules_street, R.color.warning),
                Rule(R.drawable.ic_house, R.string.rules_places_title, R.string.rules_places, R.color.warning),
                Rule(R.drawable.ic_pause, R.string.rules_stop_title, R.string.rules_stop, R.color.warning),
            ),
            R.string.rules_section_game to listOf(
                Rule(R.drawable.ic_target, R.string.rules_goal_title, R.string.rules_goal, R.color.hunter),
                Rule(R.drawable.ic_clock, R.string.rules_course_title, R.string.rules_course),
                Rule(R.drawable.ic_radar, R.string.rules_reveals_title, R.string.rules_reveals, R.color.hunter),
                Rule(R.drawable.ic_qr, R.string.rules_captures_title, R.string.rules_captures, R.color.hunter),
                Rule(R.drawable.ic_exit, R.string.rules_extraction_title, R.string.rules_extraction, R.color.fugitive),
            ),
            R.string.rules_section_help to listOf(
                Rule(R.drawable.ic_bolt, R.string.rules_agents_title, R.string.rules_agents),
                Rule(R.drawable.ic_flask, R.string.rules_missions_title, R.string.rules_missions, R.color.item),
                Rule(R.drawable.ic_voice_off, R.string.rules_pact_title, R.string.rules_pact),
            ),
            R.string.rules_items_title to listOf(
                Rule(R.drawable.ic_bag, R.string.rules_pick_title, R.string.rules_items, R.color.item),
            ) + ItemKind.entries.map { Rule(it.iconRes, it.nameRes, it.effectRes, R.color.item) },
            R.string.rules_section_modes to listOf(
                Rule(R.drawable.ic_shuffle, R.string.rules_infected_title, R.string.rules_infected),
                Rule(R.drawable.ic_mask, R.string.rules_hidden_title, R.string.rules_hidden),
            ),
        )
    }
}
