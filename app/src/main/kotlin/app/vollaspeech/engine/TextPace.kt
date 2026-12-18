package app.vollaspeech.engine

/** Temporary, for comparing: when the newest words of the open sentence show. */
enum class TextPace {
    /** Once they have settled (about 0.3 s later). */
    Settled,

    /** At once, as the model gives them. */
    Instant,

    /** At once, faded until the full-context pass confirms them. */
    Draft,
}
