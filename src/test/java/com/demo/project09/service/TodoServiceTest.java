package com.demo.project09.service;

import com.demo.project09.domain.TodoTask;
import com.demo.project09.repository.TodoTaskRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.AdditionalAnswers.returnsFirstArg;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class TodoServiceTest {

    @Mock
    TodoTaskRepository repo;
    @InjectMocks
    TodoService service;

    @Test
    void addTrimsAndSaves() {
        when(repo.save(any(TodoTask.class))).then(returnsFirstArg());
        assertEquals("buy eggs", service.addTodo("  buy eggs  ").getTaskDescription());
    }

    @Test
    void addRejectsBlankAndNull() {
        assertThrows(IllegalArgumentException.class, () -> service.addTodo("   "));
        assertThrows(IllegalArgumentException.class, () -> service.addTodo(null));
        verifyNoInteractions(repo);
    }

    @Test
    void addEnforcesColumnLength() {
        when(repo.save(any(TodoTask.class))).then(returnsFirstArg());
        assertDoesNotThrow(() -> service.addTodo("x".repeat(255)));
        assertThrows(IllegalArgumentException.class, () -> service.addTodo("x".repeat(256)));
    }

    @Test
    void deleteReturnsFalseWhenMissing() {
        when(repo.existsById(5L)).thenReturn(false);
        assertFalse(service.deleteTodo(5L));
        assertFalse(service.deleteTodo(null));
        verify(repo, never()).deleteById(any());
    }

    @Test
    void deleteRemovesExisting() {
        when(repo.existsById(5L)).thenReturn(true);
        assertTrue(service.deleteTodo(5L));
        verify(repo).deleteById(5L);
    }

    @Test
    void searchRejectsBlankAndTrimsKeyword() {
        assertThrows(IllegalArgumentException.class, () -> service.searchTodo(" "));
        when(repo.findByTaskDescription("milk")).thenReturn(List.of(new TodoTask(1L, "buy milk")));
        assertEquals(1, service.searchTodo("  milk ").size());
    }

    @Test
    void getByIdAndGetAllDelegate() {
        when(repo.findById(1L)).thenReturn(Optional.of(new TodoTask(1L, "a")));
        when(repo.findAll()).thenReturn(List.of(new TodoTask(1L, "a")));
        assertTrue(service.getTodoById(1L).isPresent());
        assertEquals(1, service.getTodo().size());
    }
}
