package ai.antigem.data.agent

import android.content.Context

/** First-run gate shared with the bridge service. */
class AgentPreferences(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    var blockAgyTelemetry: Boolean
        get() = prefs.getBoolean(KEY_BLOCK_AGY_TELEMETRY, false)
        set(block) { prefs.edit().putBoolean(KEY_BLOCK_AGY_TELEMETRY, block).apply() }

    fun completeSetup() {
        prefs.edit().putBoolean(KEY_CHOSEN, true).apply()
    }

    companion object {
        private const val PREFS = "agent_prefs"
        private const val KEY_CHOSEN = "agents_chosen"
        private const val KEY_BLOCK_AGY_TELEMETRY = "block_agy_telemetry"

        /** Setup was completed, read synchronously (the server does not start before it). */
        fun hasChosenSync(context: Context): Boolean =
            context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_CHOSEN, false)
    }
}
