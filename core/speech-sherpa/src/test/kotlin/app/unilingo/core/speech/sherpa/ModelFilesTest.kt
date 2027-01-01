package app.unilingo.core.speech.sherpa

import java.io.File
import java.security.MessageDigest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ModelFilesTest {
    @get:Rule val tmp = TemporaryFolder()

    private val from get() = File(tmp.root, "download")
    private val target get() = File(tmp.root, "model")
    private val model = ModelFiles(listOf(file("a.onnx", "model"), file("tokens.txt", "tokens")))

    private fun file(name: String, text: String) =
        ModelFile(name, text.length.toLong(), MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) })

    @Before
    fun download() {
        from.mkdirs()
        File(from, "a.onnx").writeText("model")
        File(from, "tokens.txt").writeText("tokens")
    }

    @Test
    fun theExactFilesAreInstalled() {
        assertEquals(11, model.bytes)
        assertTrue(model.install(from, target))
        assertEquals("tokens", File(target, "tokens.txt").readText())
        assertTrue(model.haveRightSize(target))
        assertFalse(from.exists())
    }

    @Test
    fun aFileReplacedByThePublisherIsRefused() {
        // Same size, other content: what happened to the voice pack on 2026-12-24.
        File(from, "a.onnx").writeText("other")
        assertFalse(model.install(from, target))
        assertFalse(target.exists())
    }

    @Test
    fun cutOffOrMissingFilesAreRefused() {
        File(from, "tokens.txt").writeText("tok")
        assertFalse(model.install(from, target))
        File(from, "tokens.txt").delete()
        assertFalse(model.install(from, target))
        assertFalse(model.haveRightSize(from))
    }

    @Test
    fun anInterruptedCheckCanBeRepeated() {
        assertThrows(IllegalStateException::class.java) { model.install(from, target) { error("stopped") } }
        assertFalse(target.exists())
        assertTrue(model.install(from, target))
    }

    @Test
    fun `additions are made only after the check, and belong to the model from then on`() {
        val checked = model.files.first()
        val changed = ModelFiles(listOf(ModelFile(checked.name, checked.bytes, checked.sha256, "+more".toByteArray())), mapOf("extra.txt" to "é"))
        assertTrue(changed.install(from, target))
        assertEquals("model+more", File(target, "a.onnx").readText())
        assertEquals("é", File(target, "extra.txt").readText())
        assertTrue(changed.haveRightSize(target))
        File(target, "extra.txt").delete()
        assertFalse(changed.haveRightSize(target))
    }

    @Test
    fun `the Persian model gets its details in the file format's own way`() {
        assertEquals(listOf(0x72, 6, 0x0a, 1, 'k'.code, 0x12, 1, 'v'.code), onnxDetails(mapOf("k" to "v")).map { it.toInt() })
    }
}
