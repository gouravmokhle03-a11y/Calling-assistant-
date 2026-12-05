package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.auth.launchGoogleCredentialChooser
import com.example.auth.openAddGoogleAccountSettings
import com.example.data.StaffRepository
import com.example.ui.auth.AuthScreenRoute
import com.example.ui.auth.AuthViewModel
import com.example.ui.auth.LoginScreen
import com.example.ui.auth.RegisterScreen
import com.example.ui.home.StaffGateAndHomeScreen
import com.example.ui.theme.MyApplicationTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MyApplicationTheme {
                AppContent()
            }
        }
    }
}

@Composable
fun AppContent() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val authViewModel: AuthViewModel = viewModel(
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                AuthViewModel(StaffRepository(app.applicationContext))
            }
        }
    )

    val uiState by authViewModel.uiState.collectAsStateWithLifecycle()
    val staffState by authViewModel.staffState.collectAsStateWithLifecycle()

    val triggerGoogleChooser: () -> Unit = {
        if (!uiState.isAnyAuthBusy) {
            authViewModel.setGoogleLoading(true)
            launchGoogleCredentialChooser(
                context = context,
                credentialManager = credentialManager,
                scope = scope,
                onIdTokenReceived = { idToken ->
                    authViewModel.signInWithGoogleIdToken(idToken)
                },
                onNoCredential = {
                    authViewModel.onNoGoogleAccountFound()
                },
                onCancelled = {
                    authViewModel.onGoogleCancelledSilently()
                },
                onError = { msg ->
                    authViewModel.onGoogleError(msg)
                }
            )
        }
    }

    val currentUser = uiState.currentUser
    if (currentUser == null) {
        LaunchedEffect(uiState.pendingSwitchGoogleChooser) {
            if (uiState.pendingSwitchGoogleChooser) {
                authViewModel.consumePendingSwitchGoogleChooser()
                triggerGoogleChooser()
            }
        }

        AnimatedContent(
            targetState = uiState.route,
            label = "auth_route_transition"
        ) { route ->
            when (route) {
                AuthScreenRoute.LOGIN -> {
                    LoginScreen(
                        uiState = uiState,
                        onGoogleSignInClick = triggerGoogleChooser,
                        onEmailSignInClick = { email, password ->
                            authViewModel.signInWithEmail(email, password)
                        },
                        onOpenRegister = {
                            authViewModel.onRouteChanged(AuthScreenRoute.REGISTER)
                        },
                        onOpenForgotPassword = {
                            authViewModel.openForgotPasswordDialog()
                        },
                        onDismissForgotPassword = {
                            authViewModel.dismissForgotPasswordDialog()
                        },
                        onSendPasswordReset = { email ->
                            authViewModel.sendPasswordResetEmail(email)
                        },
                        onOpenAddAccountSettings = {
                            authViewModel.dismissNoGoogleAccountDialog(focusEmail = false)
                            openAddGoogleAccountSettings(context)
                        },
                        onDismissNoGoogleAccountUseEmail = {
                            authViewModel.dismissNoGoogleAccountDialog(focusEmail = true)
                        },
                        onDismissNoGoogleAccountDialog = {
                            authViewModel.dismissNoGoogleAccountDialog(focusEmail = false)
                        },
                        onConsumeFocusEmail = {
                            authViewModel.consumeFocusEmailRequest()
                        },
                        onClearError = {
                            authViewModel.clearAuthError()
                        }
                    )
                }

                AuthScreenRoute.REGISTER -> {
                    RegisterScreen(
                        uiState = uiState,
                        onCreateAccount = { name, email, password, confirmPassword ->
                            authViewModel.registerWithEmail(
                                rawName = name,
                                rawEmail = email,
                                password = password,
                                confirmPassword = confirmPassword
                            )
                        },
                        onBackToLogin = {
                            authViewModel.onRouteChanged(AuthScreenRoute.LOGIN)
                        },
                        onClearError = {
                            authViewModel.clearRegisterError()
                        }
                    )
                }
            }
        }
    } else {
        key(currentUser.uid) {
            StaffGateAndHomeScreen(
                currentUser = currentUser,
                staffState = staffState,
                isSigningOut = uiState.isSigningOut,
                onRetryCheck = {
                    authViewModel.recheckStaffAccess()
                },
                onSendVerification = {
                    authViewModel.sendEmailVerificationLink()
                },
                onLogout = {
                    authViewModel.signOut(
                        credentialManager = credentialManager,
                        openGoogleChooserAfter = false
                    )
                },
                onSwitchAccount = {
                    authViewModel.signOut(
                        credentialManager = credentialManager,
                        openGoogleChooserAfter = true
                    )
                }
            )
        }
    }
}
