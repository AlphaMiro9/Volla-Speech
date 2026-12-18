package app.vollaspeech.engine

/** Temporary, for comparing: when the newest words of the open sentence show. */
enum class TextPace {
    /** Once they have settled (about 0.3 s later). */
    Settled,

    /** At once, as the model gives them. */
    Instant,

    /** At once, the words [Settled] would still hold back drawn faded. */
    Draft,
}
