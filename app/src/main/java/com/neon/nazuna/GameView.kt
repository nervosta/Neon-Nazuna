package com.neon.nazuna

import android.content.Context
import android.graphics.*
import android.view.Choreographer
import android.view.MotionEvent
import android.view.View
import kotlin.math.*

/**
 * NEON NAZUNA — вид сверху, карта-картинка, камера за игроком,
 * виртуальный джойстик, рывок (dash) со шлейфом и полоска здоровья.
 *
 * Графика берётся из app/src/main/assets:
 *   map.png            — карта
 *   player_idle.png    — стойка
 *   player_run.png     — бег
 *   player_dash.png    — рывок
 * Спрайты смотрят вправо. Если файлов нет, рисуются заглушки.
 */
class GameView(context: Context) : View(context), Choreographer.FrameCallback {

    // ---------- настройки ----------
    private val MAP_SCALE = 2f
    private val MAP_SPAWN_X = 0.5f          // доля ширины карты
    private val MAP_SPAWN_Y = 0.5f          // доля высоты карты
    private val SPEED = 280f                // px/сек на экране
    private val DASH_SPEED = 900f
    private val DASH_TIME = 0.18f
    private val DASH_COOLDOWN = 1.0f
    private val MAX_HP = 100

    // ---------- состояние ----------
    private var mapBmp: Bitmap? = null
    private var idleBmp: Bitmap? = null
    private var runBmp: Bitmap? = null
    private var dashBmp: Bitmap? = null
    private var animT = 0f
    private var moving = false
    private var mapReady = false
    private var mapW = 4000f
    private var mapH = 4000f

    private var px = 0f
    private var py = 0f
    private var hp = MAX_HP
    private var facing = 1f

    private var dashLeft = 0f
    private var dashCd = 0f
    private var dashDx = 0f
    private var dashDy = 0f

    private class Ghost(var x: Float, var y: Float, var life: Float)
    private val ghosts = ArrayList<Ghost>()

    // джойстик
    private var joyId = -1
    private var joyCx = 0f; private var joyCy = 0f
    private var joyX = 0f; private var joyY = 0f
    private var inX = 0f; private var inY = 0f
    private var dashId = -1

    private var last = 0L
    private var running = false

