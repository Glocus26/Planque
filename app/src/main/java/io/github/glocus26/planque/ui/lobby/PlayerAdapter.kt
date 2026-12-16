package io.github.glocus26.planque.ui.lobby

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import io.github.glocus26.planque.R
import io.github.glocus26.planque.databinding.ItemPlayerBinding
import io.github.glocus26.planque.domain.GameMode
import io.github.glocus26.planque.domain.GameState
import io.github.glocus26.planque.domain.Nickname
import io.github.glocus26.planque.domain.Player
import io.github.glocus26.planque.domain.Role
import io.github.glocus26.planque.ui.agent.nameRes

data class PlayerRow(
    val player: Player,
    val isHost: Boolean,
    val isSelf: Boolean,
    val offline: Boolean,
    /** L'hôte peut changer le rôle des joueurs et les exclure. */
    val manageable: Boolean,
    /** Connu avant le lancement. Ailleurs qu'en Classique, il est tiré au sort. */
    val role: Role?,
)

fun GameState.Joined.playerRows(): List<PlayerRow> = lobby.players.map { player ->
    PlayerRow(
        player = player,
        isHost = player.id == lobby.hostId,
        isSelf = player.id == ownId,
        // Sans connexion, on ne sait rien de la présence des autres.
        offline = connected && onlineIds.isNotEmpty() && player.id != ownId && player.id !in onlineIds,
        manageable = isHost && (lobby.settings.mode == GameMode.CLASSIC || player.id != ownId),
        role = player.role.takeIf { lobby.settings.mode == GameMode.CLASSIC },
    )
}

class PlayerAdapter(private val onClick: (PlayerRow) -> Unit) :
    ListAdapter<PlayerRow, PlayerAdapter.Holder>(Differ) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
        Holder(ItemPlayerBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: Holder, position: Int) = holder.bind(getItem(position))

    inner class Holder(private val binding: ItemPlayerBinding) : RecyclerView.ViewHolder(binding.root) {

        fun bind(row: PlayerRow) {
            val context = binding.root.context
            val hunter = row.role == Role.HUNTER
            binding.initials.text = row.player.profile.avatar?.emoji ?: Nickname.initialsOf(row.player.nickname)
            binding.initials.setBackgroundResource(if (hunter) R.drawable.bg_avatar_hunter else R.drawable.bg_avatar)
            binding.initials.setTextColor(context.getColor(if (hunter) R.color.on_hunter else R.color.on_fugitive))
            binding.nickname.text =
                if (row.isSelf) context.getString(R.string.lobby_self, row.player.nickname) else row.player.nickname

            val details = listOfNotNull(
                row.role?.let { context.getString(if (hunter) R.string.role_hunter else R.string.role_fugitive) },
                row.player.agent?.let { context.getString(it.nameRes) },
                context.getString(R.string.lobby_host).takeIf { row.isHost },
                context.getString(R.string.plus_name).takeIf { row.player.profile.plus },
                context.getString(R.string.lobby_player_offline).takeIf { row.offline },
            )
            binding.detail.isVisible = details.isNotEmpty()
            binding.detail.text = details.joinToString(" · ")
            binding.readyMark.isInvisible = !row.player.ready
            binding.root.alpha = if (row.offline) OFFLINE_ALPHA else 1f
            if (row.manageable) {
                binding.root.setOnClickListener { onClick(row) }
            } else {
                binding.root.setOnClickListener(null)
                binding.root.isClickable = false
            }
        }
    }

    private object Differ : DiffUtil.ItemCallback<PlayerRow>() {
        override fun areItemsTheSame(oldItem: PlayerRow, newItem: PlayerRow) = oldItem.player.id == newItem.player.id
        override fun areContentsTheSame(oldItem: PlayerRow, newItem: PlayerRow) = oldItem == newItem
    }

    private companion object {
        const val OFFLINE_ALPHA = 0.5f
    }
}
