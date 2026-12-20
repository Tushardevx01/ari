package tech.tushardevx01.ari

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tech.tushardevx01.ari.ai.AiFailureCode
import tech.tushardevx01.ari.ai.AiStreamEvent
import tech.tushardevx01.ari.ai.SseEventParser

class SseEventParserTest {

    @Test
    fun parsesMetaFallbackDeltaDoneAndErrorFrames() {
        val parser = SseEventParser()

        assertNull(parser.feedLine(": heartbeat"))
        assertNull(parser.feedLine("event: meta"))
        assertNull(parser.feedLine("""data: {"conversationId":"c-1","userMessageId":"u-1","requestedProvider":"auto"}"""))
        val metaFrame = parser.feedLine("")
        assertNotNull(metaFrame)
        val metaEvent = parser.decodeBackendEvent(metaFrame!!)
        assertTrue(metaEvent is AiStreamEvent.Started)
        assertEquals("c-1", (metaEvent as AiStreamEvent.Started).conversationId)

        assertNull(parser.feedLine("event: fallback"))
        assertNull(parser.feedLine("""data: {"fromProvider":"gemini","toProvider":"groq","reason":"RATE_LIMITED","message":"Switched"}"""))
        val fallbackEvent = parser.decodeBackendEvent(parser.feedLine("")!!)
        assertTrue(fallbackEvent is AiStreamEvent.Fallback)
        assertEquals("groq", (fallbackEvent as AiStreamEvent.Fallback).toProvider)

        assertNull(parser.feedLine("event: delta"))
        assertNull(parser.feedLine("""data: {"provider":"groq","model":"openai/gpt-oss-120b","text":"Hello"}"""))
        val deltaEvent = parser.decodeBackendEvent(parser.feedLine("")!!)
        assertTrue(deltaEvent is AiStreamEvent.Delta)
        assertEquals("Hello", (deltaEvent as AiStreamEvent.Delta).text)

        assertNull(parser.feedLine("event: done"))
        assertNull(parser.feedLine("""data: {"conversationId":"c-1","messageId":"a-1","provider":"groq","model":"openai/gpt-oss-120b","latencyMs":420}"""))
        val doneEvent = parser.decodeBackendEvent(parser.feedLine("")!!)
        assertTrue(doneEvent is AiStreamEvent.Completed)
        assertEquals("a-1", (doneEvent as AiStreamEvent.Completed).messageId)

        assertNull(parser.feedLine("event: error"))
        assertNull(parser.feedLine("""data: {"code":"RATE_LIMITED","message":"Too fast","retryable":true,"retryAfterMs":5000}"""))
        val errorEvent = parser.decodeBackendEvent(parser.feedLine("")!!)
        assertTrue(errorEvent is AiStreamEvent.Failed)
        assertEquals(AiFailureCode.RATE_LIMITED, (errorEvent as AiStreamEvent.Failed).failure.code)
        assertTrue(errorEvent.failure.retryable)
        assertEquals(5_000L, errorEvent.failure.retryAfterMs)
    }

    @Test
    fun flushReturnsTrailingFrameWithoutBlankLine() {
        val parser = SseEventParser()
        parser.feedLine("event: delta")
        parser.feedLine("""data: {"text":"Tail"}""")
        val frame = parser.flush()
        assertNotNull(frame)
        val event = parser.decodeBackendEvent(frame!!)
        assertEquals("Tail", (event as AiStreamEvent.Delta).text)
    }
}
