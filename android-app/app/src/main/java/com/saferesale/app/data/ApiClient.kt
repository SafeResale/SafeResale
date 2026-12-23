package com.saferesale.app.data

import android.content.Context
import android.util.Log
import com.saferesale.app.BuildConfig
import com.saferesale.app.domain.model.ContactRequest
import com.saferesale.app.domain.model.ListingImageInfo
import com.saferesale.app.domain.model.ListingResponse
import com.saferesale.app.domain.model.ListingsResponse
import com.saferesale.app.domain.model.MarketCategory
import com.saferesale.app.domain.model.ReportRequest
import com.saferesale.app.domain.model.UserProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.*

data class LoginReq(val email: String, val password: String)
data class LoginRes(val access_token: String, val refresh_token: String, val user: Map<String, Any>)
data class FirebaseIdTokenReq(val id_token: String)
data class PhoneOtpReq(val phone: String)
data class PhoneVerifyReq(val phone: String, val code: String, val name: String? = null)
data class DraftReq(
    val category: String,
    val title: String,
    val price: Double,
    val brand: String? = null,
    val model: String? = null,
    val storage: String? = null,
    val battery_health: String? = null,
    val condition: String? = null,
    val registration_no: String? = null,
    val notes: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val address: String? = null,
)
data class InspectionReq(val listing_id: String, val preferred_date: String? = null, val note: String? = null)
data class SubmissionReq(
    val score: Double? = null,
    val drawbacks: List<String> = emptyList(),
    val condition: Map<String, String> = emptyMap(),
    val condition_summary: String? = null,
    val submitter: String? = null,
)
data class UploadTokenReq(val angle: String, val filename: String, val content_type: String, val size: Int)
// Concrete body: Retrofit forbids Map<String, Any> (wildcard) as a @Body parameter.
data class ConfirmReq(val upload_token: String, val stored_key: String, val angle: String, val quality: Map<String, Any?>? = null)
data class DiagReportReq(val device: Map<String, Any?>, val category: String, val skipped: Boolean, val tests: List<Map<String, Any?>>)
data class KycReq(
    val full_name: String,
    val id_type: String,           // "aadhaar" | "pan" | "passport" | "voter_id" | "driving_licence"
    val id_number_hash: String,    // SHA-256 hex — raw ID number is never sent
    val address: String? = null,
)

data class CreateDiagnosisSessionReq(
    val listing_id: String,
    val category: String? = null,
    val force_new: Boolean = true,
)

data class PairDiagnosisReq(
    val token: String,
    val device: Map<String, Any?>? = null,
    val device_id: String? = null,
    val device_fingerprint: String? = null
)

data class ProgressDiagnosisReq(
    val token: String
)

data class CreateEscrowReq(val listing_id: String, val offer_price: Double? = null, val app_version_code: Int = BuildConfig.VERSION_CODE)
data class VerifyPaymentReq(val razorpay_payment_id: String, val razorpay_order_id: String, val razorpay_signature: String)
data class DisputeReq(val reason: String, val details: String? = null)
data class VerifyOtpReq(val otp: String)
data class FcmTokenReq(val fcm_token: String, val device_info: String? = null)
data class VehicleRcLookupReq(
    val registration_no: String,
    val category: String? = null,
    val brand: String? = null,
    val model: String? = null,
    val listing_id: String? = null
)


data class ChatSendReq(
    val message: String,
    val offer_price: Double? = null,
    val recipient_id: String? = null
)

data class SubmitDiagnosisResultsReq(
    val token: String,
    val category: String? = null,
    val device: Map<String, Any?>? = null,
    val tests: List<Map<String, Any?>>? = null,
    val skipped: Boolean = false
)

