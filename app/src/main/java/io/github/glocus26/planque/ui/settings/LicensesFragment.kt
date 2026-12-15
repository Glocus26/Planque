package io.github.glocus26.planque.ui.settings

import android.os.Bundle
import android.view.View
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import io.github.glocus26.planque.R
import io.github.glocus26.planque.databinding.FragmentLicensesBinding
import io.github.glocus26.planque.ui.common.padForSystemBars
import io.github.glocus26.planque.ui.common.setUpHeader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class LicensesFragment : Fragment(R.layout.fragment_licenses) {

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val binding = FragmentLicensesBinding.bind(view)
        binding.content.padForSystemBars()
        setUpHeader(binding.header, R.string.settings_licenses)
        val assets = requireContext().assets
        viewLifecycleOwner.lifecycleScope.launch {
            binding.licenses.text = withContext(Dispatchers.IO) {
                FILES.joinToString("\n\n————————\n\n") { name ->
                    assets.open("licenses/$name").bufferedReader().use { it.readText().trim() }
                }
            }
        }
    }

    private companion object {
        val FILES = listOf(
            "notices.txt",
            "ofl-space-grotesk.txt",
            "ofl-inter.txt",
            "apache-2.0.txt",
            "gpl-3.0.txt",
        )
    }
}
