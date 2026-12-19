package com.ouruniverse.twohearts

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.launch
import java.io.File
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Ink = Color(0xFF080A14)
private val Panel = Color(0xFF151B30)
private val Panel2 = Color(0xFF1D2540)
private val Violet = Color(0xFFD2BFFF)
private val Rose = Color(0xFFEEA4D0)
private val Aqua = Color(0xFF8DDBD5)
private val Muted = Color(0xFFAAB2CA)
private val Line = Color(0x25FFFFFF)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.rgb(8, 10, 20)
        window.navigationBarColor = android.graphics.Color.rgb(8, 10, 20)
        setContent { OurUniverseApp() }
    }
}

private enum class Tab(val label: String) { Home("Home"), Connect("Connect"), Games("Games"), Bond("Our Bond") }
private data class Game(val id: String, val name: String, val subtitle: String, val emoji: String, val accent: Color, val description: String)

private val games = listOf(
    Game("galaxy", "Galaxy 35", "A cosmic card challenge", "🌌", Violet, "Bangun strategi, kelola total angka, dan manfaatkan kartu kesempatan untuk mengalahkan pasangan."),
    Game("roulette", "Cosmic Bomb Roulette", "Trust your luck", "💣", Rose, "Buka kapsul satu per satu, kumpulkan poin, dan hindari bom tersembunyi."),
    Game("snakes", "Snakes & Ladders", "A little chaos, a lot of fun", "🐍", Aqua, "Lempar dadu, naiki tangga, hindari ular, dan berlomba mencapai garis akhir.")
)

