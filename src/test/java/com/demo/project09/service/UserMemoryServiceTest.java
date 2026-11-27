package com.demo.project09.service;

import com.demo.project09.dto.MemoryItem;
import com.demo.project09.support.TestDb;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class UserMemoryServiceTest {

    UserMemoryService memory;

    @BeforeEach
    void setUp() {
        memory = new UserMemoryService(TestDb.create(), 3);
    }

    @Test
    void addThenListInOrder() {
        MemoryItem a = memory.add("u1", "  My name is Arjun ");
        memory.add("u1", "I work on project Apollo");
        assertEquals("My name is Arjun", a.fact());
        assertTrue(a.id() > 0);
        List<MemoryItem> all = memory.list("u1");
        assertEquals(2, all.size());
        assertEquals("My name is Arjun", all.get(0).fact());
    }

    @Test
    void usersAreIsolated() {
        memory.add("u1", "likes short answers");
        assertTrue(memory.list("u2").isEmpty());
        assertEquals("(nothing remembered yet)", memory.forPrompt("u2"));
    }

    @Test
    void sameFactIsNotStoredTwice() {
        MemoryItem first = memory.add("u1", "Prefers metric units");
        MemoryItem again = memory.add("u1", "prefers METRIC units");
        assertEquals(first.id(), again.id());
        assertEquals(1, memory.list("u1").size());
    }

    @Test
    void rejectsBlankTooLongAndFull() {
        assertThrows(IllegalArgumentException.class, () -> memory.add("u1", "  "));
        assertThrows(IllegalArgumentException.class, () -> memory.add("u1", null));
        assertThrows(IllegalArgumentException.class, () -> memory.add("u1", "x".repeat(201)));
        assertDoesNotThrow(() -> memory.add("u1", "x".repeat(200)));
        memory.add("u1", "two");
        memory.add("u1", "three");
        IllegalArgumentException full = assertThrows(IllegalArgumentException.class, () -> memory.add("u1", "four"));
        assertTrue(full.getMessage().contains("full"));
        assertDoesNotThrow(() -> memory.add("u2", "other user has their own quota"));
    }

    @Test
    void deleteOnlyOwnFacts() {
        MemoryItem mine = memory.add("u1", "mine");
        assertFalse(memory.delete("u2", mine.id()), "another user must not delete it");
        assertEquals(1, memory.list("u1").size());
        assertTrue(memory.delete("u1", mine.id()));
        assertFalse(memory.delete("u1", mine.id()));
    }

    @Test
    void clearRemovesOnlyThatUsersFacts() {
        memory.add("u1", "a");
        memory.add("u1", "b");
        memory.add("u2", "c");
        assertEquals(2, memory.clear("u1"));
        assertEquals(1, memory.list("u2").size());
    }

    @Test
    void forPromptListsIdsSoTheModelCanForget() {
        MemoryItem m = memory.add("u1", "likes short answers");
        assertEquals("- [id " + m.id() + "] likes short answers", memory.forPrompt("u1"));
    }
}
