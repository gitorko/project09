package com.demo.project09.controller;

import com.demo.project09.agent.ChatAgent;
import com.demo.project09.agent.TodoAgent;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;

@RestController
@RequestMapping("/")
public class AssistantController {

    private static final int MAX_MESSAGE = 500;

    @Autowired
    TodoAgent todoAgent;

    @Autowired
    ChatAgent chatAgent;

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
     * Conversations are separated by the optional X-Conversation-Id header (default: "default").
     */
    @PostMapping("/agent")
    public String agent(@RequestBody String message,
                        @RequestHeader(value = "X-Conversation-Id", defaultValue = "default") String chatId) {
        if (message.isBlank() || message.length() > MAX_MESSAGE) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "message must be 1-" + MAX_MESSAGE + " characters");
        }
        if (!chatId.matches("[A-Za-z0-9_-]{1,64}")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "X-Conversation-Id must match [A-Za-z0-9_-]{1,64}");
        }
        return todoAgent.talk(chatId, message);
    }
}
