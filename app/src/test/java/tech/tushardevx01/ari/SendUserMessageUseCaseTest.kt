package tech.tushardevx01.ari

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tech.tushardevx01.ari.ai.AiChatRequest
import tech.tushardevx01.ari.ai.AiEngine
import tech.tushardevx01.ari.ai.AiFailure
import tech.tushardevx01.ari.ai.AiFailureCode
import tech.tushardevx01.ari.ai.AiStreamEvent
import tech.tushardevx01.ari.ai.UnconfiguredAiEngine
import tech.tushardevx01.ari.core.time.Clock
import tech.tushardevx01.ari.data.local.InMemoryConversationRepository
import tech.tushardevx01.ari.domain.model.AiProviderOption
import tech.tushardevx01.ari.domain.model.MessageAuthor
import tech.tushardevx01.ari.domain.model.MessageDeliveryState
import tech.tushardevx01.ari.domain.model.UserPreferences
import tech.tushardevx01.ari.domain.usecase.SendMessageStatus
import tech.tushardevx01.ari.domain.usecase.SendUserMessageUseCase

class SendUserMessageUseCaseTest {

    @Test
    fun blankInputReturnsFailureWithoutAddingMessages() = runTest {
        val repository = InMemoryConversationRepository()
        val useCase = SendUserMessageUseCase(
            conversationRepository = repository,
            preferencesRepository = AiProviderRouterTest.TestPreferencesRepository(UserPreferences()),
            aiEngine = UnconfiguredAiEngine(),
            clock = Clock { 1_000L },
        )

        val statuses = useCase("   ").toList()

        assertTrue(statuses.single() is SendMessageStatus.Failed)
        assertTrue(repository.messages.value.isEmpty())
    }

    @Test
    fun localOnlyModeRecordsUserEntriesAndSingleHonestNotice() = runTest {
        val repository = InMemoryConversationRepository()
        var nextId = 1
        val useCase = SendUserMessageUseCase(
            conversationRepository = repository,
            preferencesRepository = AiProviderRouterTest.TestPreferencesRepository(
                UserPreferences(selectedProvider = AiProviderOption.NONE),
            ),
            aiEngine = UnconfiguredAiEngine(),
            clock = Clock { 2_000L },
            idGenerator = { "msg-${nextId++}" },
        )

        useCase("  Hello ARI  ").toList()
        useCase("Second note").toList()

        val messages = repository.messages.value
        assertEquals(3, messages.size)
        assertEquals(MessageAuthor.USER, messages[0].author)
        assertEquals("Hello ARI", messages[0].content)
        assertEquals(MessageAuthor.SYSTEM, messages[1].author)
        assertEquals(MessageAuthor.USER, messages[2].author)
        assertEquals(1, messages.count { it.author == MessageAuthor.SYSTEM })
    }

    @Test
    fun streamsDeltasIntoSingleAssistantMessageAndPersistsMetadata() = runTest {
        val repository = InMemoryConversationRepository()
        val fakeEngine = object : AiEngine {
            override val providerId = "auto"
            override fun streamResponse(request: AiChatRequest): Flow<AiStreamEvent> = flowOf(
                AiStreamEvent.Started("conv-1", "u-1", "auto"),
                AiStreamEvent.Fallback("gemini", "groq", "RATE_LIMITED", "Switched to groq."),
                AiStreamEvent.Delta("Hello ", "groq", "openai/gpt-oss-120b"),
                AiStreamEvent.Delta("world!", "groq", "openai/gpt-oss-120b"),
                AiStreamEvent.Completed("conv-1", "a-1", "groq", "openai/gpt-oss-120b", 310L),
            )
        }
        val useCase = SendUserMessageUseCase(
            conversationRepository = repository,
            preferencesRepository = AiProviderRouterTest.TestPreferencesRepository(UserPreferences()),
            aiEngine = fakeEngine,
            clock = Clock { 3_000L },
        )

        val statuses = useCase("Say hi").toList()

        assertTrue(statuses.last() is SendMessageStatus.Completed)
        assertEquals("conv-1", repository.activeConversationId.value)
        val assistant = repository.messages.value.single { it.author == MessageAuthor.ASSISTANT }
        assertEquals("a-1", assistant.id)
        assertEquals("Hello world!", assistant.content)
        assertEquals("groq", assistant.providerId)
        assertEquals("openai/gpt-oss-120b", assistant.model)
        assertEquals(MessageDeliveryState.SENT, assistant.deliveryState)
    }

