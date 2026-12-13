package com.pasteltavla.oyun

import java.util.concurrent.Executors
import kotlin.random.Random

/**
 * Online tavla eşitlemesi. Ağ işleri yan iş parçacığında, oyun durumu değişiklikleri
 * 'post' ile ana iş parçacığında yapılır.
 *
 * Oda alanları: beyaz ("a"/"b"), oyun (numara), acilis ("53" beyaz zarı + siyah zarı),
 * hamleler (turlar boşlukla ayrılmış), zar (sıradaki oyuncunun attığı zar),
 * sonuc ("kazanan:puan:neden"), rovans_a / rovans_b.
 */
class OnlineTavla(
    val online: Online,
    private val game: TavlaGame,
    private val post: (Runnable) -> Unit,
    private val listener: Listener,
    /** Ekran animasyon oynatıyorsa true: yeni rakip turları bekletilir. */
    private val isBusy: () -> Boolean = { false }
) {
    interface Listener {
        fun onWaiting(code: String?)
        fun onStart(newMatch: Boolean)
        /** Rakibin turu uygulandı; before: turdan önceki tahta (animasyon için). */
        fun onRemoteTurn(turn: Turn, before: TState)
        fun onSync()
        fun onOpponentDice(d1: Int, d2: Int)
        fun onResult()
        fun onRematch(me: Boolean, them: Boolean)
        fun onConnection(ok: Boolean, opponentSilentMs: Long)
        fun onFail(message: String)
        fun onRoomGone()
    }

    companion object {
        const val OPPONENT_LOST_MS = 90_000L

        fun randomOpening(): String {
            var a: Int
            var b: Int
            do { a = 1 + Random.nextInt(6); b = 1 + Random.nextInt(6) } while (a == b)
            return "$a$b"
        }
    }

    @Volatile var running = false
        private set
    var started = false
        private set
    private var gameNo = 0L
    private val writer = Executors.newSingleThreadExecutor()
    private var lastBeat = 0L
    private var lastDice = ""

    val code: String? get() = online.code

    private fun newRoomFields() = mapOf(
        "beyaz" to if (Random.nextBoolean()) "a" else "b",
        "oyun" to 1L,
        "acilis" to randomOpening()
    )

    fun startManual() { running = true }

    fun host() = launch {
        val c = online.createRoom(newRoomFields())
        post(Runnable { listener.onWaiting(c) })
        true
    }

    fun join(c: String) = launch {
        when (online.joinRoom(c)) {
            Online.JoinResult.OK -> true
            Online.JoinResult.NOT_FOUND -> { post(Runnable { listener.onFail("Bu kodla açık oda bulunamadı") }); false }
            Online.JoinResult.FULL -> { post(Runnable { listener.onFail("Bu oda dolu") }); false }
        }
    }

    fun resume(c: String) = join(c)

    fun random() = launch {
        post(Runnable { listener.onWaiting(null) })
        online.findRandom(newRoomFields()) != null
    }

    private fun launch(setup: () -> Boolean) {
        running = true
        Thread {
            val ok = try {
                setup()
            } catch (e: Exception) {
                post(Runnable { listener.onFail("Sunucuya bağlanılamadı. İnternet bağlantını kontrol et.") })
                false
            }
            if (!ok) {
                running = false
                return@Thread
            }
            while (running) {
                pollOnce()
                try { Thread.sleep(1000) } catch (_: InterruptedException) {}
            }
        }.start()
    }

    fun pollOnce() {
        try {
            val room = online.read()
            val now = online.db.now()
            if (room != null && room.str("b") != null && now - lastBeat > 4000) {
                lastBeat = now
                online.heartbeat()
            }
            post(Runnable { handle(room) })
        } catch (e: Exception) {
            post(Runnable { listener.onConnection(false, 0) })
        }
    }

    /** Oda durumunu işler (ana iş parçacığı). busy: ekran animasyon oynatıyorsa yeni turlar bekletilir. */
    fun handle(room: Map<String, Any?>?, busy: Boolean = isBusy()) {
        if (!running) return
        if (room == null) {
            if (started) listener.onRoomGone()
            return
        }
        if (room.str("b") == null) return

        val no = room.long("oyun")
        val myColor = if (room.str("beyaz") == online.me) 1 else -1
        if (!started || no != gameNo) {
            val newMatch = !started
            gameNo = no
            started = true
            lastDice = ""
            val op = room.str("acilis") ?: "31"
            game.start(Mode.ONLINE, Level.MEDIUM, myColor, op[0] - '0', op[1] - '0', keepScore = !newMatch)
            val list = turnList(room)
            if (list.isNotEmpty()) game.rebuild(list)
            listener.onStart(newMatch)
        }
        if (busy) return

        // Turları eşitle
        val remote = turnList(room)
        val local = game.turns.map { it.encode() }
        val remoteEnc = remote.map { it.encode() }
        if (remoteEnc.size > local.size && remoteEnc.subList(0, local.size) == local) {
            // Yalnızca bir yeni turu uygula; kalanı sonraki yoklamada (animasyonlar sırayla oynasın)
            val t = remote[local.size]
            val before = game.state.copy()
            if (game.applyTurn(t)) listener.onRemoteTurn(t, before)
            else { game.rebuild(remote); listener.onSync() }
        } else if (local.size > remoteEnc.size && local.subList(0, remoteEnc.size) == remoteEnc) {
            sendTurns()
        } else if (remoteEnc != local) {
            game.rebuild(remote)
            listener.onSync()
        }

        // Rakibin attığı zar (canlı gösterim)
        val dice = room.str("zar").orEmpty()
        if (!game.isOver && game.turn != myColor && game.phase == Phase.ROLL && dice.length == 2 && dice != lastDice) {
            lastDice = dice
            listener.onOpponentDice(dice[0] - '0', dice[1] - '0')
        }

        // Sonuç
        val res = room.str("sonuc").orEmpty()
        if (res.isNotEmpty() && !game.isOver) {
            val parts = res.split(":")
            game.forceResult(parts[0].toInt(), parts.getOrNull(1)?.toInt() ?: 1, parts.getOrNull(2) ?: "bitti")
            listener.onResult()
        } else if (res.isEmpty() && game.isOver) {
            write(mapOf("sonuc" to game.resultCode()))
        }

        // Rakip ayrıldı / bağlantısı uzun süredir yok
        val silence = online.opponentSilence(room)
        if (!game.isOver && (room.bool("cik_${online.them}") || silence > OPPONENT_LOST_MS)) {
            game.opponentLeft(-myColor)
            write(mapOf("sonuc" to game.resultCode()))
            listener.onResult()
        }
        listener.onConnection(true, silence)

        // Rövanş
        val meR = room.bool("rovans_${online.me}")
        val themR = room.bool("rovans_${online.them}")
        if (game.isOver) listener.onRematch(meR, themR)
        if (meR && themR && online.isHost) {
            write(
                mapOf(
                    "hamleler" to "", "zar" to "", "sonuc" to "",
                    "rovans_a" to false, "rovans_b" to false,
                    "oyun" to no + 1, "acilis" to randomOpening()
                )
            )
        }
    }

    private fun turnList(room: Map<String, Any?>): List<Turn> =
        room.str("hamleler").orEmpty().split(" ").filter { it.isNotBlank() }.mapNotNull { Turn.decode(it) }

    private fun write(values: Map<String, Any?>) {
        if (!running) return
        writer.execute {
            try { online.write(values) } catch (_: Exception) {}
        }
    }

    fun sendRoll(d1: Int, d2: Int) = write(mapOf("zar" to "$d1$d2"))

    fun sendTurns() {
        val v = HashMap<String, Any?>()
        v["hamleler"] = game.turns.joinToString(" ") { it.encode() }
        v["zar"] = ""
        if (game.isOver) v["sonuc"] = game.resultCode()
        write(v)
    }

    fun resign() {
        if (game.isOver) return
        game.resign(game.myColor)
        write(mapOf("sonuc" to game.resultCode()))
    }

    fun rematch() = write(mapOf("rovans_${online.me}" to true))

    fun leave() {
        val wasRunning = running
        running = false
        online.cancelled = true
        if (!wasRunning) return
        writer.execute {
            try { online.leave() } catch (_: Exception) {}
        }
        writer.shutdown()
    }
}
