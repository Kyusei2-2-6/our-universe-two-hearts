package com.ouruniverse.twohearts

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Night = Color(0xFF090B18)
private val Panel = Color(0xFF171B34)
private val Lavender = Color(0xFFD9B8FF)
private val Muted = Color(0xFFA9AAC5)
private val Pink = Color(0xFFE66CA9)
private val Cyan = Color(0xFF70C9D8)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.rgb(9, 11, 24)
        window.navigationBarColor = android.graphics.Color.rgb(9, 11, 24)
        setContent { OurUniverseApp() }
    }
}

private enum class Destination(val title: String) {
    Home("Beranda"), Connect("Connect"), Games("Game Zone"), Bond("Our Bond")
}
private data class Game(val name: String, val subtitle: String, val emoji: String)

@Composable
private fun OurUniverseApp() {
    var destination by remember { mutableStateOf(Destination.Home) }
    var selectedGame by remember { mutableStateOf<Game?>(null) }
    val games = listOf(
        Game("Galaxy 35", "Strategi kartu dan angka", "🌌"),
        Game("Cosmic Bomb Roulette", "Uji keberuntungan kalian", "💣"),
        Game("Snakes & Ladders", "Petualangan dua pemain", "🐍")
    )
    MaterialTheme(colorScheme = darkColorScheme(
        background = Night, surface = Panel, primary = Lavender,
        secondary = Pink, onBackground = Color.White, onSurface = Color.White
    )) {
        Surface(Modifier.fillMaxSize(), color = Night) {
            Column(Modifier.fillMaxSize()) {
                AnimatedContent(
                    targetState = selectedGame,
                    transitionSpec = { fadeIn() togetherWith fadeOut() },
                    label = "game-detail"
                ) { game ->
                    if (game != null) GameDetail(game) { selectedGame = null }
                    else MainContent(destination, games, onGame = { selectedGame = it })
                }
                if (selectedGame == null) {
                    NavigationBar(containerColor = Color(0xFF101329)) {
                        Destination.entries.forEach { item ->
                            NavigationBarItem(
                                selected = destination == item,
                                onClick = { destination = item },
                                icon = {
                                    Icon(
                                        when (item) {
                                            Destination.Home -> Icons.Rounded.Home
                                            Destination.Connect -> Icons.Rounded.Favorite
                                            Destination.Games -> Icons.Rounded.SportsEsports
                                            Destination.Bond -> Icons.Rounded.AutoAwesome
                                        }, contentDescription = item.title
                                    )
                                },
                                label = { Text(item.title, fontSize = 10.sp) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = Lavender,
                                    selectedTextColor = Lavender,
                                    indicatorColor = Color(0xFF343052),
                                    unselectedIconColor = Muted,
                                    unselectedTextColor = Muted
                                )
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MainContent(
    destination: Destination,
    games: List<Game>,
    onGame: (Game) -> Unit
) {
    when (destination) {
        Destination.Home -> HomeScreen(onGame)
        Destination.Games -> GameZoneScreen(games, onGame)
        Destination.Connect -> PlaceholderScreen("Couple Connect", "Ruang komunikasi kalian akan hadir di sini.", "💜")
        Destination.Bond -> PlaceholderScreen("Our Bond", "Simpan dan rayakan perjalanan hubungan kalian.", "✨")
    }
}

@Composable
private fun HomeScreen(onGame: (Game) -> Unit) {
    Column(
        Modifier.fillMaxSize().background(
            Brush.verticalGradient(listOf(Color(0xFF17152E), Night))
        ).padding(horizontal = 22.dp).verticalScroll(androidx.compose.foundation.rememberScrollState())
    ) {
        Spacer(Modifier.height(26.dp))
        Text("OUR UNIVERSE", color = Lavender, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 3.sp)
        Spacer(Modifier.height(8.dp))
        Text("Two hearts,\none universe.", fontSize = 34.sp, lineHeight = 39.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text("Ruang kecil untuk semua cerita besar kalian.", color = Muted, fontSize = 14.sp)
        Spacer(Modifier.height(26.dp))
        Box(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp))
                .background(Brush.linearGradient(listOf(Color(0xFF514079), Color(0xFF202A4C))))
                .padding(22.dp)
        ) {
            Column {
                Text("✦  YOUR SHARED UNIVERSE", color = Lavender, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(12.dp))
                Text("Setiap momen punya tempat.", fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(7.dp))
                Text("Kenangan, pesan, dan permainan kalian dalam satu ruang.", color = Color(0xFFD0CBE2), fontSize = 13.sp)
            }
        }
        Spacer(Modifier.height(25.dp))
        Text("Jelajahi", fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(12.dp))
        val games = listOf(
            Game("Galaxy 35", "Strategi kartu dan angka", "🌌"),
            Game("Cosmic Bomb Roulette", "Uji keberuntungan kalian", "💣"),
            Game("Snakes & Ladders", "Petualangan dua pemain", "🐍")
        )
        games.forEach { game -> GameRow(game) { onGame(game) } }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun GameZoneScreen(games: List<Game>, onGame: (Game) -> Unit) {
    Column(Modifier.fillMaxSize().padding(20.dp)) {
        Spacer(Modifier.height(20.dp))
        Text("GAME ZONE", color = Lavender, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 3.sp)
        Text("Main bersama.", fontSize = 30.sp, fontWeight = FontWeight.Bold)
        Text("Pilih permainan untuk kalian berdua.", color = Muted)
        Spacer(Modifier.height(20.dp))
        LazyVerticalGrid(columns = GridCells.Fixed(1), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items(games) { GameRow(it) { onGame(it) } }
        }
    }
}

@Composable
private fun GameRow(game: Game, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp))
            .background(Panel).clickable(onClick = onClick).padding(17.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(54.dp).clip(RoundedCornerShape(17.dp)).background(Color(0xFF292746)), Alignment.Center) {
            Text(game.emoji, fontSize = 27.sp)
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(game.name, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
            Text(game.subtitle, color = Muted, fontSize = 12.sp)
        }
        Icon(Icons.Rounded.ChevronRight, contentDescription = "Buka", tint = Lavender)
    }
}

@Composable
private fun GameDetail(game: Game, onBack: () -> Unit) {
    var showChance by remember { mutableStateOf(true) }
    Box(Modifier.fillMaxSize().background(Night).padding(20.dp), contentAlignment = Alignment.Center) {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(30.dp))
                .background(Brush.linearGradient(listOf(Color(0xFF30294F), Color(0xFF171B34))))
                .padding(22.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.Rounded.ArrowBack, contentDescription = "Kembali") }
                Spacer(Modifier.weight(1f))
                Text("KARTU KESEMPATAN", color = Lavender, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
            }
            Spacer(Modifier.height(12.dp))
            Text(game.emoji, fontSize = 54.sp)
            Spacer(Modifier.height(12.dp))
            Text("Quantum Focus", color = Lavender, fontSize = 30.sp, lineHeight = 34.sp, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center)
            Spacer(Modifier.height(14.dp))
            Text("Gandakan nilai kartu angka berikutnya.", color = Color(0xFFD0CBE2), fontSize = 15.sp, textAlign = TextAlign.Center)
            Spacer(Modifier.height(24.dp))
            Button(
                onClick = { showChance = false },
                modifier = Modifier.fillMaxWidth().height(54.dp),
                shape = RoundedCornerShape(17.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Pink)
            ) { Text(if (showChance) "Gunakan kartu kesempatan" else "Kartu dipilih", fontWeight = FontWeight.Bold) }
            Spacer(Modifier.height(10.dp))
            OutlinedButton(
                onClick = onBack,
                modifier = Modifier.fillMaxWidth().height(52.dp),
                shape = RoundedCornerShape(17.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)
            ) { Text("Batal") }
        }
    }
}

@Composable
private fun PlaceholderScreen(title: String, description: String, emoji: String) {
    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(emoji, fontSize = 58.sp)
        Spacer(Modifier.height(16.dp))
        Text(title, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text(description, color = Muted, textAlign = TextAlign.Center)
        Spacer(Modifier.height(12.dp))
        Text("Fondasi native — integrasi fitur menyusul.", color = Lavender, fontSize = 12.sp)
    }
}
