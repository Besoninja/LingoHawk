package app.unilingo.core.speech.sherpa

import java.io.File
import java.security.MessageDigest

/** [appended] is added after the check, for a model that lacks details the engine needs. */
internal class ModelFile(val name: String, val bytes: Long, val sha256: String, val appended: ByteArray = ByteArray(0))

/** The files of one exact model version, and small text files ([extra]) written next to them. Free of Android, for tests. */
internal class ModelFiles(val files: List<ModelFile>, private val extra: Map<String, String> = emptyMap()) {
    val bytes = files.sumOf { it.bytes }

    /** Quick check at start-up: a power cut can leave cut-off files, and the engine would crash on them. */
    fun haveRightSize(directory: File) = files.all { File(directory, it.name).length() == it.bytes + it.appended.size } &&
        extra.all { (name, text) -> File(directory, name).length() == text.toByteArray().size.toLong() }

    /**
     * Moves the downloads in [from] to [target] if every one is exactly the expected file, else returns
     * false. [target] appears only when complete. [checkActive] is called often and may throw to stop.
     */
    fun install(from: File, target: File, checkActive: () -> Unit = {}): Boolean {
        if (files.any { File(from, it.name).length() != it.bytes || sha256(File(from, it.name), checkActive) != it.sha256 }) return false
        files.filter { it.appended.isNotEmpty() }.forEach { File(from, it.name).appendBytes(it.appended) }
        extra.forEach { (name, text) -> File(from, name).writeText(text) }
        target.deleteRecursively()
        return from.renameTo(target)
    }

    private fun sha256(file: File, checkActive: () -> Unit): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(BUFFER)
        file.inputStream().use {
            while (true) {
                checkActive()
                val n = it.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private companion object {
        const val BUFFER = 256 * 1024
    }
}
