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

/** Manual only. Creates one persistent seller history entry for a private test listing. */
class SellerHistoryTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private fun progress(stage: String) {
        InstrumentationRegistry.getInstrumentation().sendStatus(2, Bundle().apply { putString("stream", stage + "\n") })
    }

    @Test fun testSale() {
        val args = InstrumentationRegistry.getArguments()
        Assume.assumeTrue(args.getString("sellerHistory") == "confirmed")
        val stopAfterPayment = args.getString("stopAfterPayment") == "yes"
        val title = if (stopAfterPayment) "Demo phone - escrow test" else "Demo phone - test sale"
        val key = requireNotNull(args.getString("testKey"))
        check(key.startsWith("rzp_test_"))
        val sellerApi = ApiClient.service
        val api = Retrofit.Builder().baseUrl(ApiClient.baseUrl.trimEnd('/') + "/")
            .addConverterFactory(GsonConverterFactory.create()).build().create(ApiService::class.java)
        runBlocking {
            val seller = "Bearer session"
            val sid = sellerApi.me(seller).user.id
            check(sid.length == 24)
            val base = sellerApi.sellerEarnings(seller)
            check(base["account"] != null && base["eligible"] == true)
            val email = "demo-buyer-" + java.util.UUID.randomUUID() + "@example.com"
            val password = java.util.UUID.randomUUID().toString()
            api.register(mapOf("name" to "Demo Buyer", "email" to email, "password" to password))
            val buyer = "Bearer " + api.login(LoginReq(email, password)).access_token
            val bid = api.me(buyer).user.id
            check(bid != sid && bid.length == 24)
            progress("Waiting for private test order seller=$sid buyer=$bid")
            val order = withTimeout(450000) {
                var pending: Map<*, *>? = null
                while (pending == null) {
                    delay(5000)
                    pending = (api.getMyOrders(buyer)["items"] as List<*>).filterIsInstance<Map<*, *>>()
                        .singleOrNull { it["seller_id"] == sid && it["status"] == "pending" &&
                            it["listing_title"] == title }
                }
                pending
            }
            val id = order["_id"].toString()
            check((order["amount"] as Number).toDouble() == 8000.0)
            val paid = CompletableDeferred<VerifyPaymentReq>()
            progress("Opening Razorpay test checkout")
            ui.runOnUiThread {
                RazorpayHelper.startPayment(ui.activity, key, order["razorpay_order_id"].toString(),
                    8000.0, "Demo phone", "buyer@example.com", "9000090000",
                    { pid, oid, sig -> paid.complete(VerifyPaymentReq(pid, oid, sig)) },
                    { code, _ -> paid.completeExceptionally(IllegalStateException("Checkout error $code")) })
            }
            val payment = withTimeout(540000) { paid.await() }
            api.verifyEscrowPayment(id, payment, buyer)
            suspend fun verify(stage: String, held: Int): Map<*, *> {
                val ledger = sellerApi.sellerEarnings(seller)
                val row = (ledger["rows"] as List<*>).filterIsInstance<Map<*, *>>().single { it["order"] == id }
                check(row["order"] == id && row["stage"] == stage && row["last4"] == (base["account"] as Map<*, *>)["last4"])
                check((ledger["held"] as Number).toInt() == (base["held"] as Number).toInt() + held)
                check((ledger["paid"] as Number).toInt() == (base["paid"] as Number).toInt() + 800000 - held)
                progress("$stage — held paise $held, paid paise ${800000-held}")
                return row
            }
            verify("In escrow · Awaiting handover", 800000)
            if (stopAfterPayment) {
                progress("Stopped before OTP generation for order $id")
                return@runBlocking
            }
            val otp = api.generateHandoverOtp(id, buyer)["otp"].toString()
            check(otp.matches(Regex("[0-9]{6}")))
            sellerApi.verifyHandoverOtp(id, VerifyOtpReq(otp), seller)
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
            ui.onNode(hasSetTextAction()).performTextInput("Test purchase - phone matches the listing")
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
            ui.onNodeWithText("Test purchase - phone matches the listing").performScrollTo().assertIsDisplayed()
            progress("All 5 timestamps and buyer comment verified for order $id")
        }
    }
}
