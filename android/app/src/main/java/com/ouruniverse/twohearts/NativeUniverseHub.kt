package com.ouruniverse.twohearts

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private data class UniverseDestination(val title: String, val subtitle: String, val icon: androidx.compose.ui.graphics.vector.ImageVector, val state: String)

@Composable
internal fun NativeUniverseScreen(onGame: (Game) -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp),
        verticalArrangement = Arrangement.spacedBy(15.dp)
    ) {
        Spacer(Modifier.height(12.dp))
        Text("YOUR SHARED SPACE", color = Violet, fontSize = 10.sp, letterSpacing = 2.2.sp, fontWeight = FontWeight.Bold)
        Text("Our Universe", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold)
        Text("Semua bagian kehidupan kalian, tertata dalam satu ruang bersama.", color = Muted, fontSize = 12.sp, lineHeight = 18.sp)

        Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp), colors = CardDefaults.cardColors(containerColor = Panel2)) {
            Column(Modifier.padding(17.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("UNIVERSE KALIAN", color = Violet, fontSize = 10.sp, letterSpacing = 1.6.sp, fontWeight = FontWeight.Bold)
                Text("Ruang pribadi untuk dua akun", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
                Text("Data bersama tersimpan di Universe yang sama. Akun dan profil pribadi tetap terpisah.", color = Muted, fontSize = 11.sp, lineHeight = 17.sp)
                Text("2 anggota · ruang privat", color = Aqua, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            }
        }

        SectionHeading("DAILY LIFE", "Hal-hal kecil yang kalian jalani bersama")
        NativeCalendarSection()

        SectionHeading("MEMORIES & STORIES", "Simpan dan temukan kembali cerita kalian")
        val memories = listOf(
            UniverseDestination("Kenangan & Galeri", "Foto, momen, dan cerita bersama", Icons.Rounded.PhotoLibrary, "Tersedia lewat Create & Home"),
            UniverseDestination("Surat & Catatan", "Pesan panjang dan hal yang ingin disimpan", Icons.Rounded.MailOutline, "Tersedia lewat Create"),
            UniverseDestination("Harapan", "Daftar hal yang ingin diwujudkan", Icons.Rounded.StarOutline, "Tersedia lewat Create"),
            UniverseDestination("Linimasa", "Urutan perjalanan dan tanggal penting", Icons.Rounded.Timeline, "Sebagian tersedia di Kalender")
        )
        memories.forEach { UniverseFeatureRow(it) }

        SectionHeading("CONNECTION", "Ruang interaksi untuk kalian berdua")
        listOf(
            UniverseDestination("Daily Question", "Pertanyaan harian untuk saling mengenal", Icons.Rounded.QuestionAnswer, "Belum dimigrasikan ke native"),
            UniverseDestination("Secret Room", "Ruang pesan dan kejutan privat", Icons.Rounded.Lock, "Belum dimigrasikan ke native"),
            UniverseDestination("Couple Connect", "Sinyal, pesan singkat, dan status", Icons.Rounded.FavoriteBorder, "Belum dimigrasikan ke native"),
            UniverseDestination("Location & Map", "Berbagi lokasi dan tempat penting", Icons.Rounded.Map, "Belum dimigrasikan ke native"),
            UniverseDestination("Our Bond & Stats", "Perjalanan dan statistik hubungan", Icons.Rounded.AutoGraph, "Belum dimigrasikan ke native"),
            UniverseDestination("Cosmic Scanner", "Fitur pemindai dari versi web", Icons.Rounded.DocumentScanner, "Belum dimigrasikan ke native")
        ).forEach { UniverseFeatureRow(it) }

        SectionHeading("PLAY TOGETHER", "Arcade khusus dua pemain")
        games.forEach { game -> GameCard(game) { onGame(game) } }

        SectionHeading("COLLECTIONS", "Arsip dan hal yang ingin kalian jelajahi")
        listOf(
            UniverseDestination("Music", "Koleksi musik bersama", Icons.Rounded.MusicNote, "Belum dimigrasikan ke native"),
            UniverseDestination("Sky Tonight", "Langit dan momen malam", Icons.Rounded.NightsStay, "Belum dimigrasikan ke native"),
            UniverseDestination("Time Capsules", "Pesan untuk dibuka di masa depan", Icons.Rounded.HourglassBottom, "Belum dimigrasikan ke native"),
            UniverseDestination("Files", "Berkas yang disimpan di Universe", Icons.Rounded.FolderOpen, "Belum dimigrasikan ke native"),
            UniverseDestination("Search", "Cari momen dan isi Universe", Icons.Rounded.Search, "Belum dimigrasikan ke native"),
            UniverseDestination("Memory Replay", "Putar kembali cerita kalian", Icons.Rounded.Replay, "Belum dimigrasikan ke native")
        ).forEach { UniverseFeatureRow(it) }
        Spacer(Modifier.height(20.dp))
    }
}

@Composable
private fun SectionHeading(title: String, subtitle: String) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(title, color = Violet, fontSize = 10.sp, letterSpacing = 1.7.sp, fontWeight = FontWeight.Bold)
        Text(subtitle, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun UniverseFeatureRow(item: UniverseDestination) {
    Row(
        Modifier.fillMaxWidth().border(1.dp, Line, RoundedCornerShape(16.dp))
            .background(Panel, RoundedCornerShape(16.dp)).padding(13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(11.dp)
    ) {
        Box(Modifier.size(39.dp).background(Panel2, RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
            Icon(item.icon, contentDescription = null, tint = Violet, modifier = Modifier.size(20.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(item.title, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Text(item.subtitle, color = Muted, fontSize = 10.sp)
            Text(item.state, color = if (item.state.startsWith("Belum")) Rose else Aqua, fontSize = 9.sp, fontWeight = FontWeight.Medium)
        }
    }
}
