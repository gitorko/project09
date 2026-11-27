package com.demo.project09.agent;

import com.demo.project09.service.ConversationService;
import com.demo.project09.service.UserMemoryService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.session.advisor.SessionAdvisors;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.Map;

@Service
@Slf4j
@RequiredArgsConstructor
public class TodoAgent {

    public static final String REFUSAL =
            "I can only help with your todo tasks: add, list, get, search or delete them.";

    private final ChatClient agentClient;
    private final TodoScopeGuard guard;
    private final UserMemoryService userMemory;

    /**
     * @param userId         whose long-term memory is used
     * @param conversationId which of the user's conversations (short-term memory) this message belongs to
     */
    public String talk(String userId, String conversationId, String message) {
        String sessionId = ConversationService.sessionId(userId, conversationId);
        // Layer 1: classifier gate - off-topic messages never reach the agent or its memory.
        if (!guard.isTodoRelated(sessionId, message)) {
            return REFUSAL;
        }
        // Layer 2: the agent's own system prompt (see ChatConfig) repeats the restriction.
        String facts = userMemory.forPrompt(userId);
        return agentClient.prompt()
                .system(s -> s.param("current_date", LocalDate.now().toString()).param("user_memory", facts))
                .advisors(SessionAdvisors.session(sessionId))
                .toolContext(Map.of(MemoryTools.USER_ID, userId))
                .user(message)
                .call()
                .content();
    }
}
