package com.ozvuchka.app.speech

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference

/** Neural voice packages that are downloaded once and then work offline. */
enum class SpeechModel(
    val directoryName: String,
    val title: String,
    val sizeLabel: String,
    internal val source: ModelSource,
    internal val requiredFiles: List<String>,
) {
    SUPERTONIC(
        directoryName = "sherpa-onnx-supertonic-3-tts-int8-2026-05-11",
        title = "Supertonic 3",
        sizeLabel = "≈ 130 МБ",
        source = ModelSource.Archive(
            "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/sherpa-onnx-supertonic-3-tts-int8-2026-05-11.tar.bz2",
        ),
        requiredFiles = listOf(
            "duration_predictor.int8.onnx", "text_encoder.int8.onnx", "vector_estimator.int8.onnx",
            "vocoder.int8.onnx", "tts.json", "unicode_indexer.bin", "voice.bin",
        ),
    ),
    SUPERTONIC_FULL(
        directoryName = "supertonic-3-full",
        title = "Supertonic 3 · полная точность",
        sizeLabel = "≈ 400 МБ",
        source = ModelSource.Files(
            baseUrl = "https://huggingface.co/Supertone/supertonic-3/resolve/main/onnx",
            names = listOf("duration_predictor.onnx", "text_encoder.onnx", "vector_estimator.onnx", "vocoder.onnx"),
            copiedFrom = "sherpa-onnx-supertonic-3-tts-int8-2026-05-11",
            copiedNames = listOf("tts.json", "unicode_indexer.bin", "voice.bin"),
        ),
        requiredFiles = listOf(
            "duration_predictor.onnx", "text_encoder.onnx", "vector_estimator.onnx", "vocoder.onnx",
            "tts.json", "unicode_indexer.bin", "voice.bin",
        ),
    ),
    KOKORO(
        directoryName = "kokoro-int8-multi-lang-v1_0",
        title = "Kokoro v1.0",
        sizeLabel = "≈ 130 МБ",
        source = ModelSource.Archive(
            "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/kokoro-int8-multi-lang-v1_0.tar.bz2",
        ),
        requiredFiles = listOf("model.int8.onnx", "voices.bin", "tokens.txt", "espeak-ng-data/phontab"),
    ),
    KOKORO_FULL(
        directoryName = "kokoro-multi-lang-v1_0",
        title = "Kokoro v1.0 · полная точность",
        sizeLabel = "≈ 350 МБ",
        source = ModelSource.Archive(
            "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/kokoro-multi-lang-v1_0.tar.bz2",
        ),
        requiredFiles = listOf("model.onnx", "voices.bin", "tokens.txt", "espeak-ng-data/phontab"),
    ),
    VOSK(
        directoryName = "vosk-model-tts-ru-0.10-multi",
        title = "Vosk TTS 0.10",
        sizeLabel = "≈ 1,1 ГБ",
        source = ModelSource.Zip(
            url = "https://alphacephei.com/vosk/models/vosk-model-tts-ru-0.10-multi.zip",
            files = mapOf(
                "vosk-model-tts-ru-0.10-multi/model.onnx" to "model.onnx",
                "vosk-model-tts-ru-0.10-multi/bert/model.onnx" to "bert.onnx",
                "vosk-model-tts-ru-0.10-multi/bert/vocab.txt" to "vocab.txt",
                "vosk-model-tts-ru-0.10-multi/dictionary" to "dictionary",
                "vosk-model-tts-ru-0.10-multi/config.json" to "config.json",
            ),
            // The same weights with the graph's shapes resolved ahead of time: 2.6 s to load instead of
            // 57 s on the PC stand (see tools/voices/vosk-prepare.py). Without it the model as published
            // still works, just slowly.
            prepared = PreparedGraph(
                url = "https://huggingface.co/NGC404/sgspeech-vosk-tts-ru-0.10-prepared/resolve/main/model_fp32.onnx?download=true",
                name = "model-prepared.onnx",
                maxBytes = 240L * 1024 * 1024,
                sha256 = "0c476114d4fec7ff6bfdacef7d0d657b683da306c93d24711e48387f8e882cd0",
            ),
        ),
        // The acoustic model is model-fast.onnx, model-prepared.onnx, model-5steps.onnx or model.onnx:
        // VoskTts.isInstalled and VoskTts.acousticModel. An install from before the fast graph can be
        // upgraded by downloading the prepared graph alone (SpeechModels.upgrade).
        requiredFiles = listOf("bert.onnx", "vocab.txt", "dictionary", "config.json", "dictionary.idx"),
    ),
    KOKORO_RU(
        directoryName = "kokoro-ru-sveta-masha",
        title = "Kokoro RU · Свэта и Маша",
        sizeLabel = "≈ 330 МБ",
        source = ModelSource.Files(
            baseUrl = "https://huggingface.co/zaakirio/kokoro-ru/resolve/main",
            names = listOf(KokoroRu.BASE_MODEL, "voices/sveta.bin", "voices/masha.bin", KokoroRu.CONFIG) +
                KokoroRu.espeakFiles.map { "${KokoroRu.ESPEAK_DIR}/$it" },
            totalBytes = 328_000_000L,
        ),
        requiredFiles = listOf(
            KokoroRu.BASE_MODEL, KokoroRu.VOICES, KokoroRu.TOKENS, KokoroRu.CONFIG,
        ) + KokoroRu.espeakFiles.map { "${KokoroRu.ESPEAK_DIR}/$it" },
    ),
    KOKORO_RU_DIMA(
        directoryName = "kokoro-ru-dima",
        title = "Kokoro RU · Дима",
        sizeLabel = "≈ 330 МБ",
        source = ModelSource.Files(
            baseUrl = "https://huggingface.co/zaakirio/kokoro-ru/resolve/main",
            // A download of its own: config.json and the espeak-ng data are under a megabyte in the same
            // repository, so dima no longer pulls the 330 MB sveta-and-masha checkpoint for them.
            names = listOf(KokoroRu.DIMA_MODEL, "voices/dima.bin", KokoroRu.CONFIG) +
                KokoroRu.espeakFiles.map { "${KokoroRu.ESPEAK_DIR}/$it" },
            totalBytes = 328_000_000L,
        ),
        requiredFiles = listOf(KokoroRu.DIMA_MODEL, KokoroRu.VOICES, KokoroRu.TOKENS, KokoroRu.CONFIG) +
            KokoroRu.espeakFiles.map { "${KokoroRu.ESPEAK_DIR}/$it" },
    );

    /** Unquantized weights; the other variant of the same voice is the compact INT8 build. */
    val isFullPrecision: Boolean get() = this == SUPERTONIC_FULL || this == KOKORO_FULL

    /** What sets this download apart from the other variant of the same voice, for the download row. */
    val variantTitle: String get() = when {
        this == VOSK -> "57 голосов"
        this == KOKORO_RU -> "Свэта и Маша"
        this == KOKORO_RU_DIMA -> "Дима"
        isFullPrecision -> "Полная точность"
        else -> "Компактная INT8"
    }

    /** Both Russian Kokoro checkpoints become loadable files only after they are prepared. */
    internal val isKokoroRu: Boolean get() = this == KOKORO_RU || this == KOKORO_RU_DIMA

    /** The Kokoro archives also carry Chinese dictionaries that an English voice never reads. */
    internal fun keepArchiveEntry(path: String): Boolean = when (this) {
        KOKORO, KOKORO_FULL -> path.startsWith("espeak-ng-data/") ||
            path == "voices.bin" || path == "tokens.txt" || path == "LICENSE" ||
            path == "model.onnx" || path == "model.int8.onnx"
        else -> path.substringAfterLast('/') in requiredFiles
    }
}

