package com.example.homepet.character

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import com.airbnb.lottie.LottieCompositionFactory
import com.airbnb.lottie.LottieDrawable
import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

interface CharacterAnimationRenderer {
    interface Listener { fun onInvalidate(); fun onComplete() }
    val isReady: Boolean
    fun load(def: AnimationDef, dir: File, listener: Listener)
    fun play()
    fun pause()
    fun resume()
    fun restart()
    fun draw(canvas: Canvas, dest: RectF)   // drawn fitted, bottom-centre aligned inside dest
    fun release()
}

object RenderUtil {
    val IO: ExecutorService = Executors.newSingleThreadExecutor()

    fun fit(sw: Float, sh: Float, dest: RectF, out: RectF) {
        if (sw <= 0f || sh <= 0f) { out.set(dest); return }
        val sc = minOf(dest.width() / sw, dest.height() / sh)
        val w = sw * sc; val h = sh * sc
        out.set(dest.centerX() - w / 2, dest.bottom - h, dest.centerX() + w / 2, dest.bottom)
    }

    fun decodeScaled(f: File, maxDim: Int): Bitmap? = try {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, o)
        var s = 1
        while (o.outWidth / s > maxDim * 2 || o.outHeight / s > maxDim * 2) s *= 2
        BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = s })
    } catch (e: Exception) { null }
}

/** PNG frame sequences and sprite sheets. Frames are decoded off the main thread into a size-bounded cache. */
class PngAnimationRenderer : CharacterAnimationRenderer {
    private val main = Handler(Looper.getMainLooper())
    private var def: AnimationDef? = null
    private var dir: File? = null
    private var listener: CharacterAnimationRenderer.Listener? = null
    private var order = IntArray(0)
    private var pos = 0
    private var playing = false
    private var wantPlay = false
    private var released = false
    @Volatile private var ready = false
    @Volatile private var sheet: Bitmap? = null
    private var last: Bitmap? = null
    private val loading = HashSet<Int>()
    private val fit = RectF()
    private val src = Rect()
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val cache = object : LruCache<Int, Bitmap>(12 * 1024 * 1024) {
        override fun sizeOf(key: Int, value: Bitmap): Int = value.byteCount
    }

    override val isReady: Boolean get() = ready

    private val tick = object : Runnable {
        override fun run() {
            val d = def ?: return
            if (!playing || released || order.isEmpty()) return
            var next = pos + 1
            if (next >= order.size) {
                if (d.loop) next = 0 else { playing = false; listener?.onComplete(); return }
            }
            pos = next
            prefetch()
            listener?.onInvalidate()
            main.postDelayed(this, FrameMath.frameDelayMs(d))
        }
    }

    override fun load(def: AnimationDef, dir: File, listener: CharacterAnimationRenderer.Listener) {
        this.def = def; this.dir = dir; this.listener = listener
        order = FrameMath.playbackOrder(def)
        if (order.isEmpty()) return
        RenderUtil.IO.execute {
            try {
                if (def.type == PngType.SPRITESHEET) sheet = BitmapFactory.decodeFile(File(dir, def.sheet!!.file).path)
                else decodeInto(order[0])
            } catch (_: Exception) {}
            main.post {
                if (released) return@post
                ready = if (def.type == PngType.SPRITESHEET) sheet != null else cache.get(order[0]) != null
                if (ready && wantPlay) start()
                listener.onInvalidate()
            }
        }
    }

    private fun decodeInto(idx: Int) {
        val d = def ?: return
        val b = RenderUtil.decodeScaled(File(dir!!, d.frames[idx]), 512)
        if (b != null && !released) cache.put(idx, b)
    }

    private fun prefetch() {
        val d = def ?: return
        if (d.type == PngType.SPRITESHEET || order.isEmpty()) return
        for (k in 0..2) {
            val idx = order[(pos + k) % order.size]
            if (cache.get(idx) == null && loading.add(idx)) RenderUtil.IO.execute {
                try { decodeInto(idx) } catch (_: Exception) {}
                main.post { loading.remove(idx); if (!released) listener?.onInvalidate() }
            }
        }
    }

    private fun start() {
        val d = def ?: return
        playing = true
        main.removeCallbacks(tick)
        prefetch()
        if (order.size > 1) main.postDelayed(tick, FrameMath.frameDelayMs(d))
        else if (!d.loop) main.post { if (playing && !released) { playing = false; listener?.onComplete() } }
    }

