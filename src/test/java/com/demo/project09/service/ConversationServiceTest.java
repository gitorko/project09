package com.demo.project09.service;

import com.demo.project09.dto.HistoryMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.session.CreateSessionRequest;
import org.springframework.ai.session.DefaultSessionService;
import org.springframework.ai.session.InMemorySessionRepository;
import org.springframework.ai.session.SessionService;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ConversationServiceTest {

    SessionService sessions;
    ConversationService conversations;

    @BeforeEach
    void setUp() {
        sessions = DefaultSessionService.builder().sessionRepository(InMemorySessionRepository.builder().build()).build();
        conversations = new ConversationService(sessions);
    }

    @Test
    void sessionIdIsNamespacedByUser() {
        assertEquals("u1:c1", ConversationService.sessionId("u1", "c1"));
        assertNotEquals(ConversationService.sessionId("u1", "c1"), ConversationService.sessionId("u2", "c1"));
    }

    @Test
    void unknownConversationHasEmptyHistory() {
        assertTrue(conversations.history("u1:nope").isEmpty());
    }

    @Test
    void historyShowsUserAndAssistantTurnsInOrder() {
        sessions.create(CreateSessionRequest.builder().id("u1:c1").build());
        sessions.appendMessage("u1:c1", new UserMessage("add buy eggs"));
        sessions.appendMessage("u1:c1", new AssistantMessage("Added!"));
        List<HistoryMessage> h = conversations.history("u1:c1");
        assertEquals(List.of(new HistoryMessage("user", "add buy eggs"), new HistoryMessage("assistant", "Added!")), h);
    }

    @Test
    void resetDeletesTheConversationAndIsSafeToRepeat() {
        sessions.create(CreateSessionRequest.builder().id("u1:c1").build());
        sessions.appendMessage("u1:c1", new UserMessage("hi"));
        conversations.reset("u1:c1");
        assertNull(sessions.findById("u1:c1"));
        assertDoesNotThrow(() -> conversations.reset("u1:c1"));
        assertDoesNotThrow(() -> conversations.reset("never-existed"));
    }

    @Test
    void conversationsOfDifferentUsersAreSeparate() {
        sessions.create(CreateSessionRequest.builder().id("u1:c1").build());
        sessions.appendMessage("u1:c1", new UserMessage("secret"));
        assertTrue(conversations.history("u2:c1").isEmpty());
    }
}
