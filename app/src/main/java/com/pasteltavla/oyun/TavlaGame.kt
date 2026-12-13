package com.pasteltavla.oyun

import android.content.SharedPreferences
import kotlin.random.Random

enum class Mode { AI, LOCAL, ONLINE }
enum class Phase { ROLL, MOVE, OVER }

/** Bir tavla oyununun durumu: tahta, sıra, zarlar, tur geçmişi ve maç skoru. */
class TavlaGame {
    var mode = Mode.LOCAL
        private set
    var level = Level.MEDIUM
        private set
    /** Oyuncunun rengi (1 beyaz, -1 siyah). İki kişilik modda 1. */
    var myColor = 1
        private set
    var state = TState.start()
        private set
    /** Sıradaki renk */
    var turn = 1
        private set
    var phase = Phase.ROLL
        private set
    var d1 = 0
        private set
    var d2 = 0
        private set
    val remaining = ArrayList<Int>()
    val steps = ArrayList<Step>()
    private val undoStates = ArrayList<TState>()
    val turns = ArrayList<Turn>()
    var openW = 0
        private set
    var openB = 0
        private set
    var winner = 0
        private set
    var points = 0
        private set
    var reason = ""
        private set
    var scoreW = 0
    var scoreB = 0
    var active = false
        private set

    val isOver: Boolean get() = phase == Phase.OVER
    val dice: List<Int> get() = Rules.diceList(d1, d2)

    fun start(mode: Mode, level: Level, myColor: Int, openW: Int, openB: Int, keepScore: Boolean = false) {
        this.mode = mode
        this.level = level
        this.myColor = myColor
        if (!keepScore) { scoreW = 0; scoreB = 0 }
        resetBoard(openW, openB)
        active = true
    }

    private fun resetBoard(openW: Int, openB: Int) {
        this.openW = openW
        this.openB = openB
        state = TState.start()
        turns.clear()
        steps.clear()
        undoStates.clear()
        remaining.clear()
        winner = 0
        points = 0
        reason = ""
        // Açılış: büyük zarı atan başlar ve iki zarı birlikte oynar
        turn = if (openW > openB) 1 else -1
        setDice(openW, openB)
    }

    fun clear() { active = false }

    /** Bu cihazda sırası gelen oyuncu dokunarak oynayabilir mi? */
    val myTurn: Boolean
        get() = active && !isOver && (mode == Mode.LOCAL || turn == myColor)

    val aiTurn: Boolean get() = active && !isOver && mode == Mode.AI && turn != myColor

    private fun setDice(a: Int, b: Int) {
        d1 = a
        d2 = b
        remaining.clear()
        remaining.addAll(Rules.diceList(a, b))
        steps.clear()
        undoStates.clear()
        phase = Phase.MOVE
    }

    fun roll(rnd: Random = Random.Default): Pair<Int, Int> {
        val a = 1 + rnd.nextInt(6)
        val b = 1 + rnd.nextInt(6)
        setRolled(a, b)
        return Pair(a, b)
    }

    fun setRolled(a: Int, b: Int) {
        if (phase != Phase.ROLL) return
        setDice(a, b)
    }

    fun legal(): List<Step> =
        if (phase != Phase.MOVE) emptyList() else Rules.legalNow(state, turn, remaining, dice)

    val noMoves: Boolean get() = phase == Phase.MOVE && legal().isEmpty() && steps.isEmpty()
    val canFinish: Boolean get() = phase == Phase.MOVE && legal().isEmpty()

    /** Adımı oynar (yasal olmalı). Oyun biterse true döner. */
    fun play(s: Step): Boolean {
        undoStates.add(state.copy())
        state.apply(turn, s)
        steps.add(s)
        remaining.remove(s.die)
        if (state.winner != 0) {
            turns.add(Turn(d1, d2, ArrayList(steps)))
            finishGame(state.winner, "bitti")
            return true
        }
        return false
    }

    fun undoStep(): Boolean {
        if (steps.isEmpty() || phase != Phase.MOVE) return false
        val s = steps.removeAt(steps.size - 1)
        state = undoStates.removeAt(undoStates.size - 1)
        remaining.add(s.die)
        return true
    }

    /** Turu bitirir ve sırayı rakibe verir. */
    fun finishTurn(): Turn? {
        if (phase != Phase.MOVE || !canFinish) return null
        val t = Turn(d1, d2, ArrayList(steps))
        turns.add(t)
        turn = -turn
        phase = Phase.ROLL
        steps.clear()
        undoStates.clear()
        remaining.clear()
        return t
    }

