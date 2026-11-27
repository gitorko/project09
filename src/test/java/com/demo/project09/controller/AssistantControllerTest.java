package com.demo.project09.controller;

import com.demo.project09.agent.ChatAgent;
import com.demo.project09.agent.TodoAgent;
import com.demo.project09.dto.HistoryMessage;
import com.demo.project09.dto.MemoryItem;
import com.demo.project09.service.ConversationService;
import com.demo.project09.service.UserMemoryService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import java.util.List;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AssistantControllerTest {

    TodoAgent todoAgent = mock(TodoAgent.class);
    ChatAgent chatAgent = mock(ChatAgent.class);
    ConversationService conversations = mock(ConversationService.class);
    UserMemoryService userMemory = mock(UserMemoryService.class);
    MockMvc mvc;

    @BeforeEach
    void setUp() {
        AssistantController controller = new AssistantController();
        ReflectionTestUtils.setField(controller, "todoAgent", todoAgent);
        ReflectionTestUtils.setField(controller, "chatAgent", chatAgent);
        ReflectionTestUtils.setField(controller, "conversations", conversations);
        ReflectionTestUtils.setField(controller, "userMemory", userMemory);
        mvc = MockMvcBuilders.standaloneSetup(controller).setControllerAdvice(new ApiExceptionHandler()).build();
    }

    @Test
    void timeReturnsAnInstant() throws Exception {
        mvc.perform(get("/time")).andExpect(status().isOk());
    }

    @Test
    void talkDelegatesToChatAgent() throws Exception {
        when(chatAgent.talk("hello")).thenReturn("hi");
        mvc.perform(post("/talk").contentType(MediaType.TEXT_PLAIN).content("hello"))
                .andExpect(status().isOk()).andExpect(content().string("hi"));
    }

    @Test
    void agentUsesDefaultUserAndConversationWhenNoHeaders() throws Exception {
        when(todoAgent.talk("anonymous", "default", "show my tasks")).thenReturn("You have 2 tasks");
        mvc.perform(post("/agent").contentType(MediaType.TEXT_PLAIN).content("show my tasks"))
                .andExpect(status().isOk()).andExpect(content().string("You have 2 tasks"));
    }

    @Test
    void agentUsesConversationIdHeader() throws Exception {
        when(todoAgent.talk("arjun", "chat-42", "hi")).thenReturn("hello");
        mvc.perform(post("/agent").header("X-User-Id", "arjun").header("X-Conversation-Id", "chat-42")
                        .contentType(MediaType.TEXT_PLAIN).content("hi"))
                .andExpect(status().isOk());
        verify(todoAgent).talk("arjun", "chat-42", "hi");
    }

    @Test
    void agentPassesTheFixedRefusalThrough() throws Exception {
        when(todoAgent.talk(any(), any(), any())).thenReturn(TodoAgent.REFUSAL);
        mvc.perform(post("/agent").contentType(MediaType.TEXT_PLAIN).content("what is the capital of india?"))
                .andExpect(status().isOk()).andExpect(content().string(TodoAgent.REFUSAL));
    }

    @Test
    void agentRejectsBlankAndOversizedMessages() throws Exception {
        mvc.perform(post("/agent").contentType(MediaType.TEXT_PLAIN).content("   ")).andExpect(status().isBadRequest());
        mvc.perform(post("/agent").contentType(MediaType.TEXT_PLAIN).content("x".repeat(501)))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(todoAgent);
    }

    @Test
    void agentRejectsMalformedConversationId() throws Exception {
        mvc.perform(post("/agent").header("X-Conversation-Id", "bad id!")
                        .contentType(MediaType.TEXT_PLAIN).content("hi"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/agent").header("X-Conversation-Id", "x".repeat(65))
                        .contentType(MediaType.TEXT_PLAIN).content("hi"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(todoAgent);
    }

    @Test
    void agentRejectsMalformedUserId() throws Exception {
        mvc.perform(post("/agent").header("X-User-Id", "bad user!")
                        .contentType(MediaType.TEXT_PLAIN).content("hi"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(todoAgent);
    }

    @Test
    void historyIsReadForTheUsersConversation() throws Exception {
        when(conversations.history("arjun:chat-42")).thenReturn(List.of(new HistoryMessage("user", "hi")));
        mvc.perform(get("/agent/history").header("X-User-Id", "arjun").header("X-Conversation-Id", "chat-42"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].role").value("user"))
                .andExpect(jsonPath("$[0].text").value("hi"));
    }

    @Test
    void historyCanBeReset() throws Exception {
        mvc.perform(delete("/agent/history").header("X-User-Id", "arjun")).andExpect(status().isNoContent());
        verify(conversations).reset("arjun:default");
    }

    @Test
    void memoriesAreListedPerUser() throws Exception {
        when(userMemory.list("arjun")).thenReturn(List.of(new MemoryItem(1, "my name is Arjun", "t")));
        mvc.perform(get("/agent/memories").header("X-User-Id", "arjun"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].fact").value("my name is Arjun"));
        mvc.perform(get("/agent/memories").header("X-User-Id", "bad id")).andExpect(status().isBadRequest());
    }

    @Test
    void forgetOneAndForgetAll() throws Exception {
        when(userMemory.delete("arjun", 1L)).thenReturn(true);
        when(userMemory.delete("arjun", 9L)).thenReturn(false);
        when(userMemory.clear("arjun")).thenReturn(3);
        mvc.perform(delete("/agent/memories/1").header("X-User-Id", "arjun")).andExpect(status().isNoContent());
        mvc.perform(delete("/agent/memories/9").header("X-User-Id", "arjun")).andExpect(status().isNotFound());
        mvc.perform(delete("/agent/memories").header("X-User-Id", "arjun"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.deleted").value(3));
    }
}
