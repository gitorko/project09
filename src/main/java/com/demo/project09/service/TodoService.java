package com.demo.project09.service;

import com.demo.project09.domain.TodoTask;
import com.demo.project09.repository.TodoTaskRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class TodoService {

    static final int MAX_DESCRIPTION = 255; // todo_task.task_description is VARCHAR(255)

    private final TodoTaskRepository todoTaskRepository;

    public List<TodoTask> getTodo() {
        return todoTaskRepository.findAll();
    }

    public Optional<TodoTask> getTodoById(Long id) {
        return todoTaskRepository.findById(id);
    }

    public TodoTask addTodo(String taskDescription) {
        if (taskDescription == null || taskDescription.isBlank()) {
            throw new IllegalArgumentException("Task description must not be blank");
        }
        String d = taskDescription.trim();
        if (d.length() > MAX_DESCRIPTION) {
            throw new IllegalArgumentException("Task description is too long (max " + MAX_DESCRIPTION + " characters)");
        }
        return todoTaskRepository.save(TodoTask.builder().taskDescription(d).build());
    }

    /** @return false if no task with that id exists */
    public boolean deleteTodo(Long id) {
        if (id == null || !todoTaskRepository.existsById(id)) {
            return false;
        }
        todoTaskRepository.deleteById(id);
        return true;
    }

    public List<TodoTask> searchTodo(String keyword) {
        if (keyword == null || keyword.isBlank()) {
            throw new IllegalArgumentException("Keyword must not be blank");
        }
        return todoTaskRepository.findByTaskDescription(keyword.trim());
    }

}
