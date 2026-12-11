package com.example.homepet.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.homepet.IconScanService
import com.example.homepet.OverlayFailure
import com.example.homepet.PetService
import com.example.homepet.PetTheme
import com.example.homepet.R
import com.example.homepet.feature.FeaturePrefs
import com.example.homepet.World
import com.example.homepet.KeyboardDetection
import com.example.homepet.feature.MusicAccess
import com.example.homepet.icons.A11yStatus
import com.example.homepet.icons.IconDebug
import com.example.homepet.character.RenderUtil
import com.example.homepet.ui.components.MimoButton
import com.example.homepet.ui.components.MimoButtonStyle
import com.example.homepet.ui.components.MimoCard
import com.example.homepet.ui.components.MimoSectionHeader
import com.example.homepet.ui.components.MimoTag
import com.example.homepet.ui.components.MimoThemeSelector
import com.example.homepet.ui.components.MimoTopBar
import com.example.homepet.ui.components.rememberResumeKey
import com.example.homepet.ui.theme.Spacing
import com.example.homepet.ui.theme.ThemeMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

/** Built-in pet look file (theme.json): same validation + storage as the old main screen. */
class SettingsViewModel(private val app: Application) : AndroidViewModel(app) {
    private fun read() = try { PetTheme.load(app).name } catch (_: Exception) { "?" }
    private val _look = MutableStateFlow(read())
    val look = _look.asStateFlow()

    fun applyFile(uri: Uri, onMsg: (String) -> Unit) {
        RenderUtil.IO.execute {
            try {
                val text = app.contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() }
                val th = PetTheme.parse(text)                       // validate before saving
                File(app.filesDir, "theme.json").writeText(text)
                _look.value = th.name
                PetService.reloadIfRunning(app)
                onMsg(app.getString(R.string.look_loaded, th.name))
            } catch (e: Exception) { onMsg(app.getString(R.string.look_invalid, e.message ?: "")) }
        }
    }
    fun reset() {
        File(app.filesDir, "theme.json").delete()
        _look.value = read()
        PetService.reloadIfRunning(app)
    }
}