    override fun play() { pos = 0; wantPlay = true; if (ready) start() }
    override fun pause() { wantPlay = false; playing = false; main.removeCallbacks(tick) }
    override fun resume() {
        wantPlay = true
        val d = def ?: return
        if (ready && !playing) { if (!d.loop && pos >= order.size - 1) pos = 0; start() }
    }
    override fun restart() { pos = 0; wantPlay = true; if (ready) start() }

    override fun draw(canvas: Canvas, dest: RectF) {
        val d = def ?: return
        if (order.isEmpty()) return
        val idx = order[pos.coerceIn(0, order.size - 1)]
        if (d.type == PngType.SPRITESHEET) {
            val sh = sheet ?: return
            val s = d.sheet ?: return
            val r = FrameMath.sheetRect(s, idx)
            src.set(r[0], r[1], r[2], r[3])
            RenderUtil.fit(s.frameWidth.toFloat(), s.frameHeight.toFloat(), dest, fit)
            canvas.drawBitmap(sh, src, fit, paint)
        } else {
            val b = cache.get(idx) ?: last ?: return
            last = b
            RenderUtil.fit(b.width.toFloat(), b.height.toFloat(), dest, fit)
            canvas.drawBitmap(b, null, fit, paint)
        }
    }

    override fun release() {
        released = true; playing = false; wantPlay = false
        main.removeCallbacks(tick)
        cache.evictAll(); sheet = null; last = null; listener = null; ready = false
    }
}

/** Lottie JSON animations drawn through a LottieDrawable. */
class LottieAnimationRenderer : CharacterAnimationRenderer {
    private val main = Handler(Looper.getMainLooper())
    private val drawable = LottieDrawable()
    private var listener: CharacterAnimationRenderer.Listener? = null
    private var released = false
    private var wantPlay = false
    private var suppressEnd = false
    @Volatile private var ready = false
    private val fit = RectF()
    override val isReady: Boolean get() = ready

    // Drawable keeps its callback weakly, so we hold it in a field.
    private val cb = object : Drawable.Callback {
        override fun invalidateDrawable(who: Drawable) { listener?.onInvalidate() }
        override fun scheduleDrawable(who: Drawable, what: Runnable, whenMs: Long) {}
        override fun unscheduleDrawable(who: Drawable, what: Runnable) {}
    }

    override fun load(def: AnimationDef, dir: File, listener: CharacterAnimationRenderer.Listener) {
        this.listener = listener
        drawable.callback = cb
        drawable.setRepeatCount(if (def.loop) LottieDrawable.INFINITE else 0)
        drawable.setSpeed(def.speed)
        drawable.addAnimatorListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                if (!def.loop && !released && !suppressEnd) listener.onComplete()
            }
        })
        RenderUtil.IO.execute {
            val res = try { LottieCompositionFactory.fromJsonInputStreamSync(File(dir, def.file ?: "").inputStream(), null) }
            catch (e: Exception) { null }
            main.post {
                if (released) return@post
                val comp = res?.value
                if (comp != null) {
                    drawable.setComposition(comp)
                    ready = true
                    if (wantPlay) drawable.playAnimation()
                    listener.onInvalidate()
                }
            }
        }
    }

    override fun play() { wantPlay = true; if (ready) restart() }
    override fun pause() { wantPlay = false; if (ready) drawable.pauseAnimation() }
    override fun resume() {
        wantPlay = true
        if (!ready) return
        if (!drawable.isAnimating && drawable.progress >= 1f) restart() else drawable.resumeAnimation()
    }
    override fun restart() {
        wantPlay = true
        if (!ready) return
        suppressEnd = true; drawable.cancelAnimation(); suppressEnd = false
        drawable.setProgress(0f)
        drawable.playAnimation()
    }

    override fun draw(canvas: Canvas, dest: RectF) {
        val c = drawable.composition ?: return
        RenderUtil.fit(c.bounds.width().toFloat(), c.bounds.height().toFloat(), dest, fit)
        drawable.setBounds(fit.left.toInt(), fit.top.toInt(), fit.right.toInt(), fit.bottom.toInt())
        drawable.draw(canvas)
    }

    override fun release() {
        released = true; ready = false
        suppressEnd = true
        try { drawable.cancelAnimation(); drawable.clearComposition() } catch (_: Exception) {}
        listener = null
    }
}
