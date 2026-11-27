package com.demo.project09.agent;

import com.demo.project09.dto.MemoryItem;
import com.demo.project09.service.UserMemoryService;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ToolContext;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class MemoryToolsTest {

    private final UserMemoryService service = mock(UserMemoryService.class);
    private final MemoryTools tools = new MemoryTools(service);
    private final ToolContext ctx = new ToolContext(Map.of(MemoryTools.USER_ID, "u1"));

    @Test
    void rememberUsesTheUserFromTheContextNotFromTheModel() {
        when(service.add("u1", "my name is Arjun")).thenReturn(new MemoryItem(1, "my name is Arjun", "t"));
        assertEquals("Remembered: my name is Arjun", tools.rememberFact("my name is Arjun", ctx));
        verify(service).add("u1", "my name is Arjun");
    }

    @Test
    void rememberReportsValidationErrors() {
        when(service.add(eq("u1"), any())).thenThrow(new IllegalArgumentException("Memory is full"));
        assertEquals("Could not remember: Memory is full", tools.rememberFact("x", ctx));
    }

    @Test
    void listReturnsTheUsersFacts() {
        List<MemoryItem> items = List.of(new MemoryItem(1, "a", "t"));
        when(service.list("u1")).thenReturn(items);
        assertSame(items, tools.listMemories(ctx));
    }

    @Test
    void forgetReportsOutcome() {
        when(service.delete("u1", 1L)).thenReturn(true);
        when(service.delete("u1", 2L)).thenReturn(false);
        assertEquals("Forgot fact 1", tools.forgetFact(1L, ctx));
        assertEquals("No remembered fact with id 2", tools.forgetFact(2L, ctx));
        assertEquals("No remembered fact with id null", tools.forgetFact(null, ctx));
    }

    @Test
    void withoutAUserNothingIsReadOrWritten() {
        ToolContext none = new ToolContext(Map.of());
        assertTrue(tools.rememberFact("x", none).contains("not available"));
        assertTrue(tools.listMemories(none).toString().contains("not available"));
        assertTrue(tools.forgetFact(1L, none).contains("not available"));
        assertTrue(tools.rememberFact("x", null).contains("not available"));
        verifyNoInteractions(service);
    }
}
