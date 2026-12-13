package com.pasteltavla.oyun

import kotlin.math.abs
import kotlin.random.Random

/**
 * Tavla kuralları.
 * Haneler 1..24. pts[i] > 0 beyaz pul sayısı, < 0 siyah pul sayısı.
 * Beyaz 24'ten 1'e doğru oynar (evi 1-6), siyah 1'den 24'e (evi 19-24).
 * Adımlarda 25 = beyazın barı, 0 = siyahın barı; toplanan pul beyaz için 0'a, siyah için 25'e gider.
 */
class Step(val from: Int, val to: Int, val die: Int, val hit: Boolean = false) {
    override fun toString() = "$from-$to"
    override fun equals(other: Any?) = other is Step && other.from == from && other.to == to && other.die == die
    override fun hashCode() = from * 1000 + to * 10 + die
}

class TState {
    val pts = IntArray(26)
    var barW = 0
    var barB = 0
    var offW = 0
    var offB = 0

    companion object {
        fun start(): TState = TState().apply {
            pts[24] = 2; pts[13] = 5; pts[8] = 3; pts[6] = 5
            pts[1] = -2; pts[12] = -5; pts[17] = -3; pts[19] = -5
        }
    }

    fun copy(): TState {
        val s = TState()
        System.arraycopy(pts, 0, s.pts, 0, 26)
        s.barW = barW; s.barB = barB; s.offW = offW; s.offB = offB
        return s
    }

    fun key(): String = pts.joinToString(",") + "|$barW|$barB|$offW|$offB"

    /** Rengi tersine çevrilmiş ve aynalanmış tahta: siyahın hamlelerini beyaz gibi hesaplamak için. */
    fun mirror(): TState {
        val s = TState()
        for (i in 1..24) s.pts[i] = -pts[25 - i]
        s.barW = barB; s.barB = barW; s.offW = offB; s.offB = offW
        return s
    }

    fun pip(color: Int): Int {
        var p = 0
        if (color == 1) {
            for (i in 1..24) if (pts[i] > 0) p += pts[i] * i
            p += barW * 25
        } else {
            for (i in 1..24) if (pts[i] < 0) p += -pts[i] * (25 - i)
            p += barB * 25
        }
        return p
    }

    fun off(color: Int) = if (color == 1) offW else offB
    fun bar(color: Int) = if (color == 1) barW else barB

    /** Beyaz için tek adım hamleleri (zar d). */
    fun whiteSteps(d: Int): List<Step> {
        val res = ArrayList<Step>(15)
        if (barW > 0) {
            val t = 25 - d
            if (pts[t] >= -1) res.add(Step(25, t, d, pts[t] == -1))
            return res
        }
        var allHome = true
        for (i in 7..24) if (pts[i] > 0) { allHome = false; break }
        var highest = 0
        for (i in 6 downTo 1) if (pts[i] > 0) { highest = i; break }
        for (p in 1..24) {
            if (pts[p] <= 0) continue
            val t = p - d
            if (t >= 1) {
                if (pts[t] >= -1) res.add(Step(p, t, d, pts[t] == -1))
            } else if (allHome) {
                if (t == 0 || p == highest) res.add(Step(p, 0, d))
            }
        }
        return res
    }

    /** Beyaz adımını uygular. */
    fun applyWhite(s: Step) {
        if (s.from == 25) barW-- else pts[s.from]--
        if (s.to == 0) offW++
        else {
            if (pts[s.to] == -1) { pts[s.to] = 0; barB++ }
            pts[s.to]++
        }
    }

    /** color tarafı için tek adım hamleleri. */
    fun steps(color: Int, d: Int): List<Step> =
        if (color == 1) whiteSteps(d)
        else mirror().whiteSteps(d).map { Step(25 - it.from, 25 - it.to, it.die, it.hit) }

