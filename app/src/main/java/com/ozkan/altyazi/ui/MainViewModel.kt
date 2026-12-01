package com.ozkan.altyazi.ui

import android.app.Application
import android.graphics.Bitmap
import android.hardware.camera2.CameraManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.ozkan.altyazi.ai.AiTranslator
import com.ozkan.altyazi.ai.AiState
import com.ozkan.altyazi.camera.CameraSource
import com.ozkan.altyazi.camera.CameraSources
import com.ozkan.altyazi.camera.awaitCameraProvider
import com.ozkan.altyazi.camera.FrameCropper
import com.ozkan.altyazi.core.AiPrompt
import com.ozkan.altyazi.core.Read
import com.ozkan.altyazi.core.SpellingRepair
import com.ozkan.altyazi.core.SubtitleStabilizer
import com.ozkan.altyazi.core.SubtitleText
import com.ozkan.altyazi.core.RepeatFilter
import com.ozkan.altyazi.core.SlangNormalizer
import com.ozkan.altyazi.core.WordDictionary
import com.ozkan.altyazi.data.AppSettings
import com.ozkan.altyazi.data.FrameSource
import com.ozkan.altyazi.data.Language
import com.ozkan.altyazi.data.Roi
import com.ozkan.altyazi.data.SettingsRepository
import com.ozkan.altyazi.ocr.SubtitleEnhancer
import com.ozkan.altyazi.ocr.SubtitleOcr
import com.ozkan.altyazi.remote.RemotePlayController
import com.ozkan.altyazi.remote.StreamFrame
import com.ozkan.altyazi.translate.GameTranslation
import com.ozkan.altyazi.tv.TvLink
import com.ozkan.altyazi.translate.LineOrigin
import com.ozkan.altyazi.translate.ModelState
import com.ozkan.altyazi.translate.OfflineTranslator
import com.ozkan.altyazi.tts.Speaker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** One subtitle in the transcript and where its translation came from. */
data class SubtitleLine(
    val id: Long,
    val original: String,
    val translated: String,
    val origin: LineOrigin = LineOrigin.FAST,
)

/** Last subtitle's timings; [translateMs] is null when the line was translated by the AI. */
data class Metrics(val ocrMs: Long, val translateMs: Long?, val aiMs: Long? = null)

data class UiState(
    /** Chosen on every launch; null while the source picker is shown. */
    val source: FrameSource? = null,
    val settings: AppSettings = AppSettings(),
    val settingsLoaded: Boolean = false,
    val cameras: List<CameraSource> = emptyList(),
    val camerasLoaded: Boolean = false,
    val activeCameraId: String? = null,
    val cameraError: String? = null,
    val modelState: ModelState = ModelState.Checking,
    val showDownloadPrompt: Boolean = false,
    /** Translated subtitles, newest first. */
    val lines: List<SubtitleLine> = emptyList(),
    val subtitleOnScreen: Boolean = false,
    val metrics: Metrics? = null,
    val paused: Boolean = false,
    val focusMode: Boolean = false,
    val voiceMissing: Boolean = false,
    val aiState: AiState = AiState.Off,
    /** Game recognized from its translation pack (CouchSubs packs); null until a pack line is seen. */
    val packGame: String? = null,
    val showAiDownloadPrompt: Boolean = false,
)

/**
 * Pipeline: frame (camera or PS5 Remote Play) → subtitle crop → OCR → stabilizer → translation →
 * screen (+ voice).
 *
 * OCR runs on the analysis thread one frame at a time (CameraX keeps only the latest frame; stream
 * frames are skipped while a frame is being read), which gives natural back-pressure. Translation
 * runs on the main scope and the newest subtitle always wins.
 */
