package com.example.homepet.ui

import android.app.Application
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Pets
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.homepet.PetService
import com.example.homepet.R
import com.example.homepet.character.AnimFormat
import com.example.homepet.character.AnimationDef
import com.example.homepet.character.AssetValidator
import com.example.homepet.character.CharacterEvent
import com.example.homepet.character.CharacterManifest
import com.example.homepet.character.CharacterRepository
import com.example.homepet.character.Direction
import com.example.homepet.character.FrameOrdering
import com.example.homepet.character.ManifestParser
import com.example.homepet.character.PngType
import com.example.homepet.character.RenderUtil
import com.example.homepet.character.SpriteSheet
import com.example.homepet.ui.components.MimoButton
import com.example.homepet.ui.components.MimoButtonStyle
import com.example.homepet.ui.components.MimoCard
import com.example.homepet.ui.components.MimoDropdownField
import com.example.homepet.ui.components.MimoEmptyState
import com.example.homepet.ui.components.MimoNumberField
import com.example.homepet.ui.components.MimoSegmentedRow
import com.example.homepet.ui.components.MimoSwitchRow
import com.example.homepet.ui.components.MimoTag
import com.example.homepet.ui.components.MimoTextField
import com.example.homepet.ui.theme.Spacing
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import kotlin.math.roundToInt

/** Draft/validate/save/discard logic from the old editor activity, kept out of the composables. */
class EditorViewModel(private val app: Application, handle: SavedStateHandle) : AndroidViewModel(app) {
    private val id: String = handle.get<String>("id") ?: ""
    private val repo = CharacterRepository.create(app)
    val dir: File = repo.dir(id)

    data class State(
        val loading: Boolean = true, val notFound: Boolean = false,
        val original: CharacterManifest? = null, val draft: CharacterManifest? = null,
        val selectedId: String? = null, val assetProblems: Map<String, String> = emptyMap(),
        val saving: Boolean = false, val assetErrors: List<String> = emptyList(), val savedTick: Int = 0
    )
    private val _s = MutableStateFlow(State())
    val state = _s.asStateFlow()

    init {
        RenderUtil.IO.execute {
            val m = repo.load(id)
            if (m == null) _s.update { it.copy(loading = false, notFound = true) }
            else {
                val problems = HashMap<String, String>()
                m.animations.forEach { a ->
                    AssetValidator.checkAssets(m.copy(preview = null, animations = listOf(a), defaultAnimation = null, mappings = emptyMap()), dir)
                        .firstOrNull()?.let { problems[a.id] = it }
                }
                _s.update { it.copy(loading = false, original = m, draft = m, selectedId = m.animations.firstOrNull()?.id, assetProblems = problems) }
            }
        }
    }

    fun select(aid: String) = _s.update { it.copy(selectedId = aid) }
    fun update(f: (CharacterManifest) -> CharacterManifest) = _s.update { s -> s.draft?.let { s.copy(draft = f(it)) } ?: s }
    fun updateAnimation(aid: String, f: (AnimationDef) -> AnimationDef) =
        update { m -> m.copy(animations = m.animations.map { if (it.id == aid) f(it) else it }) }

    fun deleteAnimation(aid: String) {
        update { m ->
            m.copy(
                animations = m.animations.filter { it.id != aid },
                defaultAnimation = m.defaultAnimation?.takeIf { it != aid },
                mappings = m.mappings.filterValues { it != aid }
            )
        }
        _s.update { s -> if (s.selectedId == aid) s.copy(selectedId = s.draft?.animations?.firstOrNull()?.id) else s }
    }

    fun discard() = _s.update { s -> s.copy(draft = s.original, assetErrors = emptyList(), selectedId = s.original?.animations?.firstOrNull()?.id) }
    fun dismissAssetErrors() = _s.update { it.copy(assetErrors = emptyList()) }

    fun save() {
        val m = _s.value.draft ?: return
        if (ManifestParser.validate(m).isNotEmpty()) return
        _s.update { it.copy(saving = true) }
        RenderUtil.IO.execute {
            val ae = AssetValidator.checkAssets(m, dir)
            if (ae.isNotEmpty()) { _s.update { it.copy(saving = false, assetErrors = ae) }; return@execute }
            try {
                repo.save(m)
                if (repo.activeId == m.id) PetService.reloadIfRunning(app)
                _s.update { it.copy(saving = false, original = m, savedTick = it.savedTick + 1) }
            } catch (e: Exception) {
                _s.update { it.copy(saving = false, assetErrors = listOf(e.message ?: "error")) }
            }
        }
    }
}