@JvmSuppressWildcards
interface ApiService {
    @POST("auth/login") suspend fun login(@Body b: LoginReq): LoginRes
    @POST("auth/register") suspend fun register(@Body b: Map<String, String>): Map<String, Any>
    @POST("auth/refresh") suspend fun refresh(@Body body: Map<String, String>): LoginRes
    @POST("auth/firebase") suspend fun firebaseLogin(@Body b: FirebaseIdTokenReq): LoginRes
    @POST("auth/phone/otp") suspend fun phoneOtp(@Body b: PhoneOtpReq): Map<String, Any>
    @POST("auth/phone/verify") suspend fun phoneVerify(@Body b: PhoneVerifyReq): LoginRes
    @POST("listings/create-draft") suspend fun createDraft(@Body b: DraftReq, @Header("Authorization") auth: String): Map<String, Any>
    @POST("listings/{id}/upload-token") suspend fun uploadToken(@Path("id") id: String, @Body b: UploadTokenReq, @Header("Authorization") auth: String): Map<String, Any>
    @POST("listings/{id}/confirm-upload") suspend fun confirmUpload(@Path("id") id: String, @Body b: ConfirmReq, @Header("Authorization") auth: String): Map<String, Any>
    @POST("listings/vehicle-rc-lookup") suspend fun vehicleRcLookup(@Body b: VehicleRcLookupReq, @Header("Authorization") auth: String): Map<String, Any>
    @GET("listings/{id}/images") suspend fun listImages(@Path("id") id: String, @Header("Authorization") auth: String): List<Map<String, Any>>
    @GET("listings/{id}/latest-scores") suspend fun latestScores(@Path("id") id: String, @Header("Authorization") auth: String): Map<String, Any>
    @POST("listings/{id}/run-vision") suspend fun runVision(@Path("id") id: String, @Header("Authorization") auth: String): Map<String, Any>
    @POST("listings/{id}/compute-risk") suspend fun computeRisk(@Path("id") id: String, @Header("Authorization") auth: String): Map<String, Any>
    @POST("listings/{id}/run-diagnostics") suspend fun runDiagnostics(@Path("id") id: String, @Body body: DiagReportReq, @Header("Authorization") auth: String): Map<String, Any>
    @POST("diagnosis/sessions") suspend fun createDiagnosisSession(@Body b: CreateDiagnosisSessionReq, @Header("Authorization") auth: String): Map<String, Any>
    @POST("diagnosis/pair") suspend fun pairDiagnosis(@Body b: PairDiagnosisReq): Map<String, Any>
    @POST("diagnosis/sessions/{id}/progress") suspend fun reportDiagnosisProgress(@Path("id") id: String, @Body b: ProgressDiagnosisReq): Map<String, Any>
    @POST("diagnosis/sessions/{id}/results") suspend fun submitDiagnosisResults(@Path("id") id: String, @Body b: SubmitDiagnosisResultsReq): Map<String, Any>
    @GET("diagnosis/sessions/{id}") suspend fun diagnosisSession(@Path("id") id: String, @Query("token") token: String?, @Header("Authorization") auth: String): Map<String, Any>
    @POST("diagnosis/sessions/{id}/regenerate-token") suspend fun regenerateDiagnosisToken(@Path("id") id: String, @Header("Authorization") auth: String): Map<String, Any>
    @POST("diagnosis/sessions/{id}/verify") suspend fun verifyDiagnosisSession(@Path("id") id: String, @Header("Authorization") auth: String): Map<String, Any>
    @GET("diagnosis/listings/{id}/status") suspend fun diagnosisStatus(@Path("id") id: String, @Header("Authorization") auth: String): Map<String, Any>
    @GET("catalog/search") suspend fun searchCatalog(@Query("q") q: String, @Query("category") category: String? = null, @Query("limit") limit: Int = 15): Map<String, Any>
    @GET("catalog/{category}/brands") suspend fun catalogBrands(@Path("category") category: String): Map<String, Any>
    @GET("catalog/{category}/brands/{brand}/models") suspend fun catalogModels(@Path("category") category: String, @Path("brand") brand: String): Map<String, Any>
    @GET("listings") suspend fun listings(@Query("category") category: String?, @Query("page") page: Int, @Query("page_size") pageSize: Int, @Header("Authorization") auth: String, @Query("search") search: String, @Query("sort") sort: String,
        @Header("Near-Lat") latitude: Double?, @Header("Near-Lng") longitude: Double?,
        @Query("radius_km") radiusKm: Int?): ListingsResponse
    @GET("listings/my") suspend fun myListings(@Header("Authorization") auth: String): ListingsResponse
    @GET("listings/categories") suspend fun categories(): List<MarketCategory>
    @GET("listings/{id}") suspend fun listing(@Path("id") id: String, @Header("Authorization") auth: String): ListingResponse
    @PATCH("listings/{id}") suspend fun patchListing(@Path("id") id: String, @Body b: Map<String, String>, @Header("Authorization") auth: String): ListingResponse
    @DELETE("listings/{id}") suspend fun deleteListing(@Path("id") id: String, @Header("Authorization") auth: String): Map<String, Any>
    @POST("listings/{id}/report") suspend fun reportListing(@Path("id") id: String, @Body b: ReportRequest, @Header("Authorization") auth: String): Map<String, Any>
    @POST("contact") suspend fun contact(@Body b: ContactRequest): Map<String, Any>
    @GET("payouts/me?timeline_version=2") suspend fun sellerEarnings(@Header("Authorization") auth: String): Map<String, Any>
    @POST("bank-accounts/test") suspend fun saveSellerBank(@Body body: Map<String, @JvmSuppressWildcards Any>, @Header("Authorization") auth: String): Map<String, Any>
    @GET("auth/me") suspend fun me(@Header("Authorization") auth: String): UserProfile
    @PATCH("auth/me") suspend fun updateMe(@Body b: Map<String, String>, @Header("Authorization") auth: String): UserProfile
    @POST("auth/kyc") suspend fun submitKyc(@Body b: KycReq, @Header("Authorization") auth: String): Map<String, Any>
    @POST("inspections") suspend fun createInspection(@Body b: InspectionReq, @Header("Authorization") auth: String): Map<String, Any>
    @GET("inspections") suspend fun listInspections(@Header("Authorization") auth: String): Map<String, Any>
    @GET("inspections/for-listing/{listingId}") suspend fun inspectionForListing(@Path("listingId") listingId: String, @Header("Authorization") auth: String): Map<String, Any>
    @PATCH("inspections/{id}") suspend fun patchInspection(@Path("id") id: String, @Body b: Map<String, String>, @Header("Authorization") auth: String): Map<String, Any>
    @GET("p/submit/{token}") suspend fun getSubmission(@Path("token") token: String): Map<String, Any>
    @POST("p/submit/{token}") suspend fun postSubmission(@Path("token") token: String, @Body b: SubmissionReq): Map<String, Any>
    @GET("health") suspend fun health(): Map<String, Any>

