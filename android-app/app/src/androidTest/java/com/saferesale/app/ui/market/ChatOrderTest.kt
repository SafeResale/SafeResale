package com.saferesale.app.ui.market

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.saferesale.app.domain.model.ChatMessage
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ChatOrderTest {
    @get:Rule val ui = createComposeRule()

    @Test fun sellerCanResolvePendingOffer() {
        var action = ""
        ui.setContent {
            MaterialTheme {
                ModernMessageBubble(
                    ChatMessage(id = "one", message = "Offer: ₹8000. Tomorrow?", offer_price = 8000.0),
                    isMine = false, isSeller = true, canRespond = true,
                    onAcceptOffer = { action = "accept $it" },
                    onRejectOffer = { action = "decline $it" }
                )
            }
        }
        ui.onNodeWithText("Tomorrow?").assertIsDisplayed()
        ui.onNodeWithText("Decline").performClick()
        ui.runOnIdle { assertEquals("decline one", action) }
        ui.onNodeWithText("Accept").performClick()
        ui.runOnIdle { assertEquals("accept one", action) }
    }

    @Test fun fullPriceCheckoutUsesListingAmount() {
        var requested = 0.0
        ui.setContent {
            ChatOrderBar(null, 0, false, true, false, null, 9000.0, false,
                {}, { requested = it })
        }
        ui.onNodeWithText("Pay " + formatPrice(9000.0)).performClick()
        ui.runOnIdle { assertEquals(9000.0, requested, 0.0) }
    }

    @Test fun sellerHandoverHasNoPaymentButton() {
        var opened = false
        ui.setContent {
            ChatOrderBar("held", 8000, false, false, true, 8000.0, 9000.0, false,
                { opened = true }, { error("Seller cannot pay") })
        }
        ui.onNodeWithText("Pay " + formatPrice(8000.0)).assertDoesNotExist()
        ui.onNodeWithText("Verify handover").performClick()
        ui.runOnIdle { assertEquals(true, opened) }
    }

    @Test fun buyerCheckoutAndHandover() {
        val status = mutableStateOf<String?>(null)
        var paid = 0.0
        var opened = false
        ui.setContent {
            MaterialTheme {
                Column {
                    ChatOrderBar(status.value, 8000, true, status.value == null, false,
                        8000.0, 9000.0, false, { opened = true }, { paid = it })
                    ModernMessageBubble(
                        ChatMessage(message = "Offer: ₹8000.", offer_price = 8000.0, offer_status = "accepted"),
                        isMine = true, isSeller = false, canRespond = false
                    )
                }
            }
        }
        ui.onNodeWithText("Offer: ₹8000.").assertDoesNotExist()
        ui.onNodeWithText("Pay ", substring = true).performClick()
        ui.runOnIdle {
            assertEquals(8000.0, paid, 0.0)
            status.value = "held"
        }
        ui.onNodeWithText("SafePay held").assertIsDisplayed()
        ui.onNodeWithText("Pay " + formatPrice(8000.0)).assertDoesNotExist()
        ui.onNodeWithText("Inspect or report").performClick()
        ui.runOnIdle {
            assertEquals(true, opened)
            status.value = "in_review"
        }
        ui.onNodeWithText("Dispute under review").assertIsDisplayed()
        ui.runOnIdle { status.value = "released" }
        ui.onNodeWithText("Demo order closed").assertIsDisplayed()
        ui.onNodeWithText("Inspect or report").assertDoesNotExist()
    }
}
