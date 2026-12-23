package com.saferesale.app.ui.market

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class BankFormTest {
    @get:Rule val ui = createComposeRule()

    @Test fun testMaskedBankSubmission() {
        var submitted = emptyMap<String, Any>()
        ui.setContent {
            MaterialTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    SellerBankForm(false, false, "") { submitted = it }
                }
            }
        }
        val save = ui.onNodeWithText("Save bank account")
        save.assertIsNotEnabled()
        listOf("Demo Seller", "Demo Bank", "1234567890", "1234567890", "TEST0001234").forEachIndexed { i, text ->
            ui.onAllNodes(hasSetTextAction())[i].performScrollTo().performTextInput(text)
        }
        save.performScrollTo().assertIsEnabled().performClick()
        ui.runOnIdle {
            assertEquals("7890", submitted["last4"])
            assertEquals(false, submitted.values.contains("1234567890"))
        }
    }

    @Test fun reviewRequiresRating() {
        var rating = 0
        ui.setContent { MaterialTheme { BuyerReviewDialog({}, {}) { value, _ -> rating = value } } }
        val submit = ui.onNodeWithText("Submit & release")
        submit.assertIsNotEnabled()
        ui.onNodeWithText("4").performClick()
        submit.performClick()
        ui.runOnIdle { assertEquals(4, rating) }
    }

    @Test fun expandSaleAndCheckReviewAndPayout() {
        val row = mapOf("order" to "fixture", "title" to "Test phone", "gross" to 10025,
            "stage" to "Test payout complete", "bank" to "Demo Bank", "last4" to "1234",
            "rating" to 4, "comment" to "Works well", "events" to listOf("Buyer paid",
                "Held by SafeResale", "Item handed over", "Buyer reviewed item", "Test payout to seller")
                .map { mapOf("label" to it, "at" to 1000) })
        ui.setContent { MaterialTheme { Column(Modifier.verticalScroll(rememberScrollState())) {
            SaleTimeline(row)
        } } }
        ui.onNodeWithText("View timeline").performClick()
        listOf("Buyer paid", "Held by SafeResale", "Item handed over", "Buyer reviewed item",
            "Test payout to seller", "Buyer rating  4/5", "Works well").forEach {
            ui.onNodeWithText(it).performScrollTo().assertIsDisplayed()
        }
    }

    @Test fun historicalSalesAndPayoutsStaySeparate() {
        val row = mapOf("title" to "Vivo T4x 5G", "order" to "sample", "gross" to 550000,
            "stage" to "Completed · Previous system",
            "events" to listOf(
                mapOf("label" to "Buyer paid", "at" to 1000),
                mapOf("label" to "Held by SafeResale", "at" to 1000),
                mapOf("label" to "Item handed over", "at" to 1200, "detail" to "Confirmed via OTP"),
                mapOf("label" to "Buyer reviewed item", "detail" to "Not required at the time"),
                mapOf("label" to "Test payout to seller", "detail" to "No payout record available")))
        ui.setContent { MaterialTheme { Column(Modifier.verticalScroll(rememberScrollState())) {
            SalesSummary(mapOf("completed" to 1350000, "held" to 0, "paid" to 0, "historical" to 1350000))
            SaleTimeline(row)
        } } }
        ui.onNodeWithText("₹13,500").assertExists()
        ui.onNodeWithText("Paid out  ₹0", substring = true).assertExists()
        ui.onNodeWithText("Previous system sales  ₹13,500").assertExists()
        ui.onNodeWithText("View timeline").performScrollTo().performClick()
        listOf("Buyer paid", "Held by SafeResale", "Item handed over", "Confirmed via OTP",
            "Buyer reviewed item", "Not required at the time", "Test payout to seller",
            "No payout record available").forEach {
            ui.onNodeWithText(it, substring = true).performScrollTo().assertIsDisplayed()
        }
        ui.onNodeWithText("Pending").assertDoesNotExist()
    }

    @Test fun checkoutUpgradeMessage() {
        val exception = retrofit2.HttpException(retrofit2.Response.error<Any>(426,
            okhttp3.ResponseBody.create(null as okhttp3.MediaType?, "update")))
        assertEquals(UPDATE_CHECKOUT, demoCheckoutError(exception))
        ui.setContent { MaterialTheme { CheckoutUpdateDialog {} } }
        ui.onNodeWithText("Update SafeResale").assertIsDisplayed()
        ui.onNodeWithText(UPDATE_CHECKOUT).assertIsDisplayed()
    }
}
