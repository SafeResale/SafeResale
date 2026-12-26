package com.saferesale.app.ui.market

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

@Composable
internal fun BuyerReviewDialog(dismiss: () -> Unit, report: () -> Unit, submit: suspend (Int, String) -> Unit) {
    var rating by remember { mutableIntStateOf(0) }
    var comment by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    AlertDialog(onDismissRequest = { if (!busy) dismiss() },
        title = { Text("Review your purchase") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Submitting confirms you received the item and releases the test payout to the seller. Both of you can still read this chat, but neither can send new messages. No real money moves.")
                Text("Rate the item out of 5")
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    for (i in 1..5) FilterChip(selected = rating == i, onClick = { rating = i },
                        enabled = !busy, label = { Text(i.toString()) })
                }
                OutlinedTextField(comment, { comment = it.take(400) }, enabled = !busy,
                    label = { Text("Comment for seller (optional)") }, maxLines = 4)
                TextButton(onClick = report, enabled = !busy) { Text("Report a problem") }
                if (failed) Text("Could not confirm. Check your order and try again.", color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(onClick = dismiss, enabled = !busy) { Text("Later") } },
        confirmButton = {
            Button(enabled = rating > 0 && !busy, onClick = {
                busy = true
                scope.launch {
                    try { submit(rating, comment.trim()) }
                    catch (e: kotlinx.coroutines.CancellationException) { throw e }
                    catch (e: Exception) { failed = true }
                    finally { busy = false }
                }
            }) { Text("Submit & release") }
        })
}
