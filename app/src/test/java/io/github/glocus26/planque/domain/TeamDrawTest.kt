package io.github.glocus26.planque.domain

import io.github.glocus26.planque.ui.joinedGame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TeamDrawTest {

    @Test
    fun `swings between the sides then settles in the middle`() {
        val frames = (0..TeamDraw.DURATION step 20).map(TeamDraw::split)
        assertTrue(frames.all { it in 0.05f..0.95f })
        assertTrue(frames.take(60).max() > 0.8f && frames.take(60).min() < 0.2f)
        assertTrue(frames.takeLast(20).all { it in 0.35f..0.65f })
        assertEquals(0.5f, frames.last(), 0.01f)
    }

    @Test
    fun `slows down and stays within its duration`() {
        val half = TeamDraw.DURATION / 2
        val total = TeamDraw.flips(TeamDraw.DURATION)
        assertTrue(TeamDraw.flips(half) > total - TeamDraw.flips(half))
        assertEquals(TeamDraw.split(0), TeamDraw.split(-500))
        assertEquals(TeamDraw.split(TeamDraw.DURATION), TeamDraw.split(60_000))
    }

    @Test
    fun `says what is missing before starting`() {
        val lobby = joinedGame("u1", "u1", "u2").lobby
        val ready = lobby.copy(zone = Zone.Circle(GeoPoint(48.85, 2.35), 500))
        fun Lobby.mode(mode: GameMode) = copy(settings = settings.copy(mode = mode))
        fun Lobby.roles(vararg roles: Role?) = copy(
            players = players.zip(roles) { player, role -> player.copy(role = role ?: Role.FUGITIVE, hasTeam = role != null) },
        )
        assertEquals(GameError.ZONE_MISSING, lobby.obstacle)
        assertEquals(GameError.TEAM_MISSING, ready.roles(Role.HUNTER, null).obstacle)
        assertEquals(GameError.ROLES_MISSING, ready.roles(Role.HUNTER, Role.HUNTER).obstacle)
        assertNull(ready.roles(Role.HUNTER, Role.FUGITIVE).obstacle)
        assertNull(ready.roles(null, null).mode(GameMode.INFECTED).obstacle)
        assertEquals(GameError.TOO_FEW_PLAYERS, ready.mode(GameMode.HIDDEN).obstacle)
    }
}
