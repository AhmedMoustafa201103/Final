package com.example.homepet.ui

import android.Manifest
import android.app.Application
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.filled.LibraryBooks
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.homepet.OverlayFailure
import com.example.homepet.PetService
import com.example.homepet.R
import com.example.homepet.character.CharacterManifest
import com.example.homepet.character.CharacterRepository
import com.example.homepet.ui.components.MimoButton
import com.example.homepet.ui.components.MimoButtonStyle
import com.example.homepet.ui.components.MimoStatusIndicator
import com.example.homepet.ui.components.OverlayStatus
import com.example.homepet.ui.theme.Spacing
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

/** Reads REAL state (permission, PetService.running, active character); starts/stops the existing service. */
class HomeViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = CharacterRepository.create(app)
    data class State(val status: OverlayStatus = OverlayStatus.INACTIVE, val character: CharacterManifest? = null, val dir: File? = null)
    private val _s = MutableStateFlow(State())
    val state = _s.asStateFlow()
    private var pendingSince = 0L
    private var loadedKey: String? = null

    fun refresh() {
        val ctx = getApplication<Application>()
        val perm = Settings.canDrawOverlays(ctx)
        val running = PetService.running          // true only while the overlay view is attached to WindowManager
        if (running) pendingSince = 0L
        val now = SystemClock.elapsedRealtime()
        val status = when {
            !perm -> OverlayStatus.PERMISSION_REQUIRED          // never granted, or revoked while Mimo was running
            running -> OverlayStatus.ACTIVE
            PetService.failure == OverlayFailure.WINDOW_ERROR -> OverlayStatus.ERROR
            pendingSince != 0L && now - pendingSince < 4000 -> OverlayStatus.STARTING
            pendingSince != 0L -> OverlayStatus.ERROR
            else -> OverlayStatus.INACTIVE
        }
        val id = repo.activeId
        val key = "$id:" + (id?.let { File(repo.dir(it), "character.json").lastModified() } ?: 0L)
        var ch = _s.value.character
        if (key != loadedKey) { ch = id?.let { repo.load(it) }; loadedKey = key }
        _s.value = State(status, ch, ch?.let { repo.dir(it.id) })
    }

    fun activate() {
        val ctx = getApplication<Application>()
        if (!Settings.canDrawOverlays(ctx)) {
            ctx.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        pendingSince = SystemClock.elapsedRealtime()
        PetService.failure = OverlayFailure.NONE
        ctx.startForegroundService(Intent(ctx, PetService::class.java).setAction("START"))
        refresh()
    }

    fun deactivate() {
        val ctx = getApplication<Application>()
        pendingSince = 0L
        PetService.failure = OverlayFailure.NONE
        ctx.stopService(Intent(ctx, PetService::class.java))
        refresh()
    }
}

@Composable
fun HomeScreen(onOpenLibrary: () -> Unit, onOpenSettings: () -> Unit, vm: HomeViewModel = viewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val owner = LocalLifecycleOwner.current
    val ctx = LocalContext.current
    LaunchedEffect(owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { while (true) { vm.refresh(); delay(700) } }
    }
    val notif = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { vm.activate() }
    val onMain: () -> Unit = {
        if (s.status == OverlayStatus.ACTIVE || s.status == OverlayStatus.STARTING) vm.deactivate()
        else if (Build.VERSION.SDK_INT >= 33 && Settings.canDrawOverlays(ctx) &&
            ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) notif.launch(Manifest.permission.POST_NOTIFICATIONS)
        else vm.activate()
    }
    val on = s.status == OverlayStatus.ACTIVE || s.status == OverlayStatus.STARTING
    val mainLabel = when {
        on -> stringResource(R.string.home_deactivate)
        s.status == OverlayStatus.PERMISSION_REQUIRED -> stringResource(R.string.home_grant_permission)
        else -> stringResource(R.string.home_activate)
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = Spacing.xl, vertical = Spacing.lg)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.app_name), style = MaterialTheme.typography.displaySmall)
                Text(stringResource(R.string.home_subtitle), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(onClick = onOpenSettings) { Icon(Icons.Outlined.Settings, stringResource(R.string.nav_settings)) }
        }
        Spacer(Modifier.height(Spacing.xl))
        Showcase(s.character, s.dir)
        Text(s.character?.name ?: stringResource(R.string.home_builtin_pet), Modifier.fillMaxWidth().padding(top = Spacing.md),
            style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Spacer(Modifier.height(Spacing.lg))
        MimoStatusIndicator(s.status)
        Spacer(Modifier.height(Spacing.lg))
        MimoButton(mainLabel, onMain, Modifier.fillMaxWidth().height(56.dp),
            style = if (on) MimoButtonStyle.TONAL else MimoButtonStyle.FILLED, icon = Icons.Filled.PowerSettingsNew)
        Spacer(Modifier.height(Spacing.lg))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
            MimoButton(stringResource(R.string.home_quick_library), onOpenLibrary, Modifier.weight(1f), MimoButtonStyle.OUTLINED, Icons.Filled.LibraryBooks)
            MimoButton(stringResource(R.string.home_quick_settings), onOpenSettings, Modifier.weight(1f), MimoButtonStyle.OUTLINED, Icons.Outlined.Settings)
        }
    }
}

@Composable
private fun Showcase(character: CharacterManifest?, dir: File?) {
    val cs = MaterialTheme.colorScheme
    val a = cs.primary.copy(alpha = 0.10f)
    val b = cs.secondary.copy(alpha = 0.14f)
    Box(
        Modifier.fillMaxWidth().height(280.dp).clip(RoundedCornerShape(28.dp)).background(cs.primaryContainer.copy(alpha = 0.45f)),
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.fillMaxSize()) {
            drawCircle(a, size.minDimension * 0.45f, Offset(size.width * 0.82f, size.height * 0.15f))
            drawCircle(b, size.minDimension * 0.35f, Offset(size.width * 0.12f, size.height * 0.88f))
        }
        PetPreview(character, dir, Modifier.size(220.dp))
    }
}
