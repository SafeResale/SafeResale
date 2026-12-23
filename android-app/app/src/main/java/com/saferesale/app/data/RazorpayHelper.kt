package com.saferesale.app.data

import android.app.Activity
import android.util.Log
import com.razorpay.Checkout
import org.json.JSONObject

object RazorpayHelper {
    private const val TAG = "RazorpayHelper"

    var onPaymentSuccessCallback: ((paymentId: String, orderId: String, signature: String) -> Unit)? = null
    var onPaymentErrorCallback: ((code: Int, error: String) -> Unit)? = null

    fun startPayment(
        activity: Activity,
        keyId: String,
        orderId: String,
        amountInInr: Double,
        title: String,
        userEmail: String? = null,
        userContact: String? = null,
        onSuccess: (paymentId: String, orderId: String, signature: String) -> Unit,
        onError: (code: Int, error: String) -> Unit
    ) {
        if (!keyId.startsWith("rzp_test_")) {
            onError(-1, "Only Razorpay test mode is supported for demo payouts.")
            return
        }
        onPaymentSuccessCallback = onSuccess
        onPaymentErrorCallback = onError

        try {
            Checkout.preload(activity.applicationContext)
            val checkout = Checkout()
            checkout.setKeyID(keyId)

            val options = JSONObject()
            options.put("name", "SafeResale Demo")
            options.put("description", "Test checkout for $title")
            options.put("currency", "INR")
            options.put("amount", (amountInInr * 100).toLong())
            options.put("order_id", orderId)

            val prefill = JSONObject()
            if (!userEmail.isNullOrBlank()) prefill.put("email", userEmail)
            if (!userContact.isNullOrBlank()) prefill.put("contact", userContact)
            options.put("prefill", prefill)

            val theme = JSONObject()
            theme.put("color", "#2563EB")
            options.put("theme", theme)

            val retryObj = JSONObject()
            retryObj.put("enabled", true)
            retryObj.put("max_count", 2)
            options.put("retry", retryObj)

            checkout.open(activity, options)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start Razorpay checkout", e)
            onError(-1, e.message ?: "Failed to open payment sheet")
        }
    }
}
