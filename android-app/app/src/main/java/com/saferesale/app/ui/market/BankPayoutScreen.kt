package com.saferesale.app.ui.market

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import java.security.MessageDigest
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.saferesale.app.data.ApiClient
import com.saferesale.app.ui.theme.BrandInk
import com.saferesale.app.ui.theme.BrandLime
import kotlinx.coroutines.launch
import retrofit2.HttpException
import java.text.DateFormat
import java.util.Date

internal fun demoCheckoutError(e: Exception): String = when ((e as? HttpException)?.code()) {
    426 -> UPDATE_CHECKOUT
    409 -> "Checkout unavailable. Check listing availability and seller bank setup."
    503 -> "Checkout requires a server with Razorpay test mode enabled."
    else -> "Checkout could not start. Please try again."
}

internal const val UPDATE_CHECKOUT = "Install the latest SafeResale app to continue with checkout. Your order history will stay in your account."

@Composable
internal fun CheckoutUpdateDialog(dismiss: () -> Unit) {
    AlertDialog(onDismissRequest = dismiss, title = { Text("Update SafeResale") },
        text = { Text(UPDATE_CHECKOUT) },
        confirmButton = { TextButton(onClick = dismiss) { Text("OK") } })
}

private fun money(value: Any?) = formatPrice(((value as? Number)?.toLong() ?: 0L) / 100.0)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BankPayoutScreen(
    token: String?, onVerify: () -> Unit, onBack: () -> Unit, onLabel: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var data by remember(token) { mutableStateOf<Map<String, Any>?>(null) }
    var busy by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val bank = data?.get("account") as? Map<*, *>
    val rows = (data?.get("rows") as? List<*>)?.filterIsInstance<Map<*, *>>().orEmpty()
    val auth = "Bearer $token"
    fun refresh() {
        if (busy) return
        busy = true
        error = ""
        scope.launch {
            try {
                data = ApiClient.service.sellerEarnings(auth)
                val current = data?.get("account") as? Map<*, *>
                if (current != null) onLabel("${current["bank"]} •••• ${current["last4"]}")
            } catch (_: Exception) {
                error = "Could not refresh payouts. Try again."
            } finally { busy = false }
        }
    }
    LaunchedEffect(token) { refresh() }
    fun back() {
        if (editing) { editing = false; error = "" } else onBack()
    }
    BackHandler { if (!busy) back() }
    Scaffold(topBar = {
        TopAppBar(title = { Text(if (editing) "Bank details" else "Bank & payouts") },
            navigationIcon = {
                IconButton(onClick = { back() }, enabled = !busy) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
                }
            }, actions = {
                if (!editing) IconButton(onClick = { refresh() }, enabled = !busy) {
                    Icon(Icons.Default.Refresh, "Refresh payouts")
                }
            })
    }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding).imePadding(),
            contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            item {
                Text("Test mode · No real transfers", style = MaterialTheme.typography.labelLarge)
                Text("Use fictional bank details. SafeResale holds the test payment until the buyer reviews the item and confirms receipt.",
                    style = MaterialTheme.typography.bodyMedium)
            }
            if (busy) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            if (!editing && error.isNotBlank()) item {
                Text(error, color = MaterialTheme.colorScheme.error)
                TextButton(onClick = { refresh() }) { Text("Retry") }
            }
            if (data == null) return@LazyColumn
            if (editing) {
                item {
                    SellerBankForm(bank != null, busy, error) { fields ->
                        busy = true
                        error = ""
                        scope.launch {
                            try {
                                val version = bank?.get("version")
                                val payload = if (version == null) fields else fields + ("previous" to version)
                                val saved = ApiClient.service.saveSellerBank(payload, auth)
                                data = data.orEmpty() + ("account" to saved)
                                onLabel("${saved["bank"]} •••• ${saved["last4"]}")
                                editing = false
                            } catch (e: HttpException) {
                                error = when (e.code()) {
                                    409 -> "Account already linked or changed. Refresh and check the details."
                                    403 -> "Complete your seller check first."
                                    else -> "Check your details and try again."
                                }
                            } catch (_: Exception) {
                                error = "Could not save. Check your connection."
                            } finally { busy = false }
                        }
                    }
                }
                return@LazyColumn
            }
            item {
                Surface(shape = RoundedCornerShape(24.dp), color = BrandInk, contentColor = BrandLime) {
                    Column(Modifier.fillMaxWidth().padding(22.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Icons.Default.AccountBalance, null)
                        Text(bank?.get("bank")?.toString() ?: "Set up your payouts",
                            style = MaterialTheme.typography.titleLarge)
                        if (bank != null) {
                            Text("••••   ${bank["last4"]}", style = MaterialTheme.typography.headlineMedium)
                            Text("${bank["holder"]} · ${bank["account_type"]}")
                            Text("IFSC  ${bank["ifsc"]}")
                            Text("Saved · Bank ownership not verified", style = MaterialTheme.typography.labelMedium)
                        } else Text("Add a test bank account for your sales.")
                    }
                }
            }
            item {
                if (data?.get("eligible") != true) Button(onClick = onVerify) { Text("Verify seller identity") }
                else OutlinedButton(onClick = { editing = true; error = "" }, enabled = !busy) {
                    Text(if (bank == null) "Add bank account" else "Change bank account")
                }
            }
            item {
                SalesSummary(data)
                HorizontalDivider(Modifier.padding(vertical = 18.dp))
                Text("All transactions", style = MaterialTheme.typography.titleLarge)
                if (rows.isEmpty()) Text("Your first buyer payment will appear here.")
            }
            items(rows, key = { it["order"].toString() }) { row -> SaleTimeline(row) }
        }
    }
}

