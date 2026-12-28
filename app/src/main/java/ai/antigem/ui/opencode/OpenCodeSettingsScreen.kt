package ai.antigem.ui.opencode

import ai.antigem.ui.components.RefreshIconButton
import ai.antigem.ui.settings.components.*
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ai.antigem.data.agent.opencode.OpenCodeChatBackend
import ai.antigem.data.agent.opencode.OpenCodePreferences
import ai.antigem.data.agent.opencode.OpenCodeState
import ai.antigem.data.agent.opencode.a
import ai.antigem.ui.claude.ClaudeCard
import ai.antigem.ui.components.AppToastHelper
import ai.antigem.ui.components.ChatToastType
import ai.antigem.ui.components.OpenCodeAccent
import kotlinx.coroutines.launch
import ai.antigem.i18n.L
import ai.antigem.ui.components.mergedIntoRow
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import ai.antigem.ui.settings.SettingsSection
import ai.antigem.ui.settings.search.searchableSetting
import androidx.compose.foundation.selection.selectable

private fun toast(msg: String, ok: Boolean = true) =
    AppToastHelper.showToast(msg, if (ok) ChatToastType.SUCCESS else ChatToastType.ERROR)

/** The pages of Settings → OpenCode (each opens from the OpenCode row list). */
enum class OpenCodeSettingsPage(private val titleText: () -> String, private val subtitleText: () -> String) {
    SERVER({ L.opencode.settings.opencodeCli }, { L.opencode.settings.installUpdateAndRestartOpencode }),
    DEFAULTS({ L.common.permissions }, { L.opencode.settings.whatOpencodeAsksBeforeActingAnd }),
    PROVIDERS({ L.settings.agents.provider }, { L.opencode.settings.signInOrAddAnApi }),
    MCP({ L.common.mcpServers }, { L.opencode.settings.toolsOpencodeCanCallPresetsAnd }),
    SKILLS({ L.common.skills }, { L.opencode.settings.addSkillsFromGithubUpdateOr })
;
    val title: String get() = titleText()
    val subtitle: String get() = subtitleText()
}