@Composable
private fun eventLabel(ev: CharacterEvent): String = stringResource(
    when (ev) {
        CharacterEvent.ON_IDLE -> R.string.event_idle
        CharacterEvent.ON_TAP -> R.string.event_tap
        CharacterEvent.ON_DRAG_START -> R.string.event_drag_start
        CharacterEvent.ON_DRAG_END -> R.string.event_drag_end
        CharacterEvent.ON_SCREEN_WAKE -> R.string.event_screen_wake
        CharacterEvent.ON_INTERACTION_COMPLETE -> R.string.event_interaction_complete
    }
)

@Composable
fun EditorScreen(onBack: () -> Unit, showMessage: (String) -> Unit, vm: EditorViewModel = viewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val d = s.draft
    val o = s.original
    val dirty = remember(d, o) { d != null && o != null && ManifestParser.toJson(d) != ManifestParser.toJson(o) }
    var leave by remember { mutableStateOf(false) }
    var confirmDiscard by remember { mutableStateOf(false) }
    val savedMsg = stringResource(R.string.saved)
    LaunchedEffect(s.savedTick) { if (s.savedTick > 0) showMessage(savedMsg) }
    BackHandler(enabled = dirty) { leave = true }
    val goBack: () -> Unit = { if (dirty) { leave = true } else { onBack() } }

    Column(Modifier.fillMaxSize().imePadding()) {
        when {
            s.loading -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
            d == null || o == null -> Column(Modifier.fillMaxSize()) {
                IconButton(onClick = onBack, Modifier.padding(Spacing.sm)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) }
                MimoEmptyState(stringResource(R.string.editor_not_found), "", Modifier.padding(top = Spacing.xxxl), stringResource(R.string.back), onBack)
            }
            else -> EditorBody(vm, s, d, dirty, goBack) { confirmDiscard = true }
        }
    }

    if (leave) AlertDialog(onDismissRequest = { leave = false },
        title = { Text(stringResource(R.string.unsaved_dialog_title)) },
        text = { Text(stringResource(R.string.unsaved_dialog_body)) },
        confirmButton = { TextButton(onClick = { leave = false; vm.save() }) { Text(stringResource(R.string.save)) } },
        dismissButton = {
            Row {
                TextButton(onClick = { leave = false; vm.discard(); onBack() }) { Text(stringResource(R.string.discard_and_leave), color = MaterialTheme.colorScheme.error) }
                TextButton(onClick = { leave = false }) { Text(stringResource(R.string.keep_editing)) }
            }
        })
    if (confirmDiscard) AlertDialog(onDismissRequest = { confirmDiscard = false },
        title = { Text(stringResource(R.string.discard_and_leave) + "?") },
        confirmButton = { TextButton(onClick = { confirmDiscard = false; vm.discard() }) { Text(stringResource(R.string.discard), color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { confirmDiscard = false }) { Text(stringResource(R.string.keep_editing)) } })
    if (s.assetErrors.isNotEmpty()) AlertDialog(onDismissRequest = { vm.dismissAssetErrors() },
        title = { Text(stringResource(R.string.assets_title)) },
        text = { Text(s.assetErrors.take(12).joinToString("\n• ", "• ")) },
        confirmButton = { TextButton(onClick = { vm.dismissAssetErrors() }) { Text(stringResource(R.string.dlg_ok)) } })
}

