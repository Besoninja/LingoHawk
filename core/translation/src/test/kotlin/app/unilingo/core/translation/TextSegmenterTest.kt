package app.unilingo.core.translation

import app.unilingo.core.translation.TextSegmenter.Part
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

class TextSegmenterTest {
    private fun translatable(text: String) = TextSegmenter.split(text).filterIsInstance<Part.Translatable>().map { it.core }
    private fun protected(text: String) = TextSegmenter.split(text).filterIsInstance<Part.Protected>().map { it.text }

    @Test
    fun `plain sentence is one translatable run`() {
        assertEquals(listOf("Good morning, how are you?"), translatable("Good morning, how are you?"))
    }

    @Test
    fun `links are protected and sentence punctuation stays outside them`() {
        val text = "See https://example.invalid/a?b=1. Thanks"
        assertEquals(listOf("https://example.invalid/a?b=1"), protected(text))
        assertEquals(listOf("See", ". Thanks"), translatable(text))
    }

    @Test
    fun `mentions, e-mail addresses and code spans are protected`() {
        val text = "Ask @somchai:unilingo.invalid or mail a.b@example.invalid about `git pull` please"
        assertEquals(listOf("@somchai:unilingo.invalid", "a.b@example.invalid", "`git pull`"), protected(text))
    }

    @Test
    fun `emoji are protected and do not count as letters`() {
        val parts = TextSegmenter.split("😂😂👍")
        assertEquals(0, TextSegmenter.letterCount(parts))
        assertTrue(parts.all { it is Part.Protected })
    }

    @Test
    fun `emoji sequences stay whole`() {
        val family = "👨‍👩‍👧" // man ZWJ woman ZWJ girl
        val flag = "🇹🇭" // TH
        assertEquals(listOf(family + flag), protected("See you $family$flag"))
    }

    @Test
    fun `numbers and punctuation only are not language`() {
        val parts = TextSegmenter.split("12:30 !! 555-1234")
        assertEquals(0, TextSegmenter.letterCount(parts))
        assertTrue(parts.none { it is Part.Translatable })
    }

    @Test
    fun `numbers inside a sentence stay with it for context`() {
        assertEquals(listOf("I have 3 cats"), translatable("I have 3 cats"))
    }

    @Test
    fun `Thai letters are counted`() {
        // Thai vowel marks are combining marks, not letters; consonants are letters.
        assertTrue(TextSegmenter.letterCount(TextSegmenter.split("สวัสดีครับ")) >= 3)
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "Hello\nworld\r\n\nbye",
            "  leading and trailing  ",
            "สวัสดีครับ 👋 https://example.invalid ไปไหนมา?",
            "مرحبا @layla:unilingo.invalid كيف حالك؟",
            "今日は 🍣 を食べました。\n明日も？",
            "```\ncode block\n``` after",
            "😂", "", "   "
        ]
    )
    fun `rebuild with identity reproduces the message exactly`(text: String) = runTest {
        assertEquals(text, TextSegmenter.rebuild(TextSegmenter.split(text)) { it })
    }

    @Test
    fun `rebuild translates runs only, keeping whitespace, links and line breaks`() = runTest {
        val text = "Hi there!\n  See https://example.invalid 👍 ok"
        val out = TextSegmenter.rebuild(TextSegmenter.split(text)) { "<$it>" }
        assertEquals("<Hi there!>\n  <See> https://example.invalid 👍 <ok>", out)
    }

    @Test
    fun `translator whitespace is trimmed so spacing comes from the original`() = runTest {
        assertEquals(" X\n", TextSegmenter.rebuild(TextSegmenter.split(" hello\n")) { "  X  " })
    }

    @Test
    fun `linguistic text excludes protected parts`() {
        assertEquals("See ok", TextSegmenter.linguisticText(TextSegmenter.split("See https://example.invalid 👍 ok")))
    }
}