@Composable
private fun OurUniverseApp() {
    var tab by remember { mutableStateOf(Tab.Home) }
    var openedGame by remember { mutableStateOf<Game?>(null) }
    MaterialTheme(colorScheme = darkColorScheme(
        background = Ink, surface = Panel, primary = Violet,
        secondary = Rose, onBackground = Color.White, onSurface = Color.White
    )) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = Ink,
            bottomBar = {
                if (openedGame == null) {
                    NavigationBar(
                        containerColor = Color(0xF20D1221),
                        tonalElevation = 0.dp,
                        modifier = Modifier.border(1.dp, Line)
                    ) {
                        Tab.entries.forEach { item ->
                            val icon = when (item) {
                                Tab.Home -> Icons.Rounded.Home
                                Tab.Connect -> Icons.Rounded.FavoriteBorder
                                Tab.Games -> Icons.Rounded.SportsEsports
                                Tab.Bond -> Icons.Rounded.AutoAwesome
                            }
                            NavigationBarItem(
                                selected = tab == item,
                                onClick = { tab = item },
                                icon = { Icon(icon, item.label, Modifier.size(22.dp)) },
                                label = { Text(item.label, fontSize = 10.sp, fontWeight = FontWeight.Medium) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = Violet, selectedTextColor = Violet,
                                    unselectedIconColor = Muted, unselectedTextColor = Muted,
                                    indicatorColor = Color(0xFF332B4D)
                                )
                            )
                        }
                    }
                }
            }
        ) { padding ->
            Box(
                Modifier.fillMaxSize().padding(padding).background(
                    Brush.verticalGradient(listOf(Color(0xFF11152B), Ink, Color(0xFF090D19)))
                )
            ) {
                AnimatedContent(
                    targetState = openedGame,
                    modifier = Modifier.fillMaxSize(),
                    transitionSpec = {
                        (fadeIn() + slideInHorizontally { it / 20 }) togetherWith
                            (fadeOut() + slideOutHorizontally { -it / 20 })
                    },
                    label = "page"
                ) { game ->
                    if (game != null) GameLanding(game) { openedGame = null }
                    else when (tab) {
                        Tab.Home -> HomeScreen(onGames = { tab = Tab.Games }, onGame = { openedGame = it })
                        Tab.Games -> GameZoneScreen { openedGame = it }
                        Tab.Connect -> Placeholder("YOUR PRIVATE SPACE", "Closer, even\nwhen apart.", "Pesan, momen, dan hal-hal kecil yang hanya milik kalian.", "♡", Rose)
                        Tab.Bond -> Placeholder("MADE OF MEMORIES", "Every chapter\nis yours.", "Tempat untuk merawat cerita dan perjalanan kalian bersama.", "✧", Violet)
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeScreen(onGames: () -> Unit, onGame: (Game) -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 22.dp)) {
        Spacer(Modifier.height(25.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("OUR UNIVERSE", color = Violet, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 3.sp)
                Spacer(Modifier.height(10.dp))
                Text("A universe made\nfor two.", fontSize = 34.sp, lineHeight = 39.sp, fontWeight = FontWeight.Bold, color = Color.White)
            }
            Box(Modifier.size(52.dp).clip(CircleShape).background(Brush.linearGradient(listOf(Color(0xFF614A88), Color(0xFF263D59)))).border(1.dp, Color(0x66D2BFFF), CircleShape), contentAlignment = Alignment.Center) {
                Text("✦", fontSize = 25.sp, color = Violet)
            }
        }
        Spacer(Modifier.height(10.dp))
        Text("Your little world. Your favorite person.", color = Muted, fontSize = 13.sp)
        Spacer(Modifier.height(25.dp))
        HeroCard()
        Spacer(Modifier.height(16.dp))
        UpdateCard()
        Spacer(Modifier.height(28.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Explore together", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(3.dp))
                Text("A little something to do, together.", color = Muted, fontSize = 11.sp)
            }
            TextButton(onClick = onGames) {
                Text("See all", color = Violet)
                Icon(Icons.Rounded.ArrowForward, null, tint = Violet, modifier = Modifier.size(16.dp))
            }
        }
        Spacer(Modifier.height(12.dp))
        games.forEach { game ->
            GameCard(game) { onGame(game) }
            Spacer(Modifier.height(12.dp))
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun HeroCard() {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(27.dp))
            .background(Brush.linearGradient(listOf(Color(0xFF463765), Color(0xFF293B59), Color(0xFF1A3442))))
            .border(1.dp, Color(0x35D9C8FF), RoundedCornerShape(27.dp)).padding(21.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.AutoAwesome, null, tint = Violet, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("A SHARED UNIVERSE", color = Violet, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.6.sp)
        }
        Spacer(Modifier.height(19.dp))
        Text("Somewhere between\nyou and me.", fontSize = 24.sp, lineHeight = 29.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text("A home for your moments, little rituals, and memories.", color = Color(0xFFD0D5E6), fontSize = 12.sp, lineHeight = 18.sp)
        Spacer(Modifier.height(18.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("MADE FOR TWO", color = Violet, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
            Spacer(Modifier.weight(1f))
            Text("✦  ✧  ·  ✦", color = Color(0xFFE6DFFF), fontSize = 16.sp)
        }
    }
}

@Composable
private fun GameCard(game: Game, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().shadow(7.dp, RoundedCornerShape(21.dp))
            .clip(RoundedCornerShape(21.dp))
            .background(Brush.horizontalGradient(listOf(Panel2, Panel)))
            .border(1.dp, Line, RoundedCornerShape(21.dp))
            .clickable(onClick = onClick).padding(horizontal = 15.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(54.dp).clip(RoundedCornerShape(17.dp)).background(game.accent.copy(alpha = .13f)).border(1.dp, game.accent.copy(alpha = .25f), RoundedCornerShape(17.dp)), contentAlignment = Alignment.Center) {
            Text(game.emoji, fontSize = 27.sp)
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(game.name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(4.dp))
            Text(game.subtitle, fontSize = 11.sp, color = Muted)
        }
        Box(Modifier.size(30.dp).clip(CircleShape).background(Color.White.copy(alpha = .06f)), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.ChevronRight, null, tint = game.accent, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
private fun GameZoneScreen(onGame: (Game) -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 22.dp)) {
        Spacer(Modifier.height(28.dp))
        Text("THE ARCADE", color = Violet, fontSize = 10.sp, letterSpacing = 2.5.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text("Play your way.", fontSize = 31.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(7.dp))
        Text("Three little worlds. Two players. Your story.", color = Muted, fontSize = 12.sp)
        Spacer(Modifier.height(24.dp))
        games.forEach { game ->
            GameCard(game) { onGame(game) }
            Spacer(Modifier.height(13.dp))
        }
    }
}

@Composable
private fun GameLanding(game: Game, onBack: () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 22.dp)) {
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Rounded.ArrowBack, "Back", tint = Color.White) }
            Text("GAME ZONE", color = Muted, fontSize = 10.sp, letterSpacing = 2.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(24.dp))
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(29.dp))
                .background(Brush.linearGradient(listOf(game.accent.copy(alpha = .25f), Panel2, Panel)))
                .border(1.dp, game.accent.copy(alpha = .25f), RoundedCornerShape(29.dp)).padding(25.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(Modifier.size(92.dp).clip(RoundedCornerShape(27.dp)).background(game.accent.copy(alpha = .14f)), contentAlignment = Alignment.Center) {
                Text(game.emoji, fontSize = 47.sp)
            }
            Spacer(Modifier.height(20.dp))
            Text(game.name, fontSize = 26.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            Spacer(Modifier.height(8.dp))
            Text(game.subtitle, color = game.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(17.dp))
            Text(game.description, color = Color(0xFFD0D5E6), fontSize = 13.sp, lineHeight = 20.sp, textAlign = TextAlign.Center)
        }
        Spacer(Modifier.height(17.dp))
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(17.dp)).background(Panel).padding(15.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Construction, null, tint = game.accent)
            Spacer(Modifier.width(11.dp))
            Column {
                Text("Native game in progress", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Text("Gameplay dan multiplayer sedang dipindahkan.", fontSize = 10.sp, color = Muted)
            }
        }
        Spacer(Modifier.height(20.dp))
        OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth().height(51.dp), shape = RoundedCornerShape(16.dp)) {
            Text("Back to Game Zone")
        }
    }
}

@Composable
private fun Placeholder(eyebrow: String, title: String, description: String, symbol: String, accent: Color) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(25.dp), verticalArrangement = Arrangement.Center) {
        Text(eyebrow, color = accent, fontSize = 10.sp, letterSpacing = 2.5.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(18.dp))
        Text(symbol, color = accent, fontSize = 58.sp)
        Spacer(Modifier.height(12.dp))
        Text(title, fontSize = 35.sp, lineHeight = 40.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(12.dp))
        Text(description, color = Muted, fontSize = 14.sp, lineHeight = 22.sp)
        Spacer(Modifier.height(24.dp))
        Text("A native experience is being crafted.", color = accent, fontSize = 12.sp)
    }
}


