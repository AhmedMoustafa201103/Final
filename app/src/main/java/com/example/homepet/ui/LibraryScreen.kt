package com.example.homepet.ui

import android.app.Application
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.homepet.PetService
import com.example.homepet.R
import com.example.homepet.character.CharacterImporter
import com.example.homepet.character.CharacterManifest
import com.example.homepet.character.CharacterRepository
import com.example.homepet.character.RenderUtil
import com.example.homepet.ui.components.MimoButton
import com.example.homepet.ui.components.MimoButtonStyle
import com.example.homepet.ui.components.MimoCharacterCard
import com.example.homepet.ui.components.MimoEmptyState
import com.example.homepet.ui.components.MimoTextField
import com.example.homepet.ui.components.MimoTopBar
import com.example.homepet.ui.components.rememberResumeKey
import com.example.homepet.ui.theme.Spacing
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File

/** Same operations as the old Library activity (import/conflicts/select/rename/delete), exposed as state. */
class LibraryViewModel(private val app: Application) : AndroidViewModel(app) {
    private val repo = CharacterRepository.create(app)
    private val importer = CharacterImporter(repo.root)

    data class State(
        val loading: Boolean = true, val characters: List<CharacterManifest> = emptyList(), val activeId: String? = null,
        val importing: Boolean = false, val importErrors: List<String>? = null,
        val conflict: CharacterImporter.Stage.Ok? = null, val message: String? = null,
        val importNotes: List<String>? = null
    )
    private val _s = MutableStateFlow(State())
    val state = _s.asStateFlow()

    fun dir(id: String) = repo.dir(id)
    fun consumeMessage() = _s.update { it.copy(message = null) }
    fun dismissErrors() = _s.update { it.copy(importErrors = null) }
    fun dismissNotes() = _s.update { it.copy(importNotes = null) }

    fun refresh() {
        RenderUtil.IO.execute {
            val list = repo.list(); val a = repo.activeId
            _s.update { it.copy(loading = false, characters = list, activeId = a) }
        }
    }
    fun select(id: String) { repo.activeId = id; PetService.reloadIfRunning(app); refresh() }
    fun useBuiltIn() { repo.activeId = null; PetService.reloadIfRunning(app); refresh() }
    fun rename(id: String, name: String) {
        RenderUtil.IO.execute {
            if (name.isNotBlank()) { repo.rename(id, name); if (repo.activeId == id) PetService.reloadIfRunning(app) }
            refresh()
        }
    }
    fun delete(id: String) {
        RenderUtil.IO.execute {
            val wasActive = repo.activeId == id
            repo.delete(id)
            if (wasActive) PetService.reloadIfRunning(app)
            refresh()
        }
    }

    fun importUri(uri: Uri) {
        _s.update { it.copy(importing = true) }
        RenderUtil.IO.execute {
            val st = try {
                app.contentResolver.openInputStream(uri)?.use { importer.stage(it) }
                    ?: CharacterImporter.Stage.Fail(listOf(app.getString(R.string.err_open_file)))
            } catch (e: Exception) { CharacterImporter.Stage.Fail(listOf("${app.getString(R.string.err_open_file)}: ${e.message}")) }
            when (st) {
                is CharacterImporter.Stage.Fail -> _s.update { it.copy(importing = false, importErrors = st.errors) }
                is CharacterImporter.Stage.Ok ->
                    if (importer.exists(st.manifest.id)) _s.update { it.copy(importing = false, conflict = st) }
                    else finish(st, CharacterImporter.Conflict.REJECT)
            }
        }
    }

    fun resolveConflict(policy: CharacterImporter.Conflict?) {
        val st = _s.value.conflict ?: return
        _s.update { it.copy(conflict = null, importing = policy != null) }
        RenderUtil.IO.execute { if (policy == null) importer.discard(st) else finish(st, policy) }
    }

    private fun finish(st: CharacterImporter.Stage.Ok, policy: CharacterImporter.Conflict) {
        val res = try { importer.commit(st, policy) } catch (e: Exception) { null }
        if (res != null && repo.activeId == res.id) PetService.reloadIfRunning(app)
        val list = repo.list()
        _s.update {
            it.copy(importing = false, characters = list, loading = false,
                importNotes = if (res != null) st.warnings.takeIf { w -> w.isNotEmpty() } else null,
                message = if (res == null) app.getString(R.string.err_import_failed) else app.getString(R.string.lib_imported, res.name))
        }
    }
}

