package ai.antigem.ui.opencode

import ai.antigem.R
import ai.antigem.data.agent.opencode.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import java.text.NumberFormat
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

internal fun money(value: Double, currency: String = "$"): String {
    val amount = NumberFormat.getNumberInstance().apply {
        minimumFractionDigits = 2
        maximumFractionDigits = if (currency == "₽") 2 else 12
    }.format(value)
    return "$amount $currency"
}

@Composable
internal fun LamaStatus.color(): Color = when (this) {
    LamaStatus.DOWN -> MaterialTheme.colorScheme.error
    LamaStatus.UNKNOWN -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .8f)
    LamaStatus.UP -> if (MaterialTheme.colorScheme.surface.luminance() < .4f) Color(0xFF61D8A5) else Color(0xFF087550)
    LamaStatus.SLOW -> if (MaterialTheme.colorScheme.surface.luminance() < .4f) Color(0xFFFFC46B) else Color(0xFF995500)
}

@Composable
internal fun LamaStatus.label(): String = mobileString(when (this) {
    LamaStatus.DOWN -> R.string.omc_down
    LamaStatus.UP -> R.string.omc_up
    LamaStatus.SLOW -> R.string.omc_slow
    LamaStatus.UNKNOWN -> R.string.omc_unknown
})

@Composable
internal fun Signal(status: LamaStatus) {
    val description = status.label()
    Box(Modifier.size(8.dp).background(status.color(), CircleShape).semantics { contentDescription = description })
}

@Composable
internal fun priceSummary(tariff: LamaTariff?, loading: Boolean): String {
    tariff?.requestRub?.let { return mobileString(R.string.omc_per_request, money(it, "₽")) }
    tariff?.base?.let { return mobileString(R.string.omc_cost_short, money(it.input), money(it.output)) }
    return mobileString(if (loading) R.string.omc_loading else R.string.omc_missing)
}

internal data class RouteAvailability(val online: Int, val unknown: Int, val total: Int) {
    val compact get() = if (unknown == 0) "$online/$total" else "· $total"

    @Composable
    fun description(): String = when {
        unknown == 0 -> mobileString(R.string.omc_available, compact)
        unknown == total -> mobileString(R.string.omc_unknown)
        else -> mobileString(R.string.omc_partial_availability, online, unknown)
    }
}

internal fun LamaView.availability(model: String, active: List<String>, now: Long): RouteAvailability {
    val states = active.map { status("$model-$it", now) }
    return RouteAvailability(states.count { it.available }, states.count { it == LamaStatus.UNKNOWN }, states.size)
}

// A manual refresh or model picker can publish a snapshot between periodic ticks.
// Re-read the clock immediately in that case, without extending the freshness window.
internal fun LamaView.routeTime(tick: Long, clock: () -> Long = System::currentTimeMillis): Long =
    if (catalogAt > tick) clock() else tick

