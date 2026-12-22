package com.ouruniverse.twohearts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.postgrest.from
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val nativeDailyQuestions = listOf(
    "Kenangan kita yang paling sering kamu putar ulang di kepala?",
    "Apa hal pertama yang kamu perhatikan dariku waktu kita mulai dekat?",
    "Apa yang kamu rasakan saat pertama kali kita ngobrol lama?",
    "Kapan kamu sadar kalau kamu mulai suka padaku?",
    "Apa hal paling lucu yang pernah kita alami bersama?",
    "Kalau bisa kembali ke satu hari bersamaku, kamu pilih hari yang mana?",
    "Apa satu kebaikan kecil dariku yang masih kamu ingat?",
    "Momen apa yang membuatmu yakin kita cocok?",
    "Apa isi percakapan pertama kita yang masih kamu ingat?",
    "Tempat apa yang paling berkesan buat kita berdua?",
    "Lagu apa yang paling mengingatkanmu padaku, dan kenapa?",
    "Foto kita yang mana yang paling kamu suka?",
    "Apa hal tak terduga yang kamu pelajari tentang aku setelah kita dekat?",
    "Hari biasa apa yang ternyata jadi kenangan indah buat kamu?",
    "Kapan terakhir kali kita tertawa lepas bareng?",
    "Apa yang pertama kali bikin kamu penasaran denganku?",
    "Kejutan terbaik apa yang pernah kamu terima dariku?",
    "Apa janji kecil dariku yang paling berarti buatmu?",
    "Waktu kita paling kompak itu kapan?",
    "Kapan kamu merasa paling bangga padaku?",
    "Apa yang kamu ingat dari malam kita pertama bertukar pesan panjang?",
    "Pesan dariku yang mana yang pernah kamu baca berulang-ulang?",
    "Apa kenangan kecil yang kamu simpan diam-diam tentang kita?",
    "Apa yang membuatmu tersenyum waktu mengingat awal kita?",
    "Momen kapan kamu merasa kita benar-benar dekat?",
    "Apa kenangan kita yang ingin kamu ulang persis sama?",
    "Apa hal yang dulu kamu pikir tentangku dan ternyata salah?",
    "Apa yang ingin kamu ingat dari tahun ini suatu hari nanti?",
    "Apa hal terkecil dariku yang ternyata paling kamu kenang?",
    "Hari mana yang rasanya paling lama kamu tunggu bareng aku?",
    "Apa yang membuatmu merasa kita sudah melewati banyak hal bersama?",
    "Kapan kamu merasa paling dicintai?",
    "Apa hal yang bikin kamu merasa tenang saat bersamaku?",
    "Apa yang membuat kamu merasa dimengerti?",
    "Apa yang membuatmu merasa aman?",
    "Apa yang biasanya kamu lakukan saat sedang kangen?",
    "Apa yang ingin kamu dengar dariku hari ini?",
    "Apa satu hal yang ingin kamu ucapkan padaku tapi belum sempat?",
    "Bagaimana caramu paling suka diberi semangat saat lelah?",
    "Apa ketakutan kecil yang ingin kamu ceritakan padaku?",
    "Kata apa yang paling pas menggambarkan kita?",
    "Apa yang paling kamu syukuri dari hubungan kita?",
    "Apa hal yang kamu harap lebih sering kita lakukan berdua?",
    "Apa yang membuatmu jatuh hati pada hal-hal kecil di hubungan ini?",
    "Kapan kamu merasa paling dekat denganku meski kita berjauhan?",
    "Apa yang membuatmu merasa diperhatikan?",
    "Bagaimana caramu menunjukkan sayang tanpa kata-kata?",
    "Apa yang biasanya bikin kamu diam, dan apa yang kamu butuhkan saat itu?",
    "Apa yang bikin kamu merasa dihargai?",
    "Kapan kamu merasa paling nyaman jadi diri sendiri bersamaku?",
    "Apa hal yang kamu harap aku tahu tentang perasaanmu?",
    "Bagaimana kamu ingin kita menyelesaikan salah paham?",
    "Apa yang membuatmu merasa rindu padaku?",
    "Seberapa sering kamu memikirkanku, dan biasanya saat apa?",
    "Apa hal yang membuatmu merasa kita satu tim?",
    "Ucapan apa yang paling bikin hatimu hangat?",
    "Apa yang kamu butuhkan dariku saat sedang berat?",
    "Hal apa yang bikin kamu terharu belakangan ini?",
    "Apa yang membuatmu merasa kita saling melengkapi?",
    "Kapan terakhir kali kamu merasa bersyukur punya aku?",
    "Apa hal yang kamu pelajari tentang cinta dari kita?",
    "Pelukan seperti apa yang paling kamu butuhkan saat ini?",
    "Tempat mana yang ingin kamu kunjungi bersamaku suatu hari nanti?",
    "Mimpi apa yang ingin kamu capai dalam setahun ke depan?",
    "Kalau kita bisa tinggal di mana saja, kamu ingin di mana?",
    "Hal apa yang ingin kamu coba untuk pertama kalinya bersamaku?",
    "Apa yang ingin kamu lakukan di ulang tahun kita nanti?",
    "Hobi baru apa yang ingin kita pelajari bersama?",
    "Apa satu janji kecil yang ingin kamu buat untuk kita?",
    "Kalau kita menulis surat untuk diri kita setahun lagi, kamu mau bilang apa?",
    "Seperti apa rumah impian kita menurutmu?",
    "Apa pesan yang ingin kamu titipkan untuk dirimu sendiri sepuluh tahun lagi?",
    "Apa hal baik yang ingin kamu lihat terjadi minggu depan?",
    "Apa tujuan kecil yang ingin kita capai bareng bulan ini?",
    "Perjalanan seperti apa yang kamu bayangkan untuk kita?",
    "Apa yang ingin kamu pelajari dalam waktu dekat?",
    "Bagaimana kamu membayangkan hari tua kita?",
    "Apa kebiasaan baik yang ingin kita bangun bersama?",
    "Apa yang ingin kamu wujudkan sebelum tahun ini berakhir?",
    "Kalau punya modal tak terbatas, apa yang pertama kali ingin kamu lakukan untuk kita?",
    "Apa tradisi kecil yang ingin kita punya?",
    "Kota mana yang ingin kamu jelajahi bareng aku?",
    "Apa yang ingin kamu ingat dari hari ini sepuluh tahun lagi?",
    "Pekerjaan atau karya apa yang ingin kamu banggakan nanti?",
    "Apa satu hal yang ingin kita lakukan sebelum usia tertentu?",
    "Apa yang ingin kamu ubah dari rutinitasmu supaya hidup lebih tenang?",
    "Dalam setahun ke depan, apa yang paling ingin kamu syukuri?",
    "Apa kejutan yang ingin kamu siapkan untukku suatu hari nanti?",
    "Seperti apa pagi sempurna kita kelak?",
    "Apa hal kecil yang ingin kamu mulai minggu ini?",
    "Apa yang ingin kamu katakan pada dirimu yang sekarang di lima tahun lagi?",
    "Kalau hidup kita dibuat jadi film, adegan apa yang ingin kamu tambahkan?",
    "Apa yang ingin kamu lakukan di liburan berikutnya bareng aku?",
    "Momen kecil apa dari hari ini yang bikin kamu tersenyum?",
    "Apa rutinitas pagi yang paling bikin kamu semangat?",
    "Kebiasaan kecilku apa yang diam-diam kamu suka?",
    "Hal sederhana apa yang selalu bikin harimu membaik?",
    "Apa yang kamu lakukan pertama kali setelah bangun tidur?",
    "Hal apa yang bikin kamu lelah belakangan ini?",
    "Apa yang kamu nikmati dari malam hari?",
    "Apa yang biasanya kamu dengarkan saat sedang sendirian?",
    "Bagaimana harimu kalau dinilai dari 1 sampai 10, dan kenapa?",
    "Hal kecil apa yang bisa kulakukan supaya harimu terasa lebih ringan?",
    "Apa yang kamu makan hari ini dan apakah enak?",
    "Apa yang membuat kamu tertawa hari ini?",
    "Apa yang paling ingin kamu istirahatkan hari ini?",
    "Apa hal yang kamu tunda dan ingin kamu selesaikan?",
    "Apa satu hal baik yang terjadi hari ini?",
    "Kalau hari ini bisa diulang, bagian mana yang ingin kamu ulang?",
    "Apa yang bikin kamu semangat bangun besok?",
    "Apa yang kamu pikirkan sebelum tidur semalam?",
    "Kebiasaan apa yang paling sering kamu lakukan tanpa sadar?",
    "Apa tempat favoritmu di rumah?",
    "Apa yang kamu butuhkan supaya akhir pekan terasa utuh?",
    "Apa yang kamu sukai dari cuaca hari ini?",
    "Bagaimana kamu menenangkan diri saat cemas?",
    "Apa kegiatan yang membuatmu lupa waktu?",
    "Apa yang kamu rindukan dari suasana sore?",
    "Kalau punya satu jam kosong sekarang, apa yang kamu lakukan?",
    "Apa pakaian ternyaman yang sering kamu pakai?",
    "Apa yang kamu sukai dari akhir pekan kita?",
    "Apa kegiatan sederhana yang ingin kita lakukan berdua malam ini?",
    "Apa yang membuat harimu terasa cukup?",
    "Apa hal kecil yang membuatmu bangga hari ini?",
    "Kalau perjalanan kita ini sebuah film, apa judulnya?",
    "Kalau aku jadi karakter dongeng, kira-kira aku siapa?",
    "Kalau kita punya hewan peliharaan bareng, apa dan siapa namanya?",
    "Kalau punya satu keajaiban kecil untuk kita berdua, apa itu?",
    "Kalau kamu bisa punya satu kekuatan super, apa dan buat apa?",
    "Kalau kita tukar hidup sehari, apa yang pertama kamu lakukan?",
    "Kalau kita terdampar di pulau, barang apa yang kamu bawa?",
    "Kalau kita membuka kafe bareng, apa namanya dan menu andalannya?",
    "Kalau bisa makan satu makanan seumur hidup, apa pilihanmu?",
    "Kalau bisa bertemu dirimu waktu kecil, apa yang kamu katakan?",
    "Kalau kita jadi duo detektif, siapa yang jadi apa?",
    "Kalau kamu menulis buku tentang kita, apa judul bab pertamanya?",
    "Kalau kita punya band, kita main genre apa?",
    "Kalau seharian kamu jadi aku, apa yang pertama kamu lakukan?",
    "Kalau hari ini punya warna langit, langit seperti apa?",
    "Kalau bisa teleport sekarang, kamu mau ke mana bareng aku?",
    "Kalau ada mesin waktu, kamu pilih masa lalu atau masa depan?",
    "Kalau kamu bisa memberi kita satu julukan baru, apa?",
    "Kalau kita punya acara TV sendiri, apa temanya?",
    "Kalau kita bisa mengundang tiga orang ke makan malam, siapa mereka?",
    "Kalau dunia tinggal satu hari, apa yang kamu lakukan bersamaku?",
    "Kalau kamu jadi hewan, hewan apa dan kenapa?",
    "Kalau bisa menguasai satu keahlian instan, apa yang kamu pilih?",
    "Kalau ada tombol ulang untuk satu momen, momen apa?",
    "Kalau kita punya rumah pohon, apa isi di dalamnya?",
    "Kalau kamu jadi menteri satu hari, aturan lucu apa yang kamu buat?",
    "Kalau kita bikin tradisi baru setiap Minggu, apa itu?",
    "Kalau kamu bisa ngobrol dengan satu tokoh, siapa dan apa yang kamu tanyakan?",
    "Kalau kamu bisa menamai satu bintang untuk kita, namanya apa?",
    "Kalau semua orang bisa membaca pikiranmu hari ini, apa yang paling memalukan?",
    "Kalau kita jadi penjelajah antariksa, planet pertama kita beri nama apa?",
    "Sebutkan tiga hal yang kamu syukuri minggu ini.",
    "Apa yang membuatmu bangga pada dirimu minggu ini?",
    "Apa hal baik kecil yang terjadi padamu kemarin?",
    "Siapa orang yang paling kamu syukuri selain aku, dan kenapa?",
    "Apa yang kamu syukuri dari tubuhmu hari ini?",
    "Apa hal yang dulu sulit dan sekarang kamu syukuri?",
    "Apa kebaikan yang ingin kamu balas pada seseorang?",
    "Apa yang kamu syukuri dari rumahmu?",
    "Apa pelajaran dari kesalahan yang sekarang kamu syukuri?",
    "Apa yang kamu syukuri dari pekerjaan atau sekolahmu?",
    "Apa yang ingin kamu ucapkan terima kasih hari ini?",
    "Makanan apa yang selalu bikin kamu bersyukur?",
    "Apa kemudahan kecil yang jarang kamu sadari?",
    "Siapa yang diam-diam menolongmu belakangan ini?",
    "Apa hal baru yang kamu syukuri bulan ini?",
    "Apa yang kamu syukuri dari teman-temanmu?",
    "Apa yang kamu syukuri dari kesehatanmu?",
    "Apa berkat tak terduga yang kamu terima tahun ini?",
    "Apa yang kamu syukuri dari keluargamu?",
    "Suara apa yang paling kamu syukuri bisa kamu dengar?",
    "Apa yang kamu syukuri dari kota atau tempat tinggalmu?",
    "Apa yang kamu syukuri dari cuaca hari ini?",
    "Apa hal yang membuatmu merasa cukup?",
    "Apa yang kamu syukuri dari perjalanan hidupmu sejauh ini?",
    "Apa hal sederhana yang ingin kamu rayakan hari ini?",
    "Apa yang kamu syukuri dari tidurmu semalam?",
    "Apa pencapaian kecil yang ingin kamu rayakan bersamaku?",
    "Apa yang kamu syukuri dari dirimu dua tahun lalu?",
    "Sifat baik apa dalam dirimu yang kamu syukuri?",
    "Apa yang ingin kamu pertahankan dari hidupmu sekarang?",
    "Pilih mana: pantai atau gunung, dan kenapa?",
    "Pilih mana: pagi hari atau malam hari?",
    "Pilih mana: kopi, teh, atau cokelat panas?",
    "Pilih mana: liburan ramai atau liburan sepi?",
    "Pilih mana: kirim pesan panjang atau telepon singkat?",
    "Pilih mana: kejutan atau rencana matang?",
    "Pilih mana: hujan atau cerah untuk kencan kita?",
    "Pilih mana: masak bareng atau makan di luar?",
    "Pilih mana: film di rumah atau jalan-jalan keluar?",
    "Pilih mana: buku atau musik untuk menemani sore?",
    "Pilih mana: kucing atau anjing?",
    "Pilih mana: kota ramai atau desa tenang?",
    "Pilih mana: pelukan lama atau genggaman tangan?",
    "Pilih mana: hadiah buatan sendiri atau hadiah yang dibeli?",
    "Pilih mana: pagi tanpa alarm atau malam tanpa jadwal?",
    "Pilih mana: jalan kaki berdua atau naik motor santai?",
    "Pilih mana: dingin atau hangat?",
    "Pilih mana: manis atau pedas?",
    "Pilih mana: foto atau video untuk menyimpan kenangan?",
    "Pilih mana: surat tulisan tangan atau pesan suara?",
    "Pilih mana: piknik di taman atau menonton bintang?",
    "Pilih mana: belajar hal baru atau mengulang hal yang kamu suka?",
    "Pilih mana: kamar rapi atau kamar nyaman berantakan?",
    "Pilih mana: tidur cepat atau begadang ngobrol?",
    "Pilih mana: lagu lama atau lagu baru?",
    "Pilih mana: berani mencoba atau memilih aman?",
    "Pilih mana: waktu sendiri atau waktu berdua setelah hari yang berat?",
    "Pilih mana: bunga atau makanan favorit?",
    "Pilih mana: matahari terbit atau matahari terbenam?",
    "Pilih mana: ngobrol serius atau bercanda tengah malam?",
    "Hal apa dari masa kecilmu yang ingin kamu ceritakan padaku?",
    "Apa mainan atau kegiatan favoritmu waktu kecil?",
    "Apa mimpimu waktu kecil dan apa yang berubah?",
    "Apa yang kamu pelajari tentang dirimu sendiri sejak mengenalku?",
    "Apa kebiasaan lamamu yang ingin kamu tinggalkan?",
    "Apa kebiasaan baikmu yang ingin kamu pertahankan?",
    "Apa hal tentang dirimu yang baru kamu sadari belakangan?",
    "Apa yang bikin kamu merasa paling percaya diri?",
    "Apa hal yang membuatmu gugup, dan bagaimana kamu menghadapinya?",
    "Siapa panutanmu waktu kecil, dan kenapa?",
    "Apa kenangan masa sekolah yang paling kamu ingat?",
    "Apa kelebihanmu yang jarang kamu akui?",
    "Apa hal yang ingin kamu maafkan dari dirimu sendiri?",
    "Apa hal yang paling kamu sukai dari kepribadianmu?",
    "Apa yang membuatmu merasa pulang?",
    "Apa makanan masa kecil yang bikin kamu rindu?",
    "Apa yang kamu sukai dari dirimu saat sedang tenang?",
    "Apa pelajaran terbesar yang kamu dapat dari tahun lalu?",
    "Apa kesalahan yang justru mengajarimu banyak hal?",
    "Apa yang membuatmu merasa kuat?",
    "Apa yang kamu harap orang lain tahu tentangmu?",
    "Apa yang kamu lakukan saat merasa kecil dan ingin bangkit?",
    "Apa yang kamu sukai dari kota tempat kamu tumbuh?",
    "Apa kenangan keluargamu yang paling hangat?",
    "Apa yang ingin kamu ceritakan tentang sahabat terdekatmu?",
    "Apa cita-cita yang tidak pernah kamu ceritakan?",
    "Apa nasihat terbaik yang pernah kamu dapat?",
    "Apa yang kamu lakukan ketika merasa sendirian?",
    "Apa kebiasaan anehmu yang ingin kamu akui?",
    "Apa satu hal yang ingin kamu pelajari tentang dirimu bulan ini?",
    "Makanan apa yang ingin kamu makan atau masak bareng aku?",
    "Film atau series apa yang ingin kamu tonton bareng aku?",
    "Lagu apa yang sedang sering kamu putar belakangan ini?",
    "Buku atau cerita apa yang ingin kamu baca bersamaku?",
    "Apa minuman favoritmu saat suasana hati sedang baik?",
    "Game atau permainan apa yang ingin kamu mainkan bareng aku?",
    "Apa jajanan yang ingin kamu bagi denganku?",
    "Resep apa yang ingin kamu kuasai?",
    "Apa podcast, video, atau kanal yang kamu suka?",
    "Apa aktivitas luar ruangan yang ingin kamu coba?",
    "Warna apa yang menggambarkan perasaanmu hari ini?",
    "Apa tempat makan favoritmu yang ingin kamu kenalkan padaku?",
    "Apa hobi yang bikin kamu lupa waktu?",
    "Apa lagu yang ingin kamu nyanyikan bersamaku?",
    "Apa tradisi keluargamu yang ingin kamu bagi?",
    "Apa kegiatan akhir pekan yang ingin kita jadikan kebiasaan?",
    "Apa warna atau tempat yang membuatmu merasa tenang?",
    "Apa kata atau ungkapan favoritmu akhir-akhir ini?",
    "Apa kerajinan atau karya yang ingin kita buat bersama?",
    "Apa aroma yang mengingatkanmu pada rumah atau padaku?",
    "Apa acara yang ingin kamu hadiri bersamaku?",
    "Apa olahraga atau gerakan ringan yang ingin kita coba?",
    "Apa tanaman atau bunga yang ingin kita rawat?",
    "Apa barang yang sedang ingin kamu beli, dan kenapa?",
    "Apa kegiatan yang membuatmu merasa hidup?",
    "Apa menu sarapan yang ingin kamu nikmati bersamaku?",
    "Apa tempat nongkrong yang ingin kita jadikan langganan?",
    "Apa alat musik atau bakat yang ingin kamu pelajari?",
    "Apa barang kecil di rumahmu yang punya cerita?",
    "Apa permainan masa kecil yang ingin kamu ajarkan padaku?",
    "Apa nilai yang paling penting bagimu dalam sebuah hubungan?",
    "Apa arti kesetiaan bagimu?",
    "Bagaimana kamu ingin kita saling mendukung saat gagal?",
    "Apa yang kamu pikirkan tentang kejujuran dalam hubungan?",
    "Apa arti rumah buatmu?",
    "Apa aturan sederhana yang ingin kita pegang bersama?",
    "Apa arti bahagia buatmu?",
    "Apa arti sukses buatmu, dan bagaimana kita bisa mendukungnya?",
    "Bagaimana kamu memaknai kata maaf?",
    "Apa yang kamu butuhkan supaya merasa dipercaya?",
    "Bagaimana kamu ingin kita membagi waktu untuk diri sendiri dan bersama?",
    "Apa arti keluarga bagimu?",
    "Apa yang kamu pikirkan tentang berjuang bersama?",
    "Apa yang membuatmu memilih bertahan saat sulit?",
    "Bagaimana kamu ingin diingat oleh orang yang kamu sayangi?",
    "Apa hal yang tidak mau kamu kompromikan?",
    "Apa arti sabar bagimu?",
    "Apa yang membuatmu percaya pada kita?",
    "Bagaimana kamu ingin kita menghadapi perbedaan pendapat?",
    "Apa prinsip hidup yang ingin kamu wariskan?",
    "Apa arti waktu berkualitas menurutmu?",
    "Apa arti rasa aman dalam sebuah hubungan?",
    "Bagaimana caramu memaafkan?",
    "Apa yang kamu pikirkan tentang rezeki dan rasa cukup?",
    "Apa arti persahabatan di dalam hubungan kita?",
    "Bagaimana kamu ingin kita merayakan keberhasilan satu sama lain?",
    "Apa dukungan yang paling nyata menurutmu?",
    "Apa yang ingin kamu pelajari tentang kesabaran dari kita?",
    "Apa arti keberanian bagimu?",
    "Apa yang membuatmu merasa hubungan ini sehat?",
    "Apa satu hal yang kamu kagumi dari caraku menjalani hidup?",
    "Apa pesan yang ingin kamu titipkan untukku hari ini?",
    "Hal apa dariku yang membuatmu tersenyum tanpa sadar?",
    "Apa yang kamu harap aku tahu tentang betapa berartinya aku buatmu?",
    "Apa hal kecil dariku yang membuatmu jatuh cinta lagi?",
    "Kalau kamu menulis satu baris di buku harian kita, apa isinya?",
    "Apa yang membuatmu rindu suaraku?",
    "Apa kata-kata manis yang paling ingin kamu dengar?",
    "Apa yang kamu suka dari caraku memandangmu?",
    "Apa yang ingin kamu lakukan untuk membuatku bahagia hari ini?",
    "Apa yang membuatku istimewa di matamu?",
    "Apa yang ingin kamu bisikkan padaku malam ini?",
    "Apa hal romantis sederhana yang kamu inginkan dari kita?",
    "Apa julukan kesayangan yang paling kamu suka dariku?",
    "Apa yang bikin kamu merasa aku rumahmu?",
    "Apa yang paling kamu rindukan dari kebersamaan kita?",
    "Apa yang membuatmu merasa beruntung memilikiku?",
    "Apa yang ingin kamu peluk dariku sekarang juga?",
    "Apa yang ingin kamu lakukan jika kita bertemu hari ini?",
    "Apa cara terbaik untuk membuatmu merasa disayang?",
    "Apa yang kamu kagumi dari senyumku?",
    "Apa yang paling ingin kamu tulis dalam surat cinta untukku?",
    "Apa momen kecil yang ingin kamu ulang bersamaku?",
    "Apa yang bikin kamu salah tingkah di dekatku?",
    "Apa yang kamu rasakan saat melihat namaku di layar ponselmu?",
    "Apa yang ingin kamu katakan tentang kita pada dunia?",
    "Lagu cinta apa yang ingin kamu dedikasikan untukku?",
    "Apa yang bikin kamu merasa dicintai tanpa syarat?",
    "Apa doa kecil yang kamu panjatkan untuk kita?",
    "Apa alasan terbesarmu untuk tetap memilihku?",
    "Apa tiga kata yang menggambarkan aku menurutmu?",
    "Ceritakan satu hal yang belum pernah kamu ceritakan padaku.",
    "Tebak: makanan favoritku apa, dan kenapa menurutmu begitu?",
    "Tebak: lagu yang sedang kuputar hari ini apa?",
    "Tuliskan satu kalimat pujian untukku yang belum pernah kamu ucapkan.",
    "Apa satu hal yang ingin kamu tanyakan padaku tapi belum pernah?",
    "Sebutkan satu kebiasaanmu yang menurutmu bakal bikin aku tertawa.",
    "Apa tiga hal favoritmu yang mungkin belum kuketahui?",
    "Ceritakan mimpi aneh terakhir yang kamu ingat.",
    "Tebak: apa yang sedang kupikirkan sekarang?",
    "Apa lelucon andalanmu?",
    "Apa hal terbaik yang kamu lakukan untuk orang lain minggu ini?",
    "Sebutkan lima hal yang membuatmu bahagia dalam satu menit.",
    "Emoji apa yang paling menggambarkan harimu sekarang, dan kenapa?",
    "Tuliskan tiga hal yang ingin kamu lakukan akhir pekan ini.",
    "Apa hal baru yang kamu coba minggu ini?",
    "Apa kata baru atau ungkapan lucu yang kamu temukan belakangan ini?",
    "Kirim padaku satu kalimat penyemangat untuk besok pagi.",
    "Apa rahasia kecil yang ingin kamu bagikan hari ini?",
    "Ceritakan satu hal konyol yang pernah kamu lakukan.",
    "Tebak: apa yang bikin aku paling semangat?",
    "Apa tiga hal yang kamu sukai dari hari Minggu?",
    "Apa kegiatan yang ingin kamu ajarkan padaku?",
    "Apa yang ingin kamu tanyakan pada dirimu sendiri setahun lalu?",
    "Gambarkan hubungan kita dengan satu emoji dan satu kata.",
    "Pertanyaan apa yang ingin kamu masukkan ke daftar pertanyaan hari ini?",
    "Sebutkan satu hal yang kamu pelajari dariku.",
    "Apa kata sandi rahasia untuk kita berdua, dan artinya?",
    "Apa keputusan kecil yang kamu syukuri minggu ini?",
    "Apa hal yang ingin kamu lihat aku coba?",
    "Tulis satu kalimat tentang hari ini seperti judul film."
)
@Serializable
private data class NativeDailyMessage(val id:String,val universe_id:String,val sender_id:String,val body:String?=null,val metadata:JsonObject?=null,val created_at:String="")
private data class NativeDailyAnswer(val text:String)
private data class NativeDailyDay(val question:String,val answers:Map<String,NativeDailyAnswer>)
private object NativeDailyRepository {
    fun today()=LocalDate.now(ZoneId.of("Asia/Jakarta"))
    fun question(date:LocalDate)=nativeDailyQuestions[Math.floorMod(date.toEpochDay().toInt(),nativeDailyQuestions.size)]
    suspend fun load(space:String)=DeyandaryBackend.client.from("couple_messages").select { filter { eq("universe_id",space) } }
        .decodeList<NativeDailyMessage>().filter { it.metadata?.get("feature")?.toString()?.trim('"')=="qotd" && it.metadata?.get("type")?.toString()?.trim('"')=="answer" }
        .sortedWith(compareBy<NativeDailyMessage>{it.created_at}.thenBy{it.id})
    suspend fun send(space:String,me:String,partner:String,date:LocalDate,q:String,a:String) {
        val meta=buildJsonObject { put("feature","qotd");put("type","answer");put("date",date.toString());put("question",q);put("answer",a) }
        DeyandaryBackend.client.from("couple_messages").insert(buildJsonObject {
            put("universe_id",space);put("sender_id",me);put("recipient_id",partner);put("kind","text")
            put("body","💭 Pertanyaan hari ini: aku sudah menjawab, giliranmu!");put("metadata",meta)
        })
    }
    fun buildDays(rows:List<NativeDailyMessage>):Map<LocalDate,NativeDailyDay> {
        val out=linkedMapOf<LocalDate,NativeDailyDay>()
        rows.forEach { row ->
            val meta=row.metadata ?: return@forEach
            val date=runCatching { LocalDate.parse(meta["date"]?.toString()?.trim('"')) }.getOrNull() ?: return@forEach
            val answer=meta["answer"]?.toString()?.trim('"')?.trim().orEmpty()
            if(answer.isBlank()||answer.length>500)return@forEach
            val old=out[date];val answers=old?.answers?.toMutableMap()?:linkedMapOf()
            if(row.sender_id !in answers)answers[row.sender_id]=NativeDailyAnswer(answer)
            val q=old?.question?.takeIf{it.isNotBlank()}?:meta["question"]?.toString()?.trim('"')?.takeIf{it.isNotBlank()}?:question(date)
            out[date]=NativeDailyDay(q,answers)
        }
        return out
    }
}
@Composable
internal fun NativeDailyQuestionScreen(onBack:()->Unit) {
    val scope=rememberCoroutineScope()
    var space by remember { mutableStateOf<String?>(null) };var me by remember { mutableStateOf<String?>(null) };var partner by remember { mutableStateOf<String?>(null) }
    var days by remember { mutableStateOf<Map<LocalDate,NativeDailyDay>>(emptyMap()) };var draft by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) };var sending by remember { mutableStateOf(false) };var error by remember { mutableStateOf<String?>(null) }
    val today=NativeDailyRepository.today()
    suspend fun refresh() {
        try {
            val uid=(DeyandaryBackend.client.auth.sessionStatus.value as? io.github.jan.supabase.auth.status.SessionStatus.Authenticated)?.session?.user?.id ?: error("Sesi akun tidak ditemukan.")
            val shared=NativeUniverseRepository.getMyUniverse() ?: error("Hubungkan akun ke Universe terlebih dahulu.")
            me=uid;space=shared.first.id;partner=shared.second.firstOrNull{it.user_id!=uid}?.user_id
            if(partner==null){days=emptyMap();error="Akun pasangan belum bergabung ke Universe."}
            else { days=NativeDailyRepository.buildDays(NativeDailyRepository.load(shared.first.id));error=null }
        } catch(e:Exception){error=e.message?:"Pertanyaan harian belum dapat dimuat."}
        finally{loading=false}
    }
    LaunchedEffect(Unit){refresh();while(true){delay(8000);if(!sending)refresh()}}
    val mine=days[today]?.answers?.get(me);val theirs=days[today]?.answers?.get(partner)
    val question=days[today]?.question?:NativeDailyRepository.question(today)
    var streak=0
    var cursor=if(mine!=null&&theirs!=null)today else today.minusDays(1)
    while(days[cursor]?.answers?.containsKey(me)==true&&days[cursor]?.answers?.containsKey(partner)==true){streak++;cursor=cursor.minusDays(1)}
    Column(Modifier.fillMaxSize().background(Ink).verticalScroll(rememberScrollState()).padding(20.dp),verticalArrangement=Arrangement.spacedBy(13.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically){IconButton(onClick=onBack){Icon(Icons.Rounded.ArrowBack,"Kembali",tint=Violet)};Column{Text("A DAILY MOMENT FOR TWO",color=Muted,fontSize=9.sp);Text("Daily Question",color=Color.White,fontSize=22.sp,fontWeight=FontWeight.Bold)}}
        Card(Modifier.fillMaxWidth(),shape=RoundedCornerShape(22.dp),colors=CardDefaults.cardColors(containerColor=Panel2)){
            Column(Modifier.padding(18.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
                Text(today.format(DateTimeFormatter.ofPattern("EEEE, d MMMM",Locale("id","ID"))),color=Muted,fontSize=10.sp)
                Text("💭 PERTANYAAN HARI INI",color=Violet,fontSize=10.sp,fontWeight=FontWeight.Bold)
                Text(question,color=Color.White,fontSize=20.sp,lineHeight=28.sp,fontWeight=FontWeight.SemiBold)
                if(streak>0)Text("🔥 "+streak+" hari berturut-turut menjawab bersama",color=Aqua,fontSize=11.sp)
            }
        }
        if(loading)LinearProgressIndicator(Modifier.fillMaxWidth(),color=Violet)
        else if(error!=null){Text(error!!,color=Rose,fontSize=12.sp);TextButton(onClick={scope.launch{loading=true;refresh()}}){Text("Coba lagi",color=Violet)}}
        else if(mine!=null){
            DailyAnswerCard("Jawabanmu",mine.text,true)
            if(theirs!=null)DailyAnswerCard("Pasanganmu",theirs.text,false) else Text("⏳ Pasanganmu belum menjawab. Jawabannya terbuka setelah dia mengirim.",color=Muted,fontSize=12.sp)
        } else {
            if(theirs!=null)Text("🔒 Pasanganmu sudah menjawab. Tulis jawabanmu dulu untuk membuka jawabannya.",color=Rose,fontSize=12.sp)
            OutlinedTextField(value=draft,onValueChange={if(it.length<=500)draft=it},modifier=Modifier.fillMaxWidth(),minLines=4,maxLines=7,enabled=!sending,placeholder={Text("Tulis jawabanmu dengan jujur…")},shape=RoundedCornerShape(16.dp),colors=OutlinedTextFieldDefaults.colors(focusedBorderColor=Violet,unfocusedBorderColor=Line,focusedTextColor=Color.White,unfocusedTextColor=Color.White))
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){
                Text(draft.length.toString()+"/500",color=Muted,fontSize=10.sp)
                Button(enabled=draft.trim().isNotEmpty()&&!sending&&space!=null&&me!=null&&partner!=null,onClick={
                    val answer=draft.trim();val s=space!!;val u=me!!;val p=partner!!
                    scope.launch{sending=true;try{NativeDailyRepository.send(s,u,p,today,question,answer);draft="";refresh()}catch(e:Exception){error=e.message?:"Jawaban belum terkirim. Coba lagi."}finally{sending=false}}
                },colors=ButtonDefaults.buttonColors(containerColor=Violet,contentColor=Ink)){Text(if(sending)"Mengirim…" else "Kirim jawaban")}
            }
        }
        val history=days.keys.filter{it<today}.sortedDescending()
        if(history.isNotEmpty()){
            Text("HARI-HARI SEBELUMNYA",color=Violet,fontSize=10.sp,fontWeight=FontWeight.Bold)
            history.forEach{date->val day=days[date]?:return@forEach
                Card(Modifier.fillMaxWidth(),shape=RoundedCornerShape(17.dp),colors=CardDefaults.cardColors(containerColor=Panel)){
                    Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(7.dp)){
                        Text(date.format(DateTimeFormatter.ofPattern("d MMMM yyyy",Locale("id","ID"))),color=Muted,fontSize=10.sp)
                        Text(day.question,color=Color.White,fontSize=13.sp,fontWeight=FontWeight.SemiBold)
                        day.answers[me]?.let{DailyAnswerCard("Kamu",it.text,true)}
                        day.answers[partner]?.let{if(day.answers.containsKey(me))DailyAnswerCard("Pasanganmu",it.text,false) else Text("🔒 Jawaban terkunci sampai kamu menjawab hari itu.",color=Muted,fontSize=11.sp)}
                    }
                }
            }
        }
    }
}
@Composable
private fun DailyAnswerCard(label:String,answer:String,mine:Boolean){
    Card(Modifier.fillMaxWidth(),shape=RoundedCornerShape(14.dp),colors=CardDefaults.cardColors(containerColor=if(mine)Color(0xFF25243C) else Panel)){
        Column(Modifier.padding(13.dp),verticalArrangement=Arrangement.spacedBy(5.dp)){Text(label,color=if(mine)Violet else Aqua,fontSize=10.sp,fontWeight=FontWeight.Bold);Text(answer,color=Color.White,fontSize=12.sp,lineHeight=18.sp)}
    }
}
