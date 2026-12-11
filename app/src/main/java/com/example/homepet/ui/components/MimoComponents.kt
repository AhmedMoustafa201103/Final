package com.example.homepet.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Pets
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.annotation.StringRes
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.example.homepet.R
import com.example.homepet.ui.theme.LocalReduceMotion
import com.example.homepet.ui.theme.MimoTheme
import com.example.homepet.ui.theme.Spacing
import com.example.homepet.ui.theme.ThemeMode

enum class OverlayStatus { ACTIVE, INACTIVE, STARTING, PERMISSION_REQUIRED, ERROR }
enum class MimoButtonStyle { FILLED, TONAL, OUTLINED, TEXT }

/** Increments every time the screen resumes (used to re-read real system state). */
@Composable
fun rememberResumeKey(): Int {
    val owner = LocalLifecycleOwner.current
    var key by remember { mutableIntStateOf(0) }
    DisposableEffect(owner) {
        val o = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) key++ }
        owner.lifecycle.addObserver(o)
        onDispose { owner.lifecycle.removeObserver(o) }
    }
    return key
}

@Composable
fun MimoButton(
    text: String, onClick: () -> Unit, modifier: Modifier = Modifier,
    style: MimoButtonStyle = MimoButtonStyle.FILLED, icon: ImageVector? = null, enabled: Boolean = true
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val reduce = LocalReduceMotion.current
    val scale by animateFloatAsState(if (pressed && !reduce) 0.97f else 1f, tween(90), label = "press")
    val m = modifier.heightIn(min = 48.dp).scale(scale)
    val shape = RoundedCornerShape(20.dp)
    val content: @Composable RowScope.() -> Unit = {
        if (icon != null) { Icon(icon, null, Modifier.size(18.dp)); Spacer(Modifier.width(Spacing.sm)) }
        Text(text, textAlign = TextAlign.Center)
    }
    when (style) {
        MimoButtonStyle.FILLED -> Button(onClick, m, enabled, shape = shape, interactionSource = interaction, content = content)
        MimoButtonStyle.TONAL -> FilledTonalButton(onClick, m, enabled, shape = shape, interactionSource = interaction, content = content)
        MimoButtonStyle.OUTLINED -> OutlinedButton(onClick, m, enabled, shape = shape, interactionSource = interaction, content = content)
        MimoButtonStyle.TEXT -> TextButton(onClick, m, enabled, shape = shape, interactionSource = interaction, content = content)
    }
}

@Composable
fun MimoCard(
    modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, selected: Boolean = false,
    container: Color = MaterialTheme.colorScheme.surface, content: @Composable ColumnScope.() -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) cs.primary else cs.outlineVariant)
    if (onClick != null) {
        Surface(onClick = onClick, modifier = modifier, shape = MaterialTheme.shapes.medium, color = container,
            tonalElevation = 1.dp, border = border) { Column(content = content) }
    } else {
        Surface(modifier = modifier, shape = MaterialTheme.shapes.medium, color = container,
            tonalElevation = 1.dp, border = border) { Column(content = content) }
    }
}

@Composable
fun MimoTopBar(
    title: String, modifier: Modifier = Modifier, subtitle: String? = null,
    large: Boolean = false, onBack: (() -> Unit)? = null, actions: @Composable RowScope.() -> Unit = {}
) {
    Row(modifier.fillMaxWidth().padding(horizontal = Spacing.lg, vertical = Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) }
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = if (large) MaterialTheme.typography.displaySmall else MaterialTheme.typography.titleLarge,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        actions()
    }
}

@Composable
fun MimoSectionHeader(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier.padding(top = Spacing.lg, bottom = Spacing.sm), style = MaterialTheme.typography.headlineSmall,
        color = MaterialTheme.colorScheme.onBackground)
}

@Composable
fun MimoTag(text: String, modifier: Modifier = Modifier, highlighted: Boolean = false, error: Boolean = false) {
    val cs = MaterialTheme.colorScheme
    val bg = when { error -> cs.errorContainer; highlighted -> cs.primaryContainer; else -> cs.surfaceVariant }
    val fg = when { error -> cs.onErrorContainer; highlighted -> cs.onPrimaryContainer; else -> cs.onSurfaceVariant }
    Surface(modifier, shape = MaterialTheme.shapes.extraSmall, color = bg) {
        Text(text, Modifier.padding(horizontal = Spacing.sm, vertical = 2.dp), style = MaterialTheme.typography.labelSmall, color = fg)
    }
}

private class StatusStyle(val icon: ImageVector, val tint: Color, val container: Color, @StringRes val title: Int, @StringRes val hint: Int)

