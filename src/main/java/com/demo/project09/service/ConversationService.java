package com.demo.project09.service;

import com.demo.project09.dto.HistoryMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.MessageType;
import org.springframework.ai.session.SessionService;
import org.springframework.stereotype.Service;

import java.util.List;

/** Read and reset the stored conversation of the todo assistant (Spring AI session memory). */
@Service
public class ConversationService {

    private final SessionService sessions;

    public ConversationService(SessionService sessions) {
        this.sessions = sessions;
    }

    /** Conversations are namespaced by user so one user's id cannot collide with another's. */
    public static String sessionId(String userId, String conversationId) {
        return userId + ":" + conversationId;
    }

    /** What the model currently sees: recent turns plus the summary of older ones, if any. */
    public List<HistoryMessage> history(String sessionId) {
        if (sessions.findById(sessionId) == null) {
            return List.of();
        }
        return sessions.getActiveMessages(sessionId).stream()
                .filter(m -> m.getMessageType() == MessageType.USER
                        || m.getMessageType() == MessageType.ASSISTANT
                        || m.getMessageType() == MessageType.SYSTEM)
                .filter(m -> m.getText() != null && !m.getText().isBlank())
                .map(ConversationService::toDto)
                .toList();
    }

    /** Start over: delete the stored conversation. Long-term memories are kept. */
    public void reset(String sessionId) {
        if (sessions.findById(sessionId) != null) {
            sessions.delete(sessionId);
        }
    }

    private static HistoryMessage toDto(Message m) {
        return new HistoryMessage(m.getMessageType().name().toLowerCase(), m.getText());
    }
}
