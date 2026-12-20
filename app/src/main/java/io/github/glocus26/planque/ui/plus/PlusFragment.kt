package io.github.glocus26.planque.ui.plus

import android.os.Bundle
import android.text.format.DateFormat
import android.view.LayoutInflater
import android.view.View
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import dagger.hilt.android.AndroidEntryPoint
import io.github.glocus26.planque.R
import io.github.glocus26.planque.databinding.FragmentPlusBinding
import io.github.glocus26.planque.databinding.ViewCardLineBinding
import io.github.glocus26.planque.domain.Nickname
import io.github.glocus26.planque.ui.common.CardButton
import io.github.glocus26.planque.ui.common.HexagonDrawable
import io.github.glocus26.planque.ui.common.collectWhileStarted
import io.github.glocus26.planque.ui.common.irisColors
import io.github.glocus26.planque.ui.common.padForSystemBars
import io.github.glocus26.planque.ui.common.setIris
import io.github.glocus26.planque.ui.common.setUpHeader
import io.github.glocus26.planque.ui.common.showCard
import java.util.Date

/** Planque+ : l'offre, puis la carte de membre une fois débloqué. */
@AndroidEntryPoint
class PlusFragment : Fragment(R.layout.fragment_plus) {

    private val viewModel: PlusViewModel by viewModels()
    private var sheet: DdcPaySheet? = null
    private var unlock: PlusUnlock? = null
    private var tilt: TiltSensor? = null

    /** Laisse voir « Paiement accepté » avant la fête. */
    private var celebrating = false
    private val celebrate = Runnable {
        sheet?.dismiss()
        // La carte de membre ne remplace l'offre qu'une fois cachée par la fête.
        unlock?.show(onShown = viewModel::onUnlockShown, onContinue = ::onUnlockSeen)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val binding = FragmentPlusBinding.bind(view)
        binding.content.padForSystemBars()
        binding.unlock.unlockContent.padForSystemBars()
        setUpHeader(binding.header, R.string.plus_name)
        unlock = PlusUnlock(binding.unlock, binding.content)
        tilt = TiltSensor(requireContext()) { sideways, forward ->
            binding.cardFace.tilt = sideways
            binding.memberCard.rotationY = -sideways * CARD_DEGREES
            binding.memberCard.rotationX = forward * CARD_DEGREES
        }.also(viewLifecycleOwner.lifecycle::addObserver)
        // Sans recul, une carte qui pivote se déforme comme vue de trop près.
        binding.memberCard.cameraDistance = 12_000 * resources.displayMetrics.density

        binding.offerName.setIris(true)
        binding.cardTitle.setIris(true)
        binding.offerAgents.addPlusAgents { requireContext().showPowers(it) }
        addPerk(binding, R.drawable.ic_person, R.string.plus_frame, R.string.plus_frame_detail)
        addPerk(binding, R.drawable.ic_ghost, R.string.plus_avatars, R.string.plus_avatars_detail)
        addPerk(binding, R.drawable.ic_trophy, R.string.plus_card, R.string.plus_card_detail)
        binding.buy.text = getString(R.string.plus_buy, getString(R.string.plus_price))
        binding.buy.setOnClickListener { openPayment() }
        binding.later.setOnClickListener { findNavController().navigateUp() }
        binding.giveBack.setOnClickListener { confirmLeave() }
        collectWhileStarted(viewModel.state) { render(binding, it) }
    }

    override fun onDestroyView() {
        requireView().removeCallbacks(celebrate)
        celebrating = false
        sheet?.dismiss()
        sheet = null
        unlock = null
        tilt = null
        super.onDestroyView()
    }

    private fun addPerk(
        binding: FragmentPlusBinding,
        @DrawableRes icon: Int,
        @StringRes name: Int,
        @StringRes detail: Int,
    ) = ViewCardLineBinding.inflate(LayoutInflater.from(requireContext()), binding.perks, true).run {
        lineIcon.setImageResource(icon)
        lineText.setText(name)
        lineDetail.setText(detail)
    }

    private fun openPayment() {
        if (sheet?.closed == false) return
        val account = viewModel.state.value.nickname?.value ?: return
        sheet = DdcPaySheet(requireContext(), account, viewModel::pay)
    }

    private fun render(binding: FragmentPlusBinding, state: PlusUiState) {
        val controller = findNavController()
        if (state.closed) {
            if (controller.currentDestination?.id == R.id.plusFragment) controller.navigateUp()
            return
        }
        val nickname = state.nickname
        binding.content.isInvisible = nickname == null
        if (nickname == null) return

        // L'offre porte déjà son nom en grand.
        binding.header.title.isInvisible = !state.member
        binding.offer.isVisible = !state.member
        binding.offerActions.isVisible = !state.member
        binding.free.isVisible = !state.member
        binding.memberCard.isVisible = state.member
        binding.giveBack.isVisible = state.member
        binding.agentsTitle.setText(if (state.member) R.string.plus_agents_open else R.string.plus_agents_locked)
        binding.message.isVisible = state.leaveFailed
        tilt?.wanted = state.member

        val face = state.profile.avatar?.emoji ?: Nickname.initialsOf(nickname.value)
        for (portrait in listOf(binding.offerPortrait, binding.cardPortrait)) {
            portrait.text = face
            portrait.background = HexagonDrawable(
                requireContext(),
                requireContext().getColor(R.color.surface),
                requireContext().getColor(R.color.iris_violet),
                borderDp = 4f,
                borderColors = requireContext().irisColors(),
            )
        }
        binding.cardNickname.text = nickname.value
        binding.cardSince.text = state.since
            ?.let { getString(R.string.plus_since, DateFormat.getLongDateFormat(requireContext()).format(Date(it))) }
            ?: getString(R.string.plus_member)

        sheet?.takeUnless { it.closed }?.render(state.payment)
        if (state.payment == PlusUiState.Payment.ACCEPTED && !celebrating) {
            celebrating = true
            requireView().postDelayed(celebrate, ACCEPTED_MILLIS)
        }
    }

    /** Venu d'un agent ou d'un avatar verrouillé : retour au choix, où il attend. Sinon, la carte de membre. */
    private fun onUnlockSeen() {
        celebrating = false
        val controller = findNavController()
        val from = controller.previousBackStackEntry?.destination?.id
        if (from == R.id.agentFragment || from == R.id.profileFragment) {
            controller.navigateUp()
        } else {
            unlock?.hide()
        }
    }

    private fun confirmLeave() = requireContext().showCard(
        icon = R.drawable.ic_lock,
        title = getString(R.string.plus_leave_title),
        text = getString(R.string.plus_leave_detail, getString(R.string.plus_price)),
        cancel = CardButton(R.string.plus_stay),
        confirm = CardButton(R.string.plus_leave_confirm) { viewModel.leave() },
    )

    private companion object {
        const val ACCEPTED_MILLIS = 1_000L
        const val CARD_DEGREES = 14f
    }
}
