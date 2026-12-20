package com.ouruniverse.twohearts

import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.handleDeeplinks
import android.content.Intent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import io.github.jan.supabase.auth.providers.builtin.Email
import io.github.jan.supabase.postgrest.Postgrest
import io.github.jan.supabase.realtime.Realtime
import io.github.jan.supabase.storage.Storage
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Native Supabase entry point for Deyandary.
 *
 * Uses only the client publishable key. Authorization remains enforced by
 * Supabase Auth, database grants, and Row Level Security policies.
 */
object DeyandaryBackend {
    private val _passwordRecoveryPending = MutableStateFlow(false)
    val passwordRecoveryPending = _passwordRecoveryPending.asStateFlow()

    fun handleDeepLink(intent: Intent) {
        val uri = intent.data ?: return
        if (uri.scheme == "deyandary" && uri.host == "auth-callback") {
            _passwordRecoveryPending.value = true
            client.handleDeeplinks(intent)
        }
    }

    fun finishPasswordRecovery() { _passwordRecoveryPending.value = false }
    private val supabaseUrl: String
        get() = BuildConfig.SUPABASE_URL.trim()

    private val publishableKey: String
        get() = BuildConfig.SUPABASE_PUBLISHABLE_KEY.trim()

    fun isConfigured(): Boolean =
        supabaseUrl.isNotBlank() && publishableKey.isNotBlank()

    val client by lazy {
        check(isConfigured()) {
            "Konfigurasi Supabase belum tersedia pada build ini."
        }
        createSupabaseClient(
            supabaseUrl = supabaseUrl,
            supabaseKey = publishableKey
        ) {
            install(Auth) {
                scheme = "deyandary"
                host = "auth-callback"
            }
            install(Postgrest)
            install(Storage)
            install(Realtime)
        }
    }

    suspend fun signIn(email: String, password: String) {
        requireCredentials(email, password)
        client.auth.signInWith(Email) {
            this.email = email.trim()
            this.password = password
        }
    }

    suspend fun signUp(email: String, password: String, displayName: String) {
        requireCredentials(email, password)
        require(displayName.isNotBlank()) { "Nama tidak boleh kosong." }
        client.auth.signUpWith(Email) {
            this.email = email.trim()
            this.password = password
            data = buildJsonObject {
                put("display_name", displayName.trim())
            }
        }
    }

    suspend fun sendPasswordReset(email: String) {
        require(email.isNotBlank()) { "Email tidak boleh kosong." }
        client.auth.resetPasswordForEmail(
            email = email.trim(),
            redirectUrl = "deyandary://auth-callback"
        )
    }

    suspend fun updatePassword(password: String) {
        require(password.length >= 8) { "Password baru minimal 8 karakter." }
        client.auth.updateUser { this.password = password }
    }

    suspend fun signOut() {
        if (isConfigured()) client.auth.signOut()
    }

    private fun requireCredentials(email: String, password: String) {
        check(isConfigured()) {
            "Konfigurasi Supabase belum tersedia pada build ini."
        }
        require(email.isNotBlank()) { "Email tidak boleh kosong." }
        require(password.isNotBlank()) { "Password tidak boleh kosong." }
    }
}
