package app.unilingo.core.speech.sherpa

/**
 * One of the app's own voices. [speaker] picks one of a model's speakers. [letters] is null for a voice
 * that reads plain text; the others need sounds, from `assets/pronunciation`.
 */
internal class OwnVoice(
    val language: String,
    val locale: String,
    val baseUrl: String,
    val files: List<ModelFile>,
    val symbols: Map<Char, String>,
    val letters: LetterSounds? = null,
    val marks: String = ".,!?;:",
    val ownTokens: Boolean = false,
    val speaker: Int = 0,
    val noise: Float = 0.667f,
    val noiseWidth: Float = 0.8f
) {
    val id = "unilingo-$language"
    val model get() = files.first { it.name.endsWith(".onnx") }.name

    companion object {
        private const val HUGGING_FACE = "https://huggingface.co/"

        val ALL = listOf(
            // Mimic 3 "google-nwu_low" by Mycroft AI, CC BY-SA 4.0. Speaker 1 was chosen by ear.
            OwnVoice(
                "af",
                "af-ZA",
                HUGGING_FACE + "csukuangfj/vits-mimic3-af_ZA-google-nwu_low/resolve/bf644a54465813c7896756ad5f2c644fd17883c8/",
                listOf(
                    ModelFile("af_ZA-google-nwu_low.onnx", 76_351_459, "9b0969ee195ed33503292b6a2cd7763c838e3ae41c37caf9196d3226c4c6afeb"),
                    ModelFile("tokens.txt", 318, "7de621f70b9e8ee5c508a62924b26c0b22a262255a6bce9a078bc7c9b90fe821")
                ),
                mapOf('%' to "persent", '€' to "euro", '$' to "dollar", '£' to "pond", '&' to "en", '+' to "plus", '°' to "grade", '@' to "by"),
                LetterSounds.AFRIKAANS,
                marks = ".,",
                speaker = 1
            ),
            // Piper "reza_ibrahim" by Ali Mahmoudi, CC0, as retrained from a CC0 voice on 2026-12-17. Older copies
            // were made from recordings licensed for research only.
            OwnVoice(
                "fa",
                "fa-IR",
                HUGGING_FACE + "rhasspy/piper-voices/resolve/8d2c956a41f53fda9e69322732b123196795ab29/fa/fa_IR/reza_ibrahim/medium/",
                listOf(
                    ModelFile(
                        "fa_IR-reza_ibrahim-medium.onnx",
                        63_221_984,
                        "2651a4faf8cd2ccc3c66d2bfee165a3513e7ad65aabea99773bb756aab7b51ec",
                        appended = onnxDetails(
                            mapOf(
                                "model_type" to "vits",
                                "comment" to "piper",
                                "language" to "Persian",
                                "voice" to "fa",
                                "has_espeak" to "1",
                                "n_speakers" to "1",
                                "sample_rate" to "22050"
                            )
                        )
                    )
                ),
                mapOf('%' to "درصد", '٪' to "درصد", '€' to "یورو", '$' to "دلار", '£' to "پوند", '&' to "و", '+' to "به علاوه", '°' to "درجه"),
                LetterSounds.PERSIAN,
                ownTokens = true,
                noise = 0.5f,
                noiseWidth = 0.333f
            ),
            // Coqui "ga/cv/vits" by NeonGecko, BSD 3-Clause.
            OwnVoice(
                "ga",
                "ga-IE",
                HUGGING_FACE + "csukuangfj/vits-coqui-ga-cv/resolve/63fbec4e045cdb13098d6f8be0b078d0f907a8b4/",
                listOf(
                    ModelFile("model.onnx", 71_024_118, "71892012cf9e7f15a6dd6ef304d199ec00c1200fb4cbda5cff2fb2e83652f4ea"),
                    ModelFile("tokens.txt", 1_410, "4b4ba3385bf661b87735835de24365e25623d250be0621bc184dff050df4c2fb")
                ),
                mapOf('%' to "faoin gcéad", '€' to "euro", '$' to "dollar", '£' to "punt", '&' to "agus", '+' to "móide", '°' to "céim")
            ),
            // Coqui "mt/cv/vits" by NeonGecko, BSD 3-Clause.
            OwnVoice(
                "mt",
                "mt-MT",
                HUGGING_FACE + "csukuangfj/vits-coqui-mt-cv/resolve/ba279994006ecbd3aaa7988c3b100c6f17e3c426/",
                listOf(
                    ModelFile("model.onnx", 71_041_784, "b883b0d6f662ce50fcbbf7313c447c872f18f80d7ed5d2988243e59149624349"),
                    ModelFile("tokens.txt", 1_732, "0d849879f20ae6c639859584b101853457b1834e9f48a6011803d408b5642759")
                ),
                mapOf('%' to "fil-mija", '€' to "ewro", '$' to "dollaru", '£' to "lira", '&' to "u", '+' to "flimkien ma'", '°' to "gradi")
            )
        )
    }
}

/**
 * Details the engine reads from the model file, in the file's own format: `metadata_props` is a repeated field (14)
 * of an ONNX model, and a repeated field may simply be added at the end.
 */
internal fun onnxDetails(details: Map<String, String>): ByteArray =
    details.map { (key, value) -> field(14, field(1, key.toByteArray()) + field(2, value.toByteArray())) }.reduce(ByteArray::plus)

/** All sizes here are below 128, so each fits in one byte. */
private fun field(number: Int, content: ByteArray): ByteArray {
    check(content.size < 128)
    return byteArrayOf((number shl 3 or 2).toByte(), content.size.toByte()) + content
}