class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val settingsRepository = SettingsRepository(app)
    private val ocr = SubtitleOcr()
    private val translator = OfflineTranslator(viewModelScope)
    private val speaker = Speaker(app)
    private val stabilizer = SubtitleStabilizer()
    private val ai = AiTranslator(app, viewModelScope)
    val remote = RemotePlayController(app, viewModelScope)
    /** Game packs, online engines and the improved ML Kit layer (from CouchSubs). */
    val game = GameTranslation(app, viewModelScope)
    /** Translations on the TV, over the game (CouchSubs webOS app). */
    val tv = TvLink(app, viewModelScope)
    /** True while a stream frame is being read; newer frames are dropped meanwhile. */
    private val streamBusy = AtomicBoolean(false)
    @Volatile private var source: FrameSource? = null

    /** Recent AI translations given to the model as context (names, tone, forms of address). */
    private val aiContext = ArrayDeque<AiPrompt.ContextLine>()

    /** English dictionary for OCR repair; loaded once in the background (~0.5 MB asset). */
    @Volatile private var dictionary: WordDictionary? = null
    @Volatile private var repair: SpellingRepair? = null
    private var aiJob: Job? = null

    val analysisExecutor: ExecutorService = Executors.newSingleThreadExecutor { r -> Thread(r, "subtitle-analysis") }
    val analyzer = ImageAnalysis.Analyzer { image -> image.use(::analyze) }

    private val _ui = MutableStateFlow(UiState())
    val ui: StateFlow<UiState> = _ui.asStateFlow()

    // Snapshots read by the analysis thread.
    @Volatile private var settings = AppSettings()
    @Volatile private var paused = false
    @Volatile private var modelReady = false
    private var lastFrameAt = 0L

    private var translateJob: Job? = null
    private var translatorState: ModelState = ModelState.Checking
    private var nextLineId = 0L

    private val cameraInfos = mutableMapOf<String, CameraInfo>()
    private val cameraManager = app.getSystemService(CameraManager::class.java)
    private var cameraRefreshJob: Job? = null
    private val availabilityCallback = object : CameraManager.AvailabilityCallback() {
        override fun onCameraAvailable(cameraId: String) = scheduleCameraRefresh()
        override fun onCameraUnavailable(cameraId: String) = scheduleCameraRefresh()
    }

    init {
        viewModelScope.launch {
            var first = true
            settingsRepository.settings.collect { s ->
                val previous = settings
                settings = s
                val pairChanged = previous.sourceLanguage != s.sourceLanguage || previous.targetLanguage != s.targetLanguage
                val translationChanged = previous.translationEnabled != s.translationEnabled
                if (translationChanged) {
                    // Results of the old mode must never show up in the new one.
                    translateJob?.cancel()
                    aiJob?.cancel()
                    stabilizer.reset()
                    aiContext.clear()
                }
                if (s.translationEnabled && (first || pairChanged || translationChanged)) {
                    translator.prepare(s.sourceLanguage, s.targetLanguage)
                }
                if (first || pairChanged) stabilizer.reset()
                if (first || previous.speechLanguage != s.speechLanguage) speaker.setLanguage(s.speechLanguage.key)
                speaker.setRate(s.speechRate)
                speaker.setQueueMode(s.queueSpeech)
                if (first || previous.speak != s.speak) speaker.setEnabled(s.speak)
                if (!first && s.interruptsSpeech(previous)) speaker.stop()
                tv.setEnabled(s.tvOutput, s)
                ocr.dialogueOnly = s.dialogueOnly
                com.ozkan.altyazi.couchsubs.translation.SceneContext.game = s.gameNote.ifBlank { com.ozkan.altyazi.couchsubs.translation.SceneContext.DEFAULT_GAME }
                ai.setModel(com.ozkan.altyazi.ai.AiModelChoice.of(s.aiModel))
                val aiWanted = s.aiTranslation && s.translationEnabled
                if (first || aiWanted != (previous.aiTranslation && previous.translationEnabled)) {
                    if (aiWanted) ai.enable() else ai.disable()
                }
                if (pairChanged) aiContext.clear()
                if (previous.roi != s.roi || previous.streamRoi != s.streamRoi) stabilizer.reset()
                _ui.update { it.copy(settings = s, settingsLoaded = true) }
                if (first || translationChanged) publishModelState()
                if (first || previous.cameraId != s.cameraId) chooseCamera()
                first = false
            }
        }
        viewModelScope.launch {
            translator.state.collect { state ->
                translatorState = state
                publishModelState()
            }
        }
        viewModelScope.launch {
            ai.state.collect { state ->
                _ui.update {
                    it.copy(
                        aiState = state,
                        showAiDownloadPrompt = state is AiState.NeedsDownload && settings.aiTranslation && settings.translationEnabled,
                    )
                }
            }
        }
        viewModelScope.launch {
            val loaded = withContext(Dispatchers.IO) {
                runCatching { app.assets.open(DICTIONARY_ASSET).use(WordDictionary::load) }.getOrNull()
            }
            dictionary = loaded
            repair = loaded?.let(::SpellingRepair)
        }
        viewModelScope.launch {
            speaker.voiceAvailable.collect { available ->
                _ui.update { it.copy(voiceMissing = available == false) }
            }
        }
        cameraManager.registerAvailabilityCallback(availabilityCallback, Handler(Looper.getMainLooper()))
        viewModelScope.launch { refreshCameras() }
        remote.frameSink = ::onStreamFrame
        viewModelScope.launch { game.game.collect { title -> _ui.update { it.copy(packGame = title) } } }
    }

    /** Without translation there is no model to wait for, so the pipeline counts as ready. */
    private fun publishModelState() {
        val translating = settings.translationEnabled
        val state = if (translating) translatorState else ModelState.Ready
        modelReady = state is ModelState.Ready
        _ui.update { it.copy(modelState = state, showDownloadPrompt = translating && state is ModelState.NeedsDownload) }
    }

    // ---------- Source ----------

    /** Switches between camera and PS5 Remote Play; null returns to the source picker. */
    fun selectSource(value: FrameSource?) {
        if (value == source) return
        source = value
        speaker.stop()
        stabilizer.reset()
        if (value == FrameSource.REMOTE_PLAY) remote.startDiscovery() else remote.close()
        _ui.update { it.copy(source = value, subtitleOnScreen = false, metrics = null) }
    }

    // ---------- Camera ----------

    fun selectorFor(id: String?): CameraSelector? = id?.let { cameraInfos[it]?.cameraSelector }

    fun selectCamera(id: String) {
        _ui.update { it.copy(activeCameraId = id, cameraError = null) }
        updateSettings { it.copy(cameraId = id) }
    }

    fun onCameraError(message: String?) = _ui.update { it.copy(cameraError = message) }

    private fun scheduleCameraRefresh() {
        cameraRefreshJob?.cancel()
        cameraRefreshJob = viewModelScope.launch {
            delay(700) // coalesce the burst of events a USB plug/unplug produces
            refreshCameras()
        }
    }

    private suspend fun refreshCameras() {
        val provider = try {
            getApplication<Application>().awaitCameraProvider()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _ui.update { it.copy(cameraError = e.localizedMessage ?: e.javaClass.simpleName, camerasLoaded = true) }
            return
        }
        val previousIds = cameraInfos.keys.toSet()
        val sources = CameraSources.list(provider)
        cameraInfos.clear()
        sources.forEach { (source, info) -> cameraInfos[source.id] = info }
        _ui.update { it.copy(cameras = sources.map { s -> s.first }, camerasLoaded = true) }

        // A camera plugged in while the app is running is picked automatically.
        val newExternal = sources.map { it.first }.firstOrNull {
            it.kind == CameraSource.Kind.EXTERNAL && previousIds.isNotEmpty() && it.id !in previousIds
        }
        if (newExternal != null) selectCamera(newExternal.id) else chooseCamera()
    }

    private fun chooseCamera() {
        val cameras = _ui.value.cameras
        if (cameras.isEmpty()) {
            _ui.update { it.copy(activeCameraId = null) }
            return
        }
        val remembered = settings.cameraId?.takeIf { id -> cameras.any { it.id == id } }
        val chosen = remembered
            ?: cameras.firstOrNull { it.kind == CameraSource.Kind.EXTERNAL }?.id
            ?: cameras.firstOrNull { it.kind == CameraSource.Kind.BACK }?.id
            ?: cameras.first().id
        if (chosen != _ui.value.activeCameraId) _ui.update { it.copy(activeCameraId = chosen, cameraError = null) }
    }

    // ---------- Analysis pipeline ----------

    private fun analyze(image: ImageProxy) {
        if (source != FrameSource.CAMERA || paused || !modelReady) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastFrameAt < MIN_FRAME_INTERVAL_MS) return
        lastFrameAt = now
        val s = settings
        val crop = try {
            FrameCropper.crop(image, s.roi)
        } catch (e: Exception) {
            return
        } catch (e: OutOfMemoryError) {
            return
        }
        analyzeCrop(crop, s)
    }

    /**
     * Called on the stream's GL thread. The subtitle region is read back right away (already scaled
     * for OCR by the GPU) and recognized on the analysis thread.
     */
    private fun onStreamFrame(frame: StreamFrame) {
        if (source != FrameSource.REMOTE_PLAY || paused || !modelReady) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastFrameAt < MIN_FRAME_INTERVAL_MS || !streamBusy.compareAndSet(false, true)) return
        lastFrameAt = now
        val s = settings
        val crop = try {
            val roi = s.streamRoi
            val (w, h) = FrameCropper.ocrSize(
                roi.width * RemotePlayController.VIDEO_WIDTH,
                roi.height * RemotePlayController.VIDEO_HEIGHT,
            )
            frame.read(roi, w, h)
        } catch (e: Throwable) {
            streamBusy.set(false)
            return
        }
        try {
            analysisExecutor.execute {
                try {
                    analyzeCrop(crop, s)
                } finally {
                    streamBusy.set(false)
                }
            }
        } catch (e: java.util.concurrent.RejectedExecutionException) {
            crop.recycle()
            streamBusy.set(false)
        }
    }

    /** OCR + voting on one subtitle crop; runs on the analysis thread and recycles [crop]. */
    private fun analyzeCrop(crop: Bitmap, s: AppSettings) {
        val started = SystemClock.elapsedRealtime()
        val read = try {
            readSubtitle(crop, s)
        } catch (e: Exception) {
            Read.EMPTY
        } catch (e: OutOfMemoryError) {
            // A dropped frame is harmless; an uncaught error here would close the app.
            Read.EMPTY
        }
        val ocrMs = SystemClock.elapsedRealtime() - started

        // The AI fixes leftover OCR mistakes itself, so it can start from an earlier, 2-frame read.
        stabilizer.requiredHits = if (aiActive()) minOf(s.quality.requiredReads, AI_REQUIRED_READS) else s.quality.requiredReads
        when (val event = stabilizer.accept(if (SubtitleText.isMeaningful(read.text)) read else Read.EMPTY)) {
            is SubtitleStabilizer.Event.Commit -> onCommit(event.text, ocrMs)
            SubtitleStabilizer.Event.Cleared -> {
                _ui.update { it.copy(subtitleOnScreen = false) }
                tv.clear()
            }
            null -> Unit
        }
    }

    /**
     * OCRs the subtitle crop and, in dual-pass mode, a high-contrast copy that isolates the white
     * subtitle text from the scene behind it. The better-scoring read wins.
     */
    private fun readSubtitle(crop: Bitmap, s: AppSettings): Read {
        val english = s.sourceLanguage == Language.ENGLISH
        val variants = mutableListOf(crop)
        try {
            if (s.quality.dualPass) variants += SubtitleEnhancer.isolateSubtitleText(crop)
            return variants
                .map { bitmap ->
                    val raw = ocr.readBlocking(bitmap)
                    var text = SubtitleText.clean(raw.text, english)
                    val dict = if (english) dictionary else null
                    if (dict != null) text = repair?.repair(text) ?: text
                    Read.of(text, raw.confidence, dict)
                }
                .maxBy { it.score }
        } finally {
            // ~8 crops per second: free them now instead of waiting for the GC, which keeps memory
            // flat next to the 2.6 GB AI model.
            variants.forEach { it.recycle() }
        }
    }

    /**
     * Translation order for a committed subtitle:
     * 1. the game's translation pack (ready-made, reviewed, instant) for English → Turkish;
     * 2. the online engine with the user's key, if one is set up;
     * 3. the on-device AI (Gemma), if enabled;
     * 4. ML Kit, through CouchSubs' sentence layer for English → Turkish.
     */
    private val repeats = RepeatFilter()
    /** Lines being re-shown with their speaker name: the TV replaces the earlier read instead of stacking it. */
    private val upgradedIds = java.util.concurrent.ConcurrentHashMap.newKeySet<Long>()

    private fun onCommit(text: String, ocrMs: Long) {
        // The same line read again (often once with its coloured speaker name, once without): drop it,
        // or let the read with the name take the place of the one without.
        val upgrade = when (val d = repeats.check(text)) {
            RepeatFilter.Decision.Repeat -> return
            is RepeatFilter.Decision.Upgrade -> d.lineId
            RepeatFilter.Decision.New -> null
        }
        val seq = ++commitSeq
        viewModelScope.launch {
            // On-device AI runs one line at a time: a newer subtitle makes its pending work obsolete.
            // Other engines translate fast lines in parallel and are shown in order (fast dialogue).
            if (aiActive()) {
                translateJob?.cancel()
                aiJob?.cancel()
                skipUpTo(seq - 1)
            }
            val id = upgrade ?: lineIdFor(text)
            if (upgrade != null) upgradedIds += id
            repeats.remember(text, id)
            val s = settings
            if (!s.translationRequired) {
                // Passthrough: same cleaning as the translation pipeline, but no engine, model or AI.
                val line = SubtitleText.splitSpeaker(text)
                val cleaned = line.format(SubtitleText.toSentenceCase(line.body, s.sourceLanguage == Language.ENGLISH))
                presentInOrder(seq) { present(id, text, cleaned, LineOrigin.ORIGINAL, Metrics(ocrMs, 0)) }
                return@launch
            }
            val job = launch {
                val started = SystemClock.elapsedRealtime()
                if (s.gameTranslationPair && s.packsEnabled) {
                    game.lookup(text)?.let { match ->
                        presentInOrder(seq) { present(id, text, match.text, LineOrigin.PACK, Metrics(ocrMs, SystemClock.elapsedRealtime() - started)) }
                        return@launch
                    }
                }
                if (s.sourceLanguage == Language.ENGLISH && game.onlineConfigured(s)) {
                    // The picture of the moment the line was read, so the AI sees the situation.
                    val scene = if (s.sceneImage) sceneJpeg() else null
                    val online = async(Dispatchers.IO) {
                        com.ozkan.altyazi.couchsubs.translation.SceneContext.image = scene
                        // The speaker name stays as it is (and keeps its colour); only the spoken line is translated.
                        val line = SubtitleText.splitSpeaker(text)
                        runCatching { game.translateOnline(line.body, s, translator::translateBlocking).let { it.copy(text = line.format(it.text)) } }.getOrNull()
                    }
                    // Two steps, so the subtitle is never late: if the AI hasn't answered quickly, the offline
                    // translation shows first and the AI's replaces it (phone and TV) when it arrives.
                    val quick = withTimeoutOrNull(EARLY_MS) { online.await() }
                    // The online engine is paused (rate limit) or failed at once: the on-device AI, when on,
                    // does the line instead of the offline translator.
                    if (quick != null && quick.origin != LineOrigin.ONLINE && aiActive()) {
                        presentInOrder(seq) { }
                        translateWithAi(id, text, ocrMs)
                        return@launch
                    }
                    if (quick != null) {
                        presentInOrder(seq) { present(id, text, quick.text, quick.origin, Metrics(ocrMs, SystemClock.elapsedRealtime() - started)) }
                        return@launch
                    }
                    val draft = translateFast(text)
                    if (draft != null) presentInOrder(seq) { present(id, text, draft.first, LineOrigin.FAST, Metrics(ocrMs, draft.second)) }
                    val result = online.await()
                    if (draft == null) {
                        if (result != null) presentInOrder(seq) { present(id, text, result.text, result.origin, Metrics(ocrMs, SystemClock.elapsedRealtime() - started)) }
                        else presentInOrder(seq) { }
                    } else if (result != null && result.origin == LineOrigin.ONLINE && result.text != draft.first) {
                        improve(id, text, result.text, Metrics(ocrMs, SystemClock.elapsedRealtime() - started))
                    } else if (aiActive()) {
                        // The online engine failed late: the on-device AI improves the offline draft.
                        aiTranslation(text)?.let { improve(id, text, it, Metrics(ocrMs, SystemClock.elapsedRealtime() - started)) }
                    }
                    return@launch
                }
                if (aiActive()) {
                    presentInOrder(seq) { }
                    translateWithAi(id, text, ocrMs)
                    return@launch
                }
                val translated = translateFast(text)
                if (translated == null) {
                    presentInOrder(seq) { }
                    return@launch
                }
                presentInOrder(seq) { present(id, text, translated.first, LineOrigin.FAST, Metrics(ocrMs, translated.second)) }
            }
            translateJob = job
        }
    }

    // ---------- Showing lines in the order they were read ----------

    private var commitSeq = 0L
    private var nextToShow = 1L
    private val ready = sortedMapOf<Long, () -> Unit>()

    /**
     * Shows a finished line once every earlier line has been shown (or given up on), so parallel
     * translations of fast dialogue reach the phone and the TV in the right order. A line that takes
     * longer than [ORDER_WAIT_MS] is skipped over; it is still shown when it arrives.
     */
    private fun presentInOrder(seq: Long, show: () -> Unit) {
        if (seq < nextToShow) {
            show()
            return
        }
        ready[seq] = show
        drainReady()
        if (ready.isNotEmpty()) {
            val waitingFor = nextToShow
            viewModelScope.launch {
                kotlinx.coroutines.delay(ORDER_WAIT_MS)
                if (nextToShow == waitingFor && ready.isNotEmpty()) {
                    nextToShow = waitingFor + 1
                    drainReady()
                }
            }
        }
    }

    private fun skipUpTo(seq: Long) {
        if (seq >= nextToShow) {
            nextToShow = seq + 1
            ready.headMap(nextToShow).clear()
        }
        drainReady()
    }

    private fun drainReady() {
        while (true) {
            val show = ready.remove(nextToShow) ?: return
            nextToShow++
            show()
        }
    }

    /** Shows a finished translation, keeps it as context for the AI and reads it aloud if enabled. */
    /** A small JPEG (~512 px wide) of the current Remote Play picture, or null (camera mode / no picture). */
    private fun sceneJpeg(): ByteArray? = runCatching {
        val frame = remote.preview.value ?: return null
        val src = frame.bitmap
        val scaled = android.graphics.Bitmap.createScaledBitmap(src, 512, 512 * src.height / src.width, true)
        java.io.ByteArrayOutputStream().use { out ->
            scaled.compress(android.graphics.Bitmap.CompressFormat.JPEG, 60, out)
            if (scaled !== src) scaled.recycle()
            out.toByteArray()
        }
    }.getOrNull()

    /**
     * The AI's translation arrived after the offline one was shown: it takes that line's place. On the
     * TV only while it is still the newest line (a newer line is never overwritten).
     */
    private fun improve(id: Long, text: String, translated: String, metrics: Metrics) {
        if (_ui.value.lines.none { it.id == id }) return
        runCatching { android.util.Log.d("PSTP-Translate", "[ONLINE-late ${metrics.translateMs}ms] $text => $translated") }
        val newest = _ui.value.lines.firstOrNull()?.id == id
        showLine(SubtitleLine(id, text, translated, LineOrigin.ONLINE))
        if (newest) tv.subtitle(translated, replaces = true)
        aiContext.addLast(AiPrompt.ContextLine(text, translated))
        while (aiContext.size > AI_CONTEXT_LINES) aiContext.removeFirst()
    }

    private fun present(id: Long, text: String, translated: String, origin: LineOrigin, metrics: Metrics) {
        runCatching { android.util.Log.d("PSTP-Translate", "[$origin ${metrics.translateMs ?: metrics.aiMs}ms] $text => $translated") }
        showLine(SubtitleLine(id, text, translated, origin), metrics)
        tv.subtitle(translated, replaces = upgradedIds.remove(id))
        if (origin != LineOrigin.ORIGINAL) aiContext.addLast(AiPrompt.ContextLine(text, translated))
        while (aiContext.size > AI_CONTEXT_LINES) aiContext.removeFirst()
        if (settings.speak) speaker.speak(translated)
    }

    private fun aiActive() = settings.aiTranslation && settings.translationEnabled && ai.state.value is AiState.Ready

    /**
     * Typewriter-style subtitles grow in place: if the committed text extends the latest line, that
     * line is reused instead of stacking a near-duplicate in the history.
     */
    private fun lineIdFor(text: String): Long {
        val last = _ui.value.lines.firstOrNull() ?: return nextLineId++
        val prev = last.original
        val extends = text.length > prev.length &&
            text.startsWith(prev.take((prev.length * 0.8).toInt().coerceAtLeast(4)), ignoreCase = true)
        return if (extends) last.id else nextLineId++
    }

    /** Inserts [line], or replaces the line with the same id (typewriter extension / streaming). */
    private fun showLine(line: SubtitleLine, metrics: Metrics? = null) {
        _ui.update { state ->
            val replaced = state.lines.any { it.id == line.id }
            state.copy(
                lines = if (replaced) state.lines.map { if (it.id == line.id) line else it }
                else (listOf(line) + state.lines).take(HISTORY_LIMIT),
                subtitleOnScreen = true,
                metrics = metrics ?: state.metrics,
            )
        }
    }

    /** ML Kit translation; returns the text and its duration, or null on failure. */
    private suspend fun translateFast(text: String): Pair<String, Long>? {
        val started = SystemClock.elapsedRealtime()
        return try {
            translate(text) to (SystemClock.elapsedRealtime() - started)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    /**
     * AI-only translation: the line appears once, complete, when the on-device model has finished.
     * Nothing is shown in between (the previous subtitle stays on screen), so a line never changes
     * after it appears. Only if the model fails, times out or replies with something implausible
     * does the regular offline translator provide the line instead. A newer subtitle cancels this
     * job, which also stops generation.
     */
    /** A line still being written by the on-device AI: shown in place, the TV line replaced as it grows. */
    private fun showPartial(id: Long, text: String, partial: String) {
        val first = id !in partialIds
        partialIds += id
        upgradedIds += id // the finished line replaces this one on the TV
        showLine(SubtitleLine(id, text, partial, LineOrigin.AI))
        tv.subtitle(partial, replaces = !first)
    }

    private val partialIds = java.util.concurrent.ConcurrentHashMap.newKeySet<Long>()

    /** The on-device AI's translation of [text] (speaker name kept), or null on timeout / failure. */
    private suspend fun aiTranslation(text: String): String? {
        val s = settings
        val line = SubtitleText.splitSpeaker(text)
        val body = SubtitleText.toSentenceCase(line.body, s.sourceLanguage == Language.ENGLISH)
        return withTimeoutOrNull(AI_TIMEOUT_MS) {
            ai.translate(body, s.sourceLanguage.englishName(), s.targetLanguage.englishName(), aiContext.toList())
        }?.let { line.format(if (s.targetLanguage.key == "th") AiPrompt.casualThai(it) else it) }
    }

    private suspend fun translateWithAi(id: Long, text: String, ocrMs: Long) {
        val s = settings
        val started = SystemClock.elapsedRealtime()

        val english = s.sourceLanguage == Language.ENGLISH
        val speakerLine = SubtitleText.splitSpeaker(text)
        val body = SubtitleText.toSentenceCase(speakerLine.body, english)
        val thai = s.targetLanguage.key == "th"
        // Typewriter: the Thai appears word by word while the model writes it (phone and TV), instead
        // of after the whole line is done.
        var lastShown = 0
        val reply = withTimeoutOrNull(AI_TIMEOUT_MS) {
            ai.translate(body, s.sourceLanguage.englishName(), s.targetLanguage.englishName(), aiContext.toList()) { soFar ->
                val partial = soFar.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.take(3).joinToString("\n")
                    .removePrefix("\"").removePrefix("“")
                if (partial.length < 4 || partial.length - lastShown < 3) return@translate
                lastShown = partial.length
                val shown = speakerLine.format(if (thai) AiPrompt.casualThai(partial) else partial)
                viewModelScope.launch(Dispatchers.Main) { showPartial(id, text, shown) }
            }
        }

        if (reply == null) {
            val fallback = translateFast(text) ?: return
            present(id, text, fallback.first, LineOrigin.FAST, Metrics(ocrMs, fallback.second))
            return
        }

        val aiMs = SystemClock.elapsedRealtime() - started
        val casual = if (s.targetLanguage.key == "th") AiPrompt.casualThai(reply) else reply
        present(id, text, speakerLine.format(casual), LineOrigin.AI, Metrics(ocrMs, null, aiMs))
    }

    private fun com.ozkan.altyazi.data.Language.englishName(): String =
        java.util.Locale.forLanguageTag(key).getDisplayLanguage(java.util.Locale.ENGLISH)

    /**
     * Prepares the text for the translation model: the speaker name is kept as-is, ALL-CAPS text is
     * converted to sentence case, and "- line - line" dialogue is translated line by line.
     */
    private suspend fun translate(text: String): String {
        // English → Turkish goes through CouchSubs' sentence layer (glossary, context, cache).
        if (settings.gameTranslationPair) return withContext(Dispatchers.IO) { game.translateFree(text, translator::translateBlocking) }
        val english = settings.sourceLanguage == Language.ENGLISH
        val line = SubtitleText.splitSpeaker(text)
        val parts = SubtitleText.splitDialogue(SubtitleText.toSentenceCase(line.body, english))
        // ML Kit leaves slang ("fuckin'", "'ey", "bro") in English: give it plain English instead.
        val translated = parts.map { translator.translate(if (english) SlangNormalizer.normalize(it) else it) }
        val body = if (translated.size > 1) translated.joinToString("\n") { "– $it" } else translated.first()
        return line.format(body)
    }

    // ---------- User actions ----------

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        viewModelScope.launch { settingsRepository.update(transform) }
    }

    fun updateRoi(roi: Roi) {
        val target = source
        updateSettings { it.withRoi(target, roi) }
    }

    fun resetRoi() = updateRoi(if (source == FrameSource.REMOTE_PLAY) Roi.STREAM_DEFAULT else Roi.DEFAULT)

    fun togglePause() {
        paused = !paused
        if (paused) speaker.stop() else stabilizer.reset()
        _ui.update { it.copy(paused = paused) }
    }

    fun setFocusMode(enabled: Boolean) = _ui.update { it.copy(focusMode = enabled) }

    fun confirmAiDownload() {
        _ui.update { it.copy(showAiDownloadPrompt = false) }
        ai.download()
    }

    fun dismissAiDownload() {
        _ui.update { it.copy(showAiDownloadPrompt = false) }
        updateSettings { it.copy(aiTranslation = false) }
    }

    fun requestAiDownload() = _ui.update { it.copy(showAiDownloadPrompt = true) }

    fun retryAi() {
        ai.disable()
        ai.enable()
    }

    fun clearHistory() {
        speaker.stop()
        _ui.update { it.copy(lines = emptyList(), subtitleOnScreen = false) }
    }

    fun confirmDownload() {
        _ui.update { it.copy(showDownloadPrompt = false) }
        translator.download()
    }

    fun dismissDownloadPrompt() = _ui.update { it.copy(showDownloadPrompt = false) }

    fun requestDownload() {
        if (_ui.value.modelState is ModelState.NeedsDownload) _ui.update { it.copy(showDownloadPrompt = true) }
    }

    fun retryModel() = translator.retry()

    override fun onCleared() {
        remote.frameSink = null
        remote.close()
        tv.close()
        cameraManager.unregisterAvailabilityCallback(availabilityCallback)
        analysisExecutor.shutdown()
        ocr.close()
        translator.close()
        speaker.shutdown()
        ai.close()
    }

    private companion object {
        /** How long the AI gets before the offline translation is shown first (then replaced). */
        private const val EARLY_MS = 1500L
        const val ORDER_WAIT_MS = 2500L
        /** At most ~8 OCR passes per second: catches subtitles instantly without heating the tablet. */
        const val MIN_FRAME_INTERVAL_MS = 120L
        const val HISTORY_LIMIT = 500
        const val AI_TIMEOUT_MS = 6_000L
        const val AI_CONTEXT_LINES = 2
        const val AI_REQUIRED_READS = 2
        const val DICTIONARY_ASSET = "dict/en_words.txt.gz"
    }
}
