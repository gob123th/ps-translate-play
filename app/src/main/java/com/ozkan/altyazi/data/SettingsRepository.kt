package com.ozkan.altyazi.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

/** Persists [AppSettings]. The UI language is stored separately by AppCompat (per-app locales). */
class SettingsRepository(context: Context) {

    private val store = context.applicationContext.dataStore

    private object Keys {
        val textSize = floatPreferencesKey("text_size")
        val font = stringPreferencesKey("font")
        val bold = booleanPreferencesKey("bold")
        val textColor = longPreferencesKey("text_color")
        val background = stringPreferencesKey("background")
        val showOriginal = booleanPreferencesKey("show_original")
        val speak = booleanPreferencesKey("speak")
        val aiTranslation = booleanPreferencesKey("ai_translation")
        val translationEnabled = booleanPreferencesKey("translation_enabled")
        val queueSpeech = booleanPreferencesKey("queue_speech")
        val speechRate = floatPreferencesKey("speech_rate")
        val sourceLanguage = stringPreferencesKey("source_language")
        val targetLanguage = stringPreferencesKey("target_language")
        val quality = stringPreferencesKey("quality")
        val roiLeft = floatPreferencesKey("roi_left")
        val roiTop = floatPreferencesKey("roi_top")
        val roiRight = floatPreferencesKey("roi_right")
        val roiBottom = floatPreferencesKey("roi_bottom")
        val cameraId = stringPreferencesKey("camera_id")
        val packsEnabled = booleanPreferencesKey("packs_enabled")
        val dialogueOnly = booleanPreferencesKey("dialogue_only")
        val sceneImage = booleanPreferencesKey("scene_image")
        val aiModel = stringPreferencesKey("ai_model")
        val gameNote = stringPreferencesKey("game_note")
        val tvOutput = booleanPreferencesKey("tv_output")
        val tvHost = stringPreferencesKey("tv_host")
        val tvTextSize = stringPreferencesKey("tv_text_size")
        val tvPlacement = stringPreferencesKey("tv_placement")
        val onlineEngine = stringPreferencesKey("online_engine")
        val onlineModel = stringPreferencesKey("online_model")
        fun apiKey(engine: OnlineEngine) = stringPreferencesKey("api_key_" + engine.key)
        val streamRoiLeft = floatPreferencesKey("stream_roi_left")
        val streamRoiTop = floatPreferencesKey("stream_roi_top")
        val streamRoiRight = floatPreferencesKey("stream_roi_right")
        val streamRoiBottom = floatPreferencesKey("stream_roi_bottom")
    }

    val settings: Flow<AppSettings> = store.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { it.toSettings() }
        .distinctUntilChanged()

    suspend fun update(transform: (AppSettings) -> AppSettings) {
        store.edit { prefs -> prefs.write(transform(prefs.toSettings())) }
    }

