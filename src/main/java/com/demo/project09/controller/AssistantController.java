package com.demo.project09.controller;

import com.demo.project09.agent.ChatAgent;
import com.demo.project09.agent.TodoAgent;
import com.demo.project09.dto.HistoryMessage;
import com.demo.project09.dto.MemoryItem;
import com.demo.project09.service.ConversationService;
import com.demo.project09.service.UserMemoryService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/")
public class AssistantController {

    private static final int MAX_MESSAGE = 500;
    private static final String CONVERSATION_HEADER = "X-Conversation-Id";
    private static final String USER_HEADER = "X-User-Id";

    @Autowired
    TodoAgent todoAgent;

    @Autowired
    ChatAgent chatAgent;

    @Autowired
    ConversationService conversations;

    @Autowired
    UserMemoryService userMemory;

    @GetMapping("/time")
    public String getDate() {
        return Instant.now().toString();
    }

    @PostMapping("/talk")
    public String talk(@RequestBody String message) {
        return chatAgent.talk(message);
    }

    /**
     * Todo assistant. Only todo-related requests are served; anything else gets a fixed refusal.
     * <ul>
     *   <li>X-User-Id (default "anonymous"): whose long-term memory is used;</li>
     *   <li>X-Conversation-Id (default "default"): which conversation (short-term memory) this belongs to.</li>
     * </ul>
     */
    @PostMapping("/agent")
    public String agent(@RequestBody String message,
                        @RequestHeader(value = USER_HEADER, defaultValue = "anonymous") String userId,
                        @RequestHeader(value = CONVERSATION_HEADER, defaultValue = "default") String chatId) {
        if (message.isBlank() || message.length() > MAX_MESSAGE) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "message must be 1-" + MAX_MESSAGE + " characters");
        }
        checkId(USER_HEADER, userId);
        checkId(CONVERSATION_HEADER, chatId);
        return todoAgent.talk(userId, chatId, message);
    }

    /** What the assistant currently remembers of this conversation (recent turns + summary of older ones). */
    @GetMapping("/agent/history")
    public List<HistoryMessage> history(
            @RequestHeader(value = USER_HEADER, defaultValue = "anonymous") String userId,
            @RequestHeader(value = CONVERSATION_HEADER, defaultValue = "default") String chatId) {
        checkId(USER_HEADER, userId);
        checkId(CONVERSATION_HEADER, chatId);
        return conversations.history(ConversationService.sessionId(userId, chatId));
    }

    /** Start the conversation over. Long-term memories are kept. */
    @DeleteMapping("/agent/history")
    public ResponseEntity<Void> resetHistory(
            @RequestHeader(value = USER_HEADER, defaultValue = "anonymous") String userId,
            @RequestHeader(value = CONVERSATION_HEADER, defaultValue = "default") String chatId) {
        checkId(USER_HEADER, userId);
        checkId(CONVERSATION_HEADER, chatId);
        conversations.reset(ConversationService.sessionId(userId, chatId));
        return ResponseEntity.noContent().build();
    }

    /** Long-term facts remembered about the user. */
    @GetMapping("/agent/memories")
    public List<MemoryItem> memories(
            @RequestHeader(value = USER_HEADER, defaultValue = "anonymous") String userId) {
        checkId(USER_HEADER, userId);
        return userMemory.list(userId);
    }

    @DeleteMapping("/agent/memories/{id}")
    public ResponseEntity<Void> forget(
            @PathVariable long id,
            @RequestHeader(value = USER_HEADER, defaultValue = "anonymous") String userId) {
        checkId(USER_HEADER, userId);
        return userMemory.delete(userId, id) ? ResponseEntity.noContent().build() : ResponseEntity.notFound().build();
    }

    @DeleteMapping("/agent/memories")
    public Map<String, Integer> forgetAll(
            @RequestHeader(value = USER_HEADER, defaultValue = "anonymous") String userId) {
        checkId(USER_HEADER, userId);
        return Map.of("deleted", userMemory.clear(userId));
    }

    private static void checkId(String header, String value) {
        if (!value.matches("[A-Za-z0-9_.@-]{1,64}")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    header + " must match [A-Za-z0-9_.@-]{1,64}");
        }
    }
}
