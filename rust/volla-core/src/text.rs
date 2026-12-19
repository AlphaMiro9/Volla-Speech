//! Display text from recognized words.

use tinyasr::Word;

/// Appends `words` to `out`, a space before each word unless it is written joined (Chinese characters, Khmer
/// syllables) or starts the text.
pub fn append_words(out: &mut String, words: &[Word]) {
    for w in words {
        let text = w.text.trim();
        if text.is_empty() {
            continue;
        }
        if !out.is_empty() && !w.join && !out.ends_with(char::is_whitespace) {
            out.push(' ');
        }
        out.push_str(text);
    }
}

/// Like [`append_words`] for a piece of a longer text: keeps tinypar's line and paragraph breaks, and starts with a space
/// or a break unless the text is still empty (`first`).
pub fn append_with_breaks(out: &mut String, words: &[Word], first: bool) {
    for w in words {
        let start = first && out.is_empty();
        let text = w.text.trim();
        if text.is_empty() {
            if !start && w.text.contains('\n') {
                out.push_str(&w.text);
            }
            continue;
        }
        if !start && !w.join && !out.ends_with(char::is_whitespace) {
            out.push(' ');
        }
        out.push_str(text);
    }
}

pub fn join_words(words: &[Word]) -> String {
    let mut s = String::new();
    append_words(&mut s, words);
    s
}

/// `text` without its full stop if it is a single word: one word is rarely a sentence (a name, a search). `?`, `!`, `...`
/// and abbreviations ("z.B.") stay, and so does text in scripts written without spaces, where a word cannot be told
/// from a sentence.
pub fn without_lone_full_stop(text: &str) -> &str {
    // Latin and others, Hindi and its neighbors, Urdu, Armenian, Amharic
    let Some(word) = text.strip_suffix(['.', '।', '۔', '։', '።']) else {
        return text;
    };
    let abbreviation = word.rsplit_once('.').is_some_and(|(_, last)| {
        let mut letters = last.chars();
        letters.next().is_none_or(char::is_alphabetic) && letters.next().is_none()
    });
    if word.is_empty() || abbreviation || word.contains(|c: char| c.is_whitespace() || unspaced(c)) {
        return text;
    }
    word
}

/// `word` without the punctuation after it.
pub fn without_marks(word: &str) -> &str {
    word.trim_end_matches([
        '.', ',', '?', '!', '…', ':', ';', '。', '，', '？', '！', '、', '।', '۔', '؟', '،', '؛', '։', '።', '፣', '។',
        '၊', '။',
    ])
}

/// Whether two texts are the same word, capitals and the punctuation after it aside.
pub fn same_word(a: &str, b: &str) -> bool {
    a == b || without_marks(a).to_lowercase() == without_marks(b).to_lowercase()
}

/// Scripts without spaces between words: Thai, Lao, Burmese, Khmer, Japanese, Chinese.
pub fn unspaced(c: char) -> bool {
    matches!(c, '\u{0E00}'..='\u{0EFF}' | '\u{1000}'..='\u{109F}' | '\u{1780}'..='\u{17FF}')
        || matches!(c, '\u{3040}'..='\u{30FF}' | '\u{3400}'..='\u{9FFF}' | '\u{20000}'..='\u{3FFFF}')
}

/// Base language of a code: `"uz_cyrillic"`, `"uz-Cyrl"` -> `"uz"`.
pub fn base_lang(code: &str) -> String {
    code.split(['-', '_']).next().unwrap_or(code).to_ascii_lowercase()
}

#[cfg(test)]
mod tests {
    use super::*;

    fn w(t: &str, join: bool) -> Word {
        Word { text: t.into(), start: 0.0, end: 0.0, join }
    }

    #[test]
    fn joins_with_spaces() {
        assert_eq!(join_words(&[w("Hallo", false), w("Welt.", false)]), "Hallo Welt.");
        assert_eq!(join_words(&[w("你", false), w("好", true)]), "你好");
    }

    #[test]
    fn single_word_has_no_full_stop() {
        for (text, shown) in [
            ("Ja.", "Ja"),
            ("E-Mail.", "E-Mail"),
            ("example.com.", "example.com"),
            ("3.5.", "3.5"),
            ("हाँ।", "हाँ"),
            ("ہاں۔", "ہاں"),
            ("Այո։", "Այո"),
        ] {
            assert_eq!(without_lone_full_stop(text), shown);
        }
    }

    #[test]
    fn other_full_stops_stay() {
        for text in ["", ".", "Ja", "Ja?", "Ja!", "Ja...", "Ja…", "z.B."] {
            assert_eq!(without_lone_full_stop(text), text);
        }
        assert_eq!(without_lone_full_stop("Ja. Ich komme."), "Ja. Ich komme.");
        for text in ["はい。", "สวัสดี.", "ទៅ។"] {
            assert_eq!(without_lone_full_stop(text), text);
        }
    }

    #[test]
    fn base() {
        assert_eq!(base_lang("uz_cyrillic"), "uz");
        assert_eq!(base_lang("zh-Hant"), "zh");
        assert_eq!(base_lang("DE"), "de");
    }
}
