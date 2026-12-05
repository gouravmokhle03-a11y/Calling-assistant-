package com.example.ui.auth

import android.util.Patterns
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.auth.signOutAndClearCredentialState
import com.example.data.AuthErrorMapper
import com.example.data.StaffCheckResult
import com.example.data.StaffRepository
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import com.google.firebase.auth.userProfileChangeRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

enum class AuthScreenRoute {
    LOGIN,
    REGISTER
}

data class AuthUiState(
    val currentUser: FirebaseUser? = Firebase.auth.currentUser,
    val route: AuthScreenRoute = AuthScreenRoute.LOGIN,
    val isGoogleLoading: Boolean = false,
    val isEmailLoading: Boolean = false,
    val isRegisterLoading: Boolean = false,
    val isResetLoading: Boolean = false,
    val isSigningOut: Boolean = false,
    val showNoGoogleAccountDialog: Boolean = false,
    val showForgotPasswordDialog: Boolean = false,
    val authError: String? = null,
    val registerError: String? = null,
    val resetMessage: String? = null,
    val resetIsError: Boolean = false,
    val pendingSwitchGoogleChooser: Boolean = false,
    val focusEmailRequested: Boolean = false
) {
    val isAnyAuthBusy: Boolean
        get() = isGoogleLoading || isEmailLoading || isRegisterLoading || isSigningOut
}

data class StaffGateUiState(
    val isChecking: Boolean = true,
    val result: StaffCheckResult? = null,
    val verificationNotice: String? = null,
    val isSendingVerification: Boolean = false
)

internal fun FirebaseAuth.authStateFlow(): Flow<FirebaseUser?> = callbackFlow {
    val listener = FirebaseAuth.AuthStateListener { firebaseAuth ->
        trySend(firebaseAuth.currentUser)
    }
    addAuthStateListener(listener)
    awaitClose { removeAuthStateListener(listener) }
}

