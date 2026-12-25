package dev.marc.japanesehelper.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import dev.marc.japanesehelper.DeepL
import dev.marc.japanesehelper.R
import dev.marc.japanesehelper.ReaderViewModel
import dev.marc.japanesehelper.RecentArchive
import dev.marc.japanesehelper.StudyViewModel

/** Selon l'appli qui range le fichier, un CBZ est annoncé sous l'un ou l'autre de ces types. */
private val ARCHIVE_TYPES = arrayOf(
    "application/zip",
    "application/x-zip-compressed",
    "application/x-cbz",
    "application/vnd.comicbook+zip",
    "application/octet-stream",
)

/** Archives proposées sur l'accueil ; les autres gardent leur page de reprise. */
private const val SHOWN_RECENTS = 5

@Composable
fun HomeScreen(vm: ReaderViewModel, study: StudyViewModel, onAbout: () -> Unit) {
    val modelsReady by vm.modelsReady.collectAsStateWithLifecycle()
    val loadingStatus by vm.loadingStatus.collectAsStateWithLifecycle()
    val opening by vm.opening.collectAsStateWithLifecycle()
    val recents by vm.recents.collectAsStateWithLifecycle()
    val due by study.dueCount.collectAsStateWithLifecycle()
    val pickImages = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { vm.open(it) }
    val pickCbz = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { vm.open(listOf(it)) }
    }

    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("吹き出し", style = MaterialTheme.typography.headlineLarge)
            Text("Fukidashi", style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.home_tagline), style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(48.dp))
            Button(onClick = vm::openCamera, Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.home_photograph))
            }
            OutlinedButton(onClick = { pickImages.launch(arrayOf("image/*")) }, Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.home_open_images))
            }
            OutlinedButton(
                onClick = {
                    pickCbz.launch(ARCHIVE_TYPES)
                },
                Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.home_open_cbz))
            }
            val reopenable = recents.filter { it.uri != null }.take(SHOWN_RECENTS)
            if (reopenable.isNotEmpty()) {
                Spacer(Modifier.height(24.dp))
                Text(stringResource(R.string.home_resume), style = MaterialTheme.typography.titleSmall)
                reopenable.forEach { RecentRow(it, onOpen = { vm.open(it) }, onForget = { vm.forget(it) }) }
            }
            Spacer(Modifier.height(24.dp))
            FilledTonalButton(onClick = study::openWords, Modifier.fillMaxWidth()) {
                Text(if (due > 0) pluralStringResource(R.plurals.home_words_due, due, due) else stringResource(R.string.words_title))
            }
            Spacer(Modifier.height(24.dp))
            Text(
                stringResource(if (opening) R.string.home_opening else if (modelsReady) R.string.home_models_ready else loadingStatus),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (DeepL.ENABLED) {
                var editKey by remember { mutableStateOf(false) }
                TextButton(onClick = { editKey = true }) { Text(stringResource(R.string.deepl_key)) }
                if (editKey) DeepLKeyDialog(vm.deepL, onDismiss = { editKey = false })
            }
            TextButton(onClick = onAbout) { Text(stringResource(R.string.home_about)) }
        }
    }
}

/** Archive récente : toucher pour reprendre à la page laissée, ✕ pour la retirer de la liste. */
@Composable
private fun RecentRow(recent: RecentArchive, onOpen: () -> Unit, onForget: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).clickable(onClick = onOpen).padding(vertical = 8.dp)) {
            Text(recent.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                stringResource(R.string.home_resume_page, recent.page + 1, recent.pageCount),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        val label = stringResource(R.string.home_forget, recent.title)
        TextButton(onClick = onForget, Modifier.semantics { contentDescription = label }) { Text("✕") }
    }
}
