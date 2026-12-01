package com.ozkan.altyazi.couchsubs.translation

/**
 * PSTranslatePlay: what the online AI engines get besides the subtitle text, so the Thai fits the
 * situation (like the GameLens app, which translates from a photo of the whole screen):
 *
 * - [game]: what is being played ("GTA-style open-world crime action"), from the settings;
 * - [image]: a small JPEG of the current game picture, taken when the line was read. The model uses
 *   it only to see who talks and the mood (a fight, a chase, a joke); it is sent to Gemini and
 *   Claude only, and only when the setting is on.
 *
 * Set by the view model before a line is translated; read when the request is built.
 */
object SceneContext {
    @Volatile var game: String = DEFAULT_GAME
    @Volatile var image: ByteArray? = null

    const val DEFAULT_GAME = "GTA-style open-world crime action game"
}
