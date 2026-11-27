package com.demo.project09.agent;

import com.demo.project09.domain.TodoTask;
import com.demo.project09.service.TodoService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TodoToolsTest {

    @Mock
    TodoService service;
    @InjectMocks
    TodoTools tools;

    @Test
    void listDelegates() {
        List<TodoTask> all = List.of(new TodoTask(1L, "a"));
        when(service.getTodo()).thenReturn(all);
        assertSame(all, tools.listTodos());
    }

    @Test
    void getByNumberFoundAndMissing() {
        TodoTask t = new TodoTask(1L, "a");
        when(service.getTodoById(1L)).thenReturn(Optional.of(t));
        when(service.getTodoById(2L)).thenReturn(Optional.empty());
        assertSame(t, tools.getTodoByNumber(1L));
        assertEquals("No task with number 2", tools.getTodoByNumber(2L));
    }

    @Test
    void addReturnsTaskOrReadableError() {
        TodoTask t = new TodoTask(1L, "eggs");
        when(service.addTodo("eggs")).thenReturn(t);
        when(service.addTodo(" ")).thenThrow(new IllegalArgumentException("Task description must not be blank"));
        assertSame(t, tools.addTodo("eggs"));
        assertTrue(tools.addTodo(" ").toString().startsWith("Could not add task:"));
    }

    @Test
    void deleteReportsOutcome() {
        when(service.deleteTodo(1L)).thenReturn(true);
        when(service.deleteTodo(2L)).thenReturn(false);
        assertEquals("Deleted task 1", tools.deleteTodo(1L));
        assertEquals("No task with number 2", tools.deleteTodo(2L));
    }

    @Test
    void searchReturnsListOrReadableError() {
        List<TodoTask> hits = List.of(new TodoTask(1L, "milk"));
        when(service.searchTodo("milk")).thenReturn(hits);
        when(service.searchTodo("")).thenThrow(new IllegalArgumentException("Keyword must not be blank"));
        assertSame(hits, tools.searchTodos("milk"));
        assertTrue(tools.searchTodos("").toString().startsWith("Could not search:"));
    }
}
