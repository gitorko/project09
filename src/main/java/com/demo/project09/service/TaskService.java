package com.demo.project09.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
@Slf4j
@RequiredArgsConstructor
public class TaskService {

    private final JdbcTemplate jdbcTemplate;
    private final ChatClient agentClient;

    public String agent(String message) {
        return agentClient.prompt().user(message).call().content();
    }
}

