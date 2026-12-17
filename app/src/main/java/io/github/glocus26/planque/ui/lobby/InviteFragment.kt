package io.github.glocus26.planque.ui.lobby

import android.content.Intent
import android.os.Bundle
import android.view.View
import androidx.core.view.isInvisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import dagger.hilt.android.AndroidEntryPoint
import io.github.glocus26.planque.R
import io.github.glocus26.planque.databinding.FragmentInviteBinding
import io.github.glocus26.planque.domain.GameCode
import io.github.glocus26.planque.ui.common.collectWhileStarted
import io.github.glocus26.planque.ui.common.isNfcOn
import io.github.glocus26.planque.ui.common.padForSystemBars
import io.github.glocus26.planque.ui.common.setUpHeader

@AndroidEntryPoint
class InviteFragment : Fragment(R.layout.fragment_invite) {

    private val viewModel: LobbyViewModel by viewModels()

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val binding = FragmentInviteBinding.bind(view)
        binding.content.padForSystemBars()
        setUpHeader(binding.header, R.string.invite_title)
        if (isNfcOn) binding.detail.setText(R.string.invite_detail_nfc)
        collectWhileStarted(viewModel.state) { state ->
            if (state.closed) {
                findNavController().popBackStack(R.id.homeFragment, false)
                return@collectWhileStarted
            }
            if (state.started || state.draw != null) {
                findNavController().popBackStack(R.id.lobbyFragment, false)
                return@collectWhileStarted
            }
            val code = state.game?.lobby?.code
            binding.content.isInvisible = code == null
            if (code != null) {
                binding.code.text = code.value
                binding.code.contentDescription = code.value.toList().joinToString(" ")
                binding.qr.content = code.qrContent
                binding.share.setOnClickListener { share(code) }
            }
        }
    }

    private fun share(code: GameCode) {
        val message = Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, getString(R.string.invite_message, code.value))
        startActivity(Intent.createChooser(message, null))
    }
}
