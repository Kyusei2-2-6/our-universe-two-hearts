package com.ouruniverse.twohearts

import android.os.Bundle
import android.content.Intent
import android.net.Uri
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

internal val Ink = Color(0xFF080A14)
internal val Panel = Color(0xFF151B30)
internal val Panel2 = Color(0xFF1D2540)
internal val Violet = Color(0xFFD2BFFF)
internal val Rose = Color(0xFFEEA4D0)
internal val Aqua = Color(0xFF8DDBD5)
internal val Muted = Color(0xFFAAB2CA)
internal val Line = Color(0x25FFFFFF)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        DeyandaryBackend.handleDeepLink(intent)
        window.statusBarColor = android.graphics.Color.rgb(8, 10, 20)
        window.navigationBarColor = android.graphics.Color.rgb(8, 10, 20)
        setContent { OurUniverseApp() }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        DeyandaryBackend.handleDeepLink(intent)
    }
}

private enum class Tab(val label: String) { Home("Home"), Universe("Universe"), Create("Create"), Activity("Activity"), Profile("Profile") }
internal data class Game(val id: String, val name: String, val subtitle: String, val emoji: String, val accent: Color, val description: String)

internal val games = listOf(
    Game("turnbase", "Turn Base", "A cosmic card challenge", "🌌", Violet, "Bangun strategi, kelola total angka, dan manfaatkan kartu kesempatan untuk mengalahkan pasangan."),
    Game("roulette", "Cosmic Bomb Roulette", "Trust your luck", "💣", Rose, "Buka kapsul satu per satu, kumpulkan poin, dan hindari bom tersembunyi."),
    Game("snakes", "Snakes & Ladders", "A little chaos, a lot of fun", "🐍", Aqua, "Lempar dadu, naiki tangga, hindari ular, dan berlomba mencapai garis akhir.")
)