    private fun Preferences.toSettings(): AppSettings {
        val d = AppSettings()
        val roi = Roi(
            this[Keys.roiLeft] ?: d.roi.left,
            this[Keys.roiTop] ?: d.roi.top,
            this[Keys.roiRight] ?: d.roi.right,
            this[Keys.roiBottom] ?: d.roi.bottom,
        ).takeIf { it.width >= Roi.MIN_SIZE && it.height >= Roi.MIN_SIZE } ?: Roi.DEFAULT
        val streamRoi = Roi(
            this[Keys.streamRoiLeft] ?: d.streamRoi.left,
            this[Keys.streamRoiTop] ?: d.streamRoi.top,
            this[Keys.streamRoiRight] ?: d.streamRoi.right,
            this[Keys.streamRoiBottom] ?: d.streamRoi.bottom,
        ).takeIf { it.width >= Roi.MIN_SIZE && it.height >= Roi.MIN_SIZE } ?: Roi.STREAM_DEFAULT

        val source = keyedValueOf(this[Keys.sourceLanguage], d.sourceLanguage)
            .takeIf { it.ocrSupported } ?: d.sourceLanguage
        val target = keyedValueOf(this[Keys.targetLanguage], d.targetLanguage)
            .takeIf { it != source } ?: if (source == Language.TURKISH) Language.ENGLISH else Language.TURKISH

        return AppSettings(
            textSizeSp = (this[Keys.textSize] ?: d.textSizeSp).coerceIn(AppSettings.MIN_TEXT_SP, AppSettings.MAX_TEXT_SP),
            font = keyedValueOf(this[Keys.font], d.font),
            bold = this[Keys.bold] ?: d.bold,
            textColor = this[Keys.textColor] ?: d.textColor,
            background = keyedValueOf(this[Keys.background], d.background),
            showOriginal = this[Keys.showOriginal] ?: d.showOriginal,
            speak = this[Keys.speak] ?: d.speak,
            aiTranslation = this[Keys.aiTranslation] ?: d.aiTranslation,
            translationEnabled = this[Keys.translationEnabled] ?: d.translationEnabled,
            queueSpeech = this[Keys.queueSpeech] ?: d.queueSpeech,
            speechRate = AppSettings.coerceSpeechRate(this[Keys.speechRate] ?: d.speechRate),
            sourceLanguage = source,
            targetLanguage = target,
            quality = keyedValueOf(this[Keys.quality], d.quality),
            roi = roi,
            streamRoi = streamRoi,
            cameraId = this[Keys.cameraId],
            packsEnabled = this[Keys.packsEnabled] ?: d.packsEnabled,
            dialogueOnly = this[Keys.dialogueOnly] ?: d.dialogueOnly,
            sceneImage = this[Keys.sceneImage] ?: d.sceneImage,
            aiModel = this[Keys.aiModel] ?: d.aiModel,
            gameNote = this[Keys.gameNote] ?: d.gameNote,
            tvOutput = this[Keys.tvOutput] ?: d.tvOutput,
            tvHost = this[Keys.tvHost],
            tvTextSize = keyedValueOf(this[Keys.tvTextSize], d.tvTextSize),
            tvPlacement = keyedValueOf(this[Keys.tvPlacement], d.tvPlacement),
            onlineEngine = keyedValueOf(this[Keys.onlineEngine], d.onlineEngine),
            onlineModel = this[Keys.onlineModel],
            apiKeys = OnlineEngine.entries.mapNotNull { e -> this[Keys.apiKey(e)]?.let { e.key to it } }.toMap(),
        )
    }

    private fun MutablePreferences.write(s: AppSettings) {
        this[Keys.textSize] = s.textSizeSp
        this[Keys.font] = s.font.key
        this[Keys.bold] = s.bold
        this[Keys.textColor] = s.textColor
        this[Keys.background] = s.background.key
        this[Keys.showOriginal] = s.showOriginal
        this[Keys.speak] = s.speak
        this[Keys.aiTranslation] = s.aiTranslation
        this[Keys.translationEnabled] = s.translationEnabled
        this[Keys.queueSpeech] = s.queueSpeech
        this[Keys.speechRate] = s.speechRate
        this[Keys.sourceLanguage] = s.sourceLanguage.key
        this[Keys.targetLanguage] = s.targetLanguage.key
        this[Keys.quality] = s.quality.key
        this[Keys.roiLeft] = s.roi.left
        this[Keys.roiTop] = s.roi.top
        this[Keys.roiRight] = s.roi.right
        this[Keys.roiBottom] = s.roi.bottom
        this[Keys.streamRoiLeft] = s.streamRoi.left
        this[Keys.streamRoiTop] = s.streamRoi.top
        this[Keys.streamRoiRight] = s.streamRoi.right
        this[Keys.streamRoiBottom] = s.streamRoi.bottom
        if (s.cameraId != null) this[Keys.cameraId] = s.cameraId else remove(Keys.cameraId)
        this[Keys.packsEnabled] = s.packsEnabled
        this[Keys.dialogueOnly] = s.dialogueOnly
        this[Keys.sceneImage] = s.sceneImage
        this[Keys.aiModel] = s.aiModel
        this[Keys.gameNote] = s.gameNote
        this[Keys.tvOutput] = s.tvOutput
        if (s.tvHost != null) this[Keys.tvHost] = s.tvHost else remove(Keys.tvHost)
        this[Keys.tvTextSize] = s.tvTextSize.key
        this[Keys.tvPlacement] = s.tvPlacement.key
        this[Keys.onlineEngine] = s.onlineEngine.key
        if (s.onlineModel != null) this[Keys.onlineModel] = s.onlineModel else remove(Keys.onlineModel)
        OnlineEngine.entries.forEach { e ->
            val key = s.apiKeys[e.key]?.trim()
            if (key.isNullOrEmpty()) remove(Keys.apiKey(e)) else this[Keys.apiKey(e)] = key
        }
    }
}
