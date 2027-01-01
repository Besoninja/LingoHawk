package app.unilingo.core.speech.sherpa

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.Process
import app.unilingo.core.domain.VoicePack
import app.unilingo.core.domain.VoicePackRepository
import app.unilingo.core.domain.VoicePackStatus
import app.unilingo.core.model.LanguageTag
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow

/**
 * NVIDIA's Parakeet TDT 0.6B v3 (CC BY 4.0), as converted to ONNX by the sherpa-onnx project.
 *
 * The files come from a fixed version, because the project's GitHub download changed on 2026-12-24.
 */
class ParakeetVoicePack(private val context: Context, scope: CoroutineScope) : VoicePackRepository {
    override val pack = VoicePack(LANGUAGES.map(::LanguageTag), bytes = MODEL.bytes, weak = WEAK)

    override val phoneSupported: Boolean by lazy {
        val memory = ActivityManager.MemoryInfo().also { context.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }
        Process.is64Bit() && "arm64-v8a" in Build.SUPPORTED_64_BIT_ABIS && memory.totalMem >= MIN_MEMORY_BYTES
    }

    private val files = ModelDownload(context, scope, BASE_URL, MODEL, name = "parakeet-tdt-0.6b-v3-int8", temporaryName = "download")

    /** Where the model is once [status] is Installed. */
    val directory: File get() = files.directory

    override val status: Flow<VoicePackStatus> = files.status

    override suspend fun download(allowMetered: Boolean) = files.download(allowMetered)

    override suspend fun cancel() = files.cancel()

    override suspend fun remove() = files.remove()

    internal companion object {
        const val BASE_URL =
            "https://huggingface.co/csukuangfj/sherpa-onnx-nemo-parakeet-tdt-0.6b-v3-int8/resolve/47ae16ffe8296c615b38407145d645adf5f9e8c0/"
        val MODEL = ModelFiles(
            listOf(
                ModelFile("encoder.int8.onnx", 653_312_901, "269c3819b33395c9a85b68afa6378d76cb52ccb2f38cb9e657285c23e0a1ebe8"),
                ModelFile("decoder.int8.onnx", 11_845_274, "0222a86147299d4dee90edf95b6d13827edb42ad8b7c9cf0b2582f030937c0b5"),
                ModelFile("joiner.int8.onnx", 6_355_277, "cbd02f3696e9944970111fb439d9c3fd365a80374565f13f2b9c7007d253fc98"),
                ModelFile("tokens.txt", 93_939, "d58544679ea4bc6ac563d1f545eb7d474bd6cfa467f0a6e2c1dc1c7d37e3c35d")
            )
        )

        /** The model needs about 1 GB while listening. Tried on a 6 GB phone only, so smaller ones are left out. */
        const val MIN_MEMORY_BYTES = 5_000_000_000L

        /** Over 20% of words wrong in clear speech, or over 40% with background talk. */
        val WEAK = setOf("el", "lt", "mt", "sl", "sv").map(::LanguageTag).toSet()

        /** From the model card. All were checked on a phone. */
        val LANGUAGES = listOf(
            "bg", "cs", "da", "de", "el", "en", "es", "et", "fi", "fr", "hr", "hu", "it", "lt", "lv", "mt", "nl", "pl", "pt", "ro", "ru", "sk", "sl", "sv", "uk"
        )
    }
}