@Composable
fun SettingsScreen(mode: ThemeMode, onMode: (ThemeMode) -> Unit, showMessage: (String) -> Unit, vm: SettingsViewModel = viewModel()) {
    val ctx = LocalContext.current
    val look by vm.look.collectAsStateWithLifecycle()
    val resume = rememberResumeKey()
    // Real system state, re-read every time the screen resumes.
    val overlay = remember(resume) { Settings.canDrawOverlays(ctx) }
    // "Enabled in Android" (exact component match + master switch) is not the same as "connected and running".
    val a11y = remember(resume) {
        A11yStatus.isEnabled(
            Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES),
            Settings.Secure.getInt(ctx.contentResolver, Settings.Secure.ACCESSIBILITY_ENABLED, 0) == 1,
            ctx.packageName, IconScanService::class.java.name
        )
    }
    val a11yConnected = remember(resume) { World.scanConnected }
    val scanIcons = remember(resume) { World.scanIcons }
    val overlayAttached = remember(resume) { PetService.running }
    val overlayFailure = remember(resume) { PetService.failure }
    val notif = remember(resume) { NotificationManagerCompat.from(ctx).areNotificationsEnabled() }
    val musicAccess = remember(resume) { MusicAccess.isGranted(ctx) }
    val fp = remember { FeaturePrefs(ctx) }
    var shakeOn by remember { mutableStateOf(fp.shakeEnabled) }
    var sens by remember { mutableFloatStateOf(fp.shakeSensitivity) }
    var cool by remember { mutableFloatStateOf(fp.shakeCooldownSec.toFloat()) }
    var intensity by remember { mutableStateOf(fp.shakeIntensity) }
    var musicOn by remember { mutableStateOf(fp.musicEnabled) }
    var keyboardOn by remember { mutableStateOf(fp.keyboardEnabled) }
    val version = remember { try { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "" } catch (_: Exception) { "" } }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { vm.applyFile(it, showMessage) } }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        MimoTopBar(stringResource(R.string.settings_title), large = true)
        Column(Modifier.padding(horizontal = Spacing.lg)) {
            MimoSectionHeader(stringResource(R.string.settings_appearance))
            MimoCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(Spacing.lg), verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
                    Text(stringResource(R.string.settings_theme), style = MaterialTheme.typography.titleSmall)
                    MimoThemeSelector(mode, onMode)
                }
            }

            MimoSectionHeader(stringResource(R.string.settings_builtin))
            MimoCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(Spacing.lg), verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
                    Text(stringResource(R.string.settings_builtin_desc), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(stringResource(R.string.settings_current_look, look), style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                        MimoButton(stringResource(R.string.settings_choose_file), { picker.launch(arrayOf("*/*")) }, Modifier.weight(1f), MimoButtonStyle.TONAL)
                        MimoButton(stringResource(R.string.settings_reset), { vm.reset() }, Modifier.weight(1f), MimoButtonStyle.OUTLINED)
                    }
                }
            }

            MimoSectionHeader(stringResource(R.string.settings_reactions))
            MimoCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(Spacing.lg), verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).padding(end = Spacing.sm)) {
                            Text(stringResource(R.string.shake_title), style = MaterialTheme.typography.titleSmall)
                            Text(stringResource(R.string.shake_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = shakeOn, onCheckedChange = { shakeOn = it; fp.shakeEnabled = it })
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).padding(end = Spacing.sm)) {
                            Text(stringResource(R.string.keyboard_title), style = MaterialTheme.typography.titleSmall)
                            Text(stringResource(R.string.keyboard_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            val keyboardStatus = when {
                                !a11yConnected -> stringResource(R.string.keyboard_status_unavailable)
                                World.keyboardDetection == KeyboardDetection.UNRELIABLE -> stringResource(R.string.keyboard_status_unreliable)
                                World.keyboardDetection == KeyboardDetection.VISIBLE -> stringResource(R.string.keyboard_status_visible)
                                else -> stringResource(R.string.keyboard_status_ready)
                            }
                            Text(keyboardStatus, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
                        }
                        Switch(checked = keyboardOn, onCheckedChange = { keyboardOn = it; fp.keyboardEnabled = it })
                    }
                    if (shakeOn) {
                        Text(stringResource(R.string.shake_sensitivity, (sens * 100).toInt()), style = MaterialTheme.typography.bodyMedium)
                        Slider(value = sens, onValueChange = { sens = it }, onValueChangeFinished = { fp.shakeSensitivity = sens }, valueRange = 0f..1f)
                        Text(stringResource(R.string.shake_cooldown, cool.toInt()), style = MaterialTheme.typography.bodyMedium)
                        Slider(value = cool, onValueChange = { cool = it }, onValueChangeFinished = { fp.shakeCooldownSec = cool.toInt() }, valueRange = 2f..15f, steps = 12)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f).padding(end = Spacing.sm)) {
                                Text(stringResource(R.string.shake_intensity_title), style = MaterialTheme.typography.bodyMedium)
                                Text(stringResource(R.string.shake_intensity_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Switch(checked = intensity, onCheckedChange = { intensity = it; fp.shakeIntensity = it })
                        }
                    }
                }
            }
            Spacer(Modifier.height(Spacing.md))
            MimoCard(Modifier.fillMaxWidth()) {
                Column {
                    Row(Modifier.fillMaxWidth().padding(start = Spacing.lg, end = Spacing.lg, top = Spacing.lg), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).padding(end = Spacing.sm)) {
                            Text(stringResource(R.string.music_title), style = MaterialTheme.typography.titleSmall)
                            Text(stringResource(R.string.music_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = musicOn, onCheckedChange = { musicOn = it; fp.musicEnabled = it })
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant, modifier = Modifier.padding(top = Spacing.md))
                    PermissionRow(stringResource(R.string.perm_music), stringResource(R.string.perm_music_desc), musicAccess,
                        if (musicAccess) null else stringResource(R.string.perm_music_hint)) { MusicAccess.openSettings(ctx) }
                }
            }

            MimoSectionHeader(stringResource(R.string.settings_permissions))
            MimoCard(Modifier.fillMaxWidth()) {
                Column {
                    val overlayHint = when {
                        !overlay && overlayFailure == OverlayFailure.PERMISSION_REVOKED -> stringResource(R.string.perm_overlay_revoked)
                        overlay && overlayAttached -> stringResource(R.string.perm_overlay_attached)
                        overlay && overlayFailure == OverlayFailure.WINDOW_ERROR -> stringResource(R.string.perm_overlay_error)
                        else -> null
                    }
                    PermissionRow(stringResource(R.string.perm_overlay), stringResource(R.string.perm_overlay_desc), overlay, overlayHint) {
                        ctx.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}")))
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    val a11yHint = when {
                        !a11y -> stringResource(R.string.perm_a11y_hint)
                        !a11yConnected -> stringResource(R.string.perm_a11y_not_connected)
                        scanIcons < 0 -> stringResource(R.string.perm_a11y_no_scan)
                        scanIcons == 0 -> stringResource(R.string.perm_a11y_scan_none)
                        else -> stringResource(R.string.perm_a11y_scan_icons, scanIcons)
                    }
                    PermissionRow(stringResource(R.string.perm_a11y), stringResource(R.string.perm_a11y_desc), a11y, a11yHint) {
                        ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    PermissionRow(stringResource(R.string.perm_notif), stringResource(R.string.perm_notif_desc), notif, null) {
                        ctx.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName))
                    }
                }
            }

            if (IconDebug.available(ctx)) {          // debuggable builds only; absent from release builds
                var dbg by remember { mutableStateOf(IconDebug.enabled(ctx)) }
                MimoSectionHeader(stringResource(R.string.settings_developer))
                MimoCard(Modifier.fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth().padding(Spacing.lg), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).padding(end = Spacing.sm)) {
                            Text(stringResource(R.string.debug_icons_title), style = MaterialTheme.typography.titleSmall)
                            Text(stringResource(R.string.debug_icons_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = dbg, onCheckedChange = { dbg = it; IconDebug.set(ctx, it) })
                    }
                }
            }

            MimoSectionHeader(stringResource(R.string.settings_about))
            MimoCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(Spacing.lg)) {
                    Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.home_subtitle), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (version.isNotEmpty()) Text(stringResource(R.string.about_version, version), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = Spacing.xs))
                }
            }
            Spacer(Modifier.height(Spacing.xxl))
        }
    }
}

@Composable
private fun PermissionRow(title: String, desc: String, granted: Boolean, hint: String?, onOpen: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(Spacing.lg)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = Spacing.sm)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(desc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            MimoTag(stringResource(if (granted) R.string.perm_granted else R.string.perm_not_granted), highlighted = granted, error = !granted)
        }
        if (hint != null) Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary, modifier = Modifier.padding(top = Spacing.xs))
        TextButton(onClick = onOpen) { Text(stringResource(R.string.perm_open)) }
    }
}
