package com.josephlteif.pocketledger

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.Checkbox
import androidx.compose.runtime.DisposableEffect
import androidx.activity.compose.LocalActivity
import androidx.compose.ui.platform.LocalContext
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private const val PIN_KEY = "pocket_ledger_pin_v1"
private const val LEGACY_PIN = "app_lock_pin"
private const val VERIFIER = "pin_verifier"
private const val BIOMETRICS = "biometric_unlock"

private fun Context.lockPrefs() = getSharedPreferences("pocket_ledger_prefs", Context.MODE_PRIVATE)

class LedgerLock(context: Context) {
    private val prefs = context.lockPrefs()
    val enabled get() = prefs.contains(VERIFIER) || prefs.contains(LEGACY_PIN)

    init {
        prefs.getString(LEGACY_PIN, null)?.let { update(it, false) }
    }

    private fun verifier(pin: String, create: Boolean): ByteArray {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val key = store.getKey(PIN_KEY, null) as? SecretKey ?: run {
            check(create)
            KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_HMAC_SHA256, "AndroidKeyStore").run {
                init(KeyGenParameterSpec.Builder(PIN_KEY, KeyProperties.PURPOSE_SIGN).build())
                generateKey()
            }
        }
        return Mac.getInstance("HmacSHA256").run {
            init(key)
            doFinal(pin.toByteArray())
        }
    }

    fun update(pin: String?, biometric: Boolean): Boolean = runCatching {
        val edit = prefs.edit().remove(LEGACY_PIN).remove("failed_pins").remove("retry_at")
        if (pin == null) edit.remove(VERIFIER)
        else {
            require(isValidPin(pin))
            edit.putString(VERIFIER, Base64.encodeToString(verifier(pin, true), Base64.NO_WRAP))
        }
        edit.putBoolean(BIOMETRICS, pin != null && biometric).commit()
    }.getOrDefault(false)

    fun remainingLockoutSeconds(): Long {
        val retryAt = prefs.getLong("retry_at", 0L)
        val remainingMs = retryAt - System.currentTimeMillis()
        return if (remainingMs > 0L) (remainingMs + 999L) / 1000L else 0L
    }

    fun verify(pin: String): Boolean {
        val now = System.currentTimeMillis()
        if (!isValidPin(pin) || prefs.getLong("retry_at", 0L) > now) return false
        val result = runCatching {
            val expected = prefs.getString(VERIFIER, null)
            if (expected == null) {
                pin == prefs.getString(LEGACY_PIN, null) && update(pin, false)
            } else MessageDigest.isEqual(Base64.decode(expected, Base64.NO_WRAP), verifier(pin, false))
        }.getOrDefault(false)
        val failures = if (result) 0 else prefs.getInt("failed_pins", 0) + 1
        prefs.edit().putInt("failed_pins", failures)
            .putLong("retry_at", if (failures >= 5) now + 30_000 else 0L).apply()
        return result
    }
}

private fun Context.supportsBiometrics() =
    BiometricManager.from(this).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) ==
        BiometricManager.BIOMETRIC_SUCCESS

fun requestRevealAuthentication(
    activity: FragmentActivity,
    onAuthenticated: () -> Unit,
) {
    val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or
        BiometricManager.Authenticators.DEVICE_CREDENTIAL
    val canAuth = BiometricManager.from(activity).canAuthenticate(authenticators) ==
        BiometricManager.BIOMETRIC_SUCCESS
    if (!canAuth) {
        onAuthenticated()
        return
    }
    val prompt = BiometricPrompt(activity, object : BiometricPrompt.AuthenticationCallback() {
        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
            if (activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                onAuthenticated()
            }
        }
    })
    prompt.authenticate(
        BiometricPrompt.PromptInfo.Builder()
            .setTitle("Reveal financial amounts")
            .setSubtitle("Confirm your identity to show balances")
            .setAllowedAuthenticators(authenticators)
            .build(),
    )
}

private const val MIN_PIN_LENGTH: Int = 4
private const val MAX_PIN_LENGTH: Int = 6

