package ai.antigem.data.agent

import ai.antigem.domain.model.AgentKind

/** OpenCode remains the wire ID for OhMyCode. Never restore other engines from a backup. */
internal object MobileAgent {
    val kind = AgentKind.OPENCODE
    val enabled: Set<AgentKind> = setOf(kind)
    const val BRIDGE_FLAGS = " --no-hub --no-claude --no-codex --no-dsh"
}
