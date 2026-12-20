package tech.tushardevx01.ari

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import tech.tushardevx01.ari.ai.UnconfiguredAiEngine
import tech.tushardevx01.ari.core.result.AriResult
import tech.tushardevx01.ari.core.time.Clock
import tech.tushardevx01.ari.data.local.InMemoryConversationRepository
import tech.tushardevx01.ari.domain.model.MessageAuthor
import tech.tushardevx01.ari.domain.usecase.SendUserMessageUseCase

class SendUserMessageUseCaseTest {

    @Test
    fun blankInputReturnsFailureWithoutAddingMessages() = runTest {
        val repository = InMemoryConversationRepository()
        val useCase = SendUserMessageUseCase(
            conversationRepository = repository,
            aiEngine = UnconfiguredAiEngine(),
            clock = Clock { 1_000L },
        )

        val result = useCase("   ")

        assertTrue(result is AriResult.Failure)
        assertTrue(repository.messages.value.isEmpty())
    }

    @Test
    fun sendingMessagesRecordsUserEntriesAndSingleHonestSystemNotice() = runTest {
        val repository = InMemoryConversationRepository()
        var nextId = 1
        val useCase = SendUserMessageUseCase(
            conversationRepository = repository,
            aiEngine = UnconfiguredAiEngine(),
            clock = Clock { 2_000L },
            idGenerator = { "msg-${nextId++}" },
        )

        val first = useCase("  Hello ARI  ")
        val second = useCase("Second note")

        assertTrue(first is AriResult.Success)
        assertTrue(second is AriResult.Success)

        val messages = repository.messages.value
        assertEquals(3, messages.size)
        assertEquals(MessageAuthor.USER, messages[0].author)
        assertEquals("Hello ARI", messages[0].content)
        assertEquals(MessageAuthor.SYSTEM, messages[1].author)
        assertEquals(MessageAuthor.USER, messages[2].author)
        assertEquals("Second note", messages[2].content)
        assertEquals(1, messages.count { it.author == MessageAuthor.SYSTEM })
    }
}