private fun sanitizePinInput(raw: String): String =
    raw.filter { it in '0'..'9' }.take(MAX_PIN_LENGTH)

private fun isValidPin(pin: String): Boolean =
    pin.length in MIN_PIN_LENGTH..MAX_PIN_LENGTH && pin.all { it in '0'..'9' }

@Composable
fun AppLockOverlay(
    verify: (String) -> Boolean,
    onBiometricUnlock: () -> Unit,
    remainingLockoutSeconds: () -> Long = { 0L },
) {
    val activity = LocalActivity.current as FragmentActivity
    val biometric = remember(activity) {
        activity.lockPrefs().getBoolean(BIOMETRICS, false) && activity.supportsBiometrics()
    }
    val prompt = remember(activity) {
        BiometricPrompt(activity, object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                if (activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) onBiometricUnlock()
            }
        })
    }
    DisposableEffect(prompt) {
        onDispose { prompt.cancelAuthentication() }
    }
    val colors = LocalLedgerColors.current
    var pinInput by remember { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var lockoutRemaining by remember { mutableStateOf(remainingLockoutSeconds()) }

    LaunchedEffect(lockoutRemaining) {
        if (lockoutRemaining > 0L) {
            delay(1000L)
            lockoutRemaining = remainingLockoutSeconds()
        }
    }

    val attemptUnlock = {
        val wait = remainingLockoutSeconds()
        if (wait > 0L) {
            lockoutRemaining = wait
            errorMessage = "Too many attempts. Try again in ${wait}s."
            pinInput = ""
        } else if (verify(pinInput)) {
            errorMessage = null
        } else {
            val nextWait = remainingLockoutSeconds()
            lockoutRemaining = nextWait
            errorMessage = if (nextWait > 0L) {
                "Too many attempts. Try again in ${nextWait}s."
            } else {
                "Check your PIN. After 5 attempts, wait 30 seconds."
            }
            pinInput = ""
        }
    }

    Surface(modifier = Modifier.fillMaxSize(), color = colors.background) {
        Box(
            modifier = Modifier.fillMaxSize().padding(24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Box(modifier = Modifier.widthIn(max = 360.dp)) {
                LedgerCard {
                    AppLockOverlayContent(
                        pinInput = pinInput,
                        errorMessage = if (lockoutRemaining > 0L) "Locked — try again in ${lockoutRemaining}s." else errorMessage,
                        lockedOut = lockoutRemaining > 0L,
                        onPinChange = { next ->
                            pinInput = sanitizePinInput(next)
                            if (errorMessage != null) errorMessage = null
                        },
                        onUnlock = attemptUnlock,
                        onBiometric = if (!biometric) null else ({
                            prompt.authenticate(BiometricPrompt.PromptInfo.Builder()
                                .setTitle("Unlock Pocket Ledger")
                                .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
                                .setNegativeButtonText("Use PIN")
                                .build())
                        }),
                    )
                }
            }
        }
    }
}

@Composable
private fun AppLockOverlayContent(
    pinInput: String,
    errorMessage: String?,
    lockedOut: Boolean,
    onPinChange: (String) -> Unit,
    onUnlock: () -> Unit,
    onBiometric: (() -> Unit)?,
) {
    val colors = LocalLedgerColors.current
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Surface(shape = CircleShape, color = colors.accent.copy(alpha = 0.14f)) {
            Icon(
                imageVector = Icons.Filled.Lock,
                contentDescription = "Locked",
                tint = colors.accent,
                modifier = Modifier.padding(14.dp).size(28.dp),
            )
        }
        Text(
            text = "Pocket Ledger is locked",
            color = colors.textPrimary,
            fontSize = 20.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
        )
        Text(
            text = "Enter your 4–6 digit PIN to continue.",
            color = colors.textSecondary,
            fontSize = 13.sp,
            textAlign = TextAlign.Center,
        )
        PinInputField(pin = pinInput, errorMessage = errorMessage, onPinChange = onPinChange, onDone = onUnlock, enabled = !lockedOut)
        Button(
            onClick = onUnlock,
            enabled = !lockedOut,
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(
                containerColor = colors.accent,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ),
        ) {
            Text("Unlock", fontWeight = FontWeight.SemiBold)
        }
        if (onBiometric != null) TextButton(onClick = onBiometric) { Text("Use biometrics") }
    }
}

