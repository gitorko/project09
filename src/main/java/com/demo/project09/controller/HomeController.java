package com.demo.project09.controller;

import com.demo.project09.service.ChatService;
import com.demo.project09.service.TaskService;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;

@RestController
@RequestMapping("/")
public class HomeController {

    @Autowired
    TaskService taskService;

    @Autowired
    ChatService chatService;

    @GetMapping("/time")
    public String getDate() {
        return Instant.now().toString();
    }

    @PostMapping("/talk")
    public String talk(@RequestBody String message) {
        return chatService.talk(message);
    }

    @PostMapping("/agent")
    public String agent(@RequestBody String message) {
        return taskService.agent(message);
    }
}