@Composable
fun MimoStatusIndicator(status: OverlayStatus, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    val st = when (status) {
        OverlayStatus.ACTIVE -> StatusStyle(Icons.Filled.CheckCircle, cs.primary, cs.primaryContainer, R.string.status_active, R.string.status_active_hint)
        OverlayStatus.INACTIVE -> StatusStyle(Icons.Filled.PowerSettingsNew, cs.onSurfaceVariant, cs.surfaceVariant, R.string.status_inactive, R.string.status_inactive_hint)
        OverlayStatus.STARTING -> StatusStyle(Icons.Filled.Schedule, cs.secondary, cs.secondaryContainer, R.string.status_starting, R.string.status_starting_hint)
        OverlayStatus.PERMISSION_REQUIRED -> StatusStyle(Icons.Filled.Lock, cs.tertiary, cs.tertiaryContainer, R.string.status_permission, R.string.status_permission_hint)
        OverlayStatus.ERROR -> StatusStyle(Icons.Filled.Error, cs.error, cs.errorContainer, R.string.status_error, R.string.status_error_hint)
    }
    val reduce = LocalReduceMotion.current
    val bg by animateColorAsState(st.container, if (reduce) snap() else tween(250), label = "status")
    Surface(modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }, shape = MaterialTheme.shapes.medium, color = bg) {
        Row(Modifier.padding(Spacing.lg), verticalAlignment = Alignment.CenterVertically) {
            Icon(st.icon, null, Modifier.size(28.dp), tint = st.tint)
            Spacer(Modifier.width(Spacing.md))
            Column {
                Text(stringResource(st.title), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                Text(stringResource(st.hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
fun MimoCharacterCard(
    name: String, subtitle: String, active: Boolean, preview: ImageBitmap?, onClick: () -> Unit,
    modifier: Modifier = Modifier, menu: @Composable () -> Unit
) {
    MimoCard(modifier, onClick = onClick, selected = active) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).background(MaterialTheme.colorScheme.surfaceVariant)) {
            if (preview != null) Image(preview, name, Modifier.fillMaxSize().padding(Spacing.md), contentScale = ContentScale.Fit)
            else Icon(Icons.Filled.Pets, null, Modifier.align(Alignment.Center).size(40.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Box(Modifier.align(Alignment.TopEnd)) { menu() }
            if (active) MimoTag(stringResource(R.string.lib_active), Modifier.align(Alignment.TopStart).padding(Spacing.sm), highlighted = true)
        }
        Column(Modifier.padding(Spacing.md)) {
            Text(name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun MimoEmptyState(
    title: String, body: String, modifier: Modifier = Modifier,
    actionLabel: String? = null, onAction: (() -> Unit)? = null, visual: @Composable () -> Unit = {
        Icon(Icons.Filled.Pets, null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.primary)
    }
) {
    Column(modifier.fillMaxWidth().padding(Spacing.xxxl), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        visual()
        Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        if (actionLabel != null && onAction != null) MimoButton(actionLabel, onAction)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T> MimoSegmentedRow(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit, modifier: Modifier = Modifier) {
    SingleChoiceSegmentedButtonRow(modifier.fillMaxWidth()) {
        options.forEachIndexed { i, (value, label) ->
            SegmentedButton(selected = value == selected, onClick = { onSelect(value) },
                shape = SegmentedButtonDefaults.itemShape(i, options.size)) { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
}

@Composable
fun MimoThemeSelector(mode: ThemeMode, onChange: (ThemeMode) -> Unit, modifier: Modifier = Modifier) {
    MimoSegmentedRow(
        listOf(ThemeMode.SYSTEM to stringResource(R.string.theme_system), ThemeMode.LIGHT to stringResource(R.string.theme_light), ThemeMode.DARK to stringResource(R.string.theme_dark)),
        mode, onChange, modifier
    )
}

data class MimoNavItem(val route: String, @StringRes val label: Int, val icon: ImageVector, val selectedIcon: ImageVector)

@Composable
fun MimoBottomNavigation(items: List<MimoNavItem>, selectedRoute: String?, onSelect: (String) -> Unit) {
    NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer, tonalElevation = 0.dp) {
        items.forEach { item ->
            val sel = item.route == selectedRoute
            NavigationBarItem(selected = sel, onClick = { onSelect(item.route) },
                icon = { Icon(if (sel) item.selectedIcon else item.icon, null) },
                label = { Text(stringResource(item.label)) }, alwaysShowLabel = true)
        }
    }
}

@Composable
fun MimoSwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(checked, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Switch(checked, null)
    }
}

/** Dropdown with a null-able choice (null = unmapped / none). */
@Composable
fun MimoDropdownField(valueText: String, options: List<Pair<String?, String>>, onSelect: (String?) -> Unit, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        Surface(onClick = { open = true }, shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.surfaceVariant) {
            Row(Modifier.heightIn(min = 48.dp).padding(horizontal = Spacing.md), verticalAlignment = Alignment.CenterVertically) {
                Text(valueText, Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                Icon(Icons.Filled.ArrowDropDown, null)
            }
        }
        DropdownMenu(open, { open = false }) {
            options.forEach { (id, label) -> DropdownMenuItem(text = { Text(label) }, onClick = { open = false; onSelect(id) }) }
        }
    }
}

/** Text field that keeps its own text so typing never fights asynchronous state updates. */
@Composable
fun MimoTextField(
    value: String, onValue: (String) -> Unit, label: String, modifier: Modifier = Modifier,
    singleLine: Boolean = true, isError: Boolean = false, keyboardType: KeyboardType = KeyboardType.Text
) {
    var text by remember { mutableStateOf(value) }
    if (value != text && value != text.trim()) text = value
    OutlinedTextField(text, { text = it; onValue(it) }, modifier.fillMaxWidth(), label = { Text(label) },
        singleLine = singleLine, isError = isError, keyboardOptions = KeyboardOptions(keyboardType = keyboardType))
}

@Composable
fun MimoNumberField(label: String, value: Int, onValue: (Int) -> Unit, modifier: Modifier = Modifier) {
    var text by remember(value) { mutableStateOf(value.toString()) }
    OutlinedTextField(text, { t -> text = t; t.toIntOrNull()?.let(onValue) }, modifier, label = { Text(label) }, singleLine = true,
        isError = text.toIntOrNull() == null, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
}

@Preview(showBackground = true)
@Composable
private fun StatusPreviewLight() = MimoTheme(ThemeMode.LIGHT) { MimoStatusIndicator(OverlayStatus.ACTIVE) }

@Preview(showBackground = true)
@Composable
private fun StatusPreviewDark() = MimoTheme(ThemeMode.DARK) { MimoStatusIndicator(OverlayStatus.PERMISSION_REQUIRED) }