/** One page of Settings → OpenCode. */
@Composable
fun OpenCodeSettingsScreen(
    backend: OpenCodeChatBackend,
    page: OpenCodeSettingsPage = OpenCodeSettingsPage.SERVER,
    onOpenRea: () -> Unit = {},
    onOpenReaGroups: () -> Unit = {}
) {
    if (page == OpenCodeSettingsPage.SKILLS) {
        Column(
            Modifier.fillMaxSize().settingsScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            ai.antigem.ui.settings.AgentSkillsPanel(ai.antigem.domain.model.AgentKind.OPENCODE)
        }
        return
    }
    val scope = rememberCoroutineScope()
    val state by backend.state.collectAsState()
    val status by backend.status.collectAsState()
    val mode by backend.prefs.permissionMode.collectAsState()
    val defaultAgent by backend.prefs.agent.collectAsState()
    val responseTimeoutSec by backend.prefs.responseTimeoutSec.collectAsState()
    val agents by backend.agents.collectAsState()
    var loading by remember { mutableStateOf(false) }
    var restarting by remember { mutableStateOf(false) }

    suspend fun reload() {
        loading = true
        backend.refreshStatus()
        loading = false
    }

    if (ai.antigem.ui.settings.LocalSettingsReady.current) LaunchedEffect(Unit) {
        if (page == OpenCodeSettingsPage.SERVER || page == OpenCodeSettingsPage.PROVIDERS) reload()
    }

    Column(
        Modifier.fillMaxSize().settingsScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (page == OpenCodeSettingsPage.SERVER) ai.antigem.ui.settings.agents.AgentTarget(L.drawer.chatHistoryDrawer.opencode)
        // ---- server
        if (page == OpenCodeSettingsPage.SERVER) ClaudeCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ai.antigem.ui.agents.AgentMark(ai.antigem.domain.model.AgentKind.OPENCODE, size = 40.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(L.drawer.chatHistoryDrawer.opencode, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    Text(
                        listOfNotNull(state.label, status?.version, if (status?.running == true) L.opencode.settings.serverRunning else null).joinToString(" · "),
                        fontSize = 12.sp,
                        color = if (state == OpenCodeState.READY) OpenCodeAccent else MaterialTheme.colorScheme.error
                    )
                }
                RefreshIconButton(loading) { scope.launch { reload() } }
            }
            status?.binary?.let {
                Spacer(Modifier.height(6.dp))
                Text(it, fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f))
            }
            if (state == OpenCodeState.NOT_INSTALLED) {
                Spacer(Modifier.height(8.dp))
                Text(
                    L.opencode.settings.opencodeIsNotInstalledOnThe,
                    fontSize = 12.5.sp, lineHeight = 17.sp
                )
            }
            status?.error?.takeIf { state != OpenCodeState.READY || status?.running == false }?.let {
                Spacer(Modifier.height(6.dp))
                Text(it, fontSize = 11.5.sp, color = MaterialTheme.colorScheme.error, maxLines = 4, overflow = TextOverflow.Ellipsis)
            }
            if (state == OpenCodeState.READY) {
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = {
                        restarting = true
                        backend.restartServer { err ->
                            restarting = false
                            if (err == null) toast(L.opencode.settings.opencodeRestarted) else toast(L.opencode.settings.restartFailedErr(err), ok = false)
                            scope.launch { reload() }
                        }
                    },
                    enabled = !restarting,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.searchableSetting(
                        SettingsSection.OPENCODE_PAGE, L.opencode.settings.restartOpencode, hint = L.opencode.settings.runningRepliesStopWhenOpencodeRestarts,
                        keywords = "server start reload", page = "SERVER"
                    )
                ) {
                    if (restarting) CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp) else Icon(Icons.Outlined.Refresh, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (status?.running == true) L.opencode.settings.restartOpencode else L.opencode.settings.startOpencode)
                }
                Text(
                    L.opencode.settings.runningRepliesStopWhenOpencodeRestarts,
                    fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f), modifier = Modifier.padding(top = 4.dp)
                )
            }
        }
        // ---- defaults
        if (page == OpenCodeSettingsPage.DEFAULTS) {
        SectionTitle(L.common.approvals)
        ClaudeCard(Modifier.searchableSetting(
            SettingsSection.OPENCODE_PAGE, L.common.approvals, hint = L.opencode.settings.appliesToNewChatsAndTo,
            keywords = "permission mode ask auto", page = "DEFAULTS"
        )) {
            listOf(OpenCodePreferences.MODE_ASK, OpenCodePreferences.MODE_AUTO, OpenCodePreferences.MODE_DEFAULT).forEach { m ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).selectable(selected = mode == m, role = Role.RadioButton) { backend.setPermissionMode(m) }.padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(selected = mode == m, onClick = { backend.setPermissionMode(m) }, modifier = Modifier.mergedIntoRow())
                    Column {
                        Text(openCodeModeLabel(m), fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
                        Text(openCodeModeDescription(m), fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
                    }
                }
            }
            Text(
                L.opencode.settings.appliesToNewChatsAndTo,
                fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f), modifier = Modifier.padding(top = 4.dp)
            )
        }
        SectionTitle(L.opencode.settings.agentForNewChats)
        ClaudeCard(Modifier.searchableSetting(
            SettingsSection.OPENCODE_PAGE, L.opencode.settings.agentForNewChats, hint = L.opencode.settings.buildMakesChangesPlanOnlyReads,
            keywords = "build plan default mode", page = "DEFAULTS"
        )) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                agents.ifEmpty {
                    listOf(ai.antigem.data.agent.opencode.OpenCodeAgent("build", "build", ""), ai.antigem.data.agent.opencode.OpenCodeAgent("plan", "plan", ""))
                }.forEach { a ->
                    FilterChip(selected = defaultAgent == a.id, onClick = { backend.prefs.setAgent(a.id) }, label = { Text(a.name.replaceFirstChar { it.uppercase() }) })
                }
            }
            Text(
                L.opencode.settings.buildMakesChangesPlanOnlyReads,
                fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f), modifier = Modifier.padding(top = 6.dp)
            )
        }

        }

        // ---- response timeout (top of Providers page, where API providers live)
        if (page == OpenCodeSettingsPage.PROVIDERS) {
            ai.antigem.ui.agents.AgentTimeoutCard(
                seconds = responseTimeoutSec,
                presets = listOf(90, 180, 300, 600, 900, 1800, 0),
                zeroLabel = L.common.off,
                accent = MaterialTheme.colorScheme.primary,
                subtitle = L.opencode.settings.responseTimeoutHint,
                onSelect = { sec ->
                    backend.prefs.setResponseTimeoutSec(sec)
                    toast(L.agents.timeout.saved)
                },
                modifier = Modifier.searchableSetting(
                    SettingsSection.OPENCODE_PAGE,
                    L.agents.timeout.responseTimeout,
                    hint = L.opencode.settings.responseTimeoutHint,
                    keywords = "timeout stall watchdog wait seconds slow model",
                    page = "PROVIDERS"
                )
            )
            OpenCodeProvidersPage(backend)
        }

        if (page == OpenCodeSettingsPage.MCP) OpenCodeMcpPage(backend, onOpenRea, onOpenReaGroups)
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text.uppercase(), fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp,
        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f), modifier = Modifier.padding(start = 4.dp, top = 4.dp)
    )
}
