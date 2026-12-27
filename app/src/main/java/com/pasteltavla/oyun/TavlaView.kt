package com.pasteltavla.oyun

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.TimeInterpolator
import android.animation.ValueAnimator
import android.content.Context
import android.content.SharedPreferences
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/** Pastel Tavla: menüler, tahta, zarlar ve online akışı. */
class TavlaView(
    context: Context,
    private val game: TavlaGame,
    private val profile: Profile,
    private val sounds: Sounds?,
    private val prefs: SharedPreferences?
) : View(context) {

    var onThemeChanged: (() -> Unit)? = null
    var onBackStateChanged: ((Boolean) -> Unit)? = null

    // ---------- Yerleşim ----------
    private var areaLeft = 0f
    private var areaTop = 0f
    private var areaW = 0f
    private var areaH = 0f
    private var margin = 0f
    private var topBarBottom = 0f
    private val homeRect = RectF()
    private val soundRect = RectF()
    private val themeRect = RectF()
    private val topStrip = RectF()
    private val bottomStrip = RectF()
    private val infoRect = RectF()
    private var actionTop = 0f
    private var actionH = 0f

    // Tahta
    private var bL = 0f
    private var bT = 0f
    private var bW = 0f
    private var bH = 0f
    private var frame = 0f
    private var pointW = 0f
    private var pointH = 0f
    private var chk = 0f
    private var barW = 0f
    private var trayW = 0f

    /**
     * Tahta yönü: true ise alttaki oyuncunun evi sol altta (taşlar sol üstten başlar).
     * Otomatik (masadaki gibi): kendi evin sol altta; online'da siyahla oynayan karşıda
     * oturuyormuş gibi tahtayı 180° döndürülmüş görür, onun evi sağ altta olur.
     */
    private val homeLeft: Boolean get() = when (profile.homeSide) {
        1 -> false
        2 -> true
        else -> !(game.mode == Mode.ONLINE && game.myColor == -1)
    }
    private val leftX: Float get() = if (homeLeft) bL + frame * 2f + trayW else bL + frame
    private val barX: Float get() = leftX + pointW * 6f
    private val rightX: Float get() = barX + barW
    private val trayX: Float get() = if (homeLeft) bL + frame else rightX + pointW * 6f + frame

    // ---------- Boyalar ----------
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, 700, false)
    }
    private val tmp = RectF()
    private val hit = RectF()
    private val path = Path()

    // ---------- Ekranlar ----------
    private enum class Screen { MENU, GAME }
    private var screen = Screen.MENU

    private enum class Panel { NONE, AI_SETUP, ONLINE_MENU, CODE_ENTRY, WAITING, RESULT, THEMES, CONFIRM }
    private var panel = Panel.NONE
    private var panelT = 0f
    private var panelAnim: ValueAnimator? = null
    private val panelCard = RectF()
    private class Btn(val rect: RectF, val action: () -> Unit)
    private val buttons = mutableListOf<Btn>()
    private var panelMsg: String? = null
    private var panelMsgColor = 0
    private var panelMsgT = 1f

    private var setupLevel = Level.MEDIUM
    private var codeInput = ""
    private var waitingCode: String? = null
    private var waitingText = ""
    private var confirmTitle = ""
    private var confirmText = ""
    private var confirmYes = ""
    private var confirmAction: (() -> Unit)? = null

    // ---------- Oyun etkileşimi ----------
    private var selected = -100
    private var targets: List<Int> = emptyList()
    private var info = ""
    private val ai = TavlaAI()
    private var aiBusy = false
    private var token = 0

    // Gösterim: animasyon sırasında tahtanın bu kopyası çizilir
    private var showState: TState? = null
    private var showDice: Pair<Int, Int>? = null
    private var showUsed = 0
    private var showColor = 0
    private var playing = false

    // Kayan pul
    private var animT = 1f
    private var animFromX = 0f
    private var animFromY = 0f
    private var animToX = 0f
    private var animToY = 0f
    private var animColor = 0
    private var animHideQ = -1

    // Zar atma animasyonu
    private var rollingT = 1f
    private var rollFaces = intArrayOf(1, 1)
    private var oppDice: Pair<Int, Int>? = null

    // Sonuç
    private var endHandled = false
    private var earnedStars = 0

    private var bannerText: String? = null
    private var bannerT = 1f
    private var bannerAnim: ValueAnimator? = null

    // ---------- Online ----------
    private var ot: OnlineTavla? = null
    private var netOk = true
    private var opponentSilent = 0L
    private var rematchMe = false
    private var rematchThem = false

    init {
        isHapticFeedbackEnabled = true
        Palette.theme = profile.theme
        sounds?.enabled = profile.soundOn
        if (game.active) {
            screen = Screen.GAME
            endHandled = game.isOver
        }
    }

    fun resumeOnlineIfAny() {
        val saved = prefs?.getString("online_code", null)
        if (saved.isNullOrEmpty()) return
        waitingText = "Oyuna yeniden bağlanılıyor..."
        waitingCode = null
        panel = Panel.WAITING
        panelT = 1f
        startOnline { it.resume(saved) }
        prefs?.edit()?.putString("online_code", saved)?.apply()
        updateBackState()
    }

    // =====================================================================
    // Yerleşim
    // =====================================================================

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        computeLayout()
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        computeLayout()
    }

    private fun computeLayout() {
        areaLeft = paddingLeft.toFloat()
        areaTop = paddingTop.toFloat()
        areaW = (width - paddingLeft - paddingRight).toFloat()
        areaH = (height - paddingTop - paddingBottom).toFloat()
        if (areaW <= 0f || areaH <= 0f) return
        margin = areaW * 0.035f

        val barH = areaH * 0.07f
        topBarBottom = areaTop + barH
        val btn = min(barH * 0.8f, areaW * 0.115f)
        val bcy = areaTop + barH * 0.55f
        val gap = btn * 0.3f
        homeRect.set(areaLeft + margin, bcy - btn / 2f, areaLeft + margin + btn, bcy + btn / 2f)
        soundRect.set(homeRect.right + gap, homeRect.top, homeRect.right + gap + btn, homeRect.bottom)
        val right = areaLeft + areaW - margin
        themeRect.set(right - btn, bcy - btn / 2f, right, bcy + btn / 2f)

        bW = areaW - margin * 2f
        frame = bW * 0.02f
        trayW = bW * 0.075f
        barW = bW * 0.065f
        pointW = (bW - frame * 3f - barW - trayW) / 12f
        bH = min(areaH * 0.5f, pointW * 13.5f)
        pointH = (bH - frame * 2f) * 0.42f
        chk = min(pointW * 0.94f, pointH / 5f)

        val stripH = min(areaH * 0.065f, areaW * 0.13f)
        val infoH = areaH * 0.035f
        actionH = min(areaH * 0.065f, areaW * 0.13f)
        val used = barH + stripH * 2 + bH + infoH + actionH
        val g = max(areaH * 0.006f, (areaH - used) / 5.2f)

        topStrip.set(areaLeft + margin, topBarBottom + g * 0.8f, areaLeft + areaW - margin, topBarBottom + g * 0.8f + stripH)
        bT = topStrip.bottom + g * 0.4f
        bL = areaLeft + margin
        bottomStrip.set(topStrip.left, bT + bH + g * 0.4f, topStrip.right, bT + bH + g * 0.4f + stripH)
        infoRect.set(topStrip.left, bottomStrip.bottom + g * 0.6f, topStrip.right, bottomStrip.bottom + g * 0.6f + infoH)
        actionTop = infoRect.bottom + g * 1.0f
    }

    private val bottomColor: Int get() = if (game.mode == Mode.LOCAL) 1 else game.myColor

    /** Gerçek hane -> ekran sırası (alttaki oyuncunun evi sağ ya da sol altta). */
    private fun qOf(p: Int) = if (bottomColor == 1) p else 25 - p

    private fun colX(q: Int): Float = if (homeLeft) when (q) {
        in 1..6 -> leftX + (q - 1) * pointW
        in 7..12 -> rightX + (q - 7) * pointW
        in 13..18 -> rightX + (18 - q) * pointW
        else -> leftX + (24 - q) * pointW
    } else when (q) {
        in 1..6 -> rightX + (6 - q) * pointW
        in 7..12 -> leftX + (12 - q) * pointW
        in 13..18 -> leftX + (q - 13) * pointW
        else -> rightX + (q - 19) * pointW
    }

    private fun isTop(q: Int) = q >= 13
    private val topEdge get() = bT + frame
    private val bottomEdge get() = bT + bH - frame

    private fun checkerCenter(q: Int, idx: Int, count: Int): Pair<Float, Float> {
        val spacing = if (count <= 5) chk else (pointH - chk) / (count - 1)
        val cx = colX(q) + pointW / 2f
        val cy = if (isTop(q)) topEdge + chk / 2f + idx * spacing else bottomEdge - chk / 2f - idx * spacing
        return Pair(cx, cy)
    }

    private fun barCenter(color: Int, idx: Int): Pair<Float, Float> {
        val cx = barX + barW / 2f
        val mid = bT + bH / 2f
        val bottomSide = color == bottomColor
        val off = chk * 0.75f + idx * chk * 0.55f
        return Pair(cx, if (bottomSide) mid + off else mid - off)
    }

    private fun offSlot(color: Int, idx: Int): RectF {
        val bottomSide = color == bottomColor
        val h = (bH / 2f - frame * 1.5f) / 15f
        val l = trayX + trayW * 0.12f
        val r = trayX + trayW * 0.88f
        return if (bottomSide) {
            val b = bottomEdge - idx * h
            RectF().apply { set(l, b - h * 0.86f, r, b) }
        } else {
            val t = topEdge + idx * h
            RectF().apply { set(l, t, r, t + h * 0.86f) }
        }
    }

    /** Bir adımın kaynağı ya da hedefinin (renk için) ekrandaki pul merkezi. */
    private fun posOf(st: TState, color: Int, code: Int, after: Boolean): Pair<Float, Float> {
        val barCode = if (color == 1) 25 else 0
        val offCode = if (color == 1) 0 else 25
        return when (code) {
            barCode -> {
                val n = st.bar(color)
                barCenter(color, max(0, n - 1))
            }
            offCode -> {
                val n = st.off(color)
                val r = offSlot(color, max(0, n - 1))
                Pair(r.centerX(), r.centerY())
            }
            else -> {
                val n = abs(st.pts[code])
                checkerCenter(qOf(code), max(0, n - 1), max(1, n))
            }
        }
    }

    // =====================================================================
    // Çizim
    // =====================================================================

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(Palette.background)
        if (pointW <= 0f) computeLayout()
        if (pointW <= 0f) return
        buttons.clear()
        drawTopBar(canvas)
        if (screen == Screen.MENU) drawMenu(canvas) else drawGame(canvas)
        drawBanner(canvas)
        if (panel != Panel.NONE && panelT > 0f) drawPanel(canvas)
    }

    private fun drawTopBar(canvas: Canvas) {
        if (screen == Screen.GAME) {
            drawRoundButton(canvas, homeRect)
            drawHomeIcon(canvas, homeRect)
            drawRoundButton(canvas, soundRect)
            drawSoundIcon(canvas, soundRect, profile.soundOn)
        } else {
            drawRoundButton(canvas, homeRect)
            drawSoundIcon(canvas, homeRect, profile.soundOn)
        }
        drawRoundButton(canvas, themeRect)
        drawThemeIcon(canvas, themeRect)

        val cx = areaLeft + areaW / 2f
        val cy = themeRect.centerY()
        val pillH = themeRect.height() * 0.78f
        textPaint.textSize = pillH * 0.52f
        textPaint.textAlign = Paint.Align.LEFT
        val label = profile.stars.toString()
        val tw = textPaint.measureText(label)
        val starR = pillH * 0.27f
        val inner = starR * 2f + pillH * 0.18f + tw
        val pillW = inner + pillH * 0.8f
        paint.color = Palette.emptyCell
        tmp.set(cx - pillW / 2f, cy - pillH / 2f, cx + pillW / 2f, cy + pillH / 2f)
        canvas.drawRoundRect(tmp, pillH / 2f, pillH / 2f, paint)
        val startX = cx - inner / 2f
        drawStar(canvas, startX + starR, cy, starR, Palette.gold)
        textPaint.color = Palette.text
        canvas.drawText(label, startX + starR * 2f + pillH * 0.18f, cy + textPaint.textSize * 0.36f, textPaint)
        textPaint.textAlign = Paint.Align.CENTER
    }

    // ---------------- Menü ----------------

    private fun drawMenu(canvas: Canvas) {
        val cx = areaLeft + areaW / 2f
        val artW = min(areaW * 0.56f, areaH * 0.3f)
        val artH = artW * 0.62f
        val bh = min(areaH * 0.075f, areaW * 0.16f)
        val resumable = game.active && !game.isOver && game.mode != Mode.ONLINE
        val n = if (resumable) 4 else 3
        val blockH = artH + areaH * 0.07f + areaW * 0.13f + n * bh * 1.32f
        val ay = topBarBottom + max(areaH * 0.03f, (areaTop + areaH - topBarBottom - blockH) * 0.4f)
        drawMiniBoard(canvas, cx - artW / 2f, ay, artW, artH)

        textPaint.color = Palette.text
        textPaint.textSize = areaW * 0.085f
        val titleY = ay + artH + areaH * 0.07f
        canvas.drawText("Pastel Tavla", cx, titleY, textPaint)
        val o = profile.onlineStats
        val stat = "Online: ${o[0]} galibiyet · ${o[2]} mağlubiyet"
        textPaint.color = Palette.textSoft
        textPaint.textSize = fitText(stat, areaW * 0.88f, areaW * 0.038f)
        canvas.drawText(stat, cx, titleY + areaW * 0.07f, textPaint)

        val bw = areaW * 0.74f
        var y = titleY + areaW * 0.13f
        val gap = bh * 0.32f
        if (resumable) {
            val sub = if (game.mode == Mode.AI) "Bilgisayar · ${game.level.label}" else "İki kişi"
            menuButton(canvas, y, bw, bh, "Devam Et", sub, true) { resumeGame() }
            y += bh + gap
        }
        menuButton(canvas, y, bw, bh, "Bilgisayara Karşı", "3 zorluk seviyesi", false) { showPanel(Panel.AI_SETUP) }
        y += bh + gap
        menuButton(canvas, y, bw, bh, "İki Kişi", "Aynı telefonda sırayla", false) { startLocal() }
        y += bh + gap
        menuButton(canvas, y, bw, bh, "Online Oyna", "Oda kodu ya da rastgele rakip", false) {
            panelMsg = null
            showPanel(Panel.ONLINE_MENU)
        }
    }

    private fun drawMiniBoard(canvas: Canvas, x: Float, y: Float, w: Float, h: Float) {
        paint.color = Palette.board
        tmp.set(x, y, x + w, y + h)
        canvas.drawRoundRect(tmp, w * 0.05f, w * 0.05f, paint)
        val f = w * 0.04f
        val pw = (w - f * 2f - w * 0.06f) / 8f
        val ph = (h - f * 2f) * 0.42f
        for (i in 0 until 8) {
            val px = x + f + i * pw + (if (i >= 4) w * 0.06f else 0f)
            for (top in listOf(true, false)) {
                paint.color = Palette.block(if ((i + (if (top) 1 else 0)) % 2 == 0) 0 else 4)
                path.reset()
                if (top) {
                    path.moveTo(px, y + f); path.lineTo(px + pw, y + f); path.lineTo(px + pw / 2f, y + f + ph)
                } else {
                    path.moveTo(px, y + h - f); path.lineTo(px + pw, y + h - f); path.lineTo(px + pw / 2f, y + h - f - ph)
                }
                path.close()
                canvas.drawPath(path, paint)
            }
        }
        val c = pw * 0.92f
        drawChecker(canvas, x + f + pw * 0.5f, y + h - f - c / 2f, c, 1)
        drawChecker(canvas, x + f + pw * 0.5f, y + h - f - c * 1.5f, c, 1)
        drawChecker(canvas, x + f + pw * 2.5f, y + f + c / 2f, c, -1)
        drawChecker(canvas, x + f + pw * 6.5f + w * 0.06f - pw, y + f + c / 2f, c, -1)
        drawChecker(canvas, x + f + pw * 6.5f + w * 0.06f - pw, y + f + c * 1.5f, c, -1)
        drawChecker(canvas, x + f + pw * 5.5f + w * 0.06f - pw, y + h - f - c / 2f, c, 1)
        drawDie(canvas, x + w * 0.62f, y + h / 2f - pw * 0.45f, pw * 0.9f, 6, false)
        drawDie(canvas, x + w * 0.62f + pw * 1.1f, y + h / 2f - pw * 0.45f, pw * 0.9f, 3, false)
    }

    private fun menuButton(canvas: Canvas, y: Float, w: Float, h: Float, title: String, sub: String, primary: Boolean, action: () -> Unit) {
        val cx = areaLeft + areaW / 2f
        val r = RectF().apply { set(cx - w / 2f, y, cx + w / 2f, y + h) }
        val base = if (primary) Palette.button else Palette.card
        paint.color = if (primary) Palette.darker(base, 0.12f) else Palette.shadow
        tmp.set(r.left, r.top + h * 0.07f, r.right, r.bottom + h * 0.07f)
        canvas.drawRoundRect(tmp, h * 0.3f, h * 0.3f, paint)
        paint.color = base
        canvas.drawRoundRect(r, h * 0.3f, h * 0.3f, paint)
        textPaint.color = if (primary) Palette.darker(Palette.button, 0.68f) else Palette.text
        textPaint.textSize = h * 0.32f
        canvas.drawText(title, cx, r.top + h * 0.48f, textPaint)
        textPaint.textSize = h * 0.2f
        textPaint.color = if (primary) Palette.darker(Palette.button, 0.5f) else Palette.textSoft
        canvas.drawText(sub, cx, r.top + h * 0.78f, textPaint)
        buttons.add(Btn(r, action))
    }

    // ---------------- Oyun ekranı ----------------

    private fun drawGame(canvas: Canvas) {
        drawStrip(canvas, topStrip, -bottomColor)
        drawStrip(canvas, bottomStrip, bottomColor)
        drawBoard(canvas)
        drawInfo(canvas)
        drawActions(canvas)
    }

    private fun playerName(color: Int): String = when (game.mode) {
        Mode.AI -> if (color == game.myColor) "Sen" else "Bilgisayar · ${game.level.label}"
        Mode.LOCAL -> if (color == 1) "Beyaz" else "Siyah"
        Mode.ONLINE -> if (color == game.myColor) "Sen" else "Rakip"
    }

    private fun drawStrip(canvas: Canvas, r: RectF, color: Int) {
        val h = r.height()
        val st = showState ?: game.state
        val turn = !game.isOver && (if (playing) showColor == color else game.turn == color)
        paint.color = if (turn) Palette.card else Palette.board
        canvas.drawRoundRect(r, h * 0.3f, h * 0.3f, paint)
        if (turn) {
            strokePaint.color = Palette.accent
            strokePaint.strokeWidth = h * 0.05f
            canvas.drawRoundRect(r, h * 0.3f, h * 0.3f, strokePaint)
        }
        val icon = h * 0.62f
        drawChecker(canvas, r.left + h * 0.2f + icon / 2f, r.centerY(), icon, color)
        val tx = r.left + h * 0.35f + icon
        textPaint.textAlign = Paint.Align.LEFT
        textPaint.color = Palette.text
        var name = playerName(color)
        if (turn && aiBusy && game.mode == Mode.AI && color != game.myColor) name += "  düşünüyor..."
        if (game.mode == Mode.ONLINE && color != game.myColor) {
            if (!netOk) name += "  · bağlantı yok"
            else if (opponentSilent > 15_000) name += "  · bağlantısı koptu (${opponentSilent / 1000} sn)"
        }
        textPaint.textSize = fitText(name, r.width() * 0.6f, h * 0.3f)
        canvas.drawText(name, tx, r.top + h * 0.44f, textPaint)
        textPaint.textSize = h * 0.22f
        textPaint.color = Palette.textSoft
        canvas.drawText("Kalan ${st.pip(color)} · Toplanan ${st.off(color)}/15", tx, r.top + h * 0.78f, textPaint)

        // Maç skoru
        val score = if (color == 1) game.scoreW else game.scoreB
        textPaint.textAlign = Paint.Align.RIGHT
        textPaint.color = if (turn) Palette.accent else Palette.text
        textPaint.textSize = h * 0.36f
        canvas.drawText(score.toString(), r.right - h * 0.35f, r.centerY() + textPaint.textSize * 0.36f, textPaint)
        textPaint.textSize = h * 0.17f
        textPaint.color = Palette.textSoft
        canvas.drawText("SKOR", r.right - h * 0.35f, r.top + h * 0.26f, textPaint)
        textPaint.textAlign = Paint.Align.CENTER
    }

    private fun drawChecker(canvas: Canvas, cx: Float, cy: Float, d: Float, color: Int, alpha: Int = 255, ring: Int = 0) {
        val r = d / 2f * 0.96f
        val fill = if (color == 1) Palette.whitePiece else Palette.blackPiece
        val line = if (color == 1) Palette.whiteLine else Palette.blackLine
        paint.color = Palette.darker(fill, 0.12f)
        paint.alpha = alpha
        canvas.drawCircle(cx, cy + r * 0.07f, r, paint)
        paint.color = fill
        paint.alpha = alpha
        canvas.drawCircle(cx, cy, r, paint)
        strokePaint.color = line
        strokePaint.alpha = (alpha * 0.85f).toInt()
        strokePaint.strokeWidth = r * 0.09f
        canvas.drawCircle(cx, cy, r * 0.95f, strokePaint)
        strokePaint.strokeWidth = r * 0.06f
        strokePaint.alpha = (alpha * 0.35f).toInt()
        canvas.drawCircle(cx, cy, r * 0.58f, strokePaint)
        strokePaint.alpha = 255
        paint.alpha = 255
        if (ring != 0) {
            strokePaint.color = ring
            strokePaint.strokeWidth = r * 0.2f
            canvas.drawCircle(cx, cy, r * 1.08f, strokePaint)
        }
    }

    private fun drawDie(canvas: Canvas, x: Float, y: Float, s: Float, v: Int, used: Boolean) {
        val save = if (used) canvas.saveLayerAlpha(null, 90) else -1
        paint.color = Palette.shadow
        tmp.set(x, y + s * 0.06f, x + s, y + s * 1.06f)
        canvas.drawRoundRect(tmp, s * 0.22f, s * 0.22f, paint)
        paint.color = Palette.card
        tmp.set(x, y, x + s, y + s)
        canvas.drawRoundRect(tmp, s * 0.22f, s * 0.22f, paint)
        strokePaint.color = Palette.emptyCell
        strokePaint.strokeWidth = s * 0.04f
        canvas.drawRoundRect(tmp, s * 0.22f, s * 0.22f, strokePaint)
        paint.color = Palette.text
        val pr = s * 0.09f
        val a = s * 0.27f
        val m = s * 0.5f
        val b = s * 0.73f
        val pts = when (v) {
            1 -> listOf(m to m)
            2 -> listOf(a to a, b to b)
            3 -> listOf(a to a, m to m, b to b)
            4 -> listOf(a to a, b to a, a to b, b to b)
            5 -> listOf(a to a, b to a, m to m, a to b, b to b)
            else -> listOf(a to a, b to a, a to m, b to m, a to b, b to b)
        }
        for ((px, py) in pts) canvas.drawCircle(x + px, y + py, pr, paint)
        if (save >= 0) canvas.restoreToCount(save)
    }

    private fun drawBoard(canvas: Canvas) {
        val st = showState ?: game.state
        // Çerçeve ve alan
        paint.color = Palette.board
        tmp.set(bL, bT, bL + bW, bT + bH)
        canvas.drawRoundRect(tmp, bW * 0.03f, bW * 0.03f, paint)
        paint.color = Palette.lightSquare
        tmp.set(leftX, topEdge, barX, bottomEdge)
        canvas.drawRoundRect(tmp, frame, frame, paint)
        tmp.set(rightX, topEdge, rightX + pointW * 6f, bottomEdge)
        canvas.drawRoundRect(tmp, frame, frame, paint)
        // Bar ve toplama yeri
        paint.color = Palette.mix(Palette.board, Palette.emptyCell, 0.6f)
        tmp.set(barX + barW * 0.12f, topEdge, barX + barW * 0.88f, bottomEdge)
        canvas.drawRoundRect(tmp, barW * 0.3f, barW * 0.3f, paint)
        tmp.set(trayX, topEdge, trayX + trayW, bT + bH / 2f - frame * 0.5f)
        canvas.drawRoundRect(tmp, trayW * 0.25f, trayW * 0.25f, paint)
        tmp.set(trayX, bT + bH / 2f + frame * 0.5f, trayX + trayW, bottomEdge)
        canvas.drawRoundRect(tmp, trayW * 0.25f, trayW * 0.25f, paint)

        // Haneler (üçgenler)
        for (q in 1..24) {
            val x = colX(q)
            val top = isTop(q)
            val col = if ((q % 2 == 0) xor top) Palette.block(0) else Palette.block(4)
            paint.color = Palette.mix(col, Palette.lightSquare, 0.15f)
            path.reset()
            val inset = pointW * 0.04f
            if (top) {
                path.moveTo(x + inset, topEdge)
                path.lineTo(x + pointW - inset, topEdge)
                path.lineTo(x + pointW / 2f, topEdge + pointH)
            } else {
                path.moveTo(x + inset, bottomEdge)
                path.lineTo(x + pointW - inset, bottomEdge)
                path.lineTo(x + pointW / 2f, bottomEdge - pointH)
            }
            path.close()
            canvas.drawPath(path, paint)
            // Hane numarası (alttaki oyuncuya göre)
            textPaint.textSize = pointW * 0.26f
            textPaint.color = Palette.textSoft
            val ny = if (top) topEdge - frame * 0.15f else bottomEdge + frame * 0.75f
            if (frame > textPaint.textSize * 0.8f) canvas.drawText(q.toString(), x + pointW / 2f, ny, textPaint)
        }

        // Hedef işaretleri
        val myColorNow = if (game.mode == Mode.LOCAL) game.turn else game.myColor
        for (t in targets) {
            val offCode = if (myColorNow == 1) 0 else 25
            if (t == offCode) {
                val r = RectF().apply {
                    val bottomSide = myColorNow == bottomColor
                    if (bottomSide) set(trayX, bT + bH / 2f + frame * 0.5f, trayX + trayW, bottomEdge)
                    else set(trayX, topEdge, trayX + trayW, bT + bH / 2f - frame * 0.5f)
                }
                paint.color = Palette.selectSq
                paint.alpha = 150
                canvas.drawRoundRect(r, trayW * 0.25f, trayW * 0.25f, paint)
                paint.alpha = 255
                continue
            }
            val q = qOf(t)
            val n = abs(st.pts[t])
            val (cx, cy) = checkerCenter(q, n.coerceAtMost(5), max(n + 1, 1))
            paint.color = Palette.darker(Palette.selectSq, 0.2f)
            paint.alpha = 170
            canvas.drawCircle(cx, cy, chk * 0.26f, paint)
            paint.alpha = 255
        }

        // Pullar
        val legalFrom = if (canInteract()) game.legal().map { it.from }.toSet() else emptySet()
        for (p in 1..24) {
            val v = st.pts[p]
            if (v == 0) continue
            val color = if (v > 0) 1 else -1
            val n = abs(v)
            val q = qOf(p)
            for (i in 0 until n) {
                if (q == animHideQ && animT < 1f && i == n - 1) continue
                val (cx, cy) = checkerCenter(q, i, n)
                val topChecker = i == n - 1
                val ring = when {
                    topChecker && p == selected -> Palette.accent
                    topChecker && selected == -100 && p in legalFrom -> Palette.mix(Palette.selectSq, Palette.text, 0.15f)
                    else -> 0
                }
                drawChecker(canvas, cx, cy, chk, color, 255, ring)
            }
            if (n > 5) {
                val (cx, cy) = checkerCenter(q, n - 1, n)
                textPaint.textSize = chk * 0.42f
                textPaint.color = if (color == 1) Palette.whiteLine else Palette.blackLine
                canvas.drawText(n.toString(), cx, cy + textPaint.textSize * 0.36f, textPaint)
            }
        }
        // Bardaki pullar
        for (color in intArrayOf(1, -1)) {
            val n = st.bar(color)
            val barCode = if (color == 1) 25 else 0
            for (i in 0 until n) {
                if (animHideQ == 100 + color && animT < 1f && i == n - 1) continue
                val (cx, cy) = barCenter(color, i)
                val ring = if (i == n - 1 && (selected == barCode || (selected == -100 && barCode in legalFrom))) Palette.accent else 0
                drawChecker(canvas, cx, cy, chk * 0.92f, color, 255, ring)
            }
        }
        // Toplanan pullar
        for (color in intArrayOf(1, -1)) {
            val n = st.off(color)
            for (i in 0 until n) {
                if (animHideQ == 200 + color && animT < 1f && i == n - 1) continue
                val r = offSlot(color, i)
                paint.color = if (color == 1) Palette.whitePiece else Palette.blackPiece
                canvas.drawRoundRect(r, r.height() * 0.4f, r.height() * 0.4f, paint)
                strokePaint.color = if (color == 1) Palette.whiteLine else Palette.blackLine
                strokePaint.strokeWidth = r.height() * 0.12f
                strokePaint.alpha = 150
                canvas.drawRoundRect(r, r.height() * 0.4f, r.height() * 0.4f, strokePaint)
                strokePaint.alpha = 255
            }
        }

        // Kayan pul
        if (animT < 1f) {
            val x = animFromX + (animToX - animFromX) * animT
            val y = animFromY + (animToY - animFromY) * animT - sin(animT * PI).toFloat() * chk * 0.4f
            drawChecker(canvas, x, y, chk * 1.05f, animColor)
        }

        drawDiceArea(canvas)
    }

    /** Zarlar: sıradaki oyuncu alttaysa sağ yarıda, üstteyse sol yarıda. */
    private fun drawDiceArea(canvas: Canvas) {
        if (game.isOver && !playing) return
        val mover = if (playing) showColor else game.turn
        val ds = pointW * 0.95f
        val cy = bT + bH / 2f
        val homeHalf = if (homeLeft) leftX else rightX
        val awayHalf = if (homeLeft) rightX else leftX
        val cx = if (mover == bottomColor) homeHalf + pointW * 3f else awayHalf + pointW * 3f
        var values: List<Int>? = null
        var used = 0
        when {
            playing -> showDice?.let { values = Rules.diceList(it.first, it.second); used = showUsed }
            rollingT < 1f -> values = rollFaces.toList()
            game.phase == Phase.MOVE -> { values = game.dice; used = game.dice.size - game.remaining.size }
            game.phase == Phase.ROLL && mover != (if (game.mode == Mode.LOCAL) mover else game.myColor) ->
                oppDice?.let { values = listOf(it.first, it.second) }
        }
        val v = values
        if (v == null) {
            // Zar atma çağrısı (benim sıram)
            if (canRoll()) {
                val w = pointW * 3.4f
                val h = ds * 0.9f
                val r = RectF().apply { set(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f) }
                pill(canvas, r, "Zar At", h * 0.42f, true) { rollMine() }
            }
            return
        }
        val shown = if (v.size == 4) v else v
        val size = if (shown.size == 4) ds * 0.78f else ds
        val gap = size * 0.25f
        val total = shown.size * size + (shown.size - 1) * gap
        var x = cx - total / 2f
        for ((i, d) in shown.withIndex()) {
            drawDie(canvas, x, cy - size / 2f, size, d, i < used)
            x += size + gap
        }
    }

    private fun drawInfo(canvas: Canvas) {
        val r = infoRect
        if (info.isEmpty()) return
        textPaint.color = Palette.textSoft
        textPaint.textSize = fitText(info, r.width(), r.height() * 0.62f)
        canvas.drawText(info, r.centerX(), r.centerY() + textPaint.textSize * 0.36f, textPaint)
    }

    private fun drawActions(canvas: Canvas) {
        val items = ArrayList<Triple<String, Boolean, () -> Unit>>()
        var primaryIdx = -1
        if (game.isOver && !playing) {
            items.add(Triple("Menü", true) { goMenu() })
            when (game.mode) {
                Mode.ONLINE -> {
                    val t = when {
                        rematchMe && !rematchThem -> "Rövanş bekleniyor"
                        rematchThem && !rematchMe -> "Rövanşı Kabul Et"
                        else -> "Rövanş"
                    }
                    items.add(Triple(t, !rematchMe) { requestRematch() })
                }
                else -> items.add(Triple("Yeni Oyun", true) { replay() })
            }
            primaryIdx = 1
            items.add(Triple("Sonuç", true) { showPanel(Panel.RESULT) })
        } else if (canInteract()) {
            items.add(Triple("Geri Al", game.steps.isNotEmpty()) { undoStep() })
            items.add(Triple("Bitir", game.canFinish) { finishMine() })
            if (game.canFinish) primaryIdx = 1
        } else {
            items.add(Triple("Pes Et", !game.isOver) { confirmResign() })
            if (canRoll()) {
                items.add(Triple("Zar At", true) { rollMine() })
                primaryIdx = 1
            }
        }
        val n = items.size
        val gap = areaW * 0.025f
        val w = (areaW - margin * 2f - gap * (n - 1)) / n
        for (i in 0 until n) {
            val l = areaLeft + margin + i * (w + gap)
            val r = RectF().apply { set(l, actionTop, l + w, actionTop + actionH) }
            pill(canvas, r, items[i].first, actionH * 0.32f, i == primaryIdx, items[i].second, items[i].third)
        }
    }

    // ---------------- Bildirim ----------------

    private fun drawBanner(canvas: Canvas) {
        val text = bannerText ?: return
        if (bannerT >= 1f) return
        val t = bannerT
        val a = when {
            t < 0.1f -> t / 0.1f
            t > 0.8f -> (1f - t) / 0.2f
            else -> 1f
        }.coerceIn(0f, 1f)
        val cx = areaLeft + areaW / 2f
        val h = topStrip.height() * 0.9f
        val cy = bT + bH * 0.27f
        textPaint.textSize = fitText(text, areaW * 0.75f, h * 0.36f)
        val w = textPaint.measureText(text) + h * 1.2f
        val save = canvas.saveLayerAlpha(null, (a * 255f).toInt())
        paint.color = Palette.shadow
        tmp.set(cx - w / 2f, cy - h / 2f + h * 0.07f, cx + w / 2f, cy + h / 2f + h * 0.07f)
        canvas.drawRoundRect(tmp, h / 2f, h / 2f, paint)
        paint.color = Palette.card
        tmp.set(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f)
        canvas.drawRoundRect(tmp, h / 2f, h / 2f, paint)
        textPaint.color = Palette.text
        canvas.drawText(text, cx, cy + textPaint.textSize * 0.36f, textPaint)
        canvas.restoreToCount(save)
    }

    private fun showBanner(text: String, ms: Long = 2200) {
        bannerText = text
        bannerT = 0f
        bannerAnim?.cancel()
        bannerAnim = animateValue(ms, LinearInterpolator()) { bannerT = it }
    }

    // ---------------- Simgeler ----------------

    private fun drawRoundButton(canvas: Canvas, r: RectF) {
        paint.color = Palette.emptyCell
        canvas.drawCircle(r.centerX(), r.centerY(), r.width() / 2f, paint)
    }

    private fun drawHomeIcon(canvas: Canvas, rect: RectF) {
        val s = rect.width()
        val cx = rect.centerX()
        val cy = rect.centerY() + s * 0.02f
        strokePaint.color = Palette.text
        strokePaint.strokeWidth = s * 0.07f
        path.reset()
        path.moveTo(cx - s * 0.2f, cy - s * 0.02f)
        path.lineTo(cx, cy - s * 0.2f)
        path.lineTo(cx + s * 0.2f, cy - s * 0.02f)
        canvas.drawPath(path, strokePaint)
        path.reset()
        path.moveTo(cx - s * 0.14f, cy - s * 0.06f)
        path.lineTo(cx - s * 0.14f, cy + s * 0.18f)
        path.lineTo(cx + s * 0.14f, cy + s * 0.18f)
        path.lineTo(cx + s * 0.14f, cy - s * 0.06f)
        canvas.drawPath(path, strokePaint)
    }

    private fun drawSoundIcon(canvas: Canvas, rect: RectF, on: Boolean) {
        val s = rect.width()
        val cx = rect.centerX() - s * 0.08f
        val cy = rect.centerY()
        paint.color = Palette.text
        path.reset()
        path.moveTo(cx - s * 0.2f, cy - s * 0.08f)
        path.lineTo(cx - s * 0.1f, cy - s * 0.08f)
        path.lineTo(cx + s * 0.04f, cy - s * 0.2f)
        path.lineTo(cx + s * 0.04f, cy + s * 0.2f)
        path.lineTo(cx - s * 0.1f, cy + s * 0.08f)
        path.lineTo(cx - s * 0.2f, cy + s * 0.08f)
        path.close()
        canvas.drawPath(path, paint)
        strokePaint.color = Palette.text
        strokePaint.strokeWidth = s * 0.06f
        if (on) {
            for (k in 1..2) {
                val rr = s * (0.1f + 0.1f * k)
                tmp.set(cx + s * 0.04f - rr, cy - rr, cx + s * 0.04f + rr, cy + rr)
                canvas.drawArc(tmp, -40f, 80f, false, strokePaint)
            }
        } else {
            val x0 = cx + s * 0.13f
            val d = s * 0.09f
            canvas.drawLine(x0, cy - d, x0 + d * 2f, cy + d, strokePaint)
            canvas.drawLine(x0, cy + d, x0 + d * 2f, cy - d, strokePaint)
        }
    }

    private fun drawThemeIcon(canvas: Canvas, rect: RectF) {
        val s = rect.width()
        val d = s * 0.13f
        val r = s * 0.11f
        val cx = rect.centerX()
        val cy = rect.centerY()
        val pos = arrayOf(floatArrayOf(-d, -d), floatArrayOf(d, -d), floatArrayOf(-d, d), floatArrayOf(d, d))
        val idx = intArrayOf(0, 4, 2, 5)
        for (k in 0 until 4) {
            paint.color = Palette.block(idx[k])
            canvas.drawCircle(cx + pos[k][0], cy + pos[k][1], r, paint)
        }
    }

    private fun drawStar(canvas: Canvas, cx: Float, cy: Float, r: Float, color: Int) {
        path.reset()
        for (k in 0 until 10) {
            val rr = if (k % 2 == 0) r else r * 0.48f
            val a = -PI / 2 + k * PI / 5
            val x = cx + rr * cos(a).toFloat()
            val y = cy + rr * sin(a).toFloat()
            if (k == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        paint.color = color
        canvas.drawPath(path, paint)
    }

    // =====================================================================
    // Paneller
    // =====================================================================

    private fun drawCard(canvas: Canvas, l: Float, t: Float, r: Float, b: Float, radius: Float) {
        paint.color = Palette.shadow
        tmp.set(l, t + (b - t) * 0.015f, r, b + (b - t) * 0.015f)
        canvas.drawRoundRect(tmp, radius, radius, paint)
        paint.color = Palette.card
        tmp.set(l, t, r, b)
        canvas.drawRoundRect(tmp, radius, radius, paint)
    }

    private fun pill(canvas: Canvas, rect: RectF, label: String, size: Float, primary: Boolean, enabled: Boolean = true, action: () -> Unit) {
        val bh = rect.height()
        val base = if (primary) Palette.button else Palette.emptyCell
        val save = if (!enabled) canvas.saveLayerAlpha(null, 110) else -1
        paint.color = Palette.darker(base, 0.12f)
        tmp.set(rect.left, rect.top, rect.right, rect.bottom + bh * 0.08f)
        canvas.drawRoundRect(tmp, bh / 2f, bh / 2f, paint)
        paint.color = base
        canvas.drawRoundRect(rect, bh / 2f, bh / 2f, paint)
        textPaint.textAlign = Paint.Align.CENTER
        textPaint.color = if (primary) Palette.darker(Palette.button, 0.68f) else Palette.text
        textPaint.textSize = fitText(label, rect.width() * 0.86f, size)
        canvas.drawText(label, rect.centerX(), rect.centerY() + textPaint.textSize * 0.36f, textPaint)
        if (save >= 0) canvas.restoreToCount(save)
        if (enabled) buttons.add(Btn(RectF().apply { set(rect) }, action))
    }

    private fun drawPanel(canvas: Canvas) {
        buttons.clear()
        val save = canvas.saveLayerAlpha(null, (panelT * 255f).toInt().coerceIn(0, 255))
        paint.color = Palette.background
        paint.alpha = 232
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        paint.alpha = 255
        when (panel) {
            Panel.AI_SETUP -> drawAiSetup(canvas)
            Panel.ONLINE_MENU -> drawOnlineMenu(canvas)
            Panel.CODE_ENTRY -> drawCodeEntry(canvas)
            Panel.WAITING -> drawWaiting(canvas)
            Panel.RESULT -> drawResult(canvas)
            Panel.THEMES -> drawThemes(canvas)
            Panel.CONFIRM -> drawConfirm(canvas)
            Panel.NONE -> {}
        }
        canvas.restoreToCount(save)
    }

    private fun cardTop(ch: Float) = areaTop + (areaH - ch) / 2f + (1f - panelT) * areaH * 0.04f

    private fun beginCard(canvas: Canvas, cw: Float, ch: Float): RectF {
        val cx = areaLeft + areaW / 2f
        val top = cardTop(ch)
        panelCard.set(cx - cw / 2f, top, cx + cw / 2f, top + ch)
        drawCard(canvas, panelCard.left, panelCard.top, panelCard.right, panelCard.bottom, cw * 0.07f)
        return panelCard
    }

    private fun title(canvas: Canvas, text: String, y: Float, size: Float) {
        textPaint.textAlign = Paint.Align.CENTER
        textPaint.color = Palette.text
        textPaint.textSize = size
        canvas.drawText(text, areaLeft + areaW / 2f, y, textPaint)
    }

    private fun soft(canvas: Canvas, text: String, y: Float, size: Float, maxW: Float, color: Int = Palette.textSoft) {
        textPaint.textAlign = Paint.Align.CENTER
        textPaint.color = color
        textPaint.textSize = fitText(text, maxW, size)
        canvas.drawText(text, areaLeft + areaW / 2f, y, textPaint)
    }

    private fun drawPanelMsg(canvas: Canvas, y: Float, maxW: Float, size: Float) {
        val msg = panelMsg ?: return
        if (panelMsgT >= 1f) return
        val a = if (panelMsgT > 0.8f) (1f - panelMsgT) / 0.2f else 1f
        textPaint.alpha = (a * 255).toInt().coerceIn(0, 255)
        soft(canvas, msg, y, size, maxW, panelMsgColor)
        textPaint.alpha = 255
    }

    private fun showPanelMsg(text: String, color: Int = Palette.accent) {
        panelMsg = text
        panelMsgColor = color
        panelMsgT = 0f
        animateValue(3500, LinearInterpolator()) { panelMsgT = it }
    }

    private fun drawAiSetup(canvas: Canvas) {
        val cw = areaW * 0.88f
        val pdg = cw * 0.06f
        val rowH = cw * 0.16f
        val gap = cw * 0.025f
        val ch = pdg + cw * 0.12f + (rowH + gap) * 3 + cw * 0.08f + cw * 0.13f + pdg
        val c = beginCard(canvas, cw, ch)
        title(canvas, "Bilgisayara Karşı", c.top + pdg + cw * 0.075f, cw * 0.07f)
        var y = c.top + pdg + cw * 0.12f
        val colors = intArrayOf(3, 4, 0)
        for ((k, lv) in Level.values().withIndex()) {
            val r = RectF().apply { set(c.left + pdg, y, c.right - pdg, y + rowH) }
            val sel = lv == setupLevel
            paint.color = if (sel) Palette.mix(Palette.board, Palette.block(colors[k]), 0.45f) else Palette.board
            canvas.drawRoundRect(r, rowH * 0.3f, rowH * 0.3f, paint)
            if (sel) {
                strokePaint.color = Palette.darker(Palette.block(colors[k]), 0.15f)
                strokePaint.strokeWidth = rowH * 0.05f
                canvas.drawRoundRect(r, rowH * 0.3f, rowH * 0.3f, strokePaint)
            }
            val mr = rowH * 0.2f
            val mx = r.left + rowH * 0.2f + mr
            paint.color = Palette.block(colors[k])
            tmp.set(mx - mr, r.centerY() - mr, mx + mr, r.centerY() + mr)
            canvas.drawRoundRect(tmp, mr * 0.45f, mr * 0.45f, paint)
            textPaint.textAlign = Paint.Align.LEFT
            textPaint.color = Palette.text
            textPaint.textSize = cw * 0.05f
            val tx = mx + mr + rowH * 0.2f
            canvas.drawText(lv.label, tx, r.top + rowH * 0.46f, textPaint)
            val st = profile.aiStat(lv)
            textPaint.textSize = cw * 0.032f
            textPaint.color = Palette.textSoft
            canvas.drawText("${st[0]} galibiyet · ${st[2]} mağlubiyet", tx, r.top + rowH * 0.78f, textPaint)
            textPaint.textAlign = Paint.Align.RIGHT
            textPaint.textSize = cw * 0.042f
            textPaint.color = Palette.gold
            val rx = r.right - rowH * 0.22f
            val sr = textPaint.textSize * 0.45f
            canvas.drawText("+${lv.stars}", rx - sr * 2.4f, r.centerY() + textPaint.textSize * 0.36f, textPaint)
            drawStar(canvas, rx - sr, r.centerY(), sr, Palette.gold)
            textPaint.textAlign = Paint.Align.CENTER
            buttons.add(Btn(r) { setupLevel = lv; sounds?.play(Sounds.Fx.TAP); invalidate() })
            y += rowH + gap
        }
        soft(canvas, "Mars ile kazanırsan +1 yıldız daha", y + cw * 0.045f, cw * 0.036f, cw - pdg * 2)
        y += cw * 0.08f
        val half = (cw - pdg * 2f - gap) / 2f
        pill(canvas, RectF().apply { set(c.left + pdg, y, c.left + pdg + half, y + cw * 0.13f) }, "Vazgeç", cw * 0.045f, false) { closePanel() }
        pill(canvas, RectF().apply { set(c.right - pdg - half, y, c.right - pdg, y + cw * 0.13f) }, "Başla", cw * 0.045f, true) { startAi() }
    }

    private fun drawOnlineMenu(canvas: Canvas) {
        val cw = areaW * 0.84f
        val pdg = cw * 0.07f
        val bh = cw * 0.15f
        val gap = cw * 0.04f
        val ch = pdg + cw * 0.12f + cw * 0.08f + (bh + gap) * 3 + cw * 0.06f + bh + pdg
        val c = beginCard(canvas, cw, ch)
        title(canvas, "Online Oyna", c.top + pdg + cw * 0.075f, cw * 0.075f)
        drawPanelMsg(canvas, c.top + pdg + cw * 0.165f, cw - pdg * 2, cw * 0.04f)
        var y = c.top + pdg + cw * 0.2f
        val items = listOf(
            Triple("Oda Kur", "Kodu arkadaşına söyle") { hostRoom() },
            Triple("Koda Katıl", "Arkadaşının kodunu gir") { codeInput = ""; panelMsg = null; showPanel(Panel.CODE_ENTRY) },
            Triple("Rastgele Rakip", "Bekleyen biriyle eşleş") { randomMatch() }
        )
        for ((t, sub, act) in items) {
            val r = RectF().apply { set(c.left + pdg, y, c.right - pdg, y + bh) }
            paint.color = Palette.board
            canvas.drawRoundRect(r, bh * 0.3f, bh * 0.3f, paint)
            textPaint.color = Palette.text
            textPaint.textSize = bh * 0.3f
            canvas.drawText(t, r.centerX(), r.top + bh * 0.47f, textPaint)
            textPaint.color = Palette.textSoft
            textPaint.textSize = bh * 0.2f
            canvas.drawText(sub, r.centerX(), r.top + bh * 0.78f, textPaint)
            buttons.add(Btn(r) { sounds?.play(Sounds.Fx.TAP); act() })
            y += bh + gap
        }
        y += cw * 0.06f - gap
        pill(canvas, RectF().apply { set(c.centerX() - cw * 0.25f, y, c.centerX() + cw * 0.25f, y + bh * 0.85f) }, "Vazgeç", cw * 0.045f, false) { closePanel() }
    }

    private fun drawCodeEntry(canvas: Canvas) {
        val cw = areaW * 0.84f
        val pdg = cw * 0.07f
        val boxS = cw * 0.15f
        val keyH = cw * 0.13f
        val gap = cw * 0.03f
        val ch = pdg + cw * 0.12f + cw * 0.06f + boxS + cw * 0.08f + (keyH + gap) * 4 + keyH + pdg
        val c = beginCard(canvas, cw, ch)
        title(canvas, "Oda Kodu", c.top + pdg + cw * 0.075f, cw * 0.075f)
        drawPanelMsg(canvas, c.top + pdg + cw * 0.15f, cw - pdg * 2, cw * 0.038f)
        var y = c.top + pdg + cw * 0.18f
        val bx = c.centerX() - (boxS * 4 + gap * 3) / 2f
        for (i in 0 until 4) {
            val l = bx + i * (boxS + gap)
            tmp.set(l, y, l + boxS, y + boxS)
            paint.color = if (i == codeInput.length) Palette.mix(Palette.board, Palette.block(4), 0.4f) else Palette.board
            canvas.drawRoundRect(tmp, boxS * 0.25f, boxS * 0.25f, paint)
            if (i < codeInput.length) {
                textPaint.color = Palette.text
                textPaint.textSize = boxS * 0.6f
                canvas.drawText(codeInput[i].toString(), tmp.centerX(), tmp.centerY() + boxS * 0.6f * 0.36f, textPaint)
            }
        }
        y += boxS + cw * 0.08f
        val kw = (cw - pdg * 2f - gap * 2f) / 3f
        val keys = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "⌫", "0", "✓")
        for ((i, k) in keys.withIndex()) {
            val l = c.left + pdg + (i % 3) * (kw + gap)
            val t = y + (i / 3) * (keyH + gap)
            val r = RectF().apply { set(l, t, l + kw, t + keyH) }
            val enabled = when (k) { "✓" -> codeInput.length == 4; "⌫" -> codeInput.isNotEmpty(); else -> codeInput.length < 4 }
            val label = when (k) { "⌫" -> "Sil"; "✓" -> "Katıl"; else -> k }
            pill(canvas, r, label, keyH * 0.42f, k == "✓", enabled) {
                sounds?.play(Sounds.Fx.TAP)
                when (k) {
                    "⌫" -> codeInput = codeInput.dropLast(1)
                    "✓" -> joinRoom(codeInput)
                    else -> codeInput += k
                }
                invalidate()
            }
        }
        y += (keyH + gap) * 4
        pill(canvas, RectF().apply { set(c.centerX() - cw * 0.25f, y, c.centerX() + cw * 0.25f, y + keyH) }, "Geri", cw * 0.045f, false) {
            sounds?.play(Sounds.Fx.TAP); showPanel(Panel.ONLINE_MENU)
        }
    }

    private fun drawWaiting(canvas: Canvas) {
        val cw = areaW * 0.84f
        val pdg = cw * 0.07f
        val code = waitingCode
        val ch = pdg + cw * 0.12f + (if (code != null) cw * 0.42f else cw * 0.12f) + cw * 0.36f + pdg
        val c = beginCard(canvas, cw, ch)
        title(canvas, if (code != null) "Oda Kuruldu" else "Bekleniyor", c.top + pdg + cw * 0.075f, cw * 0.075f)
        var y = c.top + pdg + cw * 0.14f
        if (code != null) {
            soft(canvas, "Arkadaşın bu kodla katılsın", y + cw * 0.05f, cw * 0.042f, cw - pdg * 2)
            val boxS = cw * 0.15f
            val gap = cw * 0.03f
            val bx = c.centerX() - (boxS * 4 + gap * 3) / 2f
            val by = y + cw * 0.1f
            for (i in 0 until 4) {
                val l = bx + i * (boxS + gap)
                tmp.set(l, by, l + boxS, by + boxS)
                paint.color = Palette.mix(Palette.board, Palette.block(i * 2 % 7), 0.35f)
                canvas.drawRoundRect(tmp, boxS * 0.25f, boxS * 0.25f, paint)
                textPaint.color = Palette.text
                textPaint.textSize = boxS * 0.62f
                canvas.drawText(code[i].toString(), tmp.centerX(), tmp.centerY() + boxS * 0.62f * 0.36f, textPaint)
            }
            y = by + boxS + cw * 0.04f
        }
        val t = (System.currentTimeMillis() % 1200) / 1200f
        val dy = y + cw * 0.06f
        for (k in 0 until 3) {
            val ph = ((t * 3f - k) % 3f + 3f) % 3f
            val sc = if (ph < 1f) 1f + 0.4f * sin(ph * PI).toFloat() else 1f
            paint.color = Palette.block(k + 3)
            canvas.drawCircle(c.centerX() + (k - 1) * cw * 0.07f, dy, cw * 0.018f * sc, paint)
        }
        soft(canvas, waitingText, dy + cw * 0.09f, cw * 0.04f, cw - pdg * 2)
        postInvalidateOnAnimation()
        val by = c.bottom - pdg - cw * 0.12f
        pill(canvas, RectF().apply { set(c.centerX() - cw * 0.25f, by, c.centerX() + cw * 0.25f, by + cw * 0.12f) }, "İptal", cw * 0.045f, false) {
            sounds?.play(Sounds.Fx.TAP)
            stopOnline()
            panel = Panel.ONLINE_MENU
            updateBackState()
            invalidate()
        }
    }

    private fun outcomeFor(): Int = when (game.mode) {
        Mode.LOCAL -> 0
        else -> if (game.winner == game.myColor) 1 else -1
    }

    private fun drawResult(canvas: Canvas) {
        val cw = areaW * 0.84f
        val pdg = cw * 0.07f
        val ch = cw * 1.0f
        val c = beginCard(canvas, cw, ch)
        val head = when (game.mode) {
            Mode.LOCAL -> if (game.winner == 1) "Beyaz Kazandı" else "Siyah Kazandı"
            else -> if (outcomeFor() == 1) "Kazandın!" else "Kaybettin"
        }
        val icon = cw * 0.2f
        drawChecker(canvas, c.centerX(), c.top + pdg + icon / 2f, icon, game.winner)
        title(canvas, head, c.top + pdg + icon + cw * 0.09f, cw * 0.085f)
        val why = when (game.reason) {
            "pes" -> "Rakip pes etti"
            "cikti" -> "Rakip oyundan ayrıldı"
            else -> if (game.points >= 2) "Mars! (2 puan)" else "Tüm pullar toplandı"
        }
        val why2 = if (game.reason == "pes" && game.winner != (if (game.mode == Mode.LOCAL) game.winner else game.myColor)) "Pes ettin" else why
        soft(canvas, why2, c.top + pdg + icon + cw * 0.17f, cw * 0.044f, cw - pdg * 2, if (game.points >= 2) Palette.accent else Palette.textSoft)
        soft(canvas, "Skor  Beyaz ${game.scoreW} – ${game.scoreB} Siyah", c.top + pdg + icon + cw * 0.25f, cw * 0.04f, cw)
        if (earnedStars > 0) {
            val label = "+$earnedStars yıldız"
            textPaint.textSize = cw * 0.055f
            textPaint.color = Palette.gold
            val sr = textPaint.textSize * 0.5f
            val tw = textPaint.measureText(label)
            val y = c.top + pdg + icon + cw * 0.36f
            val sx = c.centerX() - (tw + sr * 2.6f) / 2f
            drawStar(canvas, sx + sr, y - textPaint.textSize * 0.34f, sr, Palette.gold)
            textPaint.textAlign = Paint.Align.LEFT
            canvas.drawText(label, sx + sr * 2.6f, y, textPaint)
            textPaint.textAlign = Paint.Align.CENTER
        }
        val bh = cw * 0.13f
        val gap = cw * 0.04f
        val half = (cw - pdg * 2f - gap) / 2f
        val by = c.bottom - pdg - bh
        pill(canvas, RectF().apply { set(c.left + pdg, by, c.left + pdg + half, by + bh) }, "Tahtayı Gör", cw * 0.042f, false) { closePanel() }
        when (game.mode) {
            Mode.ONLINE -> {
                val t = when {
                    rematchMe && !rematchThem -> "Bekleniyor..."
                    rematchThem && !rematchMe -> "Rövanşı Kabul Et"
                    else -> "Rövanş"
                }
                pill(canvas, RectF().apply { set(c.right - pdg - half, by, c.right - pdg, by + bh) }, t, cw * 0.042f, true, !rematchMe) { requestRematch() }
                if (rematchThem && !rematchMe) soft(canvas, "Rakibin rövanş istiyor!", by - cw * 0.05f, cw * 0.038f, cw, Palette.accent)
            }
            else -> pill(canvas, RectF().apply { set(c.right - pdg - half, by, c.right - pdg, by + bh) }, "Yeni Oyun", cw * 0.042f, true) { replay() }
        }
    }

    private fun drawConfirm(canvas: Canvas) {
        val cw = areaW * 0.8f
        val pdg = cw * 0.07f
        val ch = cw * 0.55f
        val c = beginCard(canvas, cw, ch)
        title(canvas, confirmTitle, c.top + pdg + cw * 0.07f, cw * 0.07f)
        soft(canvas, confirmText, c.top + pdg + cw * 0.18f, cw * 0.042f, cw - pdg * 2)
        val bh = cw * 0.14f
        val gap = cw * 0.04f
        val half = (cw - pdg * 2f - gap) / 2f
        val by = c.bottom - pdg - bh
        pill(canvas, RectF().apply { set(c.left + pdg, by, c.left + pdg + half, by + bh) }, "Vazgeç", cw * 0.045f, false) { closePanel() }
        pill(canvas, RectF().apply { set(c.right - pdg - half, by, c.right - pdg, by + bh) }, confirmYes, cw * 0.045f, true) {
            val a = confirmAction
            closePanel()
            a?.invoke()
        }
    }

    private fun drawThemes(canvas: Canvas) {
        val themes = Themes.all
        val cw = areaW * 0.9f
        val pdg = cw * 0.06f
        val gap = cw * 0.035f
        val titleH = cw * 0.11f
        val subH = cw * 0.07f
        val msgH = cw * 0.07f
        val btnH = cw * 0.13f
        val rows = (themes.size + 1) / 2
        val tileW = (cw - pdg * 2f - gap) / 2f
        val homeH = cw * 0.245f
        val fixed = pdg + titleH + subH + homeH + msgH + btnH + pdg + gap
        val tileH = min(tileW * 0.8f, (areaH * 0.95f - fixed) / rows - gap)
        val ch = fixed + rows * (tileH + gap)
        val c = beginCard(canvas, cw, ch)
        title(canvas, "Temalar", c.top + pdg + titleH * 0.7f, cw * 0.072f)
        textPaint.textSize = cw * 0.038f
        val info = "Yıldızların: ${profile.stars}"
        val iw = textPaint.measureText(info)
        val sr = textPaint.textSize * 0.48f
        val iy = c.top + pdg + titleH + subH * 0.45f
        val startX = c.centerX() - (iw + sr * 2.6f) / 2f
        drawStar(canvas, startX + sr, iy - textPaint.textSize * 0.34f, sr, Palette.gold)
        textPaint.textAlign = Paint.Align.LEFT
        textPaint.color = Palette.textSoft
        canvas.drawText(info, startX + sr * 2.6f, iy, textPaint)
        textPaint.textAlign = Paint.Align.CENTER
        var tileTop = c.top + pdg + titleH + subH + gap * 0.5f
        for ((i, t) in themes.withIndex()) {
            val tl = c.left + pdg + (i % 2) * (tileW + gap)
            val tt = tileTop + (i / 2) * (tileH + gap)
            val r = RectF().apply { set(tl, tt, tl + tileW, tt + tileH) }
            drawThemeTile(canvas, t, r)
            buttons.add(Btn(r) { onThemeTile(t) })
        }
        tileTop += rows * (tileH + gap)
        drawHomeSide(canvas, c.left + pdg, tileTop, cw - pdg * 2f, homeH, cw)
        tileTop += homeH
        drawPanelMsg(canvas, tileTop + msgH * 0.5f, cw - pdg * 2f, cw * 0.042f)
        val by = tileTop + msgH
        pill(canvas, RectF().apply { set(c.centerX() - cw * 0.25f, by, c.centerX() + cw * 0.25f, by + btnH) }, "Tamam", cw * 0.05f, true) {
            sounds?.play(Sounds.Fx.TAP); closePanel()
        }
    }

    /** "Evin yeri" seçimi: Otomatik (masadaki gibi) / Sağda / Solda */
    private fun drawHomeSide(canvas: Canvas, left: Float, top: Float, w: Float, h: Float, cw: Float) {
        textPaint.textAlign = Paint.Align.LEFT
        textPaint.color = Palette.text
        textPaint.textSize = cw * 0.044f
        canvas.drawText("Evin yeri", left, top + h * 0.2f, textPaint)
        textPaint.color = Palette.textSoft
        textPaint.textSize = cw * 0.032f
        val hint = when (profile.homeSide) {
            1 -> "Ev hep sağ altta"
            2 -> "Ev hep sol altta"
            else -> "Masadaki gibi: rakip tahtayı karşıdan görür"
        }
        canvas.drawText(hint, left, top + h * 0.38f, textPaint)
        val labels = arrayOf("Otomatik", "Sağda", "Solda")
        val segTop = top + h * 0.47f
        val segH = h * 0.42f
        val outer = RectF().apply { set(left, segTop, left + w, segTop + segH) }
        paint.color = Palette.board
        canvas.drawRoundRect(outer, segH / 2f, segH / 2f, paint)
        val sw = w / 3f
        for (i in 0..2) {
            val r = RectF().apply { set(left + i * sw + segH * 0.08f, segTop + segH * 0.08f, left + (i + 1) * sw - segH * 0.08f, segTop + segH * 0.92f) }
            val sel = profile.homeSide == i
            if (sel) {
                paint.color = Palette.button
                canvas.drawRoundRect(r, r.height() / 2f, r.height() / 2f, paint)
            }
            textPaint.textAlign = Paint.Align.CENTER
            textPaint.textSize = cw * 0.04f
            textPaint.color = if (sel) Palette.darker(Palette.button, 0.68f) else Palette.text
            canvas.drawText(labels[i], r.centerX(), r.centerY() + textPaint.textSize * 0.36f, textPaint)
            buttons.add(Btn(r) {
                if (profile.homeSide != i) {
                    profile.homeSide = i
                    profile.save()
                    sounds?.play(Sounds.Fx.TAP)
                    invalidate()
                }
            })
        }
        textPaint.textAlign = Paint.Align.CENTER
    }

    private fun drawThemeTile(canvas: Canvas, t: Theme, r: RectF) {
        val selectedTheme = t.id == profile.theme.id
        val unlocked = profile.isUnlocked(t)
        val rad = r.width() * 0.08f
        paint.color = Palette.board
        canvas.drawRoundRect(r, rad, rad, paint)
        if (selectedTheme) {
            strokePaint.color = Palette.accent
            strokePaint.strokeWidth = r.width() * 0.022f
            canvas.drawRoundRect(r, rad, rad, strokePaint)
        }
        val inset = r.width() * 0.06f
        val pl = r.left + inset
        val pt = r.top + inset
        val pr = r.right - inset
        val pb = r.top + r.height() * 0.66f
        paint.color = t.background
        tmp.set(pl, pt, pr, pb)
        canvas.drawRoundRect(tmp, rad * 0.7f, rad * 0.7f, paint)
        val saved = Palette.theme
        Palette.theme = t
        val w = (pr - pl) * 0.88f
        val h = min((pb - pt) * 0.86f, w * 0.62f)
        drawMiniBoard(canvas, (pl + pr) / 2f - w / 2f, (pt + pb) / 2f - h / 2f, w, h)
        Palette.theme = saved
        if (!unlocked) {
            paint.color = Palette.board
            paint.alpha = 120
            tmp.set(pl, pt, pr, pb)
            canvas.drawRoundRect(tmp, rad * 0.7f, rad * 0.7f, paint)
            paint.alpha = 255
        }
        val nameY = r.top + r.height() * 0.81f
        val statY = r.top + r.height() * 0.94f
        textPaint.textAlign = Paint.Align.LEFT
        textPaint.color = Palette.text
        textPaint.textSize = r.width() * 0.085f
        canvas.drawText(t.name, pl, nameY, textPaint)
        textPaint.textSize = r.width() * 0.065f
        when {
            selectedTheme -> { textPaint.color = Palette.accent; canvas.drawText("Seçili", pl, statY, textPaint) }
            unlocked -> { textPaint.color = Palette.textSoft; canvas.drawText("Kullan", pl, statY, textPaint) }
            else -> {
                val sr = textPaint.textSize * 0.5f
                drawStar(canvas, pl + sr, statY - textPaint.textSize * 0.34f, sr, Palette.gold)
                textPaint.color = if (profile.stars >= t.cost) Palette.gold else Palette.textSoft
                canvas.drawText("${t.cost} ile aç", pl + sr * 2.6f, statY, textPaint)
            }
        }
        textPaint.textAlign = Paint.Align.CENTER
    }

    private fun fitText(text: String, maxW: Float, size: Float): Float {
        textPaint.textSize = size
        val w = textPaint.measureText(text)
        return if (w <= maxW || w <= 0f) size else size * maxW / w
    }

    // =====================================================================
    // Panel yönetimi
    // =====================================================================

    private val panelClosable: Boolean
        get() = when (panel) {
            Panel.AI_SETUP, Panel.ONLINE_MENU, Panel.CODE_ENTRY, Panel.THEMES, Panel.RESULT, Panel.CONFIRM -> true
            else -> false
        }

    private fun showPanel(p: Panel) {
        panel = p
        panelAnim?.cancel()
        val from = if (panelT > 0f && p != Panel.NONE) 0.6f else panelT
        panelAnim = animateValue(200) { panelT = from + (1f - from) * it }
        updateBackState()
        invalidate()
    }

    fun closePanel(): Boolean {
        if (panel == Panel.NONE || !panelClosable) return false
        closePanelForce()
        return true
    }

    private fun closePanelForce() {
        panelAnim?.cancel()
        val from = panelT
        panelAnim = animateValue(160, onEnd = { if (panelT <= 0f) panel = Panel.NONE; updateBackState() }) {
            panelT = from * (1f - it)
        }
    }

    private fun updateBackState() {
        onBackStateChanged?.invoke(panel != Panel.NONE || screen == Screen.GAME)
    }

    fun onBack() {
        when {
            panel != Panel.NONE -> {
                if (panel == Panel.WAITING) {
                    stopOnline(); panel = Panel.ONLINE_MENU; invalidate()
                } else closePanel()
            }
            screen == Screen.GAME -> requestMenu()
        }
    }

    private fun onThemeTile(t: Theme) {
        if (t.id == profile.theme.id) return
        val wasUnlocked = profile.isUnlocked(t)
        if (profile.selectTheme(t)) {
            Palette.theme = profile.theme
            if (wasUnlocked) sounds?.play(Sounds.Fx.TAP)
            else {
                sounds?.play(Sounds.Fx.WIN, 0.7f)
                showPanelMsg("${t.name} teması açıldı!")
            }
            performHapticFeedback(HapticFeedbackConstants.CONFIRM)
            onThemeChanged?.invoke()
        } else {
            sounds?.play(Sounds.Fx.ILLEGAL, 0.7f)
            performHapticFeedback(HapticFeedbackConstants.REJECT)
            showPanelMsg("${t.cost - profile.stars} yıldız daha gerekli. Oyun kazanarak topla!", Palette.textSoft)
        }
        invalidate()
    }

    // =====================================================================
    // Oyun akışı
    // =====================================================================

    private fun randomOpening(): Pair<Int, Int> {
        var a: Int
        var b: Int
        do { a = 1 + Random.nextInt(6); b = 1 + Random.nextInt(6) } while (a == b)
        return Pair(a, b)
    }

    private fun startAi() {
        sounds?.play(Sounds.Fx.TAP)
        stopOnline()
        beginGame(Mode.AI, setupLevel, 1, keepScore = false)
    }

    private fun startLocal() {
        sounds?.play(Sounds.Fx.TAP)
        stopOnline()
        beginGame(Mode.LOCAL, Level.MEDIUM, 1, keepScore = false)
    }

    private fun beginGame(mode: Mode, level: Level, color: Int, keepScore: Boolean) {
        token++
        val (a, b) = randomOpening()
        game.start(mode, level, color, a, b, keepScore)
        resetUi()
        screen = Screen.GAME
        panel = Panel.NONE
        panelT = 0f
        updateBackState()
        announceOpening()
        saveGame()
        invalidate()
        postDelayed({ maybeAi() }, 900)
    }

    private fun announceOpening() {
        val starter = game.turn
        val who = when (game.mode) {
            Mode.LOCAL -> if (starter == 1) "Beyaz" else "Siyah"
            else -> if (starter == game.myColor) "Sen" else if (game.mode == Mode.AI) "Bilgisayar" else "Rakip"
        }
        val verb = if (who == "Sen") "başlıyorsun" else "başlıyor"
        showBanner("Açılış zarı: Beyaz ${game.openW} · Siyah ${game.openB} → $who $verb", 2600)
        info = "Büyük zarı atan başlar ve iki zarı birlikte oynar"
        sounds?.play(Sounds.Fx.DICE)
        autoSelect()
    }

    private fun resetUi() {
        selected = -100
        targets = emptyList()
        showState = null
        playing = false
        aiBusy = false
        animT = 1f
        rollingT = 1f
        oppDice = null
        endHandled = false
        earnedStars = 0
        rematchMe = false
        rematchThem = false
        info = ""
    }

    private fun resumeGame() {
        sounds?.play(Sounds.Fx.TAP)
        screen = Screen.GAME
        updateBackState()
        autoSelect()
        invalidate()
        postDelayed({ maybeAi() }, 500)
    }

    private fun replay() {
        sounds?.play(Sounds.Fx.TAP)
        beginGame(game.mode, game.level, game.myColor, keepScore = true)
    }

    private fun goMenu() {
        sounds?.play(Sounds.Fx.TAP)
        if (game.mode == Mode.ONLINE) {
            stopOnline()
            game.clear()
        }
        token++
        aiBusy = false
        playing = false
        showState = null
        screen = Screen.MENU
        panel = Panel.NONE
        panelT = 0f
        updateBackState()
        saveGame()
        invalidate()
    }

    private fun requestMenu() {
        if (game.mode == Mode.ONLINE && !game.isOver) {
            confirm("Oyundan Çık", "Çıkarsan oyunu kaybetmiş sayılırsın", "Çık") {
                ot?.resign()
                checkOver()
                goMenu()
            }
        } else goMenu()
    }

    private fun confirm(t: String, text: String, yes: String, action: () -> Unit) {
        confirmTitle = t
        confirmText = text
        confirmYes = yes
        confirmAction = action
        showPanel(Panel.CONFIRM)
    }

    private fun confirmResign() {
        confirm("Pes Et", "Hiç pul toplamadıysan mars sayılır", "Pes Et") {
            if (game.mode == Mode.ONLINE) ot?.resign()
            else game.resign(if (game.mode == Mode.LOCAL) game.turn else game.myColor)
            token++
            aiBusy = false
            checkOver()
        }
    }

    /** Dokunarak oynama mümkün mü (benim sıram, zar atılmış, animasyon yok)? */
    private fun canInteract(): Boolean =
        screen == Screen.GAME && game.myTurn && game.phase == Phase.MOVE && !playing && rollingT >= 1f

    private fun canRoll(): Boolean =
        screen == Screen.GAME && game.myTurn && game.phase == Phase.ROLL && !playing && rollingT >= 1f

    private fun rollMine() {
        if (!canRoll()) return
        val (a, b) = game.roll()
        ot?.sendRoll(a, b)
        sounds?.play(Sounds.Fx.DICE)
        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        rollingT = 0f
        val anim = animateValue(450, LinearInterpolator(), onEnd = { afterRoll() }) {
            rollingT = it
            if (it < 0.95f) rollFaces = intArrayOf(1 + Random.nextInt(6), 1 + Random.nextInt(6))
        }
        anim.hashCode()
        saveGame()
    }

    private fun afterRoll() {
        rollingT = 1f
        if (game.noMoves) {
            info = "Oynanacak hamle yok"
            showBanner("${game.d1}-${game.d2}: oynanacak hamle yok")
            val tk = token
            postDelayed({ if (tk == token && game.noMoves) finishMine() }, 1500)
        } else {
            info = "Pulunu seç, sonra gideceği haneye dokun"
            autoSelect()
        }
        invalidate()
    }

    private fun autoSelect() {
        selected = -100
        targets = emptyList()
        if (!canInteract()) return
        val froms = game.legal().map { it.from }.distinct()
        if (froms.size == 1) select(froms[0])
    }

    private fun select(from: Int) {
        selected = from
        targets = game.legal().filter { it.from == from }.map { it.to }.distinct()
    }

    private fun undoStep() {
        if (game.undoStep()) {
            sounds?.play(Sounds.Fx.MOVE, 0.6f)
            autoSelect()
            saveGame()
            invalidate()
        }
    }

    private fun finishMine() {
        if (game.finishTurn() == null) return
        sounds?.play(Sounds.Fx.TAP)
        selected = -100
        targets = emptyList()
        oppDice = null
        ot?.sendTurns()
        info = when (game.mode) {
            Mode.LOCAL -> (if (game.turn == 1) "Beyaz" else "Siyah") + " zar atsın"
            Mode.AI -> "Bilgisayarın sırası"
            Mode.ONLINE -> "Rakibin sırası"
        }
        saveGame()
        invalidate()
        postDelayed({ maybeAi() }, 400)
    }

    /** Kendi adımımı oynar (animasyonlu). */
    private fun playMine(step: Step) {
        val color = game.turn
        val before = game.state.copy()
        val (fx, fy) = posOf(before, color, step.from, false)
        val hitSomething = step.hit
        game.play(step)
        startSlide(fx, fy, game.state, color, step)
        sounds?.play(when {
            hitSomething -> Sounds.Fx.HIT
            step.to == 0 || step.to == 25 -> Sounds.Fx.OFF
            else -> Sounds.Fx.MOVE
        })
        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        if (game.isOver) {
            ot?.sendTurns()
            checkOver()
        } else {
            autoSelect()
            if (game.canFinish) info = "Hamlen bitti, Bitir'e bas"
        }
        saveGame()
        invalidate()
    }

    private fun startSlide(fx: Float, fy: Float, after: TState, color: Int, step: Step) {
        val (tx, ty) = posOf(after, color, step.to, true)
        animFromX = fx; animFromY = fy; animToX = tx; animToY = ty
        animColor = color
        val offCode = if (color == 1) 0 else 25
        animHideQ = if (step.to == offCode) 200 + color else qOf(step.to)
        animT = 0f
        animateValue(230) { animT = it }
    }

    /** Başkasının turunu (bilgisayar ya da online rakip) adım adım gösterir. */
    private fun playback(before: TState, color: Int, turn: Turn, done: () -> Unit) {
        playing = true
        showState = before.copy()
        showDice = Pair(turn.d1, turn.d2)
        showUsed = 0
        showColor = color
        selected = -100
        targets = emptyList()
        val tk = token
        val delay = 480L
        sounds?.play(Sounds.Fx.DICE)
        info = formatTurn(color, turn)
        if (turn.steps.isEmpty()) {
            postDelayed({
                if (tk != token) return@postDelayed
                playing = false; showState = null; done(); invalidate()
            }, 1400)
            invalidate()
            return
        }
        for ((i, s) in turn.steps.withIndex()) {
            postDelayed({
                if (tk != token) return@postDelayed
                val st = showState ?: return@postDelayed
                val (fx, fy) = posOf(st, color, s.from, false)
                val hitIt = (if (s.to in 1..24) st.pts[s.to] == -color else false)
                st.apply(color, s)
                showUsed = i + 1
                startSlide(fx, fy, st, color, s)
                sounds?.play(when {
                    hitIt -> Sounds.Fx.HIT
                    s.to == 0 || s.to == 25 -> Sounds.Fx.OFF
                    else -> Sounds.Fx.MOVE
                })
                invalidate()
            }, 650 + i * delay)
        }
        postDelayed({
            if (tk != token) return@postDelayed
            playing = false
            showState = null
            done()
            invalidate()
        }, 650 + turn.steps.size * delay + 250)
        invalidate()
    }

    private fun formatTurn(color: Int, t: Turn): String {
        val who = when (game.mode) {
            Mode.AI -> "Bilgisayar"
            Mode.ONLINE -> "Rakip"
            Mode.LOCAL -> if (color == 1) "Beyaz" else "Siyah"
        }
        if (t.steps.isEmpty()) return "$who: ${t.d1}-${t.d2} · oynayamadı"
        val parts = t.steps.joinToString(" ") { s ->
            val f = if (color == 1) s.from else 25 - s.from
            val to = if (color == 1) s.to else 25 - s.to
            val fs = if (f == 25) "bar" else f.toString()
            val ts = if (to == 0) "topla" else to.toString()
            "$fs/$ts"
        }
        return "$who: ${t.d1}-${t.d2} · $parts"
    }

    private fun maybeAi() {
        if (!game.aiTurn || aiBusy || playing || screen != Screen.GAME) return
        aiBusy = true
        val tk = token
        val color = game.turn
        if (game.phase == Phase.ROLL) game.roll()
        val st = game.state.copy()
        val d1 = game.d1
        val d2 = game.d2
        val level = game.level
        invalidate()
        Thread {
            val steps = try { ai.choose(st, color, d1, d2, level) } catch (e: Exception) { emptyList() }
            post {
                if (tk != token || !game.aiTurn) { aiBusy = false; return@post }
                val before = game.state.copy()
                val played = ArrayList<Step>()
                for (s in steps) {
                    val m = Rules.match(game.legal(), s.from, s.to) ?: break
                    played.add(m)
                    if (game.play(m)) break
                }
                if (!game.isOver) {
                    // Kalan zorunlu hamleler varsa (güvenlik) ilkini oyna
                    while (game.legal().isNotEmpty()) { val m = game.legal()[0]; played.add(m); if (game.play(m)) break }
                    if (!game.isOver) game.finishTurn()
                }
                saveGame()
                playback(before, color, Turn(d1, d2, played)) {
                    aiBusy = false
                    if (game.isOver) checkOver()
                    else {
                        info = "Sıra sende: zar at"
                    }
                }
            }
        }.start()
    }

    private fun checkOver() {
        if (!game.isOver || endHandled) { invalidate(); return }
        endHandled = true
        selected = -100
        targets = emptyList()
        val outcome = outcomeFor()
        earnedStars = profile.onGameEnd(game.mode, game.level, outcome, game.points)
        info = if (game.points >= 2 && game.reason == "bitti") "Mars!" else ""
        saveGame()
        val tk = token
        postDelayed({
            if (game.mode == Mode.LOCAL || outcome >= 0) sounds?.play(Sounds.Fx.WIN) else sounds?.play(Sounds.Fx.LOSE)
            if (tk == token && screen == Screen.GAME && game.isOver) showPanel(Panel.RESULT)
        }, 700)
        invalidate()
    }

    private fun requestRematch() {
        sounds?.play(Sounds.Fx.TAP)
        rematchMe = true
        ot?.rematch()
        invalidate()
    }

    // =====================================================================
    // Dokunma
    // =====================================================================

    /** Dokunulan yerin kodu: hane numarası, bar kodu, toplama kodu ya da -1. */
    private fun codeAt(x: Float, y: Float): Int {
        if (x < bL || x > bL + bW || y < bT || y > bT + bH) return -1
        val color = game.turn
        val inTray = if (homeLeft) x < leftX - frame * 0.5f else x >= trayX
        if (inTray) return if (color == 1) 0 else 25
        if (x >= barX && x < rightX) return if (color == 1) 25 else 0
        val top = y < bT + bH / 2f
        val q = if (homeLeft) {
            if (x < barX) {
                val i = ((x - leftX) / pointW).toInt().coerceIn(0, 5)
                if (top) 24 - i else 1 + i
            } else {
                val i = ((x - rightX) / pointW).toInt().coerceIn(0, 5)
                if (top) 18 - i else 7 + i
            }
        } else if (x < barX) {
            val i = ((x - leftX) / pointW).toInt().coerceIn(0, 5)
            if (top) 13 + i else 12 - i
        } else {
            val i = ((x - rightX) / pointW).toInt().coerceIn(0, 5)
            if (top) 19 + i else 6 - i
        }
        return if (bottomColor == 1) q else 25 - q
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked != MotionEvent.ACTION_DOWN) return true
        val x = event.x
        val y = event.y
        if (panel != Panel.NONE) {
            if (panelT < 0.6f) return true
            for (b in buttons.reversed()) {
                if (b.rect.contains(x, y)) { performClick(); b.action(); invalidate(); return true }
            }
            if (!panelCard.contains(x, y) && panelClosable) { sounds?.play(Sounds.Fx.TAP); closePanel() }
            return true
        }
        if (screen == Screen.GAME && hits(homeRect, x, y)) { performClick(); requestMenu(); return true }
        val sRect = if (screen == Screen.GAME) soundRect else homeRect
        if (hits(sRect, x, y)) {
            performClick()
            profile.soundOn = !profile.soundOn
            sounds?.enabled = profile.soundOn
            profile.save()
            sounds?.play(Sounds.Fx.TAP)
            invalidate()
            return true
        }
        if (hits(themeRect, x, y)) { performClick(); sounds?.play(Sounds.Fx.TAP); panelMsg = null; showPanel(Panel.THEMES); return true }
        for (b in buttons.reversed()) {
            if (b.rect.contains(x, y)) { performClick(); b.action(); invalidate(); return true }
        }
        if (screen != Screen.GAME) return true
        if (canRoll() && x >= bL && x <= bL + bW && y >= bT && y <= bT + bH) {
            performClick(); rollMine(); return true
        }
        if (!canInteract()) return true
        val code = codeAt(x, y)
        if (code < 0) { selected = -100; targets = emptyList(); invalidate(); return true }
        performClick()
        val legal = game.legal()
        if (selected != -100 && code in targets) {
            val step = Rules.match(legal, selected, code)
            if (step != null) { playMine(step); return true }
        }
        if (legal.any { it.from == code }) {
            select(code)
            sounds?.play(Sounds.Fx.TAP, 0.5f)
            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        } else {
            // Seçim yokken tek kaynaktan bu hedefe gidilebiliyorsa doğrudan oyna
            val direct = legal.filter { it.to == code }.map { it.from }.distinct()
            if (selected == -100 && direct.size == 1) {
                Rules.match(legal, direct[0], code)?.let { playMine(it); return true }
            }
            if (selected != -100) sounds?.play(Sounds.Fx.ILLEGAL, 0.5f)
            selected = -100
            targets = emptyList()
            autoSelect()
        }
        invalidate()
        return true
    }

    private fun hits(r: RectF, x: Float, y: Float): Boolean {
        hit.set(r)
        hit.inset(-r.width() * 0.15f, -r.height() * 0.2f)
        return hit.contains(x, y)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    // =====================================================================
    // Online
    // =====================================================================

    private val listener = object : OnlineTavla.Listener {
        override fun onWaiting(code: String?) {
            waitingCode = code
            waitingText = if (code != null) "Rakip bekleniyor..." else "Rakip aranıyor..."
            if (panel != Panel.WAITING) showPanel(Panel.WAITING)
            prefs?.edit()?.putString("online_code", ot?.code ?: "")?.apply()
            invalidate()
        }

        override fun onStart(newMatch: Boolean) {
            prefs?.edit()?.putString("online_code", ot?.code ?: "")?.apply()
            token++
            resetUi()
            endHandled = game.isOver
            screen = Screen.GAME
            panel = Panel.NONE
            panelT = 0f
            updateBackState()
            sounds?.play(Sounds.Fx.NOTIFY)
            if (game.turns.isEmpty()) {
                announceOpening()
                showBanner(
                    (if (newMatch) "Rakip geldi! " else "Rövanş! ") +
                        (if (game.myColor == 1) "Beyazsın" else "Siyahsın") +
                        " · Açılış ${game.openW}-${game.openB} → " + (if (game.turn == game.myColor) "sen başlıyorsun" else "rakip başlıyor"),
                    3200
                )
            } else info = if (game.myTurn) "Sıra sende" else "Rakibin sırası"
            invalidate()
        }

        override fun onRemoteTurn(turn: Turn, before: TState) {
            oppDice = null
            playback(before, -game.myColor, turn) {
                if (game.isOver) checkOver() else info = "Sıra sende: zar at"
            }
        }

        override fun onSync() {
            selected = -100
            targets = emptyList()
            checkOver()
            invalidate()
        }

        override fun onOpponentDice(d1: Int, d2: Int) {
            oppDice = Pair(d1, d2)
            sounds?.play(Sounds.Fx.DICE, 0.7f)
            info = "Rakip $d1-$d2 attı"
            invalidate()
        }

        override fun onResult() { checkOver() }

        override fun onRematch(me: Boolean, them: Boolean) {
            if (them && !rematchThem) {
                sounds?.play(Sounds.Fx.NOTIFY)
                showBanner("Rakibin rövanş istiyor")
            }
            rematchMe = me
            rematchThem = them
            invalidate()
        }

        override fun onConnection(ok: Boolean, opponentSilentMs: Long) {
            val changed = ok != netOk || (opponentSilentMs > 15_000) != (opponentSilent > 15_000) ||
                (opponentSilentMs > 15_000 && opponentSilentMs / 1000 != opponentSilent / 1000)
            netOk = ok
            if (ok) opponentSilent = opponentSilentMs
            if (changed) invalidate()
        }

        override fun onFail(message: String) {
            stopOnline()
            if (panel == Panel.WAITING || panel == Panel.NONE) {
                panel = if (screen == Screen.MENU || !game.active) Panel.ONLINE_MENU else Panel.NONE
                panelT = 1f
            }
            showPanelMsg(message, Palette.errorColor)
            updateBackState()
            invalidate()
        }

        override fun onRoomGone() {
            stopOnline()
            if (!game.isOver) showBanner("Oda kapandı")
            invalidate()
        }
    }

    private fun startOnline(start: (OnlineTavla) -> Unit) {
        stopOnline()
        val o = Online(FirebaseDb(Config.FIREBASE_URL), Config.GAME_KEY, profile.playerId)
        val c = OnlineTavla(o, game, { r -> post(r) }, listener) { playing || rollingT < 1f }
        ot = c
        netOk = true
        opponentSilent = 0
        start(c)
    }

    private fun stopOnline() {
        ot?.leave()
        ot = null
        prefs?.edit()?.remove("online_code")?.apply()
    }

    private fun hostRoom() {
        waitingCode = null
        waitingText = "Oda kuruluyor..."
        showPanel(Panel.WAITING)
        startOnline { it.host() }
    }

    private fun joinRoom(code: String) {
        waitingCode = null
        waitingText = "Odaya bağlanılıyor..."
        showPanel(Panel.WAITING)
        startOnline { it.join(code) }
    }

    private fun randomMatch() {
        waitingCode = null
        waitingText = "Rakip aranıyor..."
        showPanel(Panel.WAITING)
        startOnline { it.random() }
    }

    fun onHostDestroy() {
        token++
    }

    // =====================================================================
    // Yardımcılar
    // =====================================================================

    private fun saveGame() {
        prefs?.let { game.save(it) }
    }

    private fun animateValue(
        duration: Long,
        interpolator: TimeInterpolator = DecelerateInterpolator(),
        startDelay: Long = 0L,
        onEnd: (() -> Unit)? = null,
        update: (Float) -> Unit
    ): ValueAnimator {
        val anim = ValueAnimator.ofFloat(0f, 1f)
        anim.duration = duration
        anim.startDelay = startDelay
        anim.interpolator = interpolator
        anim.addUpdateListener {
            update(it.animatedValue as Float)
            invalidate()
        }
        if (onEnd != null) {
            anim.addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    onEnd()
                    invalidate()
                }
            })
        }
        anim.start()
        return anim
    }
}
