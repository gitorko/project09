package com.demo.project09.agent;

import com.demo.project09.service.UserMemoryService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.client.ChatClient;

import java.util.Map;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class TodoAgentTest {

    private final TodoScopeGuard guard = mock(TodoScopeGuard.class);
    private final UserMemoryService memory = mock(UserMemoryService.class);

    @Test
    void offTopicMessageGetsFixedRefusalAndNeverReachesTheAgent() {
        ChatClient client = mock(ChatClient.class);
        when(guard.isTodoRelated("u1:c1", "what is the capital of india?")).thenReturn(false);

        String reply = new TodoAgent(client, guard, memory).talk("u1", "c1", "what is the capital of india?");

        assertEquals(TodoAgent.REFUSAL, reply);
        verifyNoInteractions(client);
        verifyNoInteractions(memory);
    }

    @SuppressWarnings("unchecked")
    @Test
    void todoMessageIsForwardedWithTheUsersMemoryAndToolContext() {
        ChatClient client = mock(ChatClient.class);
        ChatClient.ChatClientRequestSpec request = mock(ChatClient.ChatClientRequestSpec.class);
        ChatClient.CallResponseSpec call = mock(ChatClient.CallResponseSpec.class);
        when(client.prompt()).thenReturn(request);
        when(request.system(any(Consumer.class))).thenReturn(request);
        when(request.advisors(any(Consumer.class))).thenReturn(request);
        when(request.toolContext(any(Map.class))).thenReturn(request);
        when(request.user(anyString())).thenReturn(request);
        when(request.call()).thenReturn(call);
        when(call.content()).thenReturn("You have 2 tasks");
        when(guard.isTodoRelated("u1:c1", "show my tasks")).thenReturn(true);
        when(memory.forPrompt("u1")).thenReturn("- [id 1] my name is Arjun");

        assertEquals("You have 2 tasks", new TodoAgent(client, guard, memory).talk("u1", "c1", "show my tasks"));

        verify(request).user("show my tasks");

        // the user id reaches the tools through the tool context, not through the prompt
        ArgumentCaptor<Map<String, Object>> toolContext = ArgumentCaptor.forClass(Map.class);
        verify(request).toolContext(toolContext.capture());
        assertEquals(Map.of(MemoryTools.USER_ID, "u1"), toolContext.getValue());

        // the system prompt gets the date and the user's remembered facts
        ArgumentCaptor<Consumer<ChatClient.PromptSystemSpec>> system = ArgumentCaptor.forClass(Consumer.class);
        verify(request).system(system.capture());
        ChatClient.PromptSystemSpec spec = mock(ChatClient.PromptSystemSpec.class);
        when(spec.param(anyString(), any())).thenReturn(spec);
        system.getValue().accept(spec);
        verify(spec).param(eq("user_memory"), eq("- [id 1] my name is Arjun"));
        verify(spec).param(eq("current_date"), anyString());
    }
}