@Composable
private fun OurUniverseApp() {
    var tab by remember { mutableStateOf(Tab.Home) }
    var openedGame by remember { mutableStateOf<Game?>(null) }
    var openedCalendar by remember { mutableStateOf(false) }
    var openedTimeline by remember { mutableStateOf(false) }
    var openedTimeCapsules by remember { mutableStateOf(false) }
    var openedMusic by remember { mutableStateOf(false) }
    var openedDailyQuestion by remember { mutableStateOf(false) }
    var openedSecretRoom by remember { mutableStateOf(false) }
    var openedCoupleConnect by remember { mutableStateOf(false) }
    var openedOurBond by remember { mutableStateOf(false) }
    var openedHeartbeat by remember { mutableStateOf(false) }
    var openedCosmicScanner by remember { mutableStateOf(false) }
    var openedPhoneLink by remember { mutableStateOf(false) }
    var openedLocation by remember { mutableStateOf(false) }
    var openedSkyTonight by remember { mutableStateOf(false) }
    var openedPlanets by remember { mutableStateOf(false) }
    var openedCollection by remember { mutableStateOf<String?>(null) }
    var openedCreateType by remember { mutableStateOf<String?>(null) }
    MaterialTheme(colorScheme = darkColorScheme(
        background = Ink, surface = Panel, primary = Violet,
        secondary = Rose, onBackground = Color.White, onSurface = Color.White
    )) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = Ink,
            bottomBar = {
                if (openedGame == null && !openedCalendar && !openedTimeline && !openedMusic && !openedDailyQuestion && !openedSecretRoom && !openedCoupleConnect && !openedOurBond && !openedHeartbeat && !openedCosmicScanner && !openedPhoneLink && !openedLocation && !openedSkyTonight && !openedPlanets && !openedTimeCapsules && openedCollection == null && openedCreateType == null) {
                    NavigationBar(
                        containerColor = Color(0xF20D1221),
                        tonalElevation = 0.dp,
                        modifier = Modifier.border(1.dp, Line)
                    ) {
                        Tab.entries.forEach { item ->
                            val icon = when (item) {
                                Tab.Home -> Icons.Rounded.Home
                                Tab.Universe -> Icons.Rounded.Public
                                Tab.Create -> Icons.Rounded.AddCircleOutline
                                Tab.Activity -> Icons.Rounded.NotificationsNone
                                Tab.Profile -> Icons.Rounded.PersonOutline
                            }
                            NavigationBarItem(
                                selected = tab == item,
                                onClick = { tab = item },
                                icon = { Icon(icon, item.label, Modifier.size(22.dp)) },
                                label = { Text(item.label, fontSize = 9.sp, fontWeight = FontWeight.Medium) },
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
                        (fadeIn() + slideInHorizontally { it / 24 }) togetherWith
                            (fadeOut() + slideOutHorizontally { -it / 24 })
                    },
                    label = "page"
                ) { game ->
                    if (game != null) {
                        when (game.id) {
                            "snakes" -> NativeSnakesGameScreen { openedGame = null }
                            "turnbase" -> NativeTurnBaseGameScreen { openedGame = null }
                            "roulette" -> NativeCosmicRouletteScreen { openedGame = null }
                            else -> GameLanding(game) { openedGame = null }
                        }
                    } else if (openedCollection in listOf("letter", "note", "wish")) {
                        NativeCollectionScreen(
                            entryType = openedCollection!!,
                            onBack = { openedCollection = null },
                            onCreate = { openedCreateType = openedCollection }
                        )
                    } else if (openedCollection != null) {
                        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(onClick = { openedCollection = null }) { Icon(Icons.Rounded.ArrowBack, "Kembali", tint = Violet) }
                                Text(
                                    when (openedCollection) {
                                        "gallery" -> "Gallery"
                                        "letter" -> "Letters"
                                        "note" -> "Notes"
                                        "wish" -> "Wishes"
                                        else -> "Memories"
                                    },
                                    color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold
                                )
                            }
                            Button(
                                onClick = { openedCreateType = openedCollection },
                                modifier = Modifier.fillMaxWidth(),
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF51466D))
                            ) {
                                Text(when (openedCollection) {
                                    "letter" -> "Tulis surat"
                                    "note" -> "Tambah catatan"
                                    "wish" -> "Tambah harapan"
                                    "gallery" -> "Tambah foto"
                                    else -> "Tambah kenangan"
                                })
                            }
                            NativeFeedSection(entryType = openedCollection)
                        }
                    } else if (openedCreateType != null) {
                        Column(Modifier.fillMaxSize()) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(onClick = { openedCreateType = null }) { Icon(Icons.Rounded.ArrowBack, "Kembali", tint = Violet) }
                                Text("OUR UNIVERSE", color = Muted, fontSize = 9.sp, letterSpacing = 1.8.sp)
                            }
                            NativeCreateScreen(initialType = openedCreateType!!)
                        }
                    } else if (openedTimeCapsules) {
                        NativeTimeCapsulesScreen(onBack = { openedTimeCapsules = false })
                    } else if (openedDailyQuestion) {
                        NativeDailyQuestionScreen(onBack = { openedDailyQuestion = false })
                    } else if (openedSecretRoom) {
                        NativeSecretRoomScreen(onBack = { openedSecretRoom = false })
                    } else if (openedCoupleConnect) {
                        NativeCoupleConnectScreen(onBack = { openedCoupleConnect = false })
                    } else if (openedOurBond) {
                        NativeOurBondScreen(onBack = { openedOurBond = false })
                    } else if (openedHeartbeat) {
                        NativeHeartbeatScreen(onBack = { openedHeartbeat = false })
                    } else if (openedCosmicScanner) {
                        NativeCosmicScannerScreen(onBack = { openedCosmicScanner = false })
                    } else if (openedPhoneLink) {
                        NativePhoneLinkScreen(onBack = { openedPhoneLink = false })
                    } else if (openedLocation) {
                        NativeCoupleLocationScreen(onBack = { openedLocation = false })
                    } else if (openedPlanets) {
                        NativePlanetsScreen(onBack = { openedPlanets = false })
                    } else if (openedSkyTonight) {
                        NativeSkyTonightScreen(onBack = { openedSkyTonight = false })
                    } else if (openedMusic) {
                        NativeMusicScreen(onBack = { openedMusic = false }, onCreateMusic = { openedMusic = false; openedCreateType = "music" })
                    } else if (openedTimeline) {
                        NativeLoveTimelineScreen(onBack = { openedTimeline = false })
                    } else if (openedCalendar) {
                        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(onClick = { openedCalendar = false }) {
                                    Icon(Icons.Rounded.ArrowBack, "Kembali", tint = Violet)
                                }
                                Column {
                                    Text("OUR UNIVERSE", color = Muted, fontSize = 9.sp, letterSpacing = 1.8.sp)
                                    Text("Calendar & Timeline", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                            NativeCalendarSection()
                        }
                    } else when (tab) {
                        Tab.Home -> HomeScreen(
                            onUniverse = { tab = Tab.Universe },
                            onCreate = { tab = Tab.Create },
                            onProfile = { tab = Tab.Profile }
                        )
                        Tab.Universe -> NativeUniverseScreen(onGame = { openedGame = it }, onCalendar = { openedCalendar = true }, onCollection = { openedCollection = it }, onCreateType = { openedCreateType = it }, onMusic = { openedMusic = true }, onDailyQuestion = { openedDailyQuestion = true }, onSecretRoom = { openedSecretRoom = true }, onCoupleConnect = { openedCoupleConnect = true }, onOurBond = { openedOurBond = true }, onHeartbeat = { openedHeartbeat = true }, onCosmicScanner = { openedCosmicScanner = true }, onPhoneLink = { openedPhoneLink = true }, onLocation = { openedLocation = true }, onTimeline = { openedTimeline = true }, onTimeCapsules = { openedTimeCapsules = true }, onSkyTonight = { openedSkyTonight = true }, onPlanets = { openedPlanets = true })
                        Tab.Create -> NativeCreateScreen()
                        Tab.Activity -> NativeActivityScreen()
                        Tab.Profile -> ProfileScreen()
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeScreen(onUniverse: () -> Unit, onCreate: () -> Unit, onProfile: () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
        Spacer(Modifier.height(20.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("DEYANDARY", color = Violet, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.6.sp)
                Spacer(Modifier.height(4.dp))
                Text("Your little universe.", fontSize = 25.sp, fontWeight = FontWeight.Bold)
            }
            IconButton(onClick = onProfile) {
                Icon(Icons.Rounded.AccountCircle, "Profile", tint = Violet, modifier = Modifier.size(28.dp))
            }
            IconButton(onClick = onUniverse) {
                Icon(Icons.Rounded.Public, "Our Universe", tint = Muted, modifier = Modifier.size(25.dp))
            }
        }
        Spacer(Modifier.height(15.dp))
        Text("YOUR TWO-PERSON SPACE", color = Muted, fontSize = 9.sp, letterSpacing = 1.8.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(11.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            CoupleAvatar("You", Violet)
            Spacer(Modifier.width(10.dp))
            Icon(Icons.Rounded.Favorite, null, tint = Rose, modifier = Modifier.size(17.dp))
            Spacer(Modifier.width(10.dp))
            CoupleAvatar("Your person", Rose)
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onUniverse) { Text("Open space", color = Violet, fontSize = 11.sp) }
        }
        Spacer(Modifier.height(19.dp))
        HeroCard()
        Spacer(Modifier.height(23.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Your shared moments", fontSize = 19.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(3.dp))
                Text("A private feed, made for just the two of you.", color = Muted, fontSize = 11.sp)
            }
            TextButton(onClick = onCreate) {
                Icon(Icons.Rounded.Add, null, tint = Violet, modifier = Modifier.size(17.dp))
                Text("Create", color = Violet, fontSize = 11.sp)
            }
        }
        Spacer(Modifier.height(12.dp))
        NativeFeedSection()
        Spacer(Modifier.height(18.dp))
        Text("A space for two. No audience, just you both.", color = Muted, fontSize = 10.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(20.dp))
    }
}

@Composable
private fun CoupleAvatar(label: String, accent: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(48.dp).clip(CircleShape).background(accent.copy(alpha = .14f)).border(1.dp, accent.copy(alpha = .55f), CircleShape), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Person, null, tint = accent, modifier = Modifier.size(23.dp))
        }
        Spacer(Modifier.height(5.dp))
        Text(label, color = Muted, fontSize = 9.sp)
    }
}

