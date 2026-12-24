package dev.marc.japanesehelper

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.res.stringResource
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import dev.marc.japanesehelper.ui.AboutScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import android.content.Intent
import android.net.Uri
import androidx.activity.viewModels
import androidx.core.content.IntentCompat
import dev.marc.japanesehelper.ui.CameraScreen
import dev.marc.japanesehelper.ui.HomeScreen
import dev.marc.japanesehelper.ui.ReaderScreen
import dev.marc.japanesehelper.ui.WordsScreen

class MainActivity : ComponentActivity() {
    private val vm: ReaderViewModel by viewModels()
    private val study: StudyViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) openFrom(intent)
        setContent {
            // E-ink : toujours en clair, le thème sombre y est peu lisible et rémanent
            val dark = isSystemInDarkTheme() && !EInk.isEInk
            MaterialTheme(colorScheme = if (dark) darkColorScheme() else lightColorScheme()) {
                val vm = vm
                val source by vm.source.collectAsStateWithLifecycle()
                val wordsOpen by study.open.collectAsStateWithLifecycle()
                val studyError by study.error.collectAsStateWithLifecycle()
                val error by vm.error.collectAsStateWithLifecycle()

                val cameraOpen by vm.cameraOpen.collectAsStateWithLifecycle()
                var aboutOpen by rememberSaveable { mutableStateOf(false) }

                val current = source
                when {
                    aboutOpen -> {
                        BackHandler { aboutOpen = false }
                        AboutScreen(appVersion(), onClose = { aboutOpen = false })
                    }
                    cameraOpen -> {
                        BackHandler { vm.closeCamera() }
                        CameraScreen(vm.capturesDir, onCaptured = vm::onPhotoCaptured, onClose = vm::closeCamera)
                    }
                    wordsOpen -> WordsScreen(study, vm::tagLabel)
                    current == null -> HomeScreen(vm, study, onAbout = { aboutOpen = true })
                    else -> {
                        BackHandler { vm.close() }
                        // Autre archive : pager et zoom repartent de zéro. Une séance photo garde les siens.
                        key(if (current is CapturedPages) CapturedPages::class else current) { ReaderScreen(vm, study, current) }
                    }
                }

                (error ?: studyError)?.let {
                    val dismiss = if (error != null) vm::dismissError else study::dismissError
                    AlertDialog(
                        onDismissRequest = dismiss,
                        confirmButton = { TextButton(onClick = dismiss) { Text(stringResource(R.string.ok)) } },
                        text = { Text(it) },
                    )
                }
            }
        }
    }

    private fun appVersion(): String = packageManager.getPackageInfo(packageName, 0).versionName.orEmpty()

    override fun onResume() {
        super.onResume()
        study.refresh()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openFrom(intent)
    }

    /** Fichiers reçus d'une autre appli (Ouvrir avec / Partager). */
    private fun openFrom(intent: Intent) {
        val uris = when (intent.action) {
            Intent.ACTION_VIEW -> listOfNotNull(intent.data)
            Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
            Intent.ACTION_SEND_MULTIPLE -> IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
            else -> emptyList()
        }
        if (uris.isEmpty()) return
        study.closeWords()
        vm.open(uris)
    }
}
