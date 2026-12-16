package io.github.glocus26.planque.data

import io.github.glocus26.planque.domain.Agent

private val AGENTS = mapOf(
    "phantom" to Agent.PHANTOM,
    "watcher" to Agent.WATCHER,
    "scout" to Agent.SCOUT,
    "rabbit" to Agent.RABBIT,
    "bomber" to Agent.BOMBER,
    "prank" to Agent.PRANK,
)

/** null pour un agent que cette version de l'app ne connaît pas. */
fun agentOf(wire: String?): Agent? = AGENTS[wire]

val Agent.wire: String get() = AGENTS.entries.first { it.value == this }.key
