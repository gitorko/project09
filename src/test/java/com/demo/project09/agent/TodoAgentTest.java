package com.demo.project09.agent;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;

import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class TodoAgentTest {

    private final TodoScopeGuard guard = mock(TodoScopeGuard.class);

    @Test
    void offTopicMessageGetsFixedRefusalAndNeverReachesTheAgent() {
        ChatClient client = mock(ChatClient.class);
        when(guard.isTodoRelated("c1", "what is the capital of india?")).thenReturn(false);

        String reply = new TodoAgent(client, guard).talk("c1", "what is the capital of india?");

        assertEquals(TodoAgent.REFUSAL, reply);
        verifyNoInteractions(client);
    }

    @SuppressWarnings("unchecked")
    @Test
    void todoMessageIsForwardedToTheAgent() {
        ChatClient client = mock(ChatClient.class, RETURNS_DEEP_STUBS);
        when(guard.isTodoRelated("c1", "show my tasks")).thenReturn(true);
        when(client.prompt().system(any(Consumer.class)).advisors(any(Consumer.class)).user(anyString())
                .call().content()).thenReturn("You have 2 tasks");

        assertEquals("You have 2 tasks", new TodoAgent(client, guard).talk("c1", "show my tasks"));
    }
}
