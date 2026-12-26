package com.saferesale.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.saferesale.app.data.ApiClient
import com.saferesale.app.data.KycReq
import com.saferesale.app.data.TokenStore
import com.saferesale.app.ui.theme.TerritoryAccent
import com.saferesale.app.ui.theme.BrandInk
import com.saferesale.app.ui.theme.BrandLime
import com.saferesale.app.ui.components.InkPanel
import java.security.MessageDigest
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** SHA-256 hex of [input]. ID numbers are hashed on-device — raw number never leaves the phone. */
private fun sha256Hex(input: String): String {
    val bytes = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
    return bytes.joinToString("") { "%02x".format(it) }
}

enum class KycIdType(val label: String, val hint: String) {
    AADHAAR("Aadhaar Card", "12-digit Aadhaar number"),
    PAN("PAN Card", "10-character PAN (e.g. ABCDE1234F)"),
    PASSPORT("Passport", "Passport number (e.g. A1234567)"),
    VOTER_ID("Voter ID", "Voter ID / EPIC number"),
    DRIVING_LICENCE("Driving Licence", "DL number (e.g. MH0120200012345)"),
}

/**
 * Seller KYC screen — DigiLocker-style instant identity verification.
 * Gated when the user chooses to sell items on SafeResale.
 *
 * OTP Simulation rule:
 * - 123456 -> Authentication successful with verified tick & details fetched
 * - 654321 -> Couldn't verify: details mismatch error
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SellerKycScreen(
    token: String?,
    onDone: () -> Unit,
    onBack: () -> Unit,
    fromProfile: Boolean = false,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val snack = remember { SnackbarHostState() }

    // Form inputs
    var fullName by remember { mutableStateOf("") }
    var idType by remember { mutableStateOf(KycIdType.AADHAAR) }
    var idNumber by remember { mutableStateOf("") }
    var otp by remember { mutableStateOf("") }

    // UI & Validation states
    var idTypeMenuOpen by remember { mutableStateOf(false) }
    var step by remember { mutableIntStateOf(1) } // 1: Intro, 2: Form + OTP, 3: Success Fetched Details
    var verifyingOtp by remember { mutableStateOf(false) }
    var otpError by remember { mutableStateOf<String?>(null) }

    fun back() {
        if (verifyingOtp) return
        if (step == 2) {
            otp = ""
            otpError = null
            step = 1
        } else onBack()
    }
    androidx.activity.compose.BackHandler { back() }
    Scaffold(
        snackbarHost = { SnackbarHost(snack) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            "Seller verification",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        )
                        Text(
                            when (step) { 1 -> "Overview"; 2 -> "Demo details"; else -> "Summary" },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f),
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = { back() }) {
                        Icon(Icons.Default.ChevronLeft, contentDescription = "Back", modifier = Modifier.size(24.dp))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
            )
        },
    ) { padding ->
        Box(
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .padding(padding).imePadding(),
        ) {
            when (step) {
                1 -> KycIntroStep(
                    onContinue = { step = 2 },
                    onSkip = {
                        onDone()
                    },
                )
                2 -> KycFormAndOtpStep(
                    fullName = fullName,
                    onNameChange = { fullName = it },
                    idType = idType,
                    onIdTypeChange = { idType = it; idNumber = ""; otp = ""; otpError = null },
                    idTypeMenuOpen = idTypeMenuOpen,
                    onIdTypeMenuToggle = { if (!verifyingOtp) idTypeMenuOpen = it },
                    idNumber = idNumber,
                    onIdNumberChange = { value ->
                        idNumber = value.filter { it.isLetterOrDigit() }.uppercase()
                        otpError = null
                    },
                    otp = otp,
                    onOtpChange = {
                        otp = it.filter { c -> c.isDigit() }.take(6)
                        otpError = null
                    },
                    verifyingOtp = verifyingOtp,
                    otpError = otpError,
                    onVerifyOtp = {
                        val verifiedName = fullName.trim()
                        val idHash = sha256Hex(idNumber)
                        val document = idType.name.lowercase()
                        verifyingOtp = true
                        otpError = null
                        scope.launch {
                            if (otp == "123456") {
                                // Submit to backend
                                try {
                                    checkNotNull(token) { "Please sign in again" }
                                    run {
                                        ApiClient.service.submitKyc(
                                            KycReq(
                                                full_name = verifiedName,
                                                id_type = document,
                                                id_number_hash = idHash,
                                                address = null,
                                            ),
                                            "Bearer $token",
                                        )
                                        // Also update profile name explicitly so /auth/me reflects it immediately
                                        runCatching {
                                            ApiClient.service.updateMe(mapOf("name" to verifiedName), "Bearer $token")
                                        }
                                    }
                                    TokenStore.cacheKycName(ctx, verifiedName)
                                    step = 3
                                } catch (e: retrofit2.HttpException) {
                                    otpError = when (e.code()) {
                                        401 -> "Please sign in again."
                                        409 -> "This document is already linked to another SafeResale account. Sign in to that account or contact support."
                                        403 -> "Your seller check is already complete. Contact support to change your document."
                                        503 -> "Seller checks are temporarily unavailable. Please try again later."
                                        else -> "Could not save verification. Please try again."
                                    }
                                } catch (e: Exception) {
                                    if (e is kotlinx.coroutines.CancellationException) throw e
                                    otpError = "Could not save verification. Check your connection and retry."
                                }
                            } else if (otp == "654321") {
                                otpError = "Couldn't verify: details mismatch"
                            } else {
                                otpError = "Invalid OTP. Use test OTP 123456 or 654321."
                            }
                            verifyingOtp = false
                        }
                    },
                )
                3 -> KycSuccessProfileStep(
                    fullName = fullName,
                    idType = idType,
                    idNumber = idNumber,
                    onContinue = onDone,
                    fromProfile = fromProfile,
                )
            }
        }
    }
}

// ────────────────────────────────────────────────────────────────────────────
// Step 1: Intro / Framing
// ────────────────────────────────────────────────────────────────────────────

@Composable
private fun KycIntroStep(onContinue: () -> Unit, onSkip: () -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(16.dp))

        InkPanel {
            Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.size(58.dp).background(BrandLime, CircleShape), contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.Shield, null, Modifier.size(32.dp), tint = BrandInk)
                }
                Text("Build buyer trust", style = MaterialTheme.typography.headlineMedium, color = Color.White)
                Text("Try the seller identity check or skip it and come back from Profile.",
                    style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(.85f))
            }
        }
        Spacer(Modifier.height(20.dp))
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(MaterialTheme.colorScheme.surface)
            .padding(18.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            listOf(Icons.Default.Badge to "Choose a document type",
                Icons.Default.Lock to "Enter sample details and a test code",
                Icons.Default.CheckCircle to "Review the name saved to your profile").forEach { (icon, label) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(icon, null, Modifier.size(24.dp))
                    Spacer(Modifier.width(14.dp))
                    Text(label, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        Spacer(Modifier.height(18.dp))
        Text("DigiLocker demo", style = MaterialTheme.typography.titleMedium)
        Text("Use sample data only. This simulation does not verify a government ID.",
            style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(28.dp))
        Button(
            onClick = onContinue,
            modifier = Modifier.fillMaxWidth().height(52.dp),
            shape = RoundedCornerShape(18.dp),
        ) {
            Text("Start demo check")
        }
        TextButton(onClick = onSkip, modifier = Modifier.navigationBarsPadding().padding(bottom = 12.dp)) {
            Text("Skip for now", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun KycFormAndOtpStep(
    fullName: String,
    onNameChange: (String) -> Unit,
    idType: KycIdType,
    onIdTypeChange: (KycIdType) -> Unit,
    idTypeMenuOpen: Boolean,
    onIdTypeMenuToggle: (Boolean) -> Unit,
    idNumber: String,
    onIdNumberChange: (String) -> Unit,
    otp: String,
    onOtpChange: (String) -> Unit,
    verifyingOtp: Boolean,
    otpError: String?,
    onVerifyOtp: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp),
    ) {
        Spacer(Modifier.height(20.dp))

        InkPanel {
            Column(Modifier.padding(18.dp)) {
                Text("DEMO ONLY", color = BrandLime, style = MaterialTheme.typography.labelMedium)
                Text("Use sample details", color = Color.White, style = MaterialTheme.typography.titleLarge)
                Text("Your profile name will be updated. Don’t enter a real ID.", color = Color.White, style = MaterialTheme.typography.bodyMedium)
            }
        }
        Spacer(Modifier.height(20.dp))
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(
            enabled = !verifyingOtp,
            value = fullName,
            onValueChange = onNameChange,
            label = { Text("Full Name") },
            placeholder = { Text("e.g. Rahul Sharma") },
            leadingIcon = { Icon(Icons.Default.Person, null, tint = TerritoryAccent) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
        )

        Spacer(Modifier.height(20.dp))

        SectionLabel("Document")
        Spacer(Modifier.height(6.dp))
        ExposedDropdownMenuBox(
            expanded = idTypeMenuOpen,
            onExpandedChange = { onIdTypeMenuToggle(!idTypeMenuOpen) },
        ) {
            OutlinedTextField(
                value = idType.label,
                onValueChange = {},
                readOnly = true,
                label = { Text("Document Type") },
                leadingIcon = { Icon(Icons.Default.Badge, null, tint = TerritoryAccent) },
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = idTypeMenuOpen) },
                modifier = Modifier.menuAnchor().fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
            )
            ExposedDropdownMenu(
                expanded = idTypeMenuOpen,
                onDismissRequest = { onIdTypeMenuToggle(false) },
            ) {
                KycIdType.entries.forEach { type ->
                    DropdownMenuItem(
                        text = { Text(type.label) },
                        onClick = { onIdTypeChange(type); onIdTypeMenuToggle(false) },
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        OutlinedTextField(
            enabled = !verifyingOtp,
            value = idNumber,
            onValueChange = onIdNumberChange,
            label = { Text("${idType.label} Number") },
            placeholder = { Text(idType.hint) },
            supportingText = { Text(idType.hint) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, capitalization = KeyboardCapitalization.Characters),
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
        )

        Spacer(Modifier.height(20.dp))

        // OTP section
        SectionLabel("Demo code")
        Spacer(Modifier.height(6.dp))
        Text(
            "No SMS is sent in demo mode.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            "Use 123456 to continue or 654321 to test a mismatch.",
            style = MaterialTheme.typography.labelSmall,
            color = TerritoryAccent,
            modifier = Modifier.padding(top = 2.dp, bottom = 8.dp),
        )

        OutlinedTextField(
            enabled = !verifyingOtp,
            value = otp,
            onValueChange = onOtpChange,
            label = { Text("6-Digit OTP") },
            placeholder = { Text("123456") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
        )

        // Error message if details mismatch or invalid
        if (otpError != null) {
            Spacer(Modifier.height(8.dp))
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Error, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        otpError,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        val validDocument = if (idType == KycIdType.AADHAAR) {
            idNumber.length == 12 && idNumber.all { it in '0'..'9' }
        } else idNumber.length >= 6
        val isFormFilled = fullName.trim().length >= 2 && validDocument && otp.length == 6
        Button(
            onClick = onVerifyOtp,
            enabled = isFormFilled && !verifyingOtp,
            modifier = Modifier.fillMaxWidth().height(52.dp),
            shape = RoundedCornerShape(18.dp),
        ) {
            if (verifyingOtp) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = Color.White)
                Spacer(Modifier.width(8.dp))
                Text("Saving details…")
            } else {
                Text("Submit demo details")
            }
        }

        Spacer(Modifier.height(24.dp))
    }
}

// ────────────────────────────────────────────────────────────────────────────
// Step 3: Success with Demo Profile Pic & Fetched Details
// ────────────────────────────────────────────────────────────────────────────

@Composable
private fun KycSuccessProfileStep(
    fullName: String,
    idType: KycIdType,
    idNumber: String,
    onContinue: () -> Unit,
    fromProfile: Boolean,
) {
    val maskedId = if (idNumber.length > 4) {
        "X".repeat(idNumber.length - 4) + idNumber.takeLast(4)
    } else {
        idNumber
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        InkPanel {
            Column(Modifier.fillMaxWidth().padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Default.CheckCircle, null, Modifier.size(64.dp), tint = BrandLime)
                Text("Details saved", style = MaterialTheme.typography.headlineMedium, color = Color.White)
                Text("Your demo check is complete.", color = Color.White)
            }
        }
        Spacer(Modifier.height(16.dp))
        // Details summary card
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = Color.White,
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, Color(0x1F000000), RoundedCornerShape(18.dp)),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                DetailRow(label = "Display name", value = fullName)
                DetailRow(label = "Document", value = idType.label)
                DetailRow(label = "Doc Number", value = maskedId)
                DetailRow(label = "Mode", value = "DigiLocker demo")
            }
        }

        Spacer(Modifier.height(28.dp))

        Button(
            onClick = onContinue,
            modifier = Modifier.fillMaxWidth().height(52.dp),
            shape = RoundedCornerShape(18.dp),
        ) {
            Text(if (fromProfile) "Back to profile" else "Create listing")
        }

        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold))
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text.uppercase(),
        style = MaterialTheme.typography.labelSmall.copy(
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.8.sp,
        ),
        color = TerritoryAccent,
    )
}
