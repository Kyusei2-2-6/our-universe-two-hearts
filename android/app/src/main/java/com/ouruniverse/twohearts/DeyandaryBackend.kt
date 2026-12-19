package com.ouruniverse.twohearts

import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.providers.builtin.Email
import io.github.jan.supabase.postgrest.Postgrest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Native Supabase entry point for Deyandary.
 *
 * Uses only the client publishable key. Authorization remains enforced by
 * Supabase Auth, database grants, and Row Level Security policies.
 */
object DeyandaryBackend {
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
            install(Auth)
            install(Postgrest)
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
        client.auth.resetPasswordForEmail(email.trim())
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
