package ai.antigem.ui.opencode

import ai.antigem.R
import ai.antigem.data.agent.opencode.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Date
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LamaRouteSheet(
    model: String, store: LamaStore, view: LamaView, now: Long, onDismiss: () -> Unit, onLogin: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val ids = view.catalog?.routes?.get(model).orEmpty()
    val multiple = ids.size > 1
    // Freeze the editing baseline once an authenticated account arrives. A transient connection
    // failure disables Apply, but does not discard unsaved changes or present a false sign-in prompt.
    var baseline by remember(model, view.epoch, multiple) { mutableStateOf<LamaView?>(null) }
    val original = baseline ?: view
    if (baseline == null && view.account?.routes != null && multiple) SideEffect { baseline = view }
    val saved = original.account?.routes?.get(model).orEmpty()
    val start = remember(model, view.epoch, original.catalog?.routes?.get(model), saved) {
        LamaOrder.initial(original.catalog?.routes?.get(model).orEmpty(), saved, store.layout(model))
    }
    var draft by remember(start) { mutableStateOf(start) }
    var opened by remember(start) { mutableStateOf(start.rows.firstOrNull()?.takeIf { start.rows.size < 3 }) }
    var saving by remember { mutableStateOf(false) }
    var refreshing by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val accountOffline = view.account?.status == "unavailable"
    val changed = original.catalog?.routes?.get(model) != view.catalog?.routes?.get(model) ||
        original.account?.routes?.get(model) != view.account?.routes?.get(model)
    val writable = multiple && view.account?.routes != null && !changed && !saving && !view.catalogFailed
    val colors = MaterialTheme.colorScheme
    val active = draft.active
    val warning = when {
        !multiple -> null
        accountOffline -> R.string.omc_account_offline
        changed -> R.string.omc_changed
        view.catalogFailed -> R.string.omc_stale
        active.isNotEmpty() && active.all { view.status("$model-$it", now) == LamaStatus.DOWN } -> R.string.omc_no_routes
        !draft.automatic && active.size > 1 && view.status("$model-${active.firstOrNull()}", now) == LamaStatus.DOWN -> R.string.omc_failover
        !draft.automatic && active.size == 1 -> R.string.omc_only
        else -> null
    }
    ModalBottomSheet(
        onDismissRequest = { if (!saving) onDismiss() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.surface,
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(mobileString(if (multiple) R.string.omc_routes else R.string.omc_details),
                        style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                    CopyableModelId(model)
                }
                IconButton(enabled = !refreshing && !saving, onClick = {
                    scope.launch {
                        refreshing = true
                        try { store.refresh(force = true) } finally { refreshing = false }
                    }
                }) {
                    if (refreshing) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    else Icon(Icons.Outlined.Refresh, mobileString(R.string.omc_retry))
                }
            }
            Column(
                Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (multiple) {
                    ModeSwitch(mobileString(R.string.omc_auto), mobileString(R.string.omc_manual), draft.automatic, writable) {
                        draft = draft.copy(automatic = it)
                        failed = false
                    }
                    Text(mobileString(R.string.omc_rules), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    if (view.account?.routes == null && !accountOffline) {
                        TextButton(onClick = onLogin, contentPadding = PaddingValues(0.dp)) {
                            Text(mobileString(R.string.omc_no_access))
                        }
                    }
                    warning?.let { Text(mobileString(it), style = MaterialTheme.typography.bodyMedium, color = LamaStatus.SLOW.color()) }
                    val rows = if (draft.automatic) ids else draft.rows
                    rows.forEachIndexed { index, id ->
                        key(id) {
                            val position = active.indexOf(id)
                            val label = when {
                                draft.automatic -> null
                                position < 0 -> mobileString(R.string.omc_off)
                                position == 0 -> mobileString(R.string.omc_primary)
                                else -> mobileString(R.string.omc_backup, position)
                            }
                            val key = "$model-$id"
                            val tariff = view.catalog?.tariffs?.get(key)
                            val status = view.status(key, now)
                            val expanded = opened == id
                            val name = "Route-" + id.drop(1)
                            Surface(
                                shape = RoundedCornerShape(18.dp),
                                color = if (expanded) colors.surfaceContainer else colors.surfaceContainerLow,
                                border = BorderStroke(1.dp, if (expanded) colors.primary.copy(alpha = .7f) else colors.outlineVariant),
                            ) {
                                Column(Modifier.fillMaxWidth()) {
                                    Row(
                                        Modifier.fillMaxWidth().clickable(role = Role.Button) { opened = if (expanded) null else id }
                                            .padding(horizontal = 14.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                            Text(if (label == null) name else "$name · $label",
                                                fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleMedium)
                                            StatusText(status)
                                            if (!expanded) Text(priceSummary(tariff, false), color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                                        }
                                        Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                                            mobileString(if (expanded) R.string.omc_expanded else R.string.omc_details))
                                    }
                                    if (!draft.automatic) {
                                        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                            IconButton(enabled = writable && index > 0, onClick = { draft = draft.move(id, -1) }) {
                                                Icon(Icons.Outlined.ArrowUpward, mobileString(R.string.omc_higher, name))
                                            }
                                            IconButton(enabled = writable && index < draft.rows.lastIndex, onClick = { draft = draft.move(id, 1) }) {
                                                Icon(Icons.Outlined.ArrowDownward, mobileString(R.string.omc_lower, name))
                                            }
                                            Spacer(Modifier.weight(1f))
                                            val description = mobileString(R.string.omc_include, name)
                                            Switch(
                                                checked = position >= 0,
                                                enabled = writable && (position < 0 || active.size > 1),
                                                modifier = Modifier.semantics { contentDescription = description },
                                                onCheckedChange = { draft = draft.toggle(id) },
                                            )
                                        }
                                    } else if (writable) {
                                        TextButton(onClick = { draft = draft.primary(id); opened = id }, modifier = Modifier.padding(start = 4.dp)) {
                                            Text(mobileString(R.string.omc_make_primary))
                                        }
                                    }
                                    if (expanded) {
                                        HorizontalDivider(color = colors.outlineVariant)
                                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                            CopyableModelId(key)
                                            Pricing(tariff)
                                            val common = view.catalog?.health?.get(model)
                                            val route = view.catalog?.health?.get(key)
                                            var aggregate by remember { mutableStateOf(false) }
                                            if (common != null) {
                                                Text(mobileString(R.string.omc_availability), style = MaterialTheme.typography.labelLarge)
                                                ModeSwitch(mobileString(R.string.omc_aggregate), name, aggregate) { aggregate = it }
                                            }
                                            val health = if (aggregate && common != null) common else route
                                            if (health == null) StatusText(LamaStatus.UNKNOWN) else Health(health)
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else {
                    val key = ids.singleOrNull()?.let { "$model-$it" } ?: model
                    if (view.catalogFailed && view.catalog != null) Text(mobileString(R.string.omc_stale), color = LamaStatus.SLOW.color())
                    val detail = if (key in view.catalog?.health.orEmpty()) key else model
                    StatusText(view.status(detail, now))
                    val tariff = view.catalog?.tariffs?.get(key) ?: view.catalog?.tariff(model, view.account)
                    if (view.catalog == null && !view.catalogFailed) Text(mobileString(R.string.omc_loading)) else Pricing(tariff)
                    Health(view.catalog?.health?.get(detail))
                }
            }
            if (failed) Text(mobileString(R.string.omc_save_error), color = colors.error, style = MaterialTheme.typography.bodySmall)
            HorizontalDivider()
            Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (multiple) {
                    Text(view.availability(model, active, now).description(),
                        Modifier.weight(1f), fontSize = 12.sp, color = colors.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                } else Spacer(Modifier.weight(1f))
                if (multiple && draft.order != start.order) {
                    TextButton(onClick = onDismiss, enabled = !saving) { Text(mobileString(R.string.omc_cancel)) }
                    Button(enabled = writable, onClick = {
                        saving = true
                        failed = false
                        scope.launch {
                            try {
                                if (store.save(model, draft, original)) onDismiss() else failed = true
                            } finally {
                                saving = false
                            }
                        }
                    }) {
                        if (saving) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        else Text(mobileString(R.string.omc_apply))
                    }
                } else Button(onClick = onDismiss) { Text(mobileString(R.string.omc_done)) }
            }
        }
    }
}

@Composable
private fun CopyableModelId(id: String) {
    val clipboard = androidx.compose.ui.platform.LocalClipboard.current
    val scope = rememberCoroutineScope()
    val label = mobileString(R.string.omc_copy_id, id)
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier
        .clip(RoundedCornerShape(8.dp))
        .clickable(role = Role.Button, onClickLabel = label) {
            scope.launch {
                clipboard.setClipEntry(androidx.compose.ui.platform.ClipEntry(android.content.ClipData.newPlainText(label, id)))
            }
        }.heightIn(min = 32.dp)
    ) {
        Text(id, modifier = Modifier.weight(1f, fill = false), color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium)
        Icon(Icons.Outlined.ContentCopy, null, Modifier.padding(start = 8.dp).size(14.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun StatusText(status: LamaStatus) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Signal(status)
        Text(status.label(), color = status.color(), style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun ModeSwitch(left: String, right: String, first: Boolean, enabled: Boolean = true, select: (Boolean) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().selectableGroup().background(colors.surfaceContainerHighest, RoundedCornerShape(14.dp)).padding(3.dp)) {
        listOf(left, right).forEachIndexed { index, text ->
            val selected = first == (index == 0)
            Box(
                Modifier.weight(1f).clip(RoundedCornerShape(11.dp))
                    .background(if (selected) colors.primaryContainer else colors.surfaceContainerHighest)
                    .selectable(selected, enabled = enabled, role = Role.Tab) { select(index == 0) }
                    .heightIn(min = 42.dp).padding(horizontal = 4.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(text, style = MaterialTheme.typography.labelLarge,
                    color = if (selected) colors.onPrimaryContainer else colors.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun Pricing(tariff: LamaTariff?) {
    if (tariff?.requestRub != null || tariff?.base == null) {
        Text(priceSummary(tariff, false), style = MaterialTheme.typography.titleMedium)
        return
    }
    var base by remember(tariff.threshold) { mutableStateOf(true) }
    val rate = if (base) tariff.base else tariff.above ?: tariff.base
    Text(mobileString(R.string.omc_cost), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
    tariff.threshold?.let {
        val n = NumberFormat.getIntegerInstance().format(it)
        ModeSwitch(mobileString(R.string.omc_below, n), mobileString(R.string.omc_above, n), base) { first -> base = first }
    }
    Row(Modifier.fillMaxWidth()) {
        PriceCell(R.string.omc_input, rate.input)
        PriceCell(R.string.omc_output, rate.output)
    }
    Row(Modifier.fillMaxWidth()) {
        PriceCell(R.string.omc_read, rate.read)
        PriceCell(R.string.omc_write, rate.write)
    }
    if (rate.writeHour != null && rate.writeHour != rate.write) Row { PriceCell(R.string.omc_hour, rate.writeHour) }
    tariff.minimumRub?.let {
        Text(mobileString(R.string.omc_min, money(it, "₽")), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun RowScope.PriceCell(label: Int, price: Double?) {
    Column(Modifier.weight(1f)) {
        Text(mobileString(label), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
        Text(price?.let { money(it) } ?: "—", fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun Health(health: LamaHealth?) {
    if (health == null) return
    HorizontalDivider()
    if (health.history.isNotEmpty()) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("24h" to R.string.omc_day, "7d" to R.string.omc_week, "30d" to R.string.omc_month).forEach { (period, label) ->
                val history = health.history[period]
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(mobileString(label), style = MaterialTheme.typography.labelMedium)
                    Text(history?.percent?.let { NumberFormat.getNumberInstance().apply { maximumFractionDigits = 2 }.format(it) + "%" }
                        ?: "—", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    history?.checks?.let { checks ->
                        Text(mobileString(R.string.omc_checks, NumberFormat.getIntegerInstance().format(checks)),
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Row(Modifier.fillMaxWidth().height(9.dp)) {
                        history?.segments?.forEach { segment ->
                            val color = when (segment) {
                                "up" -> LamaStatus.UP.color()
                                "down" -> LamaStatus.DOWN.color()
                                "slow" -> LamaStatus.SLOW.color()
                                else -> MaterialTheme.colorScheme.outlineVariant
                            }
                            Box(Modifier.weight(1f).fillMaxHeight().padding(end = .5.dp).background(color, RoundedCornerShape(1.dp)))
                        }
                    }
                }
            }
        }
    }
    health.ttftMs?.let {
        val seconds = NumberFormat.getNumberInstance().apply { maximumFractionDigits = 2 }.format(it / 1000)
        Text(mobileString(R.string.omc_token, seconds), style = MaterialTheme.typography.bodySmall)
    }
    health.checked?.let {
        val text = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(it))
        Text(mobileString(R.string.omc_checked, text), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