internal sealed class ModelSource {
    class Archive(val url: String) : ModelSource()
    /** A zip from which only [files] are kept, each under a name of its own: path in the zip → file name. */
    class Zip(val url: String, val files: Map<String, String>, val prepared: PreparedGraph? = null) : ModelSource()
    class Files(
        val baseUrl: String,
        val names: List<String>,
        /** A directory of an already installed model whose [copiedNames] are reused as they are. */
        val copiedFrom: String? = null,
        val copiedNames: List<String> = emptyList(),
        /** Roughly how many bytes [names] weigh, for the progress bar. */
        val totalBytes: Long = 400L * 1024 * 1024,
    ) : ModelSource()
}

/** A graph of the same weights that loads much faster, fetched on top of the archive; the model works without it. */
internal class PreparedGraph(val url: String, val name: String, val maxBytes: Long, val sha256: String)

data class ModelInstallState(
    val model: SpeechModel,
    val stage: Stage,
    val completed: Long = 0,
    val total: Long = 0,
    val message: String? = null,
    /** The download adds the fast graph to an install that already works, rather than installing anew. */
    val upgrade: Boolean = false,
) {
    enum class Stage { QUEUED, DOWNLOADING, EXTRACTING, DONE, CANCELLED, FAILED }

    val fraction: Float? get() = if (total > 0) (completed.toFloat() / total).coerceIn(0f, 1f) else null
}