@Composable
private fun EditorBody(vm: EditorViewModel, s: EditorViewModel.State, d: CharacterManifest, dirty: Boolean, onBack: () -> Unit, onDiscard: () -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val errors = remember(d) { ManifestParser.validate(d) }
    val cs = MaterialTheme.colorScheme
    val res = LocalContext.current.resources
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.sm, vertical = Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) }
            val thumb = rememberPreviewBitmap(vm.dir, d.preview, 160)
            Box(Modifier.size(56.dp).clip(MaterialTheme.shapes.small).background(cs.surfaceVariant), Alignment.Center) {
                if (thumb != null) Image(thumb, null, Modifier.fillMaxSize().padding(4.dp), contentScale = ContentScale.Fit)
                else Icon(Icons.Filled.Pets, null, tint = cs.onSurfaceVariant)
            }
            Spacer(Modifier.width(Spacing.md))
            Column(Modifier.weight(1f)) {
                Text(d.name.ifBlank { "—" }, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(stringResource(R.string.editor_header_info, d.schemaVersion, res.getQuantityString(R.plurals.animations_count, d.animations.size, d.animations.size)),
                    style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
            }
        }
        AnimatedVisibility(errors.isNotEmpty() || dirty) {
            Surface(Modifier.fillMaxWidth().padding(horizontal = Spacing.lg), shape = MaterialTheme.shapes.small,
                color = if (errors.isNotEmpty()) cs.errorContainer else cs.primaryContainer) {
                Column(Modifier.padding(Spacing.md)) {
                    if (errors.isNotEmpty()) {
                        Text(stringResource(R.string.validation_title), style = MaterialTheme.typography.titleSmall, color = cs.onErrorContainer)
                        errors.take(4).forEach { Text("• $it", style = MaterialTheme.typography.bodySmall, color = cs.onErrorContainer) }
                    } else Text(stringResource(R.string.unsaved), style = MaterialTheme.typography.titleSmall, color = cs.onPrimaryContainer)
                }
            }
        }
        val tabs = listOf(R.string.editor_tab_animations, R.string.editor_tab_events, R.string.editor_tab_settings)
        TabRow(selectedTabIndex = tab, containerColor = Color.Transparent) {
            tabs.forEachIndexed { i, label -> Tab(selected = tab == i, onClick = { tab = i }, text = { Text(stringResource(label)) }) }
        }
        Box(Modifier.weight(1f)) {
            when (tab) {
                0 -> AnimationsTab(vm, s, d)
                1 -> EventsTab(vm, d)
                else -> SettingsTab(vm, d)
            }
        }
        AnimatedVisibility(dirty) {
            Surface(tonalElevation = 3.dp) {
                Row(Modifier.fillMaxWidth().padding(Spacing.md), horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                    MimoButton(stringResource(R.string.discard), onDiscard, Modifier.weight(1f), MimoButtonStyle.OUTLINED)
                    MimoButton(stringResource(R.string.save), { vm.save() }, Modifier.weight(1f), enabled = errors.isEmpty() && !s.saving)
                }
            }
        }
    }
}

@Composable
private fun AnimationsTab(vm: EditorViewModel, s: EditorViewModel.State, d: CharacterManifest) {
    val handle = remember { PreviewHandle() }
    val sel = d.animations.firstOrNull { it.id == s.selectedId }
    var expanded by rememberSaveable { mutableStateOf<String?>(null) }
    var deleteTarget by remember { mutableStateOf<AnimationDef?>(null) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(Spacing.lg), verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        item(key = "preview") { PreviewCard(vm, s, d, sel, handle) }
        if (d.animations.isEmpty()) item(key = "empty") { MimoEmptyState(stringResource(R.string.editor_no_animations), "") }
        else items(d.animations, key = { it.id }) { a ->
            AnimationRow(a, a.id == s.selectedId, expanded == a.id, s.assetProblems[a.id], { vm.select(a.id) },
                { vm.select(a.id); expanded = if (expanded == a.id) null else a.id }) {
                AnimationSettings(a, vm) { deleteTarget = a }
            }
        }
    }
    deleteTarget?.let { a ->
        AlertDialog(onDismissRequest = { deleteTarget = null },
            title = { Text(stringResource(R.string.anim_delete_title, a.name)) },
            text = { Text(stringResource(R.string.anim_delete_body)) },
            confirmButton = { TextButton(onClick = { vm.deleteAnimation(a.id); deleteTarget = null }) { Text(stringResource(R.string.menu_delete), color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text(stringResource(R.string.dlg_cancel)) } })
    }
}

@Composable
private fun PreviewCard(vm: EditorViewModel, s: EditorViewModel.State, d: CharacterManifest, sel: AnimationDef?, handle: PreviewHandle) {
    val problem = sel?.let { s.assetProblems[it.id] }
    MimoCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(Spacing.lg)) {
            Text(sel?.name ?: stringResource(R.string.anim_preview), style = MaterialTheme.typography.titleMedium)
            Box(Modifier.fillMaxWidth().padding(vertical = Spacing.sm).height(200.dp).clip(MaterialTheme.shapes.medium)
                .background(MaterialTheme.colorScheme.surfaceVariant), Alignment.Center) {
                if (sel != null && problem == null) AnimationPreview(sel, d, vm.dir, handle, Modifier.fillMaxSize())
                else Text(stringResource(if (sel == null) R.string.editor_preview_empty else R.string.anim_unavailable),
                    Modifier.padding(Spacing.lg), textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (sel != null && problem == null) {
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    FilledTonalIconButton(onClick = { handle.play() }) { Icon(Icons.Filled.PlayArrow, stringResource(R.string.anim_play)) }
                    FilledTonalIconButton(onClick = { handle.pause() }) { Icon(Icons.Filled.Pause, stringResource(R.string.anim_pause)) }
                    FilledTonalIconButton(onClick = { handle.restart() }) { Icon(Icons.Filled.Replay, stringResource(R.string.anim_restart)) }
                }
                var speed by remember(sel.id, sel.speed) { mutableFloatStateOf(sel.speed.coerceIn(0.25f, 4f)) }
                Text(stringResource(R.string.anim_speed, "%.2f".format(speed)), style = MaterialTheme.typography.bodyMedium)
                Slider(speed, { speed = it }, valueRange = 0.25f..4f,
                    onValueChangeFinished = { vm.updateAnimation(sel.id) { it.copy(speed = (speed * 20).roundToInt() / 20f) } })
            }
        }
    }
}