    fun apply(color: Int, s: Step) {
        if (color == 1) { applyWhite(s); return }
        // Siyah: 0 = bar, 25 = toplama
        if (s.from == 0) barB-- else pts[s.from]++
        if (s.to == 25) offB++
        else {
            if (pts[s.to] == 1) { pts[s.to] = 0; barW++ }
            pts[s.to]--
        }
    }

    fun after(color: Int, s: Step): TState = copy().also { it.apply(color, s) }

    /** Kalan zarlarla en fazla kaç adım oynanabilir. */
    fun maxPlayable(color: Int, dice: List<Int>): Int {
        if (dice.isEmpty()) return 0
        var best = 0
        for (d in dice.distinct()) {
            val rest = dice.toMutableList().also { it.remove(d) }
            for (s in steps(color, d)) {
                val v = 1 + after(color, s).maxPlayable(color, rest)
                if (v > best) best = v
                if (best == dice.size) return best
            }
        }
        return best
    }

    val winner: Int get() = if (offW == 15) 1 else if (offB == 15) -1 else 0
}

/** Bir oyuncunun bir turu: atılan zarlar ve oynanan adımlar. */
class Turn(val d1: Int, val d2: Int, val steps: List<Step>) {
    fun encode() = "$d1$d2:" + steps.joinToString(",") { "${it.from}-${it.to}" }

    companion object {
        fun decode(s: String): Turn? = try {
            val (d, st) = s.split(":")
            val steps = if (st.isEmpty()) emptyList() else st.split(",").map {
                val (f, t) = it.split("-")
                Step(f.toInt(), t.toInt(), 0)
            }
            Turn(d[0] - '0', d[1] - '0', steps)
        } catch (e: Exception) { null }
    }
}

/** Tur içinde oynanabilecek adımları kurallara göre hesaplar. */
object Rules {
    fun diceList(d1: Int, d2: Int) = if (d1 == d2) listOf(d1, d1, d1, d1) else listOf(d1, d2)

    /**
     * Şu an oynanabilecek adımlar.
     * Kural: mümkün olan en çok zarı kullanmak zorunlu; tek zar oynanabiliyorsa büyüğü oynanmalı.
     */
    fun legalNow(st: TState, color: Int, remaining: List<Int>, original: List<Int>): List<Step> {
        if (remaining.isEmpty()) return emptyList()
        val need = st.maxPlayable(color, remaining)
        if (need == 0) return emptyList()
        val res = ArrayList<Step>()
        for (d in remaining.distinct()) {
            val rest = remaining.toMutableList().also { it.remove(d) }
            for (s in st.steps(color, d)) {
                if (1 + st.after(color, s).maxPlayable(color, rest) == need) res.add(s)
            }
        }
        // Yalnız bir zar oynanabiliyorsa ve iki farklı zar varsa büyük olan zorunlu
        if (need == 1 && remaining.size == 2 && remaining[0] != remaining[1] && original.size == 2) {
            val big = maxOf(remaining[0], remaining[1])
            if (res.any { it.die == big }) return res.filter { it.die == big }
        }
        return res
    }

    /**
     * Bir adımın zarını bulur: kullanıcının seçtiği (from,to) çiftine uyan yasal adım.
     * Toplamada büyük zarla da toplanabildiği için birden çok zar uyabilir; küçük zar tercih edilir.
     */
    fun match(legal: List<Step>, from: Int, to: Int): Step? =
        legal.filter { it.from == from && it.to == to }.minByOrNull { it.die }

    /** Tüm olası tam turlar (sonuç konumuna göre tekilleştirilmiş). */
    fun allTurns(st: TState, color: Int, d1: Int, d2: Int): List<Pair<List<Step>, TState>> {
        val dice = diceList(d1, d2)
        class Node(val s: TState, val rem: List<Int>, val steps: List<Step>)
        var level = listOf(Node(st, dice, emptyList()))
        val finals = LinkedHashMap<String, Pair<List<Step>, TState>>()
        while (level.isNotEmpty()) {
            val next = LinkedHashMap<String, Node>()
            for (n in level) {
                val legal = legalNow(n.s, color, n.rem, dice)
                if (legal.isEmpty()) {
                    finals.putIfAbsent(n.s.key(), Pair(n.steps, n.s))
                    continue
                }
                for (step in legal) {
                    val ns = n.s.after(color, step)
                    val rem = n.rem.toMutableList().also { it.remove(step.die) }
                    val k = ns.key() + "#" + rem.sorted().joinToString("")
                    if (k !in next) next[k] = Node(ns, rem, n.steps + step)
                }
            }
            level = next.values.toList()
        }
        return finals.values.toList()
    }
}