private class InstallCancelled : IOException("cancelled")

/**
 * Installs voice models into app-private storage. Work runs on one app-scoped thread, so a
 * download survives leaving the reader; interrupted archives resume with an HTTP Range request.
 */
object SpeechModels {
    private val worker = Executors.newSingleThreadExecutor { task ->
        Thread(task, "ozvuchka-model-install").apply { isDaemon = true }
    }
    private val mutableStates = MutableStateFlow<Map<SpeechModel, ModelInstallState>>(emptyMap())
    val states: StateFlow<Map<SpeechModel, ModelInstallState>> = mutableStates
    private val cancelled = java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<SpeechModel, Boolean>())
    private val activeConnection = AtomicReference<HttpURLConnection?>(null)
    @Volatile private var activeModel: SpeechModel? = null

    /** The download the user asked for, while a model it needs is being fetched first. */
    @Volatile private var activeRequest: SpeechModel? = null

    fun root(context: Context): File = File(context.applicationContext.filesDir, "speech_models")

    fun directory(context: Context, model: SpeechModel): File = File(root(context), model.directoryName)

    fun requiredFreeBytes(model: SpeechModel, upgrade: Boolean = false): Long {
        val megabytes = when (model) {
            SpeechModel.VOSK -> if (upgrade) 500L else 2_400L
            SpeechModel.SUPERTONIC_FULL -> 900L
            SpeechModel.KOKORO_FULL -> 800L
            SpeechModel.KOKORO_RU, SpeechModel.KOKORO_RU_DIMA -> 750L
            SpeechModel.SUPERTONIC, SpeechModel.KOKORO -> 350L
        }
        return megabytes * 1024 * 1024
    }

    fun installedSizeBytes(context: Context, model: SpeechModel): Long =
        directory(context, model).walkTopDown().filter { it.isFile }.sumOf { it.length() }

    private fun checkFreeSpace(root: File, model: SpeechModel, upgrade: Boolean = false) {
        val required = requiredFreeBytes(model, upgrade)
        val available = runCatching { android.os.StatFs(root.path).availableBytes }.getOrNull() ?: return
        check(available >= required) {
            val mb = 1024 * 1024
            "Недостаточно места: требуется ${required / mb} МБ, доступно ${available / mb} МБ"
        }
    }

    fun isInstalled(context: Context, model: SpeechModel): Boolean {
        val directory = directory(context, model)
        return model.requiredFiles.all { File(directory, it).let { file -> file.isFile && file.length() > 0 } } &&
            (model != SpeechModel.VOSK || VoskTts.isInstalled(directory))
    }

    /**
     * Whether [model] can gain the fast graph by downloading model-prepared.onnx alone. Every Vosk
     * install made before that graph is such a case; one already rewritten into model-fast.onnx is not.
     */
    fun isUpgradeable(context: Context, model: SpeechModel): Boolean =
        model == SpeechModel.VOSK && voskInstallKind(directory(context, model)) == VoskInstallKind.LEGACY

    fun isBusy(model: SpeechModel): Boolean = states.value[model]?.stage in setOf(
        ModelInstallState.Stage.QUEUED, ModelInstallState.Stage.DOWNLOADING, ModelInstallState.Stage.EXTRACTING,
    )

    fun install(context: Context, model: SpeechModel) {
        val app = context.applicationContext
        if (isInstalled(app, model) || isBusy(model)) return
        // A retry also retries the download this one is fetched with.
        (listOf(model) + prerequisites(model)).forEach { cancelled.remove(it) }
        publish(ModelInstallState(model, ModelInstallState.Stage.QUEUED))
        worker.execute {
            if (model in cancelled) {
                publish(ModelInstallState(model, ModelInstallState.Stage.CANCELLED))
                return@execute
            }
            activeRequest = model
            try {
                prerequisites(model).filterNot { isInstalled(app, it) }.forEach { needed ->
                    installNow(app, needed, request = model)
                }
                installNow(app, model)
                publish(ModelInstallState(model, ModelInstallState.Stage.DONE))
            } catch (_: InstallCancelled) {
                publish(ModelInstallState(model, ModelInstallState.Stage.CANCELLED, message = "Загрузка отменена"))
            } catch (error: Exception) {
                if (model in cancelled) {
                    publish(ModelInstallState(model, ModelInstallState.Stage.CANCELLED, message = "Загрузка отменена"))
                } else {
                    publish(
                        ModelInstallState(
                            model, ModelInstallState.Stage.FAILED,
                            message = "Не удалось загрузить ${model.title}: ${error.message ?: "ошибка сети"}",
                        )
                    )
                }
            } finally {
                activeConnection.set(null)
                activeModel = null
                activeRequest = null
            }
        }
    }

    /**
     * Adds the fast graph to an install made before it: fetches model-prepared.onnx only, checks it
     * against the same SHA-256 and rewrites the decoder in place. The old graph stays until the new
     * one is written, and an install the user never upgrades keeps working as it is.
     */
    fun upgrade(context: Context, model: SpeechModel) {
        val app = context.applicationContext
        if (model != SpeechModel.VOSK || !isUpgradeable(app, model) || isBusy(model)) return
        cancelled.remove(model)
        publishUpgrade(model, ModelInstallState.Stage.QUEUED)
        worker.execute {
            if (model in cancelled) {
                publishUpgrade(model, ModelInstallState.Stage.CANCELLED)
                return@execute
            }
            activeRequest = model
            try {
                upgradeNow(app, model)
                publishUpgrade(model, ModelInstallState.Stage.DONE)
            } catch (_: InstallCancelled) {
                publishUpgrade(model, ModelInstallState.Stage.CANCELLED, message = "Загрузка отменена")
            } catch (error: Exception) {
                if (model in cancelled) {
                    publishUpgrade(model, ModelInstallState.Stage.CANCELLED, message = "Загрузка отменена")
                } else {
                    publishUpgrade(
                        model, ModelInstallState.Stage.FAILED,
                        message = "Не удалось ускорить запуск ${model.title}: ${error.message ?: "ошибка сети"}",
                    )
                }
            } finally {
                activeConnection.set(null)
                activeModel = null
                activeRequest = null
            }
        }
    }

    /** Downloads [model] cannot work without. */
    private fun prerequisites(model: SpeechModel): List<SpeechModel> = when (model) {
        SpeechModel.SUPERTONIC_FULL -> listOf(SpeechModel.SUPERTONIC)
        else -> emptyList()
    }

    fun cancel(model: SpeechModel) {
        cancelled += model
        // The model on the wire may be one this download is fetching first; the request stops it too.
        if (activeModel == model || activeRequest == model) activeConnection.get()?.disconnect()
    }

    /** Removes an installed model. Partial downloads are kept only while an install is queued. */
    fun delete(context: Context, model: SpeechModel): Boolean {
        if (isBusy(model)) return false
        val directory = directory(context, model)
        val deleted = deleteOwned(root(context), directory)
        SynthesisHub.shared(context).invalidateModel(model)
        File(root(context), "${model.directoryName}.part").delete()
        File(root(context), "${model.directoryName}.prepared").delete()
        mutableStates.value = mutableStates.value - model
        return deleted
    }

    fun clearState(model: SpeechModel) {
        if (!isBusy(model)) mutableStates.value = mutableStates.value - model
    }

    private fun publish(state: ModelInstallState) {
        mutableStates.value = mutableStates.value + (state.model to state)
    }

    private fun publishUpgrade(
        model: SpeechModel,
        stage: ModelInstallState.Stage,
        completed: Long = 0,
        total: Long = 0,
        message: String? = null,
    ) = publish(ModelInstallState(model, stage, completed, total, message, upgrade = true))

    /** Stops when [model] itself or the download that asked for it was cancelled. */
    private fun checkCancelled(model: SpeechModel, request: SpeechModel = model) {
        if (model in cancelled || request in cancelled) throw InstallCancelled()
    }

    private fun installNow(context: Context, model: SpeechModel, request: SpeechModel = model) {
        if (isInstalled(context, model)) return
        activeModel = model
        val root = root(context)
        check(root.isDirectory || root.mkdirs()) { "Не удалось создать каталог моделей" }
        checkFreeSpace(root, model)
        val target = directory(context, model)
        val staging = File(root, "${model.directoryName}.installing")
        if (staging.exists()) check(deleteOwned(root, staging)) { "Не удалось очистить временные файлы" }
        check(staging.mkdirs()) { "Не удалось подготовить каталог модели" }
        try {
            when (val source = model.source) {
                is ModelSource.Archive -> {
                    val archive = File(root, "${model.directoryName}.part")
                    download(model, source.url, archive, maxBytes = 900L * 1024 * 1024, progressTotal = null, request = request)
                    extract(model, archive, staging, request)
                    archive.delete()
                }
                is ModelSource.Zip -> {
                    val archive = File(root, "${model.directoryName}.part")
                    download(model, source.url, archive, maxBytes = 900L * 1024 * 1024, progressTotal = null, request = request)
                    extractZip(model, source, archive, staging, request)
                    archive.delete()
                    source.prepared?.let { fetchPrepared(model, it, staging, request) }
                    if (model == SpeechModel.VOSK) prepareVosk(model, staging, request)
                }
                is ModelSource.Files -> {
                    source.copiedFrom?.let { from ->
                        val origin = File(root, from)
                        source.copiedNames.forEach { name ->
                            val target = File(staging, name)
                            target.parentFile?.mkdirs()
                            File(origin, name).inputStream().use { input -> target.outputStream().use { input.copyTo(it) } }
                        }
                    }
                    var completed = 0L
                    source.names.forEach { name ->
                        checkCancelled(model, request)
                        val file = File(staging, name)
                        file.parentFile?.mkdirs()
                        completed += download(
                            model, "${source.baseUrl}/$name?download=true", file,
                            maxBytes = 400L * 1024 * 1024, progressTotal = source.totalBytes, offset = completed,
                            request = request,
                        )
                    }
                    if (model.isKokoroRu) prepareKokoroRu(model, staging, request)
                }
            }
            checkCancelled(model, request)
            check(model.requiredFiles.all { File(staging, it).length() > 0 }) { "Модель загружена не полностью" }
            if (target.exists()) check(deleteOwned(root, target)) { "Не удалось заменить повреждённую модель" }
            check(staging.renameTo(target)) { "Не удалось завершить установку" }
            // A model installed as another's prerequisite (the base Supertonic before the full one) is done too.
            publish(ModelInstallState(model, ModelInstallState.Stage.DONE))
        } catch (error: InstallCancelled) {
            // Nobody may be left in «Загрузка…»: the row of the model that was on the wire returns to
            // «Скачать» as well as the row the user pressed «Отмена» on.
            publish(ModelInstallState(model, ModelInstallState.Stage.CANCELLED, message = "Загрузка отменена"))
            throw error
        } catch (error: Exception) {
            // The same for a failure: a prerequisite that broke must not read «Загрузка…» forever.
            if (model != request) {
                publish(
                    ModelInstallState(
                        model, ModelInstallState.Stage.FAILED,
                        message = "Не удалось загрузить ${model.title}: ${error.message ?: "ошибка сети"}",
                    )
                )
            }
            throw error
        } finally {
            if (staging.exists()) deleteOwned(root, staging)
        }
    }

    /** Downloads one file of [model]; progress is reported relative to [offset] for multi-file models. */
    private fun download(
        model: SpeechModel,
        url: String,
        file: File,
        maxBytes: Long,
        progressTotal: Long?,
        offset: Long = 0,
        request: SpeechModel = model,
    ): Long = downloadResumable(url, file, maxBytes, activeConnection, checkCancelled = { checkCancelled(model, request) }) { bytes, total ->
        publish(ModelInstallState(model, ModelInstallState.Stage.DOWNLOADING, offset + bytes, progressTotal ?: total))
    }

    private fun extract(model: SpeechModel, archive: File, staging: File, request: SpeechModel = model) {
        publish(ModelInstallState(model, ModelInstallState.Stage.EXTRACTING, 0, archive.length()))
        val buffer = ByteArray(256 * 1024)
        var totalBytes = 0L
        val counting = CountingInputStream(BufferedInputStream(FileInputStream(archive), 1 shl 16))
        BZip2CompressorInputStream(counting, false).use { bz2 ->
            TarArchiveInputStream(bz2).use { tar ->
                var lastReport = 0L
                while (true) {
                    checkCancelled(model, request)
                    @Suppress("DEPRECATION")
                    val entry = tar.nextTarEntry ?: break
                    val name = entry.name.replace('\\', '/')
                    val parts = name.split('/').filter { it.isNotEmpty() && it != "." }
                    check(!name.startsWith('/') && !name.contains(':') && parts.none { it == ".." }) {
                        "архив содержит недопустимый путь"
                    }
                    // Every archive has one top-level directory named after the model.
                    val relative = parts.drop(1).joinToString("/")
                    if (relative.isEmpty() || entry.isDirectory) continue
                    if (!entry.isFile) continue // symlinks are skipped, never followed
                    if (!model.keepArchiveEntry(relative)) continue
                    check(entry.size in 0L..700L * 1024 * 1024) { "некорректный размер файла" }
                    totalBytes += entry.size
                    check(totalBytes <= 1_200L * 1024 * 1024) { "архив слишком велик" }
                    // Supertonic files are looked up by name only, whatever folder the archive uses.
                    val keepTree = model == SpeechModel.KOKORO || model == SpeechModel.KOKORO_FULL
                    val output = File(staging, if (keepTree) relative else relative.substringAfterLast('/'))
                    check(output.canonicalPath.startsWith(staging.canonicalPath + File.separator)) {
                        "архив содержит недопустимый путь"
                    }
                    output.parentFile?.mkdirs()
                    var written = 0L
                    BufferedOutputStream(FileOutputStream(output)).use { sink ->
                        while (written < entry.size) {
                            checkCancelled(model, request)
                            val count = tar.read(buffer, 0, minOf(buffer.size.toLong(), entry.size - written).toInt())
                            check(count > 0) { "файл модели повреждён: $relative" }
                            sink.write(buffer, 0, count)
                            written += count
                        }
                    }
                    val now = System.currentTimeMillis()
                    if (now - lastReport > 250) {
                        lastReport = now
                        publish(ModelInstallState(model, ModelInstallState.Stage.EXTRACTING, counting.count, archive.length()))
                    }
                }
            }
        }
    }

    /**
     * Fetches [prepared] next to the model as it came from the archive. A failure here is not a failure
     * of the install: the model works without the faster graph, it just takes tens of seconds to load.
     */
    private fun fetchPrepared(model: SpeechModel, prepared: PreparedGraph, staging: File, request: SpeechModel = model) {
        val target = File(staging, prepared.name)
        try {
            val bytes = downloadResumable(
                prepared.url, target, prepared.maxBytes, activeConnection,
                checkCancelled = { checkCancelled(model, request) },
            ) { done, total ->
                publish(
                    ModelInstallState(
                        model, ModelInstallState.Stage.DOWNLOADING, done, total,
                        message = "Скачиваем ускоренный граф",
                    )
                )
            }
            check(bytes > prepared.maxBytes / 2) { "ускоренный граф скачался не полностью" }
            check(sha256Hex(target) == prepared.sha256) { "ускоренный граф повреждён" }
            // Same weights, so the graph from the archive is no longer needed; on a failed rewrite below
            // the prepared graph is the acoustic model.
            File(staging, "model.onnx").delete()
        } catch (cancelled: InstallCancelled) {
            target.delete()
            throw cancelled
        } catch (error: Exception) {
            android.util.Log.w("SpeechModels", "Vosk prepared graph skipped", error)
            target.delete()
        }
    }

    /**
     * The dictionary index, and the decoder cut to [VoskDecoderSteps.STEPS] steps; if the model is not
     * as expected, the graph stays as it was. A graph whose shapes were resolved ahead of time (see
     * [PreparedGraph]) is named model-fast.onnx, which also tells [VoskTts] to keep ONNX Runtime's
     * optimized copy of it.
     */
    private fun prepareVosk(model: SpeechModel, staging: File, request: SpeechModel = model) {
        publish(ModelInstallState(model, ModelInstallState.Stage.EXTRACTING, message = "Готовим словарь"))
        VoskDictionary.buildIndex(File(staging, "dictionary"), File(staging, "dictionary.idx"))
        checkCancelled(model, request)
        publish(ModelInstallState(model, ModelInstallState.Stage.EXTRACTING, message = "Ускоряем модель"))
        val prepared = File(staging, "model-prepared.onnx").takeIf { it.isFile && it.length() > 0 }
        val original = File(staging, "model.onnx")
        val source = prepared ?: original
        val faster = File(staging, if (prepared != null) "model-fast.onnx" else "model-5steps.onnx")
        try {
            VoskDecoderSteps.rewrite(source, faster)
            source.delete()
        } catch (error: Exception) {
            android.util.Log.w("SpeechModels", "Vosk decoder kept at 10 steps", error)
            faster.delete()
            File(faster.path + ".part").delete()
        }
    }

    /**
     * The in-place upgrade of an old Vosk install: model-prepared.onnx is downloaded and checked, the
     * decoder is rewritten into model-fast.onnx, and only then are the graphs it supersedes removed.
     * A rewrite that fails keeps the prepared graph as the acoustic model: it loads in seconds anyway.
     */
    private fun upgradeNow(context: Context, model: SpeechModel) {
        val prepared = (model.source as? ModelSource.Zip)?.prepared
            ?: error("у ${model.title} нет ускоренного графа")
        val root = root(context)
        checkFreeSpace(root, model, upgrade = true)
        val target = directory(context, model)
        val download = File(root, "${model.directoryName}.prepared")
        try {
            val bytes = downloadResumable(
                prepared.url, download, prepared.maxBytes, activeConnection,
                checkCancelled = { checkCancelled(model) },
            ) { done, total ->
                publishUpgrade(
                    model, ModelInstallState.Stage.DOWNLOADING, done, total,
                    message = "Скачиваем ускоренный граф",
                )
            }
            check(bytes > prepared.maxBytes / 2) { "ускоренный граф скачался не полностью" }
            check(sha256Hex(download) == prepared.sha256) {
                download.delete()
                "ускоренный граф повреждён"
            }
            checkCancelled(model)
            publishUpgrade(model, ModelInstallState.Stage.EXTRACTING, message = "Ускоряем модель")
            val fast = File(target, VOSK_FAST_GRAPH)
            try {
                VoskDecoderSteps.rewrite(download, fast)
            } catch (error: Exception) {
                android.util.Log.w("SpeechModels", "Vosk decoder kept at 10 steps", error)
                fast.delete()
                File(fast.path + ".part").delete()
                val fallback = File(target, "model-prepared.onnx")
                OrtCache.forget(File(fallback.path + ".ort"), File(fallback.path + ".ort.stamp"))
                fallback.delete()
                check(download.renameTo(fallback)) { "Не удалось заменить граф модели" }
            }
            // The graph just written supersedes what the install had, its old .ort copy included.
            val kept = if (fast.exists()) VOSK_FAST_GRAPH else "model-prepared.onnx"
            listOf(VOSK_FAST_GRAPH, "model-prepared.onnx", "model-5steps.onnx", "model.onnx")
                .filter { it != kept }
                .forEach { name ->
                    val old = File(target, name)
                    old.delete()
                    File(old.path + ".ort").delete()
                    File(old.path + ".ort.stamp").delete()
                }
        } finally {
            download.delete()
        }
        SynthesisHub.shared(context).invalidateModel(model)
    }

    /** The style packs joined, the vocabulary and the ONNX metadata sherpa-onnx expects. */
    private fun prepareKokoroRu(model: SpeechModel, staging: File, request: SpeechModel = model) {
        publish(ModelInstallState(model, ModelInstallState.Stage.EXTRACTING, message = "Готовим голоса"))
        // A cut-short 326 MB download would be loaded by sherpa-onnx, which ends the process on a
        // broken ONNX; the install has to fail here instead.
        KokoroRu.requireCheckpoint(File(staging, KokoroRu.modelFile(model)))
        KokoroRu.prepare(staging, model)
        checkCancelled(model, request)
    }

    private fun extractZip(model: SpeechModel, source: ModelSource.Zip, archive: File, staging: File, request: SpeechModel = model) {
        publish(ModelInstallState(model, ModelInstallState.Stage.EXTRACTING, 0, archive.length()))
        var lastReport = 0L
        unzipSelected(archive, source.files, staging, checkCancelled = { checkCancelled(model, request) }) { read ->
            val now = System.currentTimeMillis()
            if (now - lastReport > 250) {
                lastReport = now
                publish(ModelInstallState(model, ModelInstallState.Stage.EXTRACTING, read, archive.length()))
            }
        }
    }

    private fun deleteOwned(root: File, directory: File): Boolean {
        if (!directory.exists()) return true
        // Only fixed-name children of filesDir/speech_models are ever removed.
        if (directory.parentFile?.canonicalFile != root.canonicalFile) return false
        return directory.walkBottomUp().all { it.delete() || !it.exists() }
    }

    private class CountingInputStream(private val input: java.io.InputStream) : java.io.FilterInputStream(input) {
        @Volatile var count = 0L
            private set

        override fun read(): Int = super.read().also { if (it >= 0) count++ }

        override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also { if (it > 0) count += it }

        override fun skip(n: Long): Long = super.skip(n).also { count += it }
    }
}