@Composable
private fun UpdateCard() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var update by remember { mutableStateOf<DeyandaryUpdate?>(null) }
    var downloaded by remember { mutableStateOf<File?>(null) }
    var busy by remember { mutableStateOf(false) }
    var status by remember {
        mutableStateOf("Periksa apakah versi terbaru Deyandary tersedia.")
    }

    val buttonLabel = when {
        busy -> "Memproses..."
        downloaded != null -> "Pasang Pembaruan"
        update != null -> "Unduh Pembaruan"
        else -> "Periksa Pembaruan"
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, Line, RoundedCornerShape(22.dp)),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = Panel)
    ) {
        Column(Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(42.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Violet.copy(alpha = 0.13f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Rounded.SystemUpdate,
                        contentDescription = null,
                        tint = Violet
                    )
                }

                Spacer(Modifier.width(12.dp))

                Column(Modifier.weight(1f)) {
                    Text(
                        "DEYANDARY UPDATE",
                        color = Violet,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.5.sp
                    )
                    Spacer(Modifier.height(3.dp))
                    Text("Tetap gunakan versi terbaru", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
            }

            Spacer(Modifier.height(12.dp))

            if (update != null) {
                Text(
                    "Versi ${update!!.versionName} tersedia",
                    color = Aqua,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
                if (update!!.releaseNotes.isNotBlank()) {
                    Spacer(Modifier.height(5.dp))
                    Text(
                        update!!.releaseNotes,
                        color = Muted,
                        fontSize = 11.sp,
                        lineHeight = 17.sp
                    )
                }
            }

            Spacer(Modifier.height(9.dp))
            Text(status, color = Muted, fontSize = 11.sp, lineHeight = 17.sp)

            Spacer(Modifier.height(14.dp))
            Button(
                onClick = {
                    scope.launch {
                        busy = true
                        try {
                            when {
                                downloaded != null -> {
                                    AppUpdater.installOrRequestPermission(
                                        context,
                                        downloaded!!
                                    )
                                    status = "Jika diminta, izinkan pemasangan aplikasi dari sumber ini. Kembali ke Deyandary lalu tekan Pasang Pembaruan lagi."
                                }

                                update != null -> {
                                    val file = AppUpdater.downloadUpdate(
                                        context,
                                        update!!
                                    )
                                    downloaded = file
                                    status = "Unduhan selesai dan SHA-256 cocok. APK siap dipasang."
                                }

                                else -> {
                                    val result = AppUpdater.checkForUpdate(context)
                                    update = result
                                    status = if (result == null) {
                                        "Deyandary sudah menggunakan versi terbaru."
                                    } else {
                                        "Pembaruan ditemukan. Tekan Unduh Pembaruan untuk melanjutkan."
                                    }
                                }
                            }
                        } catch (error: Exception) {
                            status = "Gagal: ${error.message ?: "Terjadi kesalahan."}"
                        } finally {
                            busy = false
                        }
                    }
                },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth().height(47.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFF39334F),
                    contentColor = Color.White
                )
            ) {
                if (busy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(17.dp),
                        color = Violet,
                        strokeWidth = 2.dp
                    )
                    Spacer(Modifier.width(9.dp))
                }
                Text(buttonLabel, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