@Composable
private fun UniverseScreen(onGame: (Game) -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
        Spacer(Modifier.height(25.dp))
        Text("YOUR SHARED SPACE", color = Violet, fontSize = 10.sp, letterSpacing = 2.4.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text("Our Universe", fontSize = 31.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        Text("One universe, two people, a life of little things.", color = Muted, fontSize = 12.sp)
        Spacer(Modifier.height(20.dp))
        HeroCard()
        Spacer(Modifier.height(22.dp))
        Text("Explore your universe", fontSize = 19.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(5.dp))
        Text("Memories, planets, rituals, and games will live here together.", color = Muted, fontSize = 11.sp)
        Spacer(Modifier.height(15.dp))
        games.forEach { game ->
            GameCard(game) { onGame(game) }
            Spacer(Modifier.height(12.dp))
        }
        Spacer(Modifier.height(15.dp))
    }
}

@Composable
private fun CreateScreen() {
    Placeholder("ADD TO YOUR UNIVERSE", "Every little thing\ncan be a memory.", "Tempat membuat momen bersama: foto, catatan, suara, dan cerita. Composer native akan dihubungkan ke data lama tanpa menghapus kenangan yang sudah tersimpan.", "＋", Violet)
}

@Composable
private fun ActivityScreen() {
    Placeholder("YOUR SHARED ACTIVITY", "Stay close,\nwherever you are.", "Notifikasi, komentar, reaksi, dan aktivitas pasangan akan dikumpulkan di sini dan disinkronkan secara realtime.", "♡", Rose)
}

@Composable
private fun ProfileScreen() {
    NativeProfileScreen()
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
internal fun UpdateCard() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var update by remember { mutableStateOf<DeyandaryUpdate?>(null) }
    var busy by remember { mutableStateOf(false) }
    var status by remember {
        mutableStateOf("Periksa apakah versi terbaru Deyandary tersedia.")
    }

    val buttonLabel = when {
        busy -> "Memeriksa..."
        update != null -> "Unduh dari GitHub"
        else -> "Periksa Pembaruan"
    }

    Card(
        modifier = Modifier.fillMaxWidth().border(1.dp, Line, RoundedCornerShape(22.dp)),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = Panel)
    ) {
        Column(Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(42.dp).clip(RoundedCornerShape(14.dp))
                        .background(Violet.copy(alpha = 0.13f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.SystemUpdate, contentDescription = null, tint = Violet)
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("DEYANDARY UPDATE", color = Violet, fontSize = 10.sp,
                        fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                    Spacer(Modifier.height(3.dp))
                    Text("Pembaruan resmi dan terverifikasi", fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold)
                }
            }
            Spacer(Modifier.height(12.dp))
            if (update != null) {
                Text("Versi ${update!!.versionName} tersedia", color = Aqua,
                    fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                if (update!!.releaseNotes.isNotBlank()) {
                    Spacer(Modifier.height(5.dp))
                    Text(update!!.releaseNotes, color = Muted, fontSize = 11.sp, lineHeight = 17.sp)
                }
            }
            Spacer(Modifier.height(9.dp))
            Text(status, color = Muted, fontSize = 11.sp, lineHeight = 17.sp)
            Spacer(Modifier.height(14.dp))
            Button(
                onClick = {
                    if (update != null) {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(update!!.apkUrl)))
                        status = "Unduhan dibuka melalui browser. Setelah selesai, buka APK dan ikuti pemasang Android."
                    } else {
                        scope.launch {
                            busy = true
                            try {
                                update = AppUpdater.checkForUpdate(context)
                                status = if (update == null) {
                                    "Deyandary sudah menggunakan versi terbaru."
                                } else {
                                    "Pembaruan ditemukan. Unduh melalui GitHub resmi."
                                }
                            } catch (error: Exception) {
                                status = "Gagal: ${error.message ?: "Terjadi kesalahan."}"
                            } finally {
                                busy = false
                            }
                        }
                    }
                },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth().height(47.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFF39334F), contentColor = Color.White
                )
            ) {
                if (busy) {
                    CircularProgressIndicator(modifier = Modifier.size(17.dp),
                        color = Violet, strokeWidth = 2.dp)
                    Spacer(Modifier.width(9.dp))
                }
                Text(buttonLabel, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
