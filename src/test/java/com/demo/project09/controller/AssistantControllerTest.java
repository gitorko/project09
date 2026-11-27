package com.demo.project09.controller;

import com.demo.project09.agent.ChatAgent;
import com.demo.project09.agent.TodoAgent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AssistantControllerTest {

    TodoAgent todoAgent = mock(TodoAgent.class);
    ChatAgent chatAgent = mock(ChatAgent.class);
    MockMvc mvc;

    @BeforeEach
    void setUp() {
        AssistantController controller = new AssistantController();
        ReflectionTestUtils.setField(controller, "todoAgent", todoAgent);
        ReflectionTestUtils.setField(controller, "chatAgent", chatAgent);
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
    void agentUsesDefaultConversationWhenNoHeader() throws Exception {
        when(todoAgent.talk("default", "show my tasks")).thenReturn("You have 2 tasks");
        mvc.perform(post("/agent").contentType(MediaType.TEXT_PLAIN).content("show my tasks"))
                .andExpect(status().isOk()).andExpect(content().string("You have 2 tasks"));
    }

    @Test
    void agentUsesConversationIdHeader() throws Exception {
        when(todoAgent.talk("user-42", "hi")).thenReturn("hello");
        mvc.perform(post("/agent").header("X-Conversation-Id", "user-42")
                        .contentType(MediaType.TEXT_PLAIN).content("hi"))
                .andExpect(status().isOk());
        verify(todoAgent).talk("user-42", "hi");
    }

    @Test
    void agentPassesTheFixedRefusalThrough() throws Exception {
        when(todoAgent.talk(any(), any())).thenReturn(TodoAgent.REFUSAL);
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
}
