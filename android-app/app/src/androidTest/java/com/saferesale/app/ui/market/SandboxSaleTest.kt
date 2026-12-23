package com.saferesale.app.ui.market

import android.os.Bundle
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.saferesale.app.MainActivity
import com.saferesale.app.data.*
import kotlinx.coroutines.*
import org.junit.*
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory

/** Opt-in only. Requires an isolated fixture server forwarded to loopback. */
class SandboxSaleTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private fun progress(stage: String) {
        InstrumentationRegistry.getInstrumentation().sendStatus(2, Bundle().apply { putString("stream", stage + "\n") })
    }

    @Test fun testSale() {
        Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("sandboxSale") == "yes")
        val api = Retrofit.Builder().baseUrl("http://127.0.0.1:18763/")
            .addConverterFactory(GsonConverterFactory.create()).build().create(ApiService::class.java)
        runBlocking {
            suspend fun login(role: String) = "Bearer " + api.login(LoginReq("$role@example.com", "FixtureOnly-$role-42")).access_token
            val seller = login("seller")
            val buyer = login("buyer")
            check(seller != buyer)
            progress("Two accounts signed in")
            val fields = CompletableDeferred<Map<String, Any>>()
            ui.runOnUiThread {
                ui.activity.setContentView(ComposeView(ui.activity).apply {
                    setContent { MaterialTheme { Column(Modifier.verticalScroll(rememberScrollState())) {
                        SellerBankForm(false, false, "") { fields.complete(it) }
                    } } }
                })
            }
            listOf("Demo Seller", "Demo Bank", "1234567890", "1234567890", "TEST0001234").forEachIndexed { i, text ->
                ui.onAllNodes(hasSetTextAction())[i].performScrollTo().performTextInput(text)
            }
            ui.onNodeWithText("Save bank account").performScrollTo().performClick()
            val bank = api.saveSellerBank(withTimeout(5000) { fields.await() }, seller)
            check(bank["last4"] == "7890")
            progress("Demo Bank ending 7890 saved")
            val order = api.createEscrowOrder(CreateEscrowReq("670000000000000000000123"), buyer)
            val id = order["escrow_id"].toString()
            val key = order["razorpay_key_id"].toString()
            check(key.startsWith("rzp_test_") && (order["amount"] as Number).toDouble() == 8000.0)
            val paid = CompletableDeferred<VerifyPaymentReq>()
            progress("Opening Razorpay test checkout")
            ui.runOnUiThread {
                RazorpayHelper.startPayment(ui.activity, key, order["razorpay_order_id"].toString(),
                    8000.0, "Demo phone", "buyer@example.com", "9999999999",
                    { pid, oid, sig -> paid.complete(VerifyPaymentReq(pid, oid, sig)) },
                    { code, _ -> paid.completeExceptionally(IllegalStateException("Checkout error $code")) })
            }
            val payment = withTimeout(540000) { paid.await() }
            api.verifyEscrowPayment(id, payment, buyer)
            suspend fun verify(stage: String, held: Int): Map<*, *> {
                val ledger = api.sellerEarnings(seller)
                val row = (ledger["rows"] as List<*>).single() as Map<*, *>
                check(row["order"] == id && row["stage"] == stage && row["last4"] == "7890")
                check((ledger["held"] as Number).toInt() == held)
                check((ledger["paid"] as Number).toInt() == 800000 - held)
                progress("$stage — held paise $held, paid paise ${800000-held}")
                return row
            }
            verify("In escrow · Awaiting handover", 800000)
            val otp = api.generateHandoverOtp(id, buyer)["otp"].toString()
            check(otp.matches(Regex("[0-9]{6}")))
            api.verifyHandoverOtp(id, VerifyOtpReq(otp), seller)
            verify("Awaiting buyer review", 800000)
            val review = CompletableDeferred<Map<String, Any>>()
            ui.runOnUiThread {
                ui.activity.setContentView(ComposeView(ui.activity).apply {
                    setContent { MaterialTheme { BuyerReviewDialog({}, {}) { rating, comment ->
                        review.complete(mapOf("rating" to rating, "comment" to comment))
                    } } }
                })
            }
            ui.onNodeWithText("5").performClick()
            ui.onNode(hasSetTextAction()).performTextInput("Phone matches the listing")
            ui.onNodeWithText("Submit & release").performClick()
            api.confirmEscrowReceived(id, withTimeout(5000) { review.await() }, buyer)
            val row = verify("Test payout complete", 0)
            check((row["rating"] as Number).toInt() == 5)
            check((row["events"] as List<*>).size == 5 && (row["events"] as List<*>).all { (it as Map<*, *>)["at"] != null })
            ui.runOnUiThread {
                ui.activity.setContentView(ComposeView(ui.activity).apply {
                    setContent { MaterialTheme { Column(Modifier.verticalScroll(rememberScrollState())) { SaleTimeline(row) } } }
                })
            }
            ui.onNodeWithText("View timeline").performClick()
            ui.onNodeWithText("Phone matches the listing").performScrollTo().assertIsDisplayed()
            progress("All 5 timestamps and buyer comment verified for order $id")
        }
    }
}
