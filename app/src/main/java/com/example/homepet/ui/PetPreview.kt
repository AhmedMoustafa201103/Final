package com.example.homepet.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.RectF
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.example.homepet.PetTheme
import com.example.homepet.PetView
import com.example.homepet.character.AnimationDef
import com.example.homepet.character.AnimationRegistry
import com.example.homepet.character.CharacterAnimationRenderer
import com.example.homepet.character.CharacterController
import com.example.homepet.character.CharacterManifest
import com.example.homepet.character.RenderUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File

/** Shows the character exactly as the overlay draws it (same PetView + CharacterController). */
@Composable
fun PetPreview(manifest: CharacterManifest?, dir: File?, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val theme = remember { PetTheme.load(ctx) }
    var view by remember { mutableStateOf<PetView?>(null) }
    AndroidView(
        modifier = modifier,
        factory = { c -> PetView(c).apply { this.theme = theme; character = CharacterController(this); view = this } },
        update = { v ->
            val key = manifest?.let { it to dir }
            if (v.tag != key) { v.tag = key; v.character?.setCharacter(manifest, dir) }
        },
        onRelease = { it.character?.release() }
    )
    LaunchedEffect(view) {      // gentle idle motion for the built-in vector pet
        val v = view ?: return@LaunchedEffect
        while (true) { delay(33); v.t += 1f; v.invalidate() }
    }
}

@Composable
fun rememberPreviewBitmap(dir: File, rel: String?, maxDim: Int): ImageBitmap? =
    produceState<ImageBitmap?>(null, dir, rel) {
        value = withContext(Dispatchers.IO) { rel?.let { RenderUtil.decodeScaled(File(dir, it), maxDim)?.asImageBitmap() } }
    }.value

/** Plain View that plays ONE animation with the real PNG/Lottie renderer. */
class PreviewHostView(ctx: Context) : View(ctx), CharacterAnimationRenderer.Listener {
    var renderer: CharacterAnimationRenderer? = null
    private val dest = RectF()
    fun show(def: AnimationDef, reg: AnimationRegistry) {
        renderer?.release()
        renderer = reg.createRenderer(def)?.also { it.load(def, reg.dir, this); it.play() }
        invalidate()
    }
    fun stop() { renderer?.release(); renderer = null; invalidate() }
    override fun onInvalidate() { invalidate() }
    override fun onComplete() {}
    override fun onDraw(c: Canvas) {
        dest.set(16f, 16f, width - 16f, height - 16f)
        renderer?.takeIf { it.isReady }?.draw(c, dest)
    }
}

class PreviewHandle {
    internal var view: PreviewHostView? = null
    fun play() { view?.renderer?.resume() }
    fun pause() { view?.renderer?.pause() }
    fun restart() { view?.renderer?.restart() }
}

@Composable
fun AnimationPreview(def: AnimationDef?, manifest: CharacterManifest, dir: File, handle: PreviewHandle, modifier: Modifier = Modifier) {
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val ob = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_PAUSE) handle.pause() }
        owner.lifecycle.addObserver(ob)
        onDispose { owner.lifecycle.removeObserver(ob) }
    }
    AndroidView(
        modifier = modifier,
        factory = { c -> PreviewHostView(c).also { handle.view = it } },
        update = { v ->
            val key = def?.copy(name = "")
            if (v.tag != key) {
                v.tag = key
                if (def == null) v.stop() else v.show(def, AnimationRegistry(manifest, dir))
            }
        },
        onRelease = { it.stop(); if (handle.view === it) handle.view = null }
    )
}