    // ── Chat (polling) ──
    @POST("chat/listings/{id}/send") suspend fun chatSend(@Path("id") id: String, @Body b: ChatSendReq, @Header("Authorization") auth: String): Map<String, Any>
    @POST("chat/messages/{id}/accept-offer") suspend fun chatAcceptOffer(@Path("id") id: String, @Header("Authorization") auth: String): Map<String, Any>
    @POST("chat/messages/{id}/reject-offer") suspend fun chatRejectOffer(@Path("id") id: String, @Header("Authorization") auth: String): Map<String, Any>
    @GET("chat") suspend fun chatThreads(@Header("Authorization") auth: String): Map<String, Any>
    @GET("chat/listings/{id}/messages?latest=true") suspend fun chatMessages(@Path("id") id: String, @Query("page") page: Int, @Query("page_size") pageSize: Int, @Query("with") withUser: String?, @Header("Authorization") auth: String): Map<String, Any>
    @POST("chat/block/{userId}") suspend fun chatBlock(@Path("userId") userId: String, @Header("Authorization") auth: String): Map<String, Any>
    @POST("chat/block-user/{userId}") suspend fun chatBlockUser(@Path("userId") userId: String, @Header("Authorization") auth: String): Map<String, Any>
    @POST("chat/unblock/{userId}") suspend fun chatUnblock(@Path("userId") userId: String, @Header("Authorization") auth: String): Map<String, Any>
    @POST("chat/unblock-user/{userId}") suspend fun chatUnblockUser(@Path("userId") userId: String, @Header("Authorization") auth: String): Map<String, Any>
    @DELETE("chat/block/{userId}") suspend fun chatUnblockDelete(@Path("userId") userId: String, @Header("Authorization") auth: String): Map<String, Any>
    @GET("chat/blocked") suspend fun chatBlocked(@Header("Authorization") auth: String): Map<String, Any>

