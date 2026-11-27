package com.demo.project09.agent;

import com.demo.project09.domain.TodoTask;
import com.demo.project09.service.TodoService;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * The ONLY actions the todo agent can perform. Every tool returns a plain, self-explanatory result
 * (including "not found" / validation errors) so the model can report the outcome truthfully.
 */
@Component
@RequiredArgsConstructor
public class TodoTools {

    private final TodoService todoService;

    @Tool(description = "List all todo tasks")
    public List<TodoTask> listTodos() {
        return todoService.getTodo();
    }

    @Tool(description = "Get one todo task by its task number (id)")
    public Object getTodoByNumber(@ToolParam(description = "The task number (id)") Long id) {
        return todoService.getTodoById(id).<Object>map(t -> t).orElse("No task with number " + id);
    }

    @Tool(description = "Add a new todo task")
    public Object addTodo(@ToolParam(description = "Description of the task to add") String taskDescription) {
        try {
            return todoService.addTodo(taskDescription);
        } catch (IllegalArgumentException e) {
            return "Could not add task: " + e.getMessage();
        }
    }

    @Tool(description = "Delete a todo task by its task number (id)")
    public String deleteTodo(@ToolParam(description = "The task number (id) to delete") Long id) {
        return todoService.deleteTodo(id) ? "Deleted task " + id : "No task with number " + id;
    }

    @Tool(description = "Search todo tasks whose description contains a keyword")
    public Object searchTodos(@ToolParam(description = "A single keyword to look for") String keyword) {
        try {
            return todoService.searchTodo(keyword);
        } catch (IllegalArgumentException e) {
            return "Could not search: " + e.getMessage();
        }
    }
}
