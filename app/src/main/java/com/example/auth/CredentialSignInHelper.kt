package com.example.auth

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.provider.Settings
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.example.R
import com.example.data.AuthErrorMapper
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val AUTH_TAG = "Auth"

tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

fun launchGoogleCredentialChooser(
    context: Context,
    credentialManager: CredentialManager,
    scope: CoroutineScope,
    onIdTokenReceived: (String) -> Unit,
    onNoCredential: () -> Unit,
    onCancelled: () -> Unit,
    onError: (String) -> Unit
) {
    val activity = context.findActivity()
    if (activity == null) {
        onError("साइन इन शुरू नहीं हो सका। कृपया पुनः प्रयास करें।")
        return
    }

    val clientId = try {
        context.getString(R.string.default_web_client_id)
    } catch (_: Exception) {
        onError("Google साइन-इन कॉन्फ़िगरेशन उपलब्ध नहीं है।")
        return
    }

    val signInOption = GetSignInWithGoogleOption.Builder(serverClientId = clientId).build()
    val request = GetCredentialRequest.Builder()
        .addCredentialOption(signInOption)
        .build()

    scope.launch {
        try {
            val result = credentialManager.getCredential(activity, request)
            val cred = result.credential
            if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val googleIdTokenCredential = GoogleIdTokenCredential.createFrom(cred.data)
                onIdTokenReceived(googleIdTokenCredential.idToken)
            } else {
                onError("Google से अमान्य क्रेडेंशियल प्राप्त हुआ। कृपया पुनः प्रयास करें।")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: GetCredentialCancellationException) {
            Log.w(AUTH_TAG, "Google Sign-In cancelled or dismissed: ${e.message}", e)
            onCancelled()
        } catch (e: NoCredentialException) {
            Log.w(AUTH_TAG, "No Google credential found on device: ${e.message}", e)
            onNoCredential()
        } catch (e: GetCredentialException) {
            Log.e(AUTH_TAG, "Credential Manager error during Google Sign-In", e)
            val msg = if (AuthErrorMapper.isNetworkException(e)) {
                "इंटरनेट कनेक्शन नहीं है। कृपया अपना नेटवर्क जाँचें और फिर से प्रयास करें।"
            } else {
                "Google साइन इन नहीं हो सका। कृपया पुनः प्रयास करें।"
            }
            onError(msg)
        } catch (e: Exception) {
            Log.e(AUTH_TAG, "Unexpected Google Sign-In error", e)
            onError(AuthErrorMapper.toHindiMessage(e))
        }
    }
}

fun signOutAndClearCredentialState(
    credentialManager: CredentialManager,
    scope: CoroutineScope,
    onComplete: () -> Unit = {}
) {
    scope.launch {
        withContext(NonCancellable) {
            try {
                credentialManager.clearCredentialState(ClearCredentialStateRequest())
            } catch (e: Exception) {
                Log.w(AUTH_TAG, "Failed to clear credential state: ${e.message}")
            } finally {
                Firebase.auth.signOut()
                onComplete()
            }
        }
    }
}

fun openAddGoogleAccountSettings(context: Context) {
    val addGoogleAccountIntent = Intent(Settings.ACTION_ADD_ACCOUNT).apply {
        putExtra(Settings.EXTRA_ACCOUNT_TYPES, arrayOf("com.google"))
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    try {
        context.startActivity(addGoogleAccountIntent)
    } catch (_: Exception) {
        val fallbackSyncIntent = Intent(Settings.ACTION_SYNC_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(fallbackSyncIntent)
        } catch (_: Exception) {
            val settingsIntent = Intent(Settings.ACTION_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { context.startActivity(settingsIntent) }
        }
    }
}
