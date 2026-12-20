package com.ouruniverse.twohearts

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mail
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.status.SessionStatus

private enum class AuthMode { SignIn, SignUp, Reset, SetNewPassword }

@Composable
internal fun AuthScreen() {
    var mode by remember { mutableStateOf(AuthMode.SignIn) }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var displayName by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    val passwordRecovery by DeyandaryBackend.passwordRecoveryPending.collectAsState()
    var passwordVisible by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var signedIn by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var messageIsError by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun report(text: String, error: Boolean = false) {
        message = text
        messageIsError = error
    }

    LaunchedEffect(Unit) {
        if (DeyandaryBackend.isConfigured()) {
            try {
                DeyandaryBackend.client.auth.sessionStatus.collect { status ->
                    signedIn = status is SessionStatus.Authenticated
                }
            } catch (error: Exception) {
                report(error.message ?: "Tidak dapat memeriksa sesi akun.", true)
            }
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().background(Ink).verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp).padding(top = 30.dp, bottom = 24.dp),
        horizontalAlignment = Alignment.Start
    ) {
        Text("YOUR PRIVATE SPACE", color = Rose, fontSize = 10.sp,
            fontWeight = FontWeight.Bold, letterSpacing = 2.5.sp)
        Spacer(Modifier.height(13.dp))
        Text(
            when {
                passwordRecovery -> "Find your\nway back."
                signedIn -> "Welcome\nback."
                mode == AuthMode.SignUp -> "A space\nfor two."
                mode == AuthMode.Reset -> "Find your\nway back."
                else -> "Closer, even\nwhen apart."
            },
            color = Color.White, fontSize = 34.sp, lineHeight = 39.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(9.dp))
        Text(
            when {
                signedIn -> "Akun Deyandary kamu sudah terhubung."
                mode == AuthMode.SignUp -> "Buat akun untuk mulai menyimpan ruang kalian."
                passwordRecovery -> "Tautan valid. Buat password baru untuk mengamankan akunmu."
                mode == AuthMode.Reset -> "Kami akan mengirim tautan pemulihan ke email kamu."
                else -> "Masuk untuk melanjutkan ke ruang pribadi kalian."
            },
            color = Muted, fontSize = 13.sp, lineHeight = 19.sp
        )
        Spacer(Modifier.height(26.dp))

        if (signedIn && !passwordRecovery) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = Panel)
            ) {
                Column(Modifier.padding(20.dp)) {
                    Text("Berhasil masuk", color = Aqua, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(8.dp))
                    Text(email, color = Muted, fontSize = 13.sp)
                    Spacer(Modifier.height(14.dp))
                    NativeProfileCard()
                    Spacer(Modifier.height(20.dp))
                    Button(
                        onClick = {
                            scope.launch {
                                busy = true
                                try {
                                    DeyandaryBackend.signOut()
                                    signedIn = false
                                    password = ""
                                    report("Kamu sudah keluar dari akun.")
                                } catch (error: Exception) {
                                    report(error.message ?: "Gagal keluar dari akun.", true)
                                } finally { busy = false }
                            }
                        },
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth().height(49.dp),
                        shape = RoundedCornerShape(14.dp)
                    ) { Text(if (busy) "Memproses..." else "Keluar dari akun") }
                }
            }
        } else {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = Panel)
            ) {
                Column(Modifier.padding(18.dp)) {
                    if (mode == AuthMode.SignUp) {
                        OutlinedTextField(
                            value = displayName, onValueChange = { displayName = it },
                            modifier = Modifier.fillMaxWidth(), singleLine = true,
                            label = { Text("Nama") },
                            leadingIcon = { Icon(Icons.Rounded.Person, null) },
                            shape = RoundedCornerShape(14.dp)
                        )
                        Spacer(Modifier.height(11.dp))
                    }
                    if (!passwordRecovery) OutlinedTextField(
                        value = email, onValueChange = { email = it.trim() },
                        modifier = Modifier.fillMaxWidth(), singleLine = true,
                        label = { Text("Email") },
                        leadingIcon = { Icon(Icons.Rounded.Mail, null) },
                        shape = RoundedCornerShape(14.dp)
                    )
                    if (mode != AuthMode.Reset || passwordRecovery) {
                        Spacer(Modifier.height(11.dp))
                        OutlinedTextField(
                            value = password, onValueChange = { password = it },
                            modifier = Modifier.fillMaxWidth(), singleLine = true,
                            label = { Text(if (passwordRecovery) "Password baru" else "Password") },
                            leadingIcon = { Icon(Icons.Rounded.Lock, null) },
                            visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                TextButton(onClick = { passwordVisible = !passwordVisible }) {
                                    Text(if (passwordVisible) "Sembunyikan" else "Lihat", fontSize = 10.sp)
                                }
                            },
                            shape = RoundedCornerShape(14.dp)
                        )
                    }
                    if (passwordRecovery) {
                        Spacer(Modifier.height(11.dp))
                        OutlinedTextField(
                            value = confirmPassword, onValueChange = { confirmPassword = it },
                            modifier = Modifier.fillMaxWidth(), singleLine = true,
                            label = { Text("Ulangi password baru") },
                            visualTransformation = PasswordVisualTransformation(),
                            shape = RoundedCornerShape(14.dp)
                        )
                    }
                    if (message != null) {
                        Spacer(Modifier.height(13.dp))
                        Text(message!!, color = if (messageIsError) Rose else Aqua,
                            fontSize = 12.sp, lineHeight = 18.sp)
                    }
                    Spacer(Modifier.height(17.dp))
                    Button(
                        onClick = {
                            scope.launch {
                                busy = true
                                report("")
                                try {
                                    if (passwordRecovery) {
                                        require(password == confirmPassword) { "Konfirmasi password belum sama." }
                                        DeyandaryBackend.updatePassword(password)
                                        DeyandaryBackend.finishPasswordRecovery()
                                        confirmPassword = ""
                                        password = ""
                                        mode = AuthMode.SignIn
                                        signedIn = true
                                        report("Password berhasil diperbarui. Akun lama kamu tetap sama.")
                                    } else when (mode) {
                                        AuthMode.SignIn -> {
                                            DeyandaryBackend.signIn(email, password)
                                            signedIn = true
                                            report("Login berhasil.")
                                        }
                                        AuthMode.SignUp -> {
                                            DeyandaryBackend.signUp(email, password, displayName)
                                            mode = AuthMode.SignIn
                                            password = ""
                                            report("Pendaftaran berhasil dikirim. Jika konfirmasi email aktif, buka email kamu lalu verifikasi sebelum login.")
                                        }
                                        AuthMode.Reset -> {
                                            DeyandaryBackend.sendPasswordReset(email)
                                            mode = AuthMode.SignIn
                                            report("Jika email terdaftar, tautan pemulihan akan dikirim ke kotak masuk kamu.")
                                        }
                                        AuthMode.SetNewPassword -> {
                                            error("Gunakan tautan pemulihan dari email untuk mengatur password baru.")
                                        }
                                    }
                                } catch (error: Exception) {
                                    report(error.message ?: "Terjadi kesalahan. Coba lagi.", true)
                                } finally { busy = false }
                            }
                        },
                        enabled = !busy &&
                            (passwordRecovery || email.isNotBlank()) &&
                            (if (passwordRecovery) password.length >= 8 && confirmPassword == password
                             else (mode == AuthMode.Reset || password.isNotBlank()) &&
                                  (mode != AuthMode.SignUp || displayName.isNotBlank())),
                        modifier = Modifier.fillMaxWidth().height(50.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF51466D))
                    ) {
                        if (busy) {
                            CircularProgressIndicator(Modifier.size(17.dp), color = Color.White, strokeWidth = 2.dp)
                            Spacer(Modifier.width(9.dp))
                        }
                        Text(
                            when (mode) {
                                AuthMode.SignIn -> "Masuk"
                                AuthMode.SignUp -> "Buat akun"
                                AuthMode.Reset -> "Kirim tautan pemulihan"
                                AuthMode.SetNewPassword -> "Simpan password baru"
                            },
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    when (mode) {
                        AuthMode.SignIn -> {
                            TextButton(onClick = { mode = AuthMode.Reset; report("") }, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                                Text("Lupa password?", color = Muted, fontSize = 12.sp)
                            }
                            TextButton(onClick = { mode = AuthMode.SignUp; report("") }, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                                Text("Belum punya akun? Daftar", color = Violet, fontSize = 12.sp)
                            }
                        }
                        else -> if (!passwordRecovery) TextButton(onClick = { mode = AuthMode.SignIn; report("") }, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                            Text("Kembali ke login", color = Violet, fontSize = 12.sp)
                        }
                    }
                }
            }
            Spacer(Modifier.height(15.dp))
            Text("Akun diamankan oleh Supabase Auth. Jangan bagikan password kamu.",
                color = Muted, fontSize = 10.sp, lineHeight = 15.sp)
            Spacer(Modifier.height(22.dp))
            UpdateCard()
        }
    }
}
