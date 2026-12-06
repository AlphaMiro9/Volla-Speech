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

pub fn join_words(words: &[Word]) -> String {
    let mut s = String::new();
    append_words(&mut s, words);
    s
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
    fn base() {
        assert_eq!(base_lang("uz_cyrillic"), "uz");
        assert_eq!(base_lang("zh-Hant"), "zh");
        assert_eq!(base_lang("DE"), "de");
    }
}
