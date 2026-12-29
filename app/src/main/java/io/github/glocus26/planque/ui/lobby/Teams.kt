package io.github.glocus26.planque.ui.lobby

import android.content.Context
import android.graphics.Color
import android.view.LayoutInflater
import android.view.animation.OvershootInterpolator
import androidx.annotation.ColorRes
import androidx.core.graphics.ColorUtils
import androidx.core.view.children
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import io.github.glocus26.planque.R
import io.github.glocus26.planque.databinding.ItemMemberBinding
import io.github.glocus26.planque.domain.GameMode
import io.github.glocus26.planque.domain.GameState
import io.github.glocus26.planque.domain.Nickname
import io.github.glocus26.planque.domain.Player
import io.github.glocus26.planque.domain.Role
import io.github.glocus26.planque.ui.agent.iconRes
import io.github.glocus26.planque.ui.agent.nameRes
import io.github.glocus26.planque.ui.common.CenteredRowsLayout
import io.github.glocus26.planque.ui.common.HexagonDrawable
import io.github.glocus26.planque.ui.common.irisColors

data class PlayerRow(
    val player: Player,
    val isHost: Boolean,
    val isSelf: Boolean,
    val offline: Boolean,
    /** L'hôte peut le changer de camp et l'exclure. */
    val manageable: Boolean,
    /** null tant que son camp n'est pas décidé, ou doit rester secret. */
    val role: Role?,
)

/** Qui est où au salon. */
data class Teams(
    val hunters: List<PlayerRow>,
    val fugitives: List<PlayerRow>,
    /** Sans camp ; tout le monde tant que les camps ne se montrent pas. */
    val others: List<PlayerRow>,
    /** Les deux camps se montrent. */
    val shown: Boolean,
    /** Chacun peut choisir le sien. */
    val open: Boolean,
)

@get:ColorRes
val Role.colorRes: Int get() = if (this == Role.HUNTER) R.color.hunter else R.color.fugitive

@get:ColorRes
val Role.onColorRes: Int get() = if (this == Role.HUNTER) R.color.on_hunter else R.color.on_fugitive

fun GameState.Joined.teams(): Teams {
    val mode = lobby.settings.mode
    val shown = mode == GameMode.CLASSIC || (mode == GameMode.INFECTED && lobby.drawnAt != null)
    val rows = lobby.players.map { player ->
        PlayerRow(
            player = player,
            isHost = player.id == lobby.hostId,
            isSelf = player.id == ownId,
            // Sans connexion, on ne sait rien de la présence des autres.
            offline = connected && onlineIds.isNotEmpty() && player.id != ownId && player.id !in onlineIds,
            manageable = isHost && player.id != ownId,
            role = lobby.decidedRole(player),
        )
    }
    return Teams(
        hunters = rows.filter { it.role == Role.HUNTER },
        fugitives = rows.filter { it.role == Role.FUGITIVE },
        others = rows.filter { it.role == null },
        shown = shown,
        open = mode == GameMode.CLASSIC,
    )
}

/** Son avatar, ou à défaut ses initiales. */
val Player.face: String get() = profile.avatar?.emoji ?: Nickname.initialsOf(nickname)

/** L'image du joueur dans son hexagone, à la couleur de son camp. */
fun ItemMemberBinding.showPlayer(player: Player, role: Role?) {
    val context = root.context
    val color = context.getColor(role?.colorRes ?: R.color.text_secondary)
    hexagon.text = player.face
    hexagon.setTextColor(color)
    val plus = player.profile.plus
    hexagon.background = HexagonDrawable(
        context,
        context.getColor(R.color.surface),
        color,
        borderDp = if (plus) 4f else 3f,
        borderColors = context.irisColors().takeIf { plus },
    )
    val agent = player.agent
    badge.isVisible = agent != null
    if (agent != null) badge.setImageResource(agent.iconRes)
    badge.background = HexagonDrawable(context, context.getColor(R.color.night), color, borderDp = 1.5f)
    name.text = player.nickname
}

