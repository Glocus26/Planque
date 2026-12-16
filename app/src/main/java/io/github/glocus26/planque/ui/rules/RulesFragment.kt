package io.github.glocus26.planque.ui.rules

import android.os.Bundle
import android.view.View
import androidx.fragment.app.Fragment
import io.github.glocus26.planque.R
import io.github.glocus26.planque.databinding.FragmentRulesBinding
import io.github.glocus26.planque.ui.common.padForSystemBars
import io.github.glocus26.planque.ui.common.setUpHeader

class RulesFragment : Fragment(R.layout.fragment_rules) {

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val binding = FragmentRulesBinding.bind(view)
        binding.content.padForSystemBars()
        setUpHeader(binding.header, R.string.rules_title)
    }
}