@Composable
internal fun LamaControls(backend: OpenCodeChatBackend, openAccount: () -> Unit) {
    val store = backend.lama
    val view by store.state.collectAsState()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val selected by backend.selectedModelId.collectAsState()
    val state by backend.state.collectAsState()
    val model = selected.removePrefix("ohmylama/")
    val scope = rememberCoroutineScope()
    var tick by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val now = view.routeTime(tick)
    val connected by backend.connectedProviders.collectAsState()
    if (state != OpenCodeState.READY) return
    LaunchedEffect(lifecycle, store, view.epoch, connected) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (isActive) {
                tick = System.currentTimeMillis()
                store.refresh()
                tick = System.currentTimeMillis()
                delay(30_000)
            }
        }
    }

    var sheet by remember(model, view.epoch) { mutableStateOf(false) }
    val account = view.account
    var signIn by remember(backend, view.epoch) { mutableStateOf<OpenCodeAuth.Integration?>(null) }
    var connecting by remember(backend) { mutableStateOf(false) }
    signIn?.let { integration ->
        ProviderSignInSheet(backend, integration, onDismiss = { signIn = null }) {
            signIn = null
            store.invalidateAccount()
            backend.refreshModels()
        }
    }
    val balance = account?.balance
    val ids = view.catalog?.routes?.get(model).orEmpty()
    val active = account?.routes?.get(model).orEmpty().filter { it in ids }.ifEmpty { ids }
    val multiple = ids.size > 1
    val primary = account?.routes?.get(model)?.firstOrNull()?.takeIf { it in ids }
    val status = view.status(if (primary == null) model else "$model-$primary", now)
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f)) {
            if (balance == null) {
                TextButton(onClick = {
                    if (account?.status == "disconnected") {
                        connecting = true
                        scope.launch {
                            try {
                                signIn = backend.client.integrations().getOrNull()?.firstOrNull { it.id == LAMA_PROVIDER }
                                if (signIn == null) openAccount()
                            } finally {
                                connecting = false
                            }
                        }
                    } else openAccount()
                }, enabled = account != null && !connecting, contentPadding = PaddingValues(horizontal = 6.dp)) {
                    Icon(Icons.Outlined.AccountCircle, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(mobileString(when (account?.status) {
                        "disconnected" -> R.string.omc_sign_in
                        "invalid-key" -> R.string.omc_invalid
                        "blocked" -> R.string.omc_blocked
                        else -> R.string.omc_connect
                    }), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            } else {
                BalanceControl(balance, openAccount) { scope.launch { store.refresh(force = true) } }
            }
        }
        if (selected.startsWith("ohmylama/") && model.isNotBlank()) {
            Row(
                Modifier.widthIn(max = 185.dp).heightIn(min = 40.dp).clip(RoundedCornerShape(14.dp))
                    .clickable(role = Role.Button) { sheet = true }.padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Signal(status)
                val label = if (multiple) mobileString(R.string.omc_routes) + " " + view.availability(model, active, now).compact
                    else mobileString(R.string.omc_rate)
                Text(label, fontWeight = FontWeight.Medium, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Icon(Icons.Outlined.ExpandMore, null, Modifier.size(16.dp))
            }
        }
    }
    if (sheet) LamaRouteSheet(
        model = model, store = store, view = view, now = now,
        onDismiss = { sheet = false }, onLogin = { sheet = false; openAccount() },
    )
}

/** Inspect another model without selecting it or interrupting the current conversation. */
@Composable
internal fun LamaModelDetails(backend: OpenCodeChatBackend, model: String, onDismiss: () -> Unit, onLogin: () -> Unit) {
    val store = backend.lama
    val view by store.state.collectAsState()
    val epoch = remember(store) { view.epoch }
    if (epoch != view.epoch) {
        LaunchedEffect(epoch) { onDismiss() }
        return
    }
    LaunchedEffect(model) { store.refresh() }
    LamaRouteSheet(model, store, view, System.currentTimeMillis(), onDismiss, onLogin)
}

@Composable
private fun BalanceControl(balance: Double, openAccount: () -> Unit, refresh: () -> Unit) {
    val uri = LocalUriHandler.current
    val context = LocalContext.current
    var expanded by remember { mutableStateOf(false) }
    val label = mobileString(R.string.omc_balance)
    Row(
        Modifier.heightIn(min = 40.dp).clip(RoundedCornerShape(14.dp))
            .clickable(role = Role.Button, onClickLabel = label) { expanded = true }.padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.AccountBalanceWallet, label, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(7.dp))
        Text(money(balance, "₽"), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            color = if (balance <= 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
    }
    DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
        Text(label + " · " + money(balance, "₽"), Modifier.padding(horizontal = 16.dp, vertical = 10.dp), fontWeight = FontWeight.SemiBold)
        HorizontalDivider()
        DropdownMenuItem(
            text = { Text(mobileString(R.string.omc_top_up)) },
            leadingIcon = { Icon(Icons.Outlined.Add, null) },
            onClick = {
                expanded = false
                runCatching { uri.openUri(LAMA_TOPUP_URL) }.onFailure {
                    android.widget.Toast.makeText(context, R.string.omc_no_browser, android.widget.Toast.LENGTH_SHORT).show()
                }
            },
        )
        DropdownMenuItem(
            text = { Text(mobileString(R.string.omc_retry)) },
            leadingIcon = { Icon(Icons.Outlined.Refresh, null) },
            onClick = { expanded = false; refresh() },
        )
        DropdownMenuItem(
            text = { Text(mobileString(R.string.omc_connect)) },
            leadingIcon = { Icon(Icons.Outlined.AccountCircle, null) },
            onClick = { expanded = false; openAccount() },
        )
    }
}