/**
 * Les joueurs d'un camp, puis, avec [onJoin], une place libre à toucher pour le rejoindre.
 * Seuls le joueur lui-même et ceux que l'hôte peut gérer réagissent.
 */
fun CenteredRowsLayout.showMembers(
    rows: List<PlayerRow>,
    role: Role?,
    onClick: (PlayerRow) -> Unit,
    onJoin: (() -> Unit)? = null,
) {
    val count = rows.size + if (onJoin != null) 1 else 0
    while (childCount > count) removeViewAt(childCount - 1)
    while (childCount < count) ItemMemberBinding.inflate(LayoutInflater.from(context), this, true)
    children.forEachIndexed { index, view ->
        val binding = ItemMemberBinding.bind(view)
        val row = rows.getOrNull(index)
        if (row != null) binding.showRow(row, onClick) else binding.showFreePlace(checkNotNull(role), onJoin)
    }
}

/** L'entrée d'un membre de Planque+, jouée une seule fois : sa case fait un tour sur elle-même. */
fun CenteredRowsLayout.welcome(index: Int) {
    val hexagon = ItemMemberBinding.bind(getChildAt(index)).hexagon
    hexagon.rotationY = -360f
    hexagon.scaleX = 0.6f
    hexagon.scaleY = 0.6f
    hexagon.animate().rotationY(0f).scaleX(1f).scaleY(1f).setDuration(WELCOME_MILLIS)
        .setInterpolator(OvershootInterpolator(1.2f)).start()
}

private const val WELCOME_MILLIS = 900L

private fun ItemMemberBinding.showRow(row: PlayerRow, onClick: (PlayerRow) -> Unit) {
    val context = root.context
    showPlayer(row.player, row.role)
    if (row.isHost) name.text = context.getString(R.string.lobby_host_name, row.player.nickname)
    val (text, color) = when {
        row.offline -> R.string.lobby_player_offline to R.color.text_secondary
        row.isSelf -> R.string.lobby_you to (row.role?.colorRes ?: R.color.text_primary)
        row.player.ready || row.isHost -> R.string.lobby_player_ready to R.color.ready
        else -> null to R.color.text_secondary
    }
    status.isInvisible = text == null
    if (text != null) status.setText(text)
    status.setTextColor(context.getColor(color))
    root.alpha = if (row.offline) 0.5f else 1f
    root.contentDescription = describe(context, row, text?.let(context::getString))
    root.isEnabled = true
    if (row.isSelf || row.manageable) {
        root.setOnClickListener { onClick(row) }
    } else {
        root.setOnClickListener(null)
        root.isClickable = false
    }
}

private fun describe(context: Context, row: PlayerRow, status: String?): String = listOfNotNull(
    row.player.nickname,
    context.getString(R.string.lobby_host).takeIf { row.isHost },
    row.player.agent?.let { context.getString(it.nameRes) },
    context.getString(R.string.plus_name).takeIf { row.player.profile.plus },
    status,
).joinToString(", ")

private fun ItemMemberBinding.showFreePlace(role: Role, onJoin: (() -> Unit)?) {
    val context = root.context
    val color = context.getColor(role.colorRes)
    hexagon.text = "+"
    hexagon.setTextColor(color)
    hexagon.background = HexagonDrawable(
        context,
        ColorUtils.setAlphaComponent(Color.BLACK, 0x40),
        ColorUtils.setAlphaComponent(color, 0xB0),
        borderDp = 2f,
        dashed = true,
    )
    badge.isVisible = false
    name.setText(R.string.lobby_free_place)
    status.isInvisible = true
    root.alpha = 1f
    root.contentDescription =
        context.getString(if (role == Role.HUNTER) R.string.lobby_join_hunters else R.string.lobby_join_fugitives)
    root.setOnClickListener { onJoin?.invoke() }
}