/**
 * Writes the entries of [archive] listed in [files] (path in the zip → file name) into [staging] and
 * skips the rest. Only those fixed names reach the disk, so no path inside the zip is ever trusted.
 * [progress] gets the compressed bytes read so far.
 */
internal fun unzipSelected(
    archive: File,
    files: Map<String, String>,
    staging: File,
    checkCancelled: () -> Unit = {},
    progress: (Long) -> Unit = {},
) {
    val buffer = ByteArray(256 * 1024)
    var read = 0L
    val counting = object : java.io.FilterInputStream(BufferedInputStream(FileInputStream(archive), 1 shl 16)) {
        override fun read(): Int = super.read().also { if (it >= 0) read++ }
        override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also { if (it > 0) read += it }
    }
    val found = HashSet<String>()
    java.util.zip.ZipInputStream(counting).use { zip ->
        while (true) {
            checkCancelled()
            val entry = zip.nextEntry ?: break
            val name = files[entry.name.replace('\\', '/')] ?: continue
            if (entry.isDirectory) continue
            var written = 0L
            BufferedOutputStream(FileOutputStream(File(staging, name))).use { sink ->
                while (true) {
                    checkCancelled()
                    val count = zip.read(buffer)
                    if (count < 0) break
                    sink.write(buffer, 0, count)
                    written += count
                    check(written <= 700L * 1024 * 1024) { "некорректный размер файла" }
                    progress(read)
                }
            }
            found += name
        }
    }
    val missing = files.values.toSet() - found
    check(missing.isEmpty()) { "в архиве нет ${missing.joinToString()}" }
}
