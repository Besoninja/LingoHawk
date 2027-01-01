# Pronunciation lists

`core/speech-sherpa/src/main/assets/pronunciation/af.txt` and `fa.txt` tell the Afrikaans and Persian voices how words sound. They were made once, on 2027-01-01, outside the app and are not rebuilt by Gradle:

1. `sentences.py` takes sentences from the Afrikaans Wikipedia (`afwiki-latest-pages-articles.xml.bz2` in the current folder). Persian used the Tatoeba sentences (`pes_sentences.tsv`) and the FrequencyWords list `fa_full.txt`, words seen at least 5 times.
2. `pronunciation.py LANGUAGE SENTENCES OUTPUT COUNT [EXTRA_WORDS]` reads them with eSpeak NG and keeps the most common sound of each word. It needs the Python package `espeakng-loader` 0.2.4 in `../site1`. It also prints how often the list agrees with eSpeak NG on 3,000 sentences it has not seen.
3. Kept were words in the language's own letters (Afrikaans: seen at least 4 times). The signs `1`, `ʲ` and `ʰ` were removed, and the lines sorted by their UTF-8 bytes, because the app searches the file in place.

`fa-tokens.txt` is the `phoneme_id_map` of the voice's `.onnx.json`, without the five two-character sounds, which only English needs.
