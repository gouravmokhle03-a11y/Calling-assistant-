package com.example.data

import android.content.Context
import androidx.annotation.Keep
import com.example.R
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await

@Keep
@IgnoreExtraProperties
data class StaffMember(
    @DocumentId val id: String = "",
    val email: String = "",
    val name: String = "",
    val role: String = "staff",
    val active: Boolean = true,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class UserProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val email: String = "",
    val displayName: String = "",
    val providerId: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

sealed interface StaffCheckResult {
    data class Allowed(val staff: StaffMember) : StaffCheckResult
    data class Denied(val email: String, val isEmailVerified: Boolean) : StaffCheckResult
    data class Error(val message: String, val isOffline: Boolean) : StaffCheckResult
}

class StaffRepository(private val db: FirebaseFirestore) {

    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    suspend fun checkStaffAccess(user: FirebaseUser): StaffCheckResult {
        val normalizedEmail = user.email?.trim()?.lowercase().orEmpty()
        if (normalizedEmail.isBlank()) {
            return StaffCheckResult.Denied(email = "", isEmailVerified = user.isEmailVerified)
        }

        if (!user.isEmailVerified) {
            return StaffCheckResult.Denied(email = normalizedEmail, isEmailVerified = false)
        }

        val docPath = "staff/$normalizedEmail"
        return try {
            val directSnapshot = db.collection("staff").document(normalizedEmail).get().await()
            val staffMember = if (directSnapshot.exists()) {
                directSnapshot.toObject(StaffMember::class.java)
            } else {
                val querySnapshot = db.collection("staff")
                    .whereEqualTo("email", normalizedEmail)
                    .limit(1)
                    .get()
                    .await()
                querySnapshot.documents.firstOrNull()?.toObject(StaffMember::class.java)
            }

            if (staffMember != null && staffMember.active) {
                syncUserProfile(user, normalizedEmail, staffMember.name)
                StaffCheckResult.Allowed(staffMember)
            } else {
                StaffCheckResult.Denied(email = normalizedEmail, isEmailVerified = true)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e is FirebaseFirestoreException && e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                handleFirestoreError(e, OperationType.GET, docPath)
                StaffCheckResult.Denied(email = normalizedEmail, isEmailVerified = user.isEmailVerified)
            } else {
                handleFirestoreError(e, OperationType.GET, docPath)
                val isOffline = AuthErrorMapper.isNetworkException(e)
                val msg = if (isOffline) {
                    "इंटरनेट कनेक्शन नहीं है। स्टाफ अनुमति जाँचने के लिए नेटवर्क से जुड़ें और पुनः प्रयास करें।"
                } else {
                    "स्टाफ अनुमति जाँचने में समस्या आई। कृपया पुनः प्रयास करें।"
                }
                StaffCheckResult.Error(message = msg, isOffline = isOffline)
            }
        }
    }

    private suspend fun syncUserProfile(
        user: FirebaseUser,
        normalizedEmail: String,
        staffName: String
    ): Result<Unit> {
        val uid = Firebase.auth.currentUser?.uid ?: return Result.failure(
            IllegalStateException("User must be signed in before syncing profile")
        )
        val path = "users/$uid"
        return try {
            val docRef = db.collection("users").document(uid)
            val existing = docRef.get().await()
            val displayName = user.displayName?.takeIf { it.isNotBlank() }
                ?: staffName.takeIf { it.isNotBlank() }
                ?: normalizedEmail.substringBefore("@")
            val primaryProvider = user.providerData
                .firstOrNull { it.providerId != "firebase" }
                ?.providerId
                ?: "password"

            if (existing.exists()) {
                docRef.update(
                    mapOf(
                        "email" to normalizedEmail,
                        "displayName" to displayName.take(120),
                        "providerId" to primaryProvider.take(64),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                docRef.set(
                    mapOf(
                        "userId" to uid,
                        "email" to normalizedEmail,
                        "displayName" to displayName.take(120),
                        "providerId" to primaryProvider.take(64),
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }
}
