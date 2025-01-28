package com.demo.project09.service;

import com.demo.project09.domain.TodoTask;
import com.demo.project09.repository.TodoTaskRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.Optional;

@Service
@RequiredArgsConstructor
public class TodoService {

    private final TodoTaskRepository todoTaskRepository;

    public Iterable<TodoTask> getTodo() {
        return todoTaskRepository.findAll();
    }

    public TodoTask addTodo(String taskDescription) {
        return todoTaskRepository.save(TodoTask.builder().taskDescription(taskDescription).build());
    }

    public void deleteTodo(Long id) {
        todoTaskRepository.deleteById(id);
    }

    public TodoTask searchTodo(String keyword) {
        return todoTaskRepository.findByTaskDescription(keyword);
    }

}