@Composable
fun AppLockSettingsDialog(
    isEnabled: Boolean,
    dismiss: () -> Unit,
    verifyCurrentPin: (String) -> Boolean = { true },
    onSetPin: (String?, Boolean) -> Unit,
) {
    val context = LocalContext.current
    val supported = remember(context) { context.supportsBiometrics() }
    var biometric by remember { mutableStateOf(supported && context.lockPrefs().getBoolean(BIOMETRICS, false)) }
    val colors = LocalLedgerColors.current
    var currentPinInput by remember { mutableStateOf("") }
    var pinInput by remember { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val savePin = {
        if (isEnabled && !verifyCurrentPin(currentPinInput)) {
            errorMessage = "Current PIN is incorrect."
        } else if (isValidPin(pinInput)) {
            onSetPin(pinInput, biometric)
            dismiss()
        } else {
            errorMessage = "Enter 4 to 6 digits for the new PIN."
        }
    }

    AlertDialog(
        onDismissRequest = dismiss,
        containerColor = colors.surface,
        titleContentColor = colors.textPrimary,
        textContentColor = colors.textSecondary,
        title = { Text("App Lock", fontWeight = FontWeight.SemiBold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = if (isEnabled) {
                        "Verify your current PIN to update or disable App Lock."
                    } else {
                        "Protect Pocket Ledger on this device with a 4–6 digit PIN."
                    },
                    color = colors.textSecondary,
                    fontSize = 13.sp,
                )
                if (isEnabled) {
                    PinInputField(
                        pin = currentPinInput,
                        errorMessage = null,
                        onPinChange = { next ->
                            currentPinInput = sanitizePinInput(next)
                            if (errorMessage != null) errorMessage = null
                        },
                        onDone = savePin,
                        label = "Current PIN",
                    )
                }
                if (supported) Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = biometric, onCheckedChange = { biometric = it })
                    Text("Allow biometric unlock")
                }
                PinInputField(
                    pin = pinInput,
                    errorMessage = errorMessage,
                    onPinChange = { next ->
                        pinInput = sanitizePinInput(next)
                        if (errorMessage != null) errorMessage = null
                    },
                    onDone = savePin,
                    label = if (isEnabled) "New 4–6 digit PIN" else "4–6 digit PIN",
                )
            }
        },
        confirmButton = {
            TextButton(onClick = savePin) {
                Text(if (isEnabled) "Update PIN" else "Save PIN", color = colors.accent, fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (isEnabled) {
                    TextButton(onClick = {
                        if (!verifyCurrentPin(currentPinInput)) {
                            errorMessage = "Enter your current PIN to disable App Lock."
                        } else {
                            onSetPin(null, false)
                            dismiss()
                        }
                    }) {
                        Text("Disable", color = colors.expense, fontWeight = FontWeight.Medium)
                    }
                }
                TextButton(onClick = dismiss) {
                    Text("Cancel", color = colors.textSecondary)
                }
            }
        },
    )
}

@Composable
private fun PinInputField(
    pin: String,
    errorMessage: String?,
    onPinChange: (String) -> Unit,
    onDone: () -> Unit,
    label: String = "4–6 digit PIN",
    enabled: Boolean = true,
) {
    val colors = LocalLedgerColors.current
    Column(modifier = Modifier.fillMaxWidth()) {
        OutlinedTextField(
            value = pin,
            onValueChange = onPinChange,
            enabled = enabled,
            label = { Text(label) },
            singleLine = true,
            isError = errorMessage != null,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.NumberPassword,
                imeAction = ImeAction.Done,
            ),
            keyboardActions = KeyboardActions(onDone = { onDone() }),
            modifier = Modifier.fillMaxWidth(),
        )
        if (errorMessage != null) {
            Spacer(Modifier.height(4.dp))
            Text(text = errorMessage, color = colors.expense, fontSize = 12.sp)
        }
    }
}