@Composable
private fun AnimationRow(
    a: AnimationDef, selected: Boolean, expanded: Boolean, problem: String?,
    onSelect: () -> Unit, onEdit: () -> Unit, settings: @Composable () -> Unit
) {
    MimoCard(Modifier.fillMaxWidth(), onClick = onSelect, selected = selected) {
        Column(Modifier.padding(Spacing.md)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(a.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(stringResource(R.string.anim_id, a.id), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = onSelect) { Icon(Icons.Filled.PlayArrow, stringResource(R.string.anim_preview)) }
                IconButton(onClick = onEdit) { Icon(Icons.Filled.Edit, stringResource(R.string.menu_edit)) }
            }
            Row(Modifier.padding(top = Spacing.xs), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                MimoTag(stringResource(if (a.format == AnimFormat.PNG) R.string.anim_png else R.string.anim_lottie))
                MimoTag(stringResource(if (a.loop) R.string.anim_loop else R.string.anim_once))
                if (problem != null) MimoTag(stringResource(R.string.anim_missing), error = true)
            }
            AnimatedVisibility(expanded) { Column(Modifier.padding(top = Spacing.md)) { settings() } }
        }
    }
}

@Composable
private fun AnimationSettings(a: AnimationDef, vm: EditorViewModel, onDelete: () -> Unit) {
    val upd: ((AnimationDef) -> AnimationDef) -> Unit = { f -> vm.updateAnimation(a.id, f) }
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        MimoTextField(a.name, { v -> upd { it.copy(name = v) } }, stringResource(R.string.anim_name), isError = a.name.isBlank())
        MimoSwitchRow(stringResource(R.string.anim_loop), a.loop, onChange = { v -> upd { it.copy(loop = v) } })
        if (a.format == AnimFormat.PNG) {
            var fps by remember(a.id, a.fps) { mutableFloatStateOf(a.fps.coerceIn(1f, 120f)) }
            Text(stringResource(R.string.anim_fps, fps.roundToInt()), style = MaterialTheme.typography.bodyMedium)
            Slider(fps, { fps = it }, valueRange = 1f..120f, onValueChangeFinished = { upd { it.copy(fps = fps.roundToInt().toFloat()) } })
            Text(stringResource(R.string.anim_direction), style = MaterialTheme.typography.labelLarge)
            MimoSegmentedRow(listOf(Direction.FORWARD to stringResource(R.string.anim_forward), Direction.REVERSE to stringResource(R.string.anim_reverse)),
                a.direction, { v -> upd { it.copy(direction = v) } })
            if (a.type == PngType.SEQUENCE) {
                Text(stringResource(R.string.anim_ordering), style = MaterialTheme.typography.labelLarge)
                MimoSegmentedRow(listOf(FrameOrdering.LISTED to stringResource(R.string.anim_listed), FrameOrdering.NATURAL to stringResource(R.string.anim_natural)),
                    a.ordering, { v -> upd { it.copy(ordering = v) } })
            } else a.sheet?.let { sh ->
                val sheetUpdate: ((SpriteSheet) -> SpriteSheet) -> Unit = { f -> upd { d -> d.copy(sheet = d.sheet?.let(f)) } }
                Text(stringResource(R.string.anim_sheet), style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    MimoNumberField(stringResource(R.string.anim_frame_width), sh.frameWidth, { v -> sheetUpdate { it.copy(frameWidth = v) } }, Modifier.weight(1f))
                    MimoNumberField(stringResource(R.string.anim_frame_height), sh.frameHeight, { v -> sheetUpdate { it.copy(frameHeight = v) } }, Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    MimoNumberField(stringResource(R.string.anim_rows), sh.rows, { v -> sheetUpdate { it.copy(rows = v) } }, Modifier.weight(1f))
                    MimoNumberField(stringResource(R.string.anim_columns), sh.columns, { v -> sheetUpdate { it.copy(columns = v) } }, Modifier.weight(1f))
                }
                MimoNumberField(stringResource(R.string.anim_total_frames), sh.frameCount, { v -> sheetUpdate { it.copy(frameCount = v) } }, Modifier.fillMaxWidth())
            }
        }
        TextButton(onClick = onDelete) {
            Icon(Icons.Filled.Delete, null, tint = MaterialTheme.colorScheme.error)
            Spacer(Modifier.width(Spacing.sm))
            Text(stringResource(R.string.anim_delete), color = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
private fun EventsTab(vm: EditorViewModel, d: CharacterManifest) {
    val unmapped = stringResource(R.string.event_unmapped)
    val options = remember(d.animations, unmapped) {
        listOf<Pair<String?, String>>(null to unmapped) + d.animations.map { it.id to it.name }
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(Spacing.lg), verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        item { Text(stringResource(R.string.events_hint), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        items(CharacterEvent.values().toList(), key = { it.name }) { ev ->
            val cur = d.mappings[ev.name]
            MimoCard(Modifier.fillMaxWidth()) {
                Row(Modifier.padding(Spacing.md), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(end = Spacing.sm)) {
                        Text(eventLabel(ev), style = MaterialTheme.typography.titleSmall)
                        Text(ev.name, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    MimoDropdownField(d.animations.firstOrNull { it.id == cur }?.name ?: unmapped, options, { id ->
                        vm.update { m -> m.copy(mappings = m.mappings.toMutableMap().also { mm -> if (id == null) mm.remove(ev.name) else mm[ev.name] = id }) }
                    })
                }
            }
        }
    }
}

@Composable
private fun SettingsTab(vm: EditorViewModel, d: CharacterManifest) {
    val none = stringResource(R.string.detail_none)
    val opts = remember(d.animations, none) { listOf<Pair<String?, String>>(null to none) + d.animations.map { it.id to it.name } }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(Spacing.lg), verticalArrangement = Arrangement.spacedBy(Spacing.lg)) {
        item { MimoTextField(d.name, { v -> vm.update { it.copy(name = v) } }, stringResource(R.string.char_name), isError = d.name.isBlank()) }
        item { MimoTextField(d.description, { v -> vm.update { it.copy(description = v) } }, stringResource(R.string.char_description), singleLine = false) }
        item {
            Column {
                Text(stringResource(R.string.char_default), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(bottom = Spacing.xs))
                MimoDropdownField(d.animations.firstOrNull { it.id == d.defaultAnimation }?.name ?: none, opts, { id -> vm.update { it.copy(defaultAnimation = id) } })
            }
        }
        item {
            Column {
                Text(stringResource(R.string.char_size, d.sizeDp.roundToInt()), style = MaterialTheme.typography.bodyMedium)
                Slider(d.sizeDp.coerceIn(48f, 300f), { v -> vm.update { it.copy(sizeDp = v.roundToInt().toFloat()) } }, valueRange = 48f..300f)
            }
        }
        item {
            Column {
                Text(stringResource(R.string.char_ground, d.footY.roundToInt()), style = MaterialTheme.typography.bodyMedium)
                Slider(d.footY.coerceIn(50f, 100f), { v -> vm.update { it.copy(footY = v.roundToInt().toFloat()) } }, valueRange = 50f..100f)
            }
        }
    }
}
