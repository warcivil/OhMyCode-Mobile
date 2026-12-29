package ai.antigem.ui.opencode

import ai.antigem.R
import ai.antigem.data.agent.opencode.LamaView
import ai.antigem.data.agent.opencode.OpenCodeChatBackend
import ai.antigem.data.agent.opencode.lamaModelGroups
import ai.antigem.domain.model.AgentKind
import ai.antigem.domain.model.AiModel
import ai.antigem.i18n.L
import ai.antigem.ui.components.OpenCodeAccent
import ai.antigem.ui.models.ModelPickerPanel
import ai.antigem.ui.models.ModelResults
import ai.antigem.ui.models.NoModelMatches
import ai.antigem.ui.models.selectedModelRow
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.AltRoute
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/** One shared price and availability snapshot for all OhMyLama models. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OpenCodeModelPicker(backend: OpenCodeChatBackend, onDismiss: () -> Unit, onInspect: (String) -> Unit) {
    val confirmChoice = ai.antigem.ui.components.rememberChatConfirmation()
    val models by backend.availableModels.collectAsState()
    val selected by backend.selectedModelId.collectAsState()
    val isRunning by backend.isCurrentChatActivelyRunning.collectAsState()
    val context = androidx.compose.ui.platform.LocalContext.current
    val refreshing by backend.isRefreshingModels.collectAsState()
    val error by backend.modelsError.collectAsState()
    val recent by backend.recentModels.collectAsState()
    val catalog by backend.lama.state.collectAsState()
    val scope = rememberCoroutineScope()
    LaunchedEffect(backend) {
        if (models.isEmpty() && !refreshing) backend.refreshModels()
        backend.lama.refresh()
    }

    LamaModelPanel(models, selected, recent, catalog, refreshing, error,
        onRefresh = {
            backend.refreshLamaModels()
            scope.launch { backend.lama.refresh(force = true) }
        },
        onInspect = { model ->
            onDismiss()
            onInspect(model)
        },
        onPick = { id ->
            if (isRunning) {
                android.widget.Toast.makeText(context, L.models.modelSelectorBottom.waitForReply, android.widget.Toast.LENGTH_SHORT).show()
            } else {
                backend.selectModel(id)
                confirmChoice()
                onDismiss()
            }
        },
    )
}

@Composable
internal fun LamaModelPanel(
    models: List<AiModel>, selected: String, recent: List<String>, catalog: LamaView,
    refreshing: Boolean, error: String?, onRefresh: () -> Unit, onPick: (String) -> Unit, onInspect: (String) -> Unit,
) {
    val search = rememberTextFieldState()
    val query = search.text.toString().trim()
    ModelPickerPanel(
        agent = AgentKind.OPENCODE, search = search,
        detail = if (models.isNotEmpty()) L.models.quotaGroupUi.countModels(models.size) else null,
        hint = L.opencode.model.searchModelsOrProviders,
        refreshing = refreshing,
        onRefresh = onRefresh,
    ) {
        val shown = models.filter {
            query.isBlank() || it.displayName.contains(query, true) || it.id.contains(query, true) || it.description.contains(query, true)
        }
        val groups = lamaModelGroups(shown, if (query.isBlank()) recent else emptyList(), { it.id }) {
            it.baseName.ifBlank { it.id.substringBefore('/') }
        }
        val recentLabel = mobileString(R.string.omc_recent)
        val selectedRow = selectedModelRow(groups.map { it.second }) { it.id == selected }
        val stale = catalog.catalogFailed && catalog.catalog != null
        val notice = error != null || stale
        ModelResults(
            if (selectedRow >= 0 && notice) selectedRow + 1 else selectedRow,
            query, "", null
        ) {
            if (notice) item {
                Text(error ?: mobileString(R.string.omc_stale), fontSize = 12.5.sp,
                    color = if (error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 6.dp))
            }
            if (query.isNotBlank() && shown.isEmpty()) item { NoModelMatches() }
            groups.forEach { (provider, list) ->
                item(key = "h_$provider") {
                    Text(
                        (provider ?: recentLabel).uppercase(), fontSize = 10.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f),
                        modifier = Modifier.padding(start = 4.dp, top = 12.dp, bottom = 6.dp)
                    )
                }
                items(list, key = { it.id }) { m ->
                    val isOn = m.id == selected
                    val model = m.id.removePrefix("ohmylama/")
                    val rates = catalog.catalog
                    val primary = catalog.account?.routes?.get(model)?.firstOrNull()?.takeIf { it in rates?.routes?.get(model).orEmpty() }
                    val status = catalog.status(if (primary == null) model else "$model-$primary", System.currentTimeMillis())
                    val tariff = rates?.tariff(model, catalog.account)
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (isOn) OpenCodeAccent.copy(alpha = .11f) else Color.Transparent,
                        border = if (isOn) BorderStroke(1.dp, OpenCodeAccent.copy(alpha = .32f)) else null,
                        // selectable: TalkBack says "Selected" / "Not selected" (same tap and ripple as clickable)
                        modifier = Modifier.fillMaxWidth().padding(vertical = 1.dp).clip(RoundedCornerShape(14.dp)).selectable(selected = isOn, role = Role.RadioButton) {
                            onPick(m.id)
                        }
                    ) {
                        Row(Modifier.heightIn(min = 56.dp).padding(start = 12.dp, top = 5.dp, bottom = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                            Signal(status)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(m.displayName, modifier = Modifier.weight(1f, fill = false), fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    if (primary != null) Text(L.opencode.model.routeValue(primary.drop(1)), fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                                    if (isOn) Icon(Icons.Outlined.Check, null, tint = OpenCodeAccent, modifier = Modifier.size(16.dp))
                                }
                                Text(
                                    priceSummary(tariff, rates == null && !catalog.catalogFailed) +
                                        (tariff?.base?.read?.takeIf { tariff.requestRub == null }?.let {
                                            "  ·  " + mobileString(R.string.omc_cache_short, money(it))
                                        } ?: ""),
                                    fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(onClick = { onInspect(model) }) {
                                val multiple = rates?.routes?.get(model).orEmpty().size > 1
                                Icon(if (multiple) Icons.Outlined.AltRoute else Icons.Outlined.Info,
                                    mobileString(R.string.omc_inspect, m.displayName),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(19.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}
