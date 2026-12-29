package io.github.glocus26.planque.ui.mission

import android.content.res.ColorStateList
import android.os.Bundle
import android.view.View
import androidx.annotation.StringRes
import androidx.core.os.bundleOf
import androidx.core.view.updatePadding
import androidx.fragment.app.Fragment
import io.github.glocus26.planque.R
import io.github.glocus26.planque.databinding.FragmentRulesBinding
import io.github.glocus26.planque.databinding.ViewAccessRowBinding
import io.github.glocus26.planque.databinding.ViewRuleSectionBinding
import io.github.glocus26.planque.domain.Mission.Challenge
import io.github.glocus26.planque.ui.common.navigateFrom
import io.github.glocus26.planque.ui.common.padForSystemBars
import io.github.glocus26.planque.ui.common.setUpHeader

/** Tous les mini-jeux hors partie. Seule la version de développement y mène. */
class TrainingFragment : Fragment(R.layout.fragment_rules) {

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val binding = FragmentRulesBinding.bind(view)
        binding.content.padForSystemBars()
        setUpHeader(binding.header, R.string.training_title)
        binding.sections.removeAllViews()
        binding.addSection(R.string.training_phone, PHONE)
        // La question spéciale n'a de réponse que sur le serveur.
        binding.addSection(R.string.training_screen, Challenge.entries - PHONE.toSet() - Challenge.QUESTION)
    }

    private fun FragmentRulesBinding.addSection(@StringRes title: Int, challenges: List<Challenge>) {
        val section = ViewRuleSectionBinding.inflate(layoutInflater, sections, true)
        section.sectionTitle.setText(title)
        val margin = (18 * resources.displayMetrics.density).toInt()
        for (challenge in challenges) {
            val row = ViewAccessRowBinding.inflate(layoutInflater, section.sectionRules, true)
            row.root.updatePadding(left = margin, right = margin)
            row.icon.setImageResource(challenge.iconRes)
            row.icon.imageTintList = ColorStateList.valueOf(requireContext().getColor(R.color.item))
            row.title.setText(challenge.nameRes)
            row.detail.setText(challenge.rulesRes)
            row.root.setOnClickListener {
                navigateFrom(
                    R.id.trainingFragment,
                    R.id.action_training_to_mission,
                    bundleOf(MissionViewModel.TRAINING to challenge.name),
                )
            }
        }
    }

    private companion object {
        /** Ceux qui se jouent avec les mouvements ou les vibrations. */
        val PHONE = listOf(Challenge.NITRO, Challenge.DYNAMO, Challenge.TRACE, Challenge.PULSE)
    }
}