    // ---------- кисти ----------
    private val neon = Color.rgb(168, 85, 247)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { isFilterBitmap = false } // чёткие пиксели
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }

    init {
        loadAssets()
    }

    private fun loadAssets() {
        try {
            context.assets.open("map.png").use { mapBmp = BitmapFactory.decodeStream(it) }
        } catch (e: Exception) {
            mapBmp = null
        }
        mapBmp?.let {
            mapW = it.width * MAP_SCALE
            mapH = it.height * MAP_SCALE
        } ?: run {
            // заглушка: сетка
            mapW = 4000f; mapH = 4000f
            System.err.println("Не удалось загрузить карту")
        }
        idleBmp = loadBmp("player_idle.png")
        runBmp = loadBmp("player_run.png")
        dashBmp = loadBmp("player_dash.png")
        px = mapW * MAP_SPAWN_X
        py = mapH * MAP_SPAWN_Y
        mapReady = true
    }

    private fun loadBmp(name: String): Bitmap? = try {
        context.assets.open(name).use { BitmapFactory.decodeStream(it) }
    } catch (e: Exception) { null }

    fun start() {
        if (running) return
        running = true
        last = 0L
        Choreographer.getInstance().postFrameCallback(this)
    }

    fun stop() {
        running = false
        Choreographer.getInstance().removeFrameCallback(this)
    }

    // ---------- цикл ----------
    override fun doFrame(frameTimeNanos: Long) {
        if (!running) return
        val dt = if (last == 0L) 0f else min((frameTimeNanos - last) / 1e9f, 0.05f)
        last = frameTimeNanos
        update(dt)
        invalidate()
        Choreographer.getInstance().postFrameCallback(this)
    }

    // ---------- логика ----------
    private fun update(dt: Float) {
        if (dashCd > 0f) dashCd -= dt
        animT += dt
        moving = hypot(inX, inY) > 0.1f

        if (dashLeft > 0f) {
            dashLeft -= dt
            movePlayer(dashDx * DASH_SPEED * dt, dashDy * DASH_SPEED * dt)
            ghosts.add(Ghost(px, py, 0.35f))
        } else {
            movePlayer(inX * SPEED * dt, inY * SPEED * dt)
        }

        val it = ghosts.iterator()
        while (it.hasNext()) {
            val g = it.next()
            g.life -= dt
            if (g.life <= 0f) it.remove()
        }
    }

    private fun movePlayer(dx: Float, dy: Float) {
        if (!mapReady) return
        px = (px + dx).coerceIn(0f, mapW)
        py = (py + dy).coerceIn(0f, mapH)
        if (dx > 1f) facing = 1f else if (dx < -1f) facing = -1f
    }

    private fun startDash() {
        if (dashCd > 0f || dashLeft > 0f) return
        var dx = inX; var dy = inY
        if (hypot(dx, dy) < 0.1f) { dx = facing; dy = 0f }
        val l = hypot(dx, dy)
        dashDx = dx / l; dashDy = dy / l
        dashLeft = DASH_TIME
        dashCd = DASH_COOLDOWN
    }

    /** Нанести урон игроку (для будущих врагов/ловушек). */
    fun damage(amount: Int) { hp = (hp - amount).coerceIn(0, MAX_HP) }

    // ---------- отрисовка ----------
    override fun onDraw(c: Canvas) {
        c.drawColor(Color.rgb(16, 13, 25))   // #100d19
        drawBackground(c)
        drawDashEffects(c)
        drawPlayer(c)
        drawHealth(c)
        drawControls(c)
    }

    private fun camX() = px - width / 2f
    private fun camY() = py - height / 2f

    private fun drawBackground(c: Canvas) {
        val cx = camX(); val cy = camY()
        val bmp = mapBmp
        if (bmp != null) {
            val src = Rect(0, 0, bmp.width, bmp.height)
            val dst = RectF(-cx, -cy, -cx + mapW, -cy + mapH)
            c.drawBitmap(bmp, src, dst, paint)
        } else {
            paint.style = Paint.Style.FILL
            paint.color = Color.rgb(30, 22, 52)
            c.drawRect(-cx, -cy, -cx + mapW, -cy + mapH, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 2f
            paint.color = Color.argb(80, 168, 85, 247)
            var gx = 0f
            while (gx <= mapW) { c.drawLine(gx - cx, -cy, gx - cx, mapH - cy, paint); gx += 200f }
            var gy = 0f
            while (gy <= mapH) { c.drawLine(-cx, gy - cy, mapW - cx, gy - cy, paint); gy += 200f }
        }
    }

    private fun playerH() = height * 0.12f

    /** Рисует спрайт: sx,sy — точка под ногами; pivot — доля ширины, к которой привязан персонаж. */
    private fun drawSprite(c: Canvas, bmp: Bitmap?, sx: Float, sy: Float,
                           alpha: Int, tint: Boolean, pivot: Float = 0.5f,
                           squash: Float = 1f, tilt: Float = 0f) {
        paint.style = Paint.Style.FILL
        paint.alpha = alpha
        val h = playerH() * squash
        if (bmp != null) {
            val w = playerH() * bmp.width / bmp.height
            c.save()
            c.scale(facing, 1f, sx, sy)
            c.rotate(tilt, sx, sy)
            if (tint) paint.colorFilter = PorterDuffColorFilter(neon, PorterDuff.Mode.SRC_ATOP)
            c.drawBitmap(bmp, null, RectF(sx - w * pivot, sy - h, sx + w * (1 - pivot), sy), paint)
            paint.colorFilter = null
            c.restore()
        } else {
            paint.color = if (tint) neon else Color.rgb(230, 200, 240)
            paint.alpha = alpha
            c.drawRoundRect(RectF(sx - 14, sy - h, sx + 14, sy), 8f, 8f, paint)
        }
        paint.alpha = 255
    }

    private fun drawDashEffects(c: Canvas) {
        val cx = camX(); val cy = camY()
        for (g in ghosts) {
            val a = (g.life / 0.35f * 140).toInt().coerceIn(0, 255)
            drawSprite(c, runBmp ?: idleBmp, g.x - cx + 0f, g.y - cy + playerH() / 2, a, true)
        }
    }

    private fun drawPlayer(c: Canvas) {
        val sx = width / 2f
        val sy = height / 2f + playerH() / 2
        // тень
        paint.style = Paint.Style.FILL
        paint.color = Color.argb(90, 0, 0, 0)
        c.drawOval(RectF(sx - playerH() * 0.3f, sy - 6f, sx + playerH() * 0.3f, sy + 8f), paint)

        when {
            dashLeft > 0f ->
                // у спрайта рывка слева «линии скорости», тело примерно на 70% ширины
                drawSprite(c, dashBmp ?: runBmp, sx, sy, 255, false, pivot = 0.70f)
            moving -> {
                // одного кадра бега нет, поэтому покачиваем: подскок + наклон
                val bob = abs(sin(animT * 12f))
                drawSprite(c, runBmp ?: idleBmp, sx, sy - bob * 6f, 255, false,
                    tilt = sin(animT * 12f) * 3f)
            }
            else -> {
                // дыхание в стойке
                val breath = 1f + sin(animT * 3f) * 0.015f
                drawSprite(c, idleBmp, sx, sy, 255, false, squash = breath)
            }
        }
    }

    private fun drawHealth(c: Canvas) {
        val x = 24f; val y = 24f; val w = 440f; val h = 110f
        paint.style = Paint.Style.FILL
        paint.color = Color.argb(200, 16, 13, 25)
        c.drawRoundRect(RectF(x, y, x + w, y + h), 24f, 24f, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 4f
        paint.color = neon
        c.drawRoundRect(RectF(x, y, x + w, y + h), 24f, 24f, paint)

        // аватар
        idleBmp?.let {
            // голова и плечи: верхняя половина спрайта
            val src = Rect(0, 0, it.width, (it.height * 0.45f).toInt())
            val dw = 70f; val dh = dw * src.height() / src.width()
            c.drawBitmap(it, src, RectF(x + 14, y + (h - dh) / 2, x + 14 + dw, y + (h + dh) / 2), paint)
        }

        text.textSize = 28f
        text.typeface = Typeface.DEFAULT_BOLD
        c.drawText("ЗДОРОВЬЕ", x + 100, y + 38, text)

        val bx = x + 100; val by = y + 52; val bw = w - 124; val bh = 22f
        paint.style = Paint.Style.FILL
        paint.color = Color.argb(90, 168, 85, 247)
        c.drawRoundRect(RectF(bx, by, bx + bw, by + bh), 11f, 11f, paint)
        paint.color = neon
        c.drawRoundRect(RectF(bx, by, bx + bw * hp / MAX_HP, by + bh), 11f, 11f, paint)

        text.textSize = 24f
        text.typeface = Typeface.DEFAULT
        c.drawText("$hp/$MAX_HP", bx, y + h - 12, text)
    }

    private fun drawControls(c: Canvas) {
        val r = 110f
        val bx = 40f + r; val by = height - 40f - r
        if (joyId == -1) { joyCx = bx; joyCy = by; joyX = bx; joyY = by }

        paint.style = Paint.Style.STROKE; paint.strokeWidth = 4f
        paint.color = Color.argb(120, 220, 200, 255)
        c.drawCircle(joyCx, joyCy, r, paint)
        paint.style = Paint.Style.FILL
        paint.color = Color.argb(170, 200, 170, 255)
        c.drawCircle(joyX, joyY, 44f, paint)

        // кнопка рывка
        val dx = width - 40f - 80f; val dy = height - 40f - 80f
        paint.color = if (dashCd > 0f) Color.argb(110, 168, 85, 247) else neon
        c.drawCircle(dx, dy, 80f, paint)
        text.textSize = 26f
        text.typeface = Typeface.DEFAULT_BOLD
        text.textAlign = Paint.Align.CENTER
        c.drawText("РЫВОК", dx, dy + 9f, text)
        text.textAlign = Paint.Align.LEFT
    }

    // ---------- ввод (мультитач) ----------
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val idx = e.actionIndex
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val x = e.getX(idx); val y = e.getY(idx); val id = e.getPointerId(idx)
                if (x > width / 2f) {
                    dashId = id
                    startDash()
                } else if (joyId == -1) {
                    joyId = id
                    joyCx = x; joyCy = y
                    joyX = x; joyY = y
                }
            }
            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until e.pointerCount) {
                    if (e.getPointerId(i) == joyId) updateJoy(e.getX(i), e.getY(i))
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_CANCEL -> {
                val id = e.getPointerId(idx)
                if (id == joyId) { joyId = -1; inX = 0f; inY = 0f }
                if (id == dashId) dashId = -1
            }
        }
        return true
    }

    private fun updateJoy(x: Float, y: Float) {
        val r = 110f
        var dx = x - joyCx; var dy = y - joyCy
        val d = hypot(dx, dy)
        if (d > r) { dx = dx / d * r; dy = dy / d * r }
        joyX = joyCx + dx; joyY = joyCy + dy
        inX = dx / r; inY = dy / r
    }
}
