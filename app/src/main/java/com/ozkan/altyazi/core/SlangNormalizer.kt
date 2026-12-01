package com.ozkan.altyazi.core

/**
 * PSTranslatePlay: the offline translator (ML Kit) leaves slang and dropped-letter spellings
 * ("fuckin'", "'ey", "gonna", "bro") untranslated, in English. Before it translates, they are
 * rewritten into plain English it knows. Online/AI engines get the original text: they handle
 * slang well and keep its tone.
 */
object SlangNormalizer {
    private val rules: List<Pair<Regex, String>> = listOf(
        // -in' / -in endings of common verbs: "fuckin'", "nothin'", "talkin'"
        "fuckin'?" to "fucking",
        "motherfuckin'?" to "motherfucking",
        "nothin'?" to "nothing",
        "somethin'?" to "something",
        "anythin'?" to "anything",
        "everythin'?" to "everything",
        // any other dropped-g word: "wastin'", "goin'", "lyin'" (the apostrophe makes it unambiguous)
        "(\\p{L}{2,})in'" to "$1ing",
        // dropped h / contractions
        "'?ey" to "hey",
        "'em" to "them",
        "gonna" to "going to",
        "wanna" to "want to",
        "gotta" to "have to",
        "gimme" to "give me",
        "lemme" to "let me",
        "kinda" to "kind of",
        "sorta" to "sort of",
        "outta" to "out of",
        "dunno" to "don't know",
        "ya" to "you",
        "y'all" to "you all",
        "I ain't" to "I am not",
        "(you|we|they) ain't" to "$1 are not",
        "ain't" to "is not",
        "c'mon" to "come on",
        "'cause|cuz|coz" to "because",
        "yeah|yea|yep|yup" to "yes",
        "nah|nope" to "no",
        // forms of address the translator renders literally (พี่ชาย) or not at all
        "bro|bruh|brah|homie|homeboy" to "buddy",
        "dude" to "buddy",
        "weirdo" to "weird guy",
        "wtf" to "what the hell",
        "omg" to "oh my god",
    ).map { (pattern, replacement) ->
        Regex("(?<!\\p{L})(?:$pattern)(?![\\p{L}])", RegexOption.IGNORE_CASE) to replacement
    }

    fun normalize(text: String): String {
        var out = text.replace('ı', 'i')
        for ((regex, replacement) in rules) {
            out = regex.replace(out) { m ->
                val value = m.value.replace(regex, replacement)
                // Keep a capital at the start of a sentence ("Fuckin' weirdo" → "Fucking weirdo").
                if (m.value.firstOrNull { it.isLetter() }?.isUpperCase() == true) value.replaceFirstChar { it.uppercaseChar() } else value
            }
        }
        return out
    }
}