    @Test
    fun marksFailedMessageWithRetryPromptOnRetryableError() = runTest {
        val repository = InMemoryConversationRepository()
        val fakeEngine = object : AiEngine {
            override val providerId = "auto"
            override fun streamResponse(request: AiChatRequest): Flow<AiStreamEvent> = flowOf(
                AiStreamEvent.Started("conv-1", "u-1", "auto"),
                AiStreamEvent.Failed(
                    AiFailure(AiFailureCode.RATE_LIMITED, "Rate limited", providerId = "gemini", retryable = true),
                    conversationId = "conv-1",
                ),
            )
        }
        val useCase = SendUserMessageUseCase(
            conversationRepository = repository,
            preferencesRepository = AiProviderRouterTest.TestPreferencesRepository(UserPreferences()),
            aiEngine = fakeEngine,
            clock = Clock { 4_000L },
        )

        val statuses = useCase("Ping").toList()

        assertTrue(statuses.last() is SendMessageStatus.Failed)
        val failed = repository.messages.value.single { it.author == MessageAuthor.ASSISTANT }
        assertEquals(MessageDeliveryState.FAILED, failed.deliveryState)
        assertNotNull(failed.retryPrompt)
        assertEquals("Ping", failed.retryPrompt)
    }

    @Test
    fun midStreamCancellationMarksPartialAssistantMessageCancelledWithRetryPrompt() = runTest {
        val repository = InMemoryConversationRepository()
        val firstDeltaEmitted = CompletableDeferred<Unit>()
        val fakeEngine = object : AiEngine {
            override val providerId = "auto"
            override fun streamResponse(request: AiChatRequest): Flow<AiStreamEvent> = flow {
                emit(AiStreamEvent.Started("conv-cancel", "u-1", "auto"))
                emit(AiStreamEvent.Delta("Partial reply", "gemini", "gemini-3-flash-preview"))
                firstDeltaEmitted.complete(Unit)
                CompletableDeferred<Unit>().await()
            }
        }
        val useCase = SendUserMessageUseCase(
            conversationRepository = repository,
            preferencesRepository = AiProviderRouterTest.TestPreferencesRepository(UserPreferences()),
            aiEngine = fakeEngine,
            clock = Clock { 5_000L },
        )

        val job = launch {
            useCase("Write a long story").collect {}
        }
        firstDeltaEmitted.await()
        job.cancel()
        job.join()

        val assistant = repository.messages.value.single { it.author == MessageAuthor.ASSISTANT }
        assertEquals("Partial reply", assistant.content)
        assertEquals(MessageDeliveryState.FAILED, assistant.deliveryState)
        assertEquals(AiFailureCode.CANCELLED.name, assistant.errorCode)
        assertEquals("Write a long story", assistant.retryPrompt)
    }

    @Test
    fun completedResponseIsNotMarkedCancelledIfCollectorCancelsImmediatelyAfterCompletion() = runTest {
        val repository = InMemoryConversationRepository()
        val fakeEngine = object : AiEngine {
            override val providerId = "auto"
            override fun streamResponse(request: AiChatRequest): Flow<AiStreamEvent> = flowOf(
                AiStreamEvent.Started("conv-done", "u-1", "auto"),
                AiStreamEvent.Delta("Final answer", "groq", "openai/gpt-oss-120b"),
                AiStreamEvent.Completed("conv-done", "a-final", "groq", "openai/gpt-oss-120b", 120L),
            )
        }
        val useCase = SendUserMessageUseCase(
            conversationRepository = repository,
            preferencesRepository = AiProviderRouterTest.TestPreferencesRepository(UserPreferences()),
            aiEngine = fakeEngine,
            clock = Clock { 6_000L },
        )

        var job: kotlinx.coroutines.Job? = null
        job = launch {
            useCase("Quick question").collect { status ->
                if (status is SendMessageStatus.Completed) {
                    // Simulate Stop / downstream cancellation firing right after Completed was emitted.
                    job?.cancel()
                }
            }
        }
        job.join()

        val assistant = repository.messages.value.single { it.author == MessageAuthor.ASSISTANT }
        assertEquals("a-final", assistant.id)
        assertEquals("Final answer", assistant.content)
        assertEquals(MessageDeliveryState.SENT, assistant.deliveryState)
        assertEquals(null, assistant.errorCode)
    }
}