class AuthViewModel(
    private val staffRepository: StaffRepository,
    private val auth: FirebaseAuth = Firebase.auth
) : ViewModel() {

    private val _uiState = MutableStateFlow(AuthUiState(currentUser = auth.currentUser))
    val uiState: StateFlow<AuthUiState> = _uiState.asStateFlow()

    private val _staffState = MutableStateFlow(StaffGateUiState())
    val staffState: StateFlow<StaffGateUiState> = _staffState.asStateFlow()

    private var lastCheckedUid: String? = null

    init {
        viewModelScope.launch {
            auth.authStateFlow().collect { user ->
                _uiState.update {
                    it.copy(
                        currentUser = user,
                        route = if (user != null) AuthScreenRoute.LOGIN else it.route
                    )
                }
                if (user == null) {
                    lastCheckedUid = null
                    _staffState.value = StaffGateUiState(isChecking = false, result = null)
                } else if (lastCheckedUid != user.uid) {
                    lastCheckedUid = user.uid
                    verifyStaffAccess(user, reloadFirst = false)
                }
            }
        }
    }

    fun onRouteChanged(route: AuthScreenRoute) {
        _uiState.update {
            it.copy(
                route = route,
                authError = null,
                registerError = null
            )
        }
    }

    fun clearAuthError() {
        _uiState.update { it.copy(authError = null) }
    }

    fun clearRegisterError() {
        _uiState.update { it.copy(registerError = null) }
    }

    fun setGoogleLoading(loading: Boolean) {
        _uiState.update {
            it.copy(
                isGoogleLoading = loading,
                authError = if (loading) null else it.authError
            )
        }
    }

    fun onGoogleCancelledSilently() {
        _uiState.update { it.copy(isGoogleLoading = false) }
    }

    fun onNoGoogleAccountFound() {
        _uiState.update {
            it.copy(
                isGoogleLoading = false,
                showNoGoogleAccountDialog = true
            )
        }
    }

    fun dismissNoGoogleAccountDialog(focusEmail: Boolean = false) {
        _uiState.update {
            it.copy(
                showNoGoogleAccountDialog = false,
                focusEmailRequested = focusEmail
            )
        }
    }

    fun consumeFocusEmailRequest() {
        _uiState.update { it.copy(focusEmailRequested = false) }
    }

    fun onGoogleError(message: String) {
        _uiState.update {
            it.copy(
                isGoogleLoading = false,
                authError = message
            )
        }
    }

    fun signInWithGoogleIdToken(idToken: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isGoogleLoading = true, authError = null) }
            try {
                val credential = GoogleAuthProvider.getCredential(idToken, null)
                auth.signInWithCredential(credential).await()
                _uiState.update { it.copy(isGoogleLoading = false, authError = null) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isGoogleLoading = false,
                        authError = AuthErrorMapper.toHindiMessage(e)
                    )
                }
            }
        }
    }

    fun signInWithEmail(rawEmail: String, password: String) {
        if (_uiState.value.isAnyAuthBusy) return
        val email = rawEmail.trim().lowercase()
        if (email.isBlank() || !Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
            _uiState.update {
                it.copy(authError = "ईमेल पता सही नहीं है। कृपया मान्य ईमेल दर्ज करें।")
            }
            return
        }
        if (password.isEmpty()) {
            _uiState.update {
                it.copy(authError = "कृपया पासवर्ड दर्ज करें।")
            }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isEmailLoading = true, authError = null) }
            try {
                auth.signInWithEmailAndPassword(email, password).await()
                _uiState.update { it.copy(isEmailLoading = false, authError = null) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isEmailLoading = false,
                        authError = AuthErrorMapper.toHindiMessage(e)
                    )
                }
            }
        }
    }

    fun registerWithEmail(
        rawName: String,
        rawEmail: String,
        password: String,
        confirmPassword: String
    ) {
        if (_uiState.value.isAnyAuthBusy) return
        val name = rawName.trim()
        val email = rawEmail.trim().lowercase()

        if (name.isBlank()) {
            _uiState.update { it.copy(registerError = "कृपया अपना नाम दर्ज करें।") }
            return
        }
        if (email.isBlank() || !Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
            _uiState.update {
                it.copy(registerError = "ईमेल पता सही नहीं है। कृपया मान्य ईमेल दर्ज करें।")
            }
            return
        }
        if (password.length < 6) {
            _uiState.update {
                it.copy(registerError = "पासवर्ड कमज़ोर है। कृपया कम से कम 6 अक्षरों का पासवर्ड चुनें।")
            }
            return
        }
        if (password != confirmPassword) {
            _uiState.update {
                it.copy(registerError = "पासवर्ड और पुष्टि पासवर्ड मेल नहीं खाते।")
            }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isRegisterLoading = true, registerError = null) }
            try {
                val result = auth.createUserWithEmailAndPassword(email, password).await()
                val createdUser = result.user
                if (createdUser != null) {
                    runCatching {
                        createdUser.updateProfile(
                            userProfileChangeRequest { displayName = name }
                        ).await()
                    }
                    runCatching {
                        createdUser.sendEmailVerification().await()
                    }
                }
                _uiState.update {
                    it.copy(
                        isRegisterLoading = false,
                        registerError = null,
                        route = AuthScreenRoute.LOGIN
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isRegisterLoading = false,
                        registerError = AuthErrorMapper.toHindiMessage(e)
                    )
                }
            }
        }
    }

    fun openForgotPasswordDialog() {
        _uiState.update {
            it.copy(
                showForgotPasswordDialog = true,
                resetMessage = null,
                resetIsError = false
            )
        }
    }

    fun dismissForgotPasswordDialog() {
        _uiState.update {
            it.copy(
                showForgotPasswordDialog = false,
                resetMessage = null,
                resetIsError = false,
                isResetLoading = false
            )
        }
    }

    fun sendPasswordResetEmail(rawEmail: String) {
        if (_uiState.value.isResetLoading) return
        val email = rawEmail.trim().lowercase()
        if (email.isBlank() || !Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
            _uiState.update {
                it.copy(
                    resetMessage = "ईमेल पता सही नहीं है। कृपया मान्य ईमेल दर्ज करें।",
                    resetIsError = true
                )
            }
            return
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(isResetLoading = true, resetMessage = null, resetIsError = false)
            }
            try {
                auth.sendPasswordResetEmail(email).await()
                _uiState.update {
                    it.copy(
                        isResetLoading = false,
                        resetMessage = "पासवर्ड रीसेट लिंक आपके ईमेल ($email) पर भेज दिया गया है। कृपया अपना इनबॉक्स या स्पैम फ़ोल्डर जाँचें।",
                        resetIsError = false
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isResetLoading = false,
                        resetMessage = AuthErrorMapper.toHindiMessage(e),
                        resetIsError = true
                    )
                }
            }
        }
    }

    fun recheckStaffAccess() {
        val user = auth.currentUser ?: return
        viewModelScope.launch {
            verifyStaffAccess(user, reloadFirst = true)
        }
    }

    fun sendEmailVerificationLink() {
        val user = auth.currentUser ?: return
        if (_staffState.value.isSendingVerification) return
        viewModelScope.launch {
            _staffState.update { it.copy(isSendingVerification = true, verificationNotice = null) }
            try {
                user.sendEmailVerification().await()
                _staffState.update {
                    it.copy(
                        isSendingVerification = false,
                        verificationNotice = "सत्यापन ईमेल भेज दिया गया है। कृपया अपना इनबॉक्स जाँचें।"
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _staffState.update {
                    it.copy(
                        isSendingVerification = false,
                        verificationNotice = AuthErrorMapper.toHindiMessage(e)
                    )
                }
            }
        }
    }

    private suspend fun verifyStaffAccess(user: FirebaseUser, reloadFirst: Boolean) {
        _staffState.update { it.copy(isChecking = true, verificationNotice = null) }
        if (reloadFirst) {
            runCatching { user.reload().await() }
        }
        val freshUser = auth.currentUser ?: user
        val result = staffRepository.checkStaffAccess(freshUser)
        _staffState.update {
            it.copy(
                isChecking = false,
                result = result
            )
        }
    }

    fun signOut(credentialManager: CredentialManager, openGoogleChooserAfter: Boolean) {
        if (_uiState.value.isSigningOut) return
        _uiState.update {
            it.copy(
                isSigningOut = true,
                authError = null,
                pendingSwitchGoogleChooser = openGoogleChooserAfter
            )
        }
        signOutAndClearCredentialState(
            credentialManager = credentialManager,
            scope = viewModelScope,
            onComplete = {
                _uiState.update {
                    it.copy(
                        isSigningOut = false,
                        route = AuthScreenRoute.LOGIN
                    )
                }
            }
        )
    }

    fun consumePendingSwitchGoogleChooser() {
        _uiState.update { it.copy(pendingSwitchGoogleChooser = false) }
    }
}