    private fun finishGame(w: Int, why: String) {
        winner = w
        val loser = -w
        points = if (state.off(loser) == 0) 2 else 1 // mars
        reason = why
        if (w == 1) scoreW += points else scoreB += points
        phase = Phase.OVER
        steps.clear()
        undoStates.clear()
        remaining.clear()
    }

    fun resign(color: Int) {
        if (isOver) return
        finishGame(-color, "pes")
    }

    fun opponentLeft(color: Int) {
        if (isOver) return
        finishGame(-color, "cikti")
    }

    /** Sonucu dışarıdan uygular (online). */
    fun forceResult(w: Int, pts: Int, why: String) {
        if (isOver) return
        winner = w
        points = pts
        reason = why
        if (w == 1) scoreW += pts else scoreB += pts
        phase = Phase.OVER
    }

    fun resultCode(): String = "$winner:$points:$reason"

    /**
     * Tamamlanan bir turu uygular (bilgisayar, online rakip ya da kayıttan yükleme).
     * Adımlar yasal değilse false.
     */
    fun applyTurn(t: Turn): Boolean {
        if (isOver) return false
        if (phase == Phase.ROLL) setDice(t.d1, t.d2)
        else if (d1 != t.d1 || d2 != t.d2) {
            if (steps.isNotEmpty()) return false
            setDice(t.d1, t.d2)
        }
        for (s in t.steps) {
            val m = Rules.match(legal(), s.from, s.to) ?: return false
            if (play(m)) return true
        }
        return finishTurn() != null
    }

    /** Tur listesini baştan uygular. */
    fun rebuild(list: List<Turn>): Boolean {
        val sw = scoreW
        val sb = scoreB
        resetBoard(openW, openB)
        scoreW = sw
        scoreB = sb
        for (t in list) if (!applyTurn(t)) return false
        // Biten oyun skoru tekrar eklemesin
        if (isOver) { scoreW = sw; scoreB = sb; if (winner == 1) scoreW += points else scoreB += points }
        return true
    }

    // ---------------- Kayıt (online oyunlar kaydedilmez) ----------------

    fun save(p: SharedPreferences) {
        p.edit()
            .putBoolean("t_active", active && mode != Mode.ONLINE)
            .putString("t_mode", mode.name)
            .putString("t_level", level.name)
            .putInt("t_color", myColor)
            .putString("t_open", "$openW$openB")
            .putString("t_turns", turns.joinToString(" ") { it.encode() })
            .putString("t_cur", if (phase == Phase.MOVE) Turn(d1, d2, steps).encode() else "")
            .putString("t_end", if (isOver) resultCode() else "")
            .putInt("t_sw", scoreW)
            .putInt("t_sb", scoreB)
            .apply()
    }

    fun load(p: SharedPreferences): Boolean {
        if (!p.getBoolean("t_active", false)) return false
        return try {
            mode = Mode.valueOf(p.getString("t_mode", "LOCAL")!!)
            level = Level.valueOf(p.getString("t_level", "MEDIUM")!!)
            myColor = p.getInt("t_color", 1)
            val o = p.getString("t_open", "31")!!
            openW = o[0] - '0'
            openB = o[1] - '0'
            val list = p.getString("t_turns", "")!!.split(" ").filter { it.isNotBlank() }.mapNotNull { Turn.decode(it) }
            scoreW = p.getInt("t_sw", 0)
            scoreB = p.getInt("t_sb", 0)
            val end = p.getString("t_end", "")!!
            val sw = scoreW
            val sb = scoreB
            if (!rebuild(list)) return false
            scoreW = sw
            scoreB = sb
            if (end.isNotEmpty() && !isOver) {
                val (w, pts, why) = end.split(":")
                winner = w.toInt(); points = pts.toInt(); reason = why; phase = Phase.OVER
            }
            val cur = Turn.decode(p.getString("t_cur", "")!!)
            if (cur != null && !isOver) {
                if (phase == Phase.ROLL) setDice(cur.d1, cur.d2)
                for (s in cur.steps) {
                    val m = Rules.match(legal(), s.from, s.to) ?: break
                    play(m)
                }
            }
            active = true
            true
        } catch (e: Exception) {
            false
        }
    }
}
