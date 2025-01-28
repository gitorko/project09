package com.demo.project09.agent;

import com.demo.project09.domain.TodoTask;
import com.demo.project09.service.TodoService;
import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Description;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.function.Consumer;
import java.util.function.Function;

@Service
@Slf4j
@RequiredArgsConstructor
public class TodoAgent {

    public static final String CHAT_MEMORY_CONVERSATION_ID = "chat_memory_conversation_id";
    public static final String CHAT_MEMORY_RESPONSE_SIZE = "chat_memory_response_size";
    private final ChatClient agentClient;
    private final TodoService todoService;

    public String talk(String chatId, String message) {
        return agentClient.prompt()
                .system(s -> s.param("current_date", LocalDate.now().toString()))
                .advisors(advisor -> advisor.param(CHAT_MEMORY_CONVERSATION_ID, chatId)
                        .param(CHAT_MEMORY_RESPONSE_SIZE, 100))
                .user(message)
                .call()
                .content();
    }

    @Bean
    @Description("Get Todo")
    public Function<Void, Iterable<TodoTask>> getTodo() {
        return request -> {
            return todoService.getTodo();
        };

    }

    @Bean
    @Description("Add Todo")
    public Function<TodoTask, TodoTask> addTodo() {
        return request -> {
            return todoService.addTodo(request.getTaskDescription());
        };
    }

    @Bean
    @Description("Delete Todo")
    public Consumer<TodoTask> deleteTodo() {
        return request -> {
            todoService.deleteTodo(request.getId());
        };
    }

    @Bean
    @Description("Search Todo")
    public Function<SearchKey, TodoTask> searchTodo() {
        return request -> {
            return todoService.searchTodo(request.keyword);
        };
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record SearchKey(String keyword) {
    }
}

