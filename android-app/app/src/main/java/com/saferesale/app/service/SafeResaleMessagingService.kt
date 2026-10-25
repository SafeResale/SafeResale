package com.saferesale.app.service

import android.util.Log
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.saferesale.app.data.SafeResaleNotificationManager
import com.saferesale.app.data.TokenStore
import com.saferesale.app.data.marketplace.MarketplaceRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class SafeResaleMessagingService : FirebaseMessagingService() {
    private val scope = CoroutineScope(Dispatchers.IO)

    override fun onMessageReceived(remoteMessage: RemoteMessage) {
        super.onMessageReceived(remoteMessage)
        Log.d("FCM", "Message received from: ${remoteMessage.from}")

        val title = remoteMessage.notification?.title
            ?: remoteMessage.data["title"]
            ?: "SafeResale Alert"
        val body = remoteMessage.notification?.body
            ?: remoteMessage.data["body"]
            ?: "New activity on your account"
        val listingId = remoteMessage.data["listing_id"]

        SafeResaleNotificationManager.showNotification(
            context = applicationContext,
            title = title,
            body = body,
            listingId = listingId
        )
    }

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        Log.d("FCM", "New FCM token refreshed: $token")
        val authToken = TokenStore.access(applicationContext)
        if (!authToken.isNullOrBlank()) {
            scope.launch {
                try {
                    MarketplaceRepository.registerFcmToken(authToken, token)
                } catch (e: Exception) {
                    Log.e("FCM", "Failed to register FCM token with backend", e)
                }
            }
        }
    }
}
