package com.demo.project09.agent;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.session.advisor.SessionAdvisors;
import org.springframework.stereotype.Service;

import java.time.LocalDate;

@Service
@Slf4j
@RequiredArgsConstructor
public class TodoAgent {

    public static final String REFUSAL =
            "I can only help with your todo tasks: add, list, get, search or delete them.";

    private final ChatClient agentClient;
    private final TodoScopeGuard guard;

    public String talk(String chatId, String message) {
        // Layer 1: classifier gate - off-topic messages never reach the agent or its memory.
        if (!guard.isTodoRelated(chatId, message)) {
            return REFUSAL;
        }
        // Layer 2: the agent's own system prompt (see ChatConfig) repeats the restriction.
        return agentClient.prompt()
                .system(s -> s.param("current_date", LocalDate.now().toString()))
                .advisors(SessionAdvisors.session(chatId))
                .user(message)
                .call()
                .content();
    }
}