/** Bilgisayar rakip seviyeleri. */
enum class Level(val label: String, val stars: Int) {
    EASY("Kolay", 1),
    MEDIUM("Orta", 2),
    HARD("Zor", 3);
}

/** Tavla yapay zekâsı: konum değerlendirmesi ve (Zor'da) rakibin zarlarına karşı bir adım ileri bakış. */
class TavlaAI(private val rnd: Random = Random.Default) {

    /**
     * Beyaz açısından konum puanı. whiteToMove: sıra beyazda mı
     * (açık pul riski yalnızca sırası gelmeyen taraf için hesaplanır).
     */
    fun evalWhite(s: TState, whiteToMove: Boolean): Double {
        if (s.offW == 15) return 10000.0
        if (s.offB == 15) return -10000.0
        val pipW = s.pip(1)
        val pipB = s.pip(-1)
        var score = (pipB - pipW) * 1.0

        // Temas var mı? (beyazın en geri pulu siyahın en geri pulunun önünde mi)
        var backW = if (s.barW > 0) 25 else 0
        if (backW == 0) for (i in 24 downTo 1) if (s.pts[i] > 0) { backW = i; break }
        var backB = if (s.barB > 0) 0 else 25
        if (backB == 25) for (i in 1..24) if (s.pts[i] < 0) { backB = i; break }
        val contact = backW > backB

        score += s.offW * 6.0 - s.offB * 6.0
        if (!contact) return score + (s.offW - s.offB) * 2.0

        // Kapılar (2+ pul): ev ve önündeki kapılar değerli
        var prime = 0
        var bestPrime = 0
        for (i in 1..24) {
            if (s.pts[i] >= 2) {
                score += when (i) {
                    in 1..6 -> 4.0 + (7 - i) * 0.3
                    in 7..9 -> 3.5
                    else -> 1.0
                }
                prime++
                if (prime > bestPrime) bestPrime = prime
            } else prime = 0
        }
        score += bestPrime * bestPrime * 0.8
        // Rakibin kapıları
        prime = 0
        var bestPrimeB = 0
        for (i in 24 downTo 1) {
            if (s.pts[i] <= -2) {
                score -= when (i) {
                    in 19..24 -> 4.0 + (i - 18) * 0.3
                    in 16..18 -> 3.5
                    else -> 1.0
                }
                prime++
                if (prime > bestPrimeB) bestPrimeB = prime
            } else prime = 0
        }
        score -= bestPrimeB * bestPrimeB * 0.8

        // Açık pullar (tek pul) ve vurulma riski
        for (i in 1..24) {
            if (s.pts[i] == 1 && !whiteToMove) {
                val shots = shotsAgainstWhite(s, i)
                if (shots > 0) score -= shots / 36.0 * (25 - i) * 1.1 + 1.5
            } else if (s.pts[i] == -1 && whiteToMove) {
                val shots = shotsAgainstBlack(s, i)
                if (shots > 0) score += shots / 36.0 * i * 1.1 + 1.5
            }
        }
        // Barda bekleyen pullar ve kapalı ev
        var homeClosedW = 0
        for (i in 1..6) if (s.pts[i] >= 2) homeClosedW++
        var homeClosedB = 0
        for (i in 19..24) if (s.pts[i] <= -2) homeClosedB++
        score += s.barB * (4.0 + homeClosedW * 2.5)
        score -= s.barW * (4.0 + homeClosedB * 2.5)
        return score
    }