@Composable
internal fun SalesSummary(data: Map<String, Any>?) {
    Text("Completed sales", style = MaterialTheme.typography.titleLarge)
    Text(money(data?.get("completed") ?: data?.get("paid")), style = MaterialTheme.typography.headlineMedium)
    Text("In escrow  ${money(data?.get("held"))}   ·   Paid out  ${money(data?.get("paid"))}")
    if (((data?.get("historical") as? Number)?.toLong() ?: 0L) > 0) {
        Text("Previous system sales  ${money(data?.get("historical"))}", style = MaterialTheme.typography.titleSmall)
        Text("Included in completed sales. Historical payouts are unconfirmed.",
            style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
internal fun SaleTimeline(row: Map<*, *>) {
    var expanded by remember { mutableStateOf(false) }
    val events = (row["events"] as? List<*>)?.filterIsInstance<Map<*, *>>().orEmpty()
    Card(onClick = { expanded = !expanded }, shape = RoundedCornerShape(18.dp)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(row["title"].toString(), style = MaterialTheme.typography.titleMedium)
            Text(money(row["gross"]), style = MaterialTheme.typography.titleLarge)
            Text(row["stage"].toString(), style = MaterialTheme.typography.labelLarge)
            if (row["last4"] != null) Text("${row["bank"]} •••• ${row["last4"]}")
            if (expanded) {
                HorizontalDivider()
                events.forEach { event ->
                    Text(event["label"].toString(), style = MaterialTheme.typography.titleSmall)
                    val time = event["at"] as? Number
                    val detail = event["detail"] as? String
                    val date = time?.let { DateFormat.getDateTimeInstance().format(Date((it.toDouble() * 1000).toLong())) }
                    val status = listOfNotNull(detail, date).joinToString(" · ").ifBlank { "Pending" }
                    Text(status,
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                (row["note"] as? String)?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                row["rating"]?.let { Text("Buyer rating  ${(it as Number).toInt()}/5") }
                row["comment"]?.toString()?.takeIf { it.isNotBlank() }?.let { Text(it) }
                Text("Order ${row["order"]}", style = MaterialTheme.typography.bodySmall)
            }
            Text(if (expanded) "Hide timeline" else "View timeline", style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
internal fun SellerBankForm(replacing: Boolean, busy: Boolean, error: String, save: (Map<String, Any>) -> Unit) {
    var holder by remember { mutableStateOf("") }
    var bank by remember { mutableStateOf("") }
    var number by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var ifsc by remember { mutableStateOf("") }
    var type by remember { mutableStateOf("Savings") }
    val validIfsc = Regex("[A-Z]{4}0[A-Z0-9]{6}").matches(ifsc)
    val ready = holder.trim().length >= 2 && bank.trim().length >= 2 &&
        number.length in 9..18 && number == confirm && validIfsc
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (replacing) Text("This change applies to future orders only.")
        OutlinedTextField(holder, { holder = it.take(80) }, Modifier.fillMaxWidth(), enabled = !busy,
            label = { Text("Account holder name") }, singleLine = true)
        OutlinedTextField(bank, { bank = it.take(80) }, Modifier.fillMaxWidth(), enabled = !busy,
            label = { Text("Bank name") }, singleLine = true)
        OutlinedTextField(number, { number = it.filter { c -> c in '0'..'9' }.take(18) },
            Modifier.fillMaxWidth(), enabled = !busy, label = { Text("Account number") },
            visualTransformation = PasswordVisualTransformation(), singleLine = true,
            supportingText = { Text("9 to 18 digits · Use a test number") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
        OutlinedTextField(confirm, { confirm = it.filter { c -> c in '0'..'9' }.take(18) },
            Modifier.fillMaxWidth(), enabled = !busy, label = { Text("Confirm account number") },
            isError = confirm.isNotBlank() && confirm != number, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
        if (confirm.isNotEmpty() && confirm != number) Text("Numbers must match.", color = MaterialTheme.colorScheme.error)
        OutlinedTextField(ifsc, { ifsc = it.trim().uppercase().take(11) }, Modifier.fillMaxWidth(),
            enabled = !busy, label = { Text("IFSC code") }, singleLine = true,
            supportingText = { Text("11 characters, for example TEST0001234") },
            isError = ifsc.length == 11 && !validIfsc)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            listOf("Savings", "Current").forEach { option ->
                FilterChip(selected = option == type, onClick = { type = option }, label = { Text(option) })
            }
        }
        if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
        Button(onClick = {
            val digest = MessageDigest.getInstance("SHA-256").digest("$ifsc|$number".toByteArray())
                .joinToString("") { "%02x".format(it) }
            save(mapOf("holder" to holder.trim(), "bank" to bank.trim(), "account_type" to type,
                "ifsc" to ifsc, "last4" to number.takeLast(4), "fingerprint" to digest))
        }, enabled = ready && !busy, modifier = Modifier.fillMaxWidth()) {
            Text(if (busy) "Saving…" else "Save bank account")
        }
    }
}
