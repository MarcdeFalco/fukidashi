package dev.marc.japanesehelper

import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import dev.marc.japanesehelper.core.BubbleDetector
import dev.marc.japanesehelper.core.Box as TextBox
import dev.marc.japanesehelper.core.Detection
import dev.marc.japanesehelper.core.MangaOcr
import dev.marc.japanesehelper.core.RgbImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt
import kotlin.system.measureTimeMillis

/**
 * Détection + OCR sur le téléphone. Un seul appel aux modèles à la fois.
 *
 * Détecteur et encodeur (taille fixe) sur le NPU, décodeur (taille variable) sur le CPU.
 * Sans NPU (émulateur, autre puce), tout passe sur le CPU, en plus lent.
 */
class OcrEngine(private val context: Context, private val forceCpu: Boolean = false) {
    private val mutex = Mutex()
    internal var detector: BubbleDetector? = null
        private set
    internal var ocr: MangaOcr? = null
        private set

    /** Étape longue en cours, pour un écran rouvert pendant le chargement. */
    @Volatile private var step: Int? = null

    /** Charge les modèles ; [onStatus] reçoit les étapes longues (1re compilation NPU). */
    suspend fun load(onStatus: (Int) -> Unit = {}) = withContext(Dispatchers.IO) {
        step?.let(onStatus)
        mutex.withLock {
            if (ocr != null) return@withLock
            val env = OrtEnvironment.getEnvironment()
            val ms = measureTimeMillis {
                val (detFile, detOptions) = npuOrCpu("bubble_detector.onnx", onStatus)
                detector = BubbleDetector(detFile(), env, detOptions)
                val (encFile, encOptions) = npuOrCpu("manga_ocr/${MangaOcr.ENCODER_FILE}", onStatus)
                ocr = MangaOcr(
                    encFile(), copyAsset("manga_ocr/${MangaOcr.DECODER_FILE}"), copyAsset("manga_ocr/vocab.txt"), env,
                    encOptions, Accelerators.options(context, Backend.CPU, CPU_THREADS),
                )
            }
            step = null
            Log.i(TAG, "Modèles chargés en $ms ms")
        }
    }

    /**
     * Prépare un modèle pour le NPU (compilation mise en cache), ou pour le CPU si le NPU
     * est indisponible. Renvoie de quoi ouvrir la session.
     */
    private fun npuOrCpu(asset: String, onStatus: (Int) -> Unit): Pair<() -> File, OrtSession.SessionOptions> {
        val version = context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime
        val key = asset.substringAfterLast('/').removeSuffix(".onnx") + "@$version"
        return try {
            if (forceCpu) error("CPU forcé")
            val model = Accelerators.npuModel(context, key, CPU_THREADS) {
                step = R.string.status_npu_compile
                onStatus(R.string.status_npu_compile)
                copyAsset(asset)
            }
            if (!model.compiling) return Pair({ model.file }, model.options)
            // Compile maintenant pour savoir si le NPU fonctionne, puis libère la copie source
            OrtEnvironment.getEnvironment().createSession(model.file.path, model.options).close()
            if (model.compiled.exists()) model.file.delete()
            Log.i(TAG, "$asset compilé pour le NPU")
            val cached = Accelerators.npuModel(context, key, CPU_THREADS) { error("déjà compilé") }
            Pair({ cached.file }, cached.options)
        } catch (e: Exception) {
            Log.w(TAG, "NPU indisponible pour $asset, passage sur le CPU", e)
            Pair({ copyAsset(asset) }, Accelerators.options(context, Backend.CPU, CPU_THREADS))
        }
    }

    /** Copie un modèle des assets vers filesDir (ONNX Runtime veut un fichier), si besoin. */
    private fun copyAsset(path: String): File {
        val target = File(context.filesDir, "models/$path")
        val size = context.assets.openFd("models/$path").use { it.length }
        if (target.exists() && target.length() == size) return target
        target.parentFile?.mkdirs()
        context.assets.open("models/$path").use { input -> target.outputStream().use { input.copyTo(it) } }
        return target
    }

