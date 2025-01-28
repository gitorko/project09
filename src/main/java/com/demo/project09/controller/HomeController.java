package com.demo.project09.controller;

import com.demo.project09.agent.ChatAgent;
import com.demo.project09.agent.TodoAgent;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;

@RestController
@RequestMapping("/")
public class HomeController {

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

    @PostMapping("/agent")
    public String agent(@RequestBody String message) {
        String chatId = "10";
        return todoAgent.talk(chatId, message);
    }
}
