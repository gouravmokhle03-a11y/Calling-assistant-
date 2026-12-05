package com.example.data

import com.google.firebase.FirebaseNetworkException
import com.google.firebase.FirebaseTooManyRequestsException
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.FirebaseAuthWeakPasswordException
import com.google.firebase.firestore.FirebaseFirestoreException
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

object AuthErrorMapper {

    fun isNetworkException(throwable: Throwable): Boolean {
        val chain = generateSequence(throwable) { it.cause }.toList()
        return chain.any { err ->
            err is FirebaseNetworkException ||
                err is UnknownHostException ||
                err is SocketTimeoutException ||
                err is IOException ||
                (err is FirebaseFirestoreException && err.code == FirebaseFirestoreException.Code.UNAVAILABLE) ||
                (err.message?.contains("network", ignoreCase = true) == true) ||
                (err.message?.contains("offline", ignoreCase = true) == true) ||
                (err.message?.contains("Unable to resolve host", ignoreCase = true) == true)
        }
    }

    fun toHindiMessage(throwable: Throwable): String {
        if (isNetworkException(throwable)) {
            return "इंटरनेट कनेक्शन नहीं है। कृपया अपना नेटवर्क जाँचें और फिर से प्रयास करें।"
        }

        if (throwable is FirebaseTooManyRequestsException) {
            return "बहुत अधिक असफल प्रयास किए गए हैं। कृपया थोड़ी देर बाद फिर प्रयास करें।"
        }

        if (throwable is FirebaseAuthWeakPasswordException) {
            return "पासवर्ड कमज़ोर है। कृपया कम से कम 6 अक्षरों का पासवर्ड चुनें।"
        }

        if (throwable is FirebaseAuthUserCollisionException) {
            return "यह ईमेल पहले से पंजीकृत है। कृपया साइन इन करें या दूसरा ईमेल उपयोग करें।"
        }

        if (throwable is FirebaseAuthInvalidUserException) {
            return when (throwable.errorCode) {
                "ERROR_USER_NOT_FOUND" ->
                    "इस ईमेल से कोई खाता नहीं मिला। कृपया ईमेल जाँचें या नया खाता बनाएँ।"
                "ERROR_USER_DISABLED" ->
                    "यह खाता बंद कर दिया गया है। कृपया एडमिन से संपर्क करें।"
                else ->
                    "यह खाता उपलब्ध नहीं है। कृपया सही ईमेल दर्ज करें।"
            }
        }

        if (throwable is FirebaseAuthInvalidCredentialsException) {
            return when (throwable.errorCode) {
                "ERROR_INVALID_EMAIL" ->
                    "ईमेल पता सही नहीं है। कृपया मान्य ईमेल दर्ज करें।"
                "ERROR_WRONG_PASSWORD" ->
                    "गलत पासवर्ड। कृपया सही पासवर्ड दर्ज करें।"
                "ERROR_INVALID_CREDENTIAL" ->
                    "ईमेल या पासवर्ड गलत है, या यह खाता मौजूद नहीं है।"
                else ->
                    "दर्ज की गई जानकारी सही नहीं है। कृपया ईमेल और पासवर्ड जाँचें।"
            }
        }

        if (throwable is FirebaseAuthException) {
            return when (throwable.errorCode) {
                "ERROR_INVALID_EMAIL" ->
                    "ईमेल पता सही नहीं है। कृपया मान्य ईमेल दर्ज करें।"
                "ERROR_WRONG_PASSWORD" ->
                    "गलत पासवर्ड। कृपया सही पासवर्ड दर्ज करें।"
                "ERROR_USER_NOT_FOUND" ->
                    "इस ईमेल से कोई खाता नहीं मिला। कृपया ईमेल जाँचें या नया खाता बनाएँ।"
                "ERROR_EMAIL_ALREADY_IN_USE" ->
                    "यह ईमेल पहले से पंजीकृत है। कृपया साइन इन करें या दूसरा ईमेल उपयोग करें।"
                "ERROR_WEAK_PASSWORD" ->
                    "पासवर्ड कमज़ोर है। कृपया कम से कम 6 अक्षरों का पासवर्ड चुनें।"
                "ERROR_TOO_MANY_REQUESTS" ->
                    "बहुत अधिक असफल प्रयास किए गए हैं। कृपया थोड़ी देर बाद फिर प्रयास करें।"
                "ERROR_NETWORK_REQUEST_FAILED" ->
                    "इंटरनेट कनेक्शन नहीं है। कृपया अपना नेटवर्क जाँचें और फिर से प्रयास करें।"
                "ERROR_OPERATION_NOT_ALLOWED" ->
                    "Firebase Console में यह साइन-इन तरीका सक्षम नहीं है।"
                else ->
                    "साइन इन करने में समस्या आई। कृपया पुनः प्रयास करें।"
            }
        }

        return "कुछ गड़बड़ हो गई है। कृपया पुनः प्रयास करें।"
    }
}
