package io.github.glocus26.planque.ui.game

import io.github.glocus26.planque.R
import io.github.glocus26.planque.domain.ExtractionZone
import io.github.glocus26.planque.domain.GameMode
import io.github.glocus26.planque.domain.GameState
import io.github.glocus26.planque.domain.Role
import io.github.glocus26.planque.domain.Sensor
import io.github.glocus26.planque.domain.Zone
import io.github.glocus26.planque.ui.map.GameMapView
import io.github.glocus26.planque.ui.mission.nameRes

private const val CHARGE_RADIUS = 20

/** Tout ce que le joueur a le droit de voir sur la carte. */
fun GameMapView.showGame(state: GameUiState, game: GameState.Joined) {
    val lobby = game.lobby
    show(lobby.zone?.outline.orEmpty())
    val names = lobby.players.associate { it.id to it.nickname }
    val role = game.self?.role ?: Role.FUGITIVE
    val hidden = lobby.settings.mode == GameMode.HIDDEN
    val opponent = if (role == Role.HUNTER) Role.FUGITIVE else Role.HUNTER
    val traps = state.items.items?.traps.orEmpty()
    showTrails(traps.map { GameMapView.Trail(it.path, if (it.ours) role else opponent) })
    showSignatures(
        lobby.signatures.mapNotNull { signature ->
            names[signature.playerId]?.let { name ->
                GameMapView.Area(Zone.Circle(signature.center, signature.radiusMeters), name, Role.FUGITIVE.takeUnless { hidden })
            }
        } + state.items.contacts.map { contact ->
            val name = contact.playerId?.let(names::get) ?: context.getString(R.string.radar_contact)
            val label = when {
                contact.role == Role.HUNTER -> context.getString(R.string.flare_hunter, name)
                contact.role == Role.FUGITIVE -> context.getString(R.string.flare_fugitive, name)
                contact.minutesAgo != null -> context.getString(R.string.trail_contact, name, contact.minutesAgo)
                else -> name
            }
            GameMapView.Area(contact.area, label, contact.role ?: opponent)
        } + state.sensors.map { sensor ->
            val ringing = sensor.id in state.items.ringing
            val label = when {
                sensor.kind == Sensor.Kind.CONFINEMENT -> R.string.power_confine
                sensor.kind == Sensor.Kind.BLAST -> R.string.trap_blast
                sensor.kind == Sensor.Kind.RETREAT -> R.string.trap_retreat
                sensor.kind == Sensor.Kind.RALLY -> R.string.item_rally
                ringing -> R.string.sensor_ringing
                role == Role.HUNTER == sensor.ours -> R.string.power_camera
                else -> R.string.power_alarm
            }
            // Une alarme qui sonne prend la couleur de l'intrus.
            GameMapView.Area(sensor.area, context.getString(label), if (sensor.ours == ringing) opponent else role)
        } + traps.filter { it.path.size == 1 }.map { trap ->
            val area = Zone.Circle(trap.path.single(), CHARGE_RADIUS)
            GameMapView.Area(area, context.getString(R.string.trap_charge), if (trap.ours) role else opponent)
        } + listOfNotNull(state.items.observed?.let { GameMapView.Area(it, "", role) }) +
            state.items.items?.zones.orEmpty().filterNot { it.ruledOut }.map {
                val circle = Zone.Circle(it.point, ExtractionZone.RADIUS_METERS)
                val label = if (state.zonesOpen) R.string.extraction_zone else R.string.extraction_zone_closed
                GameMapView.Area(circle, context.getString(label), role = null)
            },
    )
    showItems(
        state.items.items?.onMap.orEmpty().map { GameMapView.Spot(it.point, context.getString(it.kind.nameRes)) } +
            state.items.items?.missions.orEmpty()
                .map { GameMapView.Spot(it.point, context.getString(it.kind.nameRes), ring = true) },
    )
    val teammates = state.session.teammates.mapNotNull { (id, teammate) ->
        names[id]?.let { GameMapView.Marker(teammate.point, it, role, own = false) }
    }
    val own = state.session.own?.let { GameMapView.Marker(it.point, "", role, own = true) }
    showMarkers(teammates + listOfNotNull(own))
}