    /** Siyahın, beyazın i hanesindeki tek pulunu kaç zar kombinasyonuyla (36 üzerinden) vurabileceği (yaklaşık). */
    private fun shotsAgainstWhite(s: TState, i: Int): Int {
        var count = 0
        for (a in 1..6) for (b in 1..6) {
            if (canHit(s, i, a, b, black = true)) count++
        }
        return count
    }

    private fun shotsAgainstBlack(s: TState, i: Int): Int {
        var count = 0
        for (a in 1..6) for (b in 1..6) {
            if (canHit(s, i, a, b, black = false)) count++
        }
        return count
    }

    /** Basit vuruş kontrolü: tek zar ya da iki zarın toplamı (ara hane kapalı değilse). */
    private fun canHit(s: TState, target: Int, a: Int, b: Int, black: Boolean): Boolean {
        val dists = if (a == b) listOf(a, a * 2, a * 3, a * 4) else listOf(a, b, a + b)
        for (d in dists) {
            val from = if (black) target - d else target + d
            val fromOk = if (black) {
                if (from == 0) s.barB > 0 else from in 1..24 && s.pts[from] < 0
            } else {
                if (from == 25) s.barW > 0 else from in 1..24 && s.pts[from] > 0
            }
            if (!fromOk) continue
            if (d == a || d == b) return true
            // Toplam: ara durak kapalı olmamalı
            val mid = if (black) from + a else from - a
            val mid2 = if (black) from + b else from - b
            val blocked = { m: Int -> if (black) s.pts.getOrElse(m) { 0 } >= 2 else s.pts.getOrElse(m) { 0 } <= -2 }
            if (a == b) {
                var ok = true
                var m = from
                repeat(d / a - 1) { m = if (black) m + a else m - a; if (blocked(m)) ok = false }
                if (ok) return true
            } else if (!blocked(mid) || !blocked(mid2)) return true
        }
        return false
    }

    /** color açısından puan; toMove: sıradaki renk. */
    fun eval(s: TState, color: Int, toMove: Int): Double =
        if (color == 1) evalWhite(s, toMove == 1) else evalWhite(s.mirror(), toMove == -1)

    /** Tur seçimi. Hamle yoksa boş liste. */
    fun choose(st: TState, color: Int, d1: Int, d2: Int, level: Level): List<Step> {
        val all = Rules.allTurns(st, color, d1, d2)
        if (all.isEmpty()) return emptyList()
        if (all.size == 1) return all[0].first
        val scored = all.map { Pair(it, eval(it.second, color, -color)) }.sortedByDescending { it.second }
        return when (level) {
            Level.EASY -> {
                // Çoğunlukla rastgele, bazen iyi hamle
                if (rnd.nextInt(3) == 0) scored[0].first.first else scored[rnd.nextInt(scored.size)].first.first
            }
            Level.MEDIUM -> {
                val top = scored.filter { it.second >= scored[0].second - 5.0 }
                top[rnd.nextInt(top.size)].first.first
            }
            Level.HARD -> {
                // En iyi 6 aday için rakibin 21 zar olasılığına karşı beklenen değer
                val cands = scored.take(6)
                var best = cands[0].first.first
                var bestV = Double.NEGATIVE_INFINITY
                for ((cand, _) in cands) {
                    val after = cand.second
                    if (after.winner != 0) return cand.first
                    var total = 0.0
                    var weight = 0.0
                    for (a in 1..6) for (b in a..6) {
                        val w = if (a == b) 1.0 else 2.0
                        val replies = Rules.allTurns(after, -color, a, b)
                        // Rakip kendisi için en iyisini seçer
                        var worst = if (replies.isEmpty()) eval(after, color, color) else Double.POSITIVE_INFINITY
                        for (r in replies) {
                            val v = eval(r.second, color, color)
                            if (v < worst) worst = v
                        }
                        total += worst * w
                        weight += w
                    }
                    val v = total / weight
                    if (v > bestV) { bestV = v; best = cand.first }
                }
                best
            }
        }
    }
}