    // ── Escrow (SafeResale Protection + Razorpay) ──
    @POST("escrow/orders/create") suspend fun createEscrowOrder(@Body b: CreateEscrowReq, @Header("Authorization") auth: String): Map<String, Any>
    @POST("escrow/orders/{id}/verify-payment") suspend fun verifyEscrowPayment(@Path("id") id: String, @Body b: VerifyPaymentReq, @Header("Authorization") auth: String): Map<String, Any>
    @POST("escrow/orders/{id}/confirm-received") suspend fun confirmEscrowReceived(@Path("id") id: String, @Body body: Map<String, @JvmSuppressWildcards Any>, @Header("Authorization") auth: String): Map<String, Any>
    @POST("escrow/orders/{id}/dispute") suspend fun disputeEscrow(@Path("id") id: String, @Body b: DisputeReq, @Header("Authorization") auth: String): Map<String, Any>
    @GET("escrow/orders/by-listing/{listingId}") suspend fun getListingEscrow(@Path("listingId") listingId: String, @Header("Authorization") auth: String): Map<String, Any>
    @GET("escrow/orders/my-orders") suspend fun getMyOrders(@Header("Authorization") auth: String): Map<String, Any>
    @POST("escrow/orders/{id}/generate-otp") suspend fun generateHandoverOtp(@Path("id") id: String, @Header("Authorization") auth: String): Map<String, Any>
    @POST("escrow/orders/{id}/verify-otp") suspend fun verifyHandoverOtp(@Path("id") id: String, @Body b: VerifyOtpReq, @Header("Authorization") auth: String): Map<String, Any>
    @POST("auth/fcm-token") suspend fun registerFcmToken(@Body b: FcmTokenReq, @Header("Authorization") auth: String): Map<String, Any>


}

object ApiClient {
    private const val TAG = "ApiClient"
    private val log = HttpLoggingInterceptor().apply { level = if (BuildConfig.DEBUG) HttpLoggingInterceptor.Level.BASIC else HttpLoggingInterceptor.Level.NONE }

    val baseUrl: String = BuildConfig.API_BASE_URL.trimEnd('/')

    private var authInterceptor: AuthInterceptor? = null
    private var http: OkHttpClient? = null
    private var _service: ApiService? = null

    /** Called once from MainActivity.onCreate() before any API calls. */
    fun init(appContext: Context) {
        if (_service != null) return
        val interceptor = AuthInterceptor(appContext.applicationContext)
        authInterceptor = interceptor
        http = OkHttpClient.Builder()
            .connectTimeout(45, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(45, java.util.concurrent.TimeUnit.SECONDS)
            .writeTimeout(45, java.util.concurrent.TimeUnit.SECONDS)
            .addInterceptor(interceptor)
            .addInterceptor(log)
            .build()
        _service = Retrofit.Builder()
            .baseUrl(baseUrl + "/")
            .client(http!!)
            .addConverterFactory(GsonConverterFactory.create())
            .build().create(ApiService::class.java)
    }

    /** Register a callback that fires when the refresh token is also invalid. */
    fun onSessionCleared(listener: () -> Unit) {
        authInterceptor?.onSessionCleared = listener
    }

    val service: ApiService
        get() = _service ?: throw IllegalStateException("ApiClient.init() must be called first")

    /** PUT raw bytes to a server-issued upload_url (e.g. "/uploads/{key}"). */
    suspend fun putBytes(uploadUrl: String, bytes: ByteArray, contentType: String, auth: String? = null): Unit = withContext(Dispatchers.IO) {
        val url = if (uploadUrl.startsWith("http")) uploadUrl else baseUrl + uploadUrl
        val builder = Request.Builder().url(url).put(bytes.toRequestBody(contentType.toMediaType()))
        if (auth != null) builder.header("Authorization", auth)
        http!!.newCall(builder.build()).execute().use { resp ->
            if (!resp.isSuccessful) throw RuntimeException("Upload failed: HTTP ${resp.code}")
        }
    }

    /** Reverse-geocode via OSM Nominatim (no API key). Returns a display address. */
    // Public geocoding must never inherit API credentials or body logging.
    private val geocoder = OkHttpClient.Builder()
        .callTimeout(4, java.util.concurrent.TimeUnit.SECONDS)
        .retryOnConnectionFailure(false)
        .build()

    suspend fun reverseGeocode(lat: Double, lon: Double): String? = withContext(Dispatchers.IO) {
        val url = "https://nominatim.openstreetmap.org/reverse?format=jsonv2&lat=$lat&lon=$lon&accept-language=en"
        try {
            val req = Request.Builder().url(url).header("User-Agent", "SafeResale/1.0 (android)").build()
            geocoder.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext null
                val text = resp.body?.string() ?: return@withContext null
                val obj = org.json.JSONObject(text)
                obj.optString("display_name").ifBlank { null }
            }
        } catch (e: Exception) {
            null
        }
    }
}