@Composable
fun LibraryScreen(onEdit: (String) -> Unit, showMessage: (String) -> Unit, vm: LibraryViewModel = viewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val resume = rememberResumeKey()
    LaunchedEffect(resume) { vm.refresh() }
    s.message?.let { m -> LaunchedEffect(m) { showMessage(m); vm.consumeMessage() } }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { vm.importUri(it) } }
    val launchImport = { picker.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")) }

    var renameTarget by remember { mutableStateOf<CharacterManifest?>(null) }
    var deleteTarget by remember { mutableStateOf<CharacterManifest?>(null) }
    var previewTarget by remember { mutableStateOf<CharacterManifest?>(null) }

    Column(Modifier.fillMaxSize()) {
        MimoTopBar(stringResource(R.string.lib_title), subtitle = stringResource(R.string.lib_subtitle), large = true) {
            MimoButton(stringResource(R.string.lib_import), { launchImport() }, style = MimoButtonStyle.TONAL, icon = Icons.Filled.Add)
        }
        if (s.importing) {
            LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = Spacing.lg))
        }
        when {
            s.loading -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
            s.characters.isEmpty() -> MimoEmptyState(
                stringResource(R.string.lib_empty_title), stringResource(R.string.lib_empty_body), Modifier.padding(top = Spacing.xxxl),
                stringResource(R.string.lib_import), { launchImport() })
            else -> LazyVerticalGrid(
                GridCells.Adaptive(160.dp), Modifier.fillMaxSize(),
                contentPadding = PaddingValues(Spacing.lg), horizontalArrangement = Arrangement.spacedBy(Spacing.md),
                verticalArrangement = Arrangement.spacedBy(Spacing.md)
            ) {
                if (s.activeId != null) item(span = { GridItemSpan(maxLineSpan) }) {
                    MimoButton(stringResource(R.string.lib_use_builtin), { vm.useBuiltIn() }, Modifier.fillMaxWidth(), MimoButtonStyle.OUTLINED)
                }
                items(s.characters, key = { it.id }) { m ->
                    val res = LocalContext.current.resources
                    MimoCharacterCard(
                        name = m.name,
                        subtitle = res.getQuantityString(R.plurals.animations_count, m.animations.size, m.animations.size),
                        active = m.id == s.activeId,
                        preview = rememberPreviewBitmap(vm.dir(m.id), m.preview, 320),
                        onClick = { vm.select(m.id) }
                    ) {
                        var open by remember { mutableStateOf(false) }
                        Box {
                            IconButton(onClick = { open = true }) { Icon(Icons.Filled.MoreVert, stringResource(R.string.menu_more)) }
                            DropdownMenu(open, { open = false }) {
                                DropdownMenuItem({ Text(stringResource(R.string.menu_select)) }, { open = false; vm.select(m.id) })
                                DropdownMenuItem({ Text(stringResource(R.string.menu_preview)) }, { open = false; previewTarget = m })
                                DropdownMenuItem({ Text(stringResource(R.string.menu_edit)) }, { open = false; onEdit(m.id) })
                                DropdownMenuItem({ Text(stringResource(R.string.menu_rename)) }, { open = false; renameTarget = m })
                                DropdownMenuItem({ Text(stringResource(R.string.menu_delete), color = MaterialTheme.colorScheme.error) }, { open = false; deleteTarget = m })
                            }
                        }
                    }
                }
            }
        }
    }

    renameTarget?.let { m ->
        var name by remember(m.id) { mutableStateOf(m.name) }
        AlertDialog(onDismissRequest = { renameTarget = null },
            title = { Text(stringResource(R.string.dlg_rename_title)) },
            text = { MimoTextField(name, { name = it }, stringResource(R.string.dlg_name), isError = name.isBlank()) },
            confirmButton = { TextButton(onClick = { vm.rename(m.id, name.trim()); renameTarget = null }, enabled = name.isNotBlank()) { Text(stringResource(R.string.dlg_save)) } },
            dismissButton = { TextButton(onClick = { renameTarget = null }) { Text(stringResource(R.string.dlg_cancel)) } })
    }
    deleteTarget?.let { m ->
        AlertDialog(onDismissRequest = { deleteTarget = null },
            title = { Text(stringResource(R.string.dlg_delete_title, m.name)) },
            text = { Text(stringResource(R.string.dlg_delete_body)) },
            confirmButton = { TextButton(onClick = { vm.delete(m.id); deleteTarget = null }) { Text(stringResource(R.string.menu_delete), color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text(stringResource(R.string.dlg_cancel)) } })
    }
    previewTarget?.let { m ->
        AlertDialog(onDismissRequest = { previewTarget = null },
            title = { Text(m.name) },
            text = {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    PetPreview(m, vm.dir(m.id), Modifier.size(200.dp))
                    val none = stringResource(R.string.detail_none)
                    Text("${stringResource(R.string.detail_id)}: ${m.id}\n${stringResource(R.string.detail_version)}: ${m.schemaVersion}\n" +
                        "${stringResource(R.string.detail_default)}: ${m.defaultAnimation ?: none}" +
                        (if (m.description.isNotBlank()) "\n${stringResource(R.string.detail_description)}: ${m.description}" else ""),
                        style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = { TextButton(onClick = { previewTarget = null }) { Text(stringResource(R.string.dlg_close)) } })
    }
    s.importErrors?.let { errs ->
        AlertDialog(onDismissRequest = { vm.dismissErrors() }, title = { Text(stringResource(R.string.dlg_import_failed)) },
            text = { Text(errs.take(15).joinToString("\n• ", "• ")) },
            confirmButton = { TextButton(onClick = { vm.dismissErrors() }) { Text(stringResource(R.string.dlg_ok)) } })
    }
    s.importNotes?.let { notes ->
        AlertDialog(onDismissRequest = { vm.dismissNotes() }, title = { Text(stringResource(R.string.dlg_import_notes)) },
            text = { Text(notes.take(15).joinToString("\n• ", "• ")) },
            confirmButton = { TextButton(onClick = { vm.dismissNotes() }) { Text(stringResource(R.string.dlg_ok)) } })
    }
    s.conflict?.let { st ->
        AlertDialog(onDismissRequest = { vm.resolveConflict(null) }, title = { Text(stringResource(R.string.dlg_conflict_title)) },
            text = { Text(stringResource(R.string.dlg_conflict_body, st.manifest.id)) },
            confirmButton = {
                Row {
                    TextButton(onClick = { vm.resolveConflict(CharacterImporter.Conflict.RENAME) }) { Text(stringResource(R.string.dlg_keep_both)) }
                    TextButton(onClick = { vm.resolveConflict(CharacterImporter.Conflict.REPLACE) }) { Text(stringResource(R.string.dlg_replace)) }
                }
            },
            dismissButton = { TextButton(onClick = { vm.resolveConflict(null) }) { Text(stringResource(R.string.dlg_cancel)) } })
    }
}
