package io.github.glocus26.planque.domain

import javax.inject.Inject
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged

/** Dessiné avec les polices du téléphone : aucune image à embarquer. */
enum class Avatar(val emoji: String) {
    FOX("🦊"),
    WOLF("🐺"),
    OWL("🦉"),
    RABBIT("🐰"),
    BEAR("🐻"),
    RACCOON("🦝"),
    TIGER("🐯"),
    FROG("🐸"),
    EAGLE("🦅"),
    SNAKE("🐍"),
    SHARK("🦈"),
    CAT("🐱"),
    DRAGON("🐲"),
    UNICORN("🦄"),
    GHOST("👻"),
    ROBOT("🤖"),
}

/** Ce que les autres voient en plus du pseudo. Aucun effet sur le jeu. */
data class Profile(val avatar: Avatar? = null, val plus: Boolean = false) {

    companion object {
        /** Un avatar demande Planque+, même choisi avant cette règle : sans lui, les initiales. */
        fun of(avatar: Avatar?, plus: Boolean) = Profile(avatar.takeIf { plus }, plus)
    }
}

/** Garde l'avatar et le badge à jour dans la partie. Un échec attend le prochain changement : rien de grave. */
class ProfileSync @Inject constructor(private val settings: SettingsRepository, private val games: GameRepository) {

    suspend fun run() = combine(settings.settings, games.state) { settings, game ->
        val joined = game as? GameState.Joined
        val shown = joined?.self?.profile ?: return@combine null
        settings.profile.takeIf { it != shown }?.let { joined.lobby.id to it }
    }.distinctUntilChanged().collectLatest { change -> change?.let { (_, profile) -> games.setProfile(profile) } }
}