    /** Calcul de la détection d'avance en cours, que [recognize] interrompt. */
    @Volatile private var background: OrtSession.RunOptions? = null
    @Volatile private var interrupted = false

    /** Détection d'avance interrompue au profit d'une lecture de bulle : à relancer plus tard. */
    class Interrupted : Exception("détection interrompue")

    /**
     * Détecte les zones de texte d'une page. Avec [interruptible] (page d'avance), une lecture
     * de bulle demandée entre-temps interrompt le calcul (6 s sur un processeur lent) au lieu
     * de l'attendre, et [Interrupted] est levée.
     */
    suspend fun detect(page: Bitmap, interruptible: Boolean = false): List<Detection> = timed("Détection") {
        if (!interruptible) return@timed detector!!.detectBitmap(page)
        OrtSession.RunOptions().use { options ->
            interrupted = false
            background = options
            try {
                detector!!.detectBitmap(page, options)
            } catch (e: ai.onnxruntime.OrtException) {
                if (interrupted) throw Interrupted() else throw e
            } finally {
                background = null
            }
        }
    }

    suspend fun recognize(page: Bitmap, detection: Detection): String {
        background?.let {
            interrupted = true
            it.setTerminate(true)
        }
        return read(page, detection)
    }

    private suspend fun read(page: Bitmap, detection: Detection): String = timed("OCR") {
        val b = detection.box
        val x = b.left.toInt().coerceIn(0, page.width - 1)
        val y = b.top.toInt().coerceIn(0, page.height - 1)
        val crop = Bitmap.createBitmap(
            page, x, y,
            (b.right.toInt() - x).coerceIn(1, page.width - x),
            (b.bottom.toInt() - y).coerceIn(1, page.height - y),
        )
        ocr!!.recognize(crop.toRgbImage())
    }

    private suspend fun <T> timed(label: String, block: () -> T): T {
        load()
        return withContext(Dispatchers.Default) {
            mutex.withLock {
                val result: T
                val ms = measureTimeMillis { result = block() }
                Log.i(TAG, "$label : $ms ms")
                result
            }
        }
    }

    companion object {
        private const val TAG = "OcrEngine"

        private var instance: OcrEngine? = null

        /**
         * Moteur commun à toute l'appli. Un par écran, et l'appli quittée puis rouverte pendant la compilation
         * pour le NPU chargeait les modèles en double : la seconde compilation échouait et passait sur le CPU.
         */
        @Synchronized
        fun shared(context: Context): OcrEngine =
            instance ?: OcrEngine(context.applicationContext).also { instance = it }

        /** Les 6 cœurs « performance » du Snapdragon 8 Elite (mesuré : mieux que 4 ou 8). */
        private const val CPU_THREADS = 6
    }
}

/**
 * Détection sur une page : réduction à 1024 px par Android (bien plus rapide que la
 * réduction exacte façon PIL, sans effet notable sur la détection), puis coordonnées
 * ramenées à la page d'origine.
 */
fun BubbleDetector.detectBitmap(page: Bitmap, runOptions: OrtSession.RunOptions? = null): List<Detection> {
    val scale = BubbleDetector.SIZE.toFloat() / maxOf(page.width, page.height)
    if (scale >= 1f) return detect(page.toRgbImage(), runOptions)
    val t0 = System.nanoTime()
    val small = Bitmap.createScaledBitmap(page, (page.width * scale).roundToInt(), (page.height * scale).roundToInt(), true)
    val rgb = small.toRgbImage()
    val reductionMs = (System.nanoTime() - t0) / 1e6
    val dets = detect(rgb, runOptions)
    lastTimings.ms["réduction"] = reductionMs
    return dets.map { d ->
        d.copy(box = TextBox(d.box.left / scale, d.box.top / scale, d.box.right / scale, d.box.bottom / scale))
    }
}

fun Bitmap.toRgbImage(): RgbImage {
    val px = IntArray(width * height)
    getPixels(px, 0, width, 0, 0, width, height)
    return RgbImage(width, height, px)
}
