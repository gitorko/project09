package com.demo.project09.agent;

import lombok.RequiredArgsConstructor;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class ChatAgent {

    private final ChatClient chatClient;

    public String talk(String message) {
        return chatClient.prompt().user(message).call().content();
    }
}
