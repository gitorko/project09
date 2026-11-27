package com.demo.project09.service;

import com.demo.project09.dto.SectionInfo;
import com.demo.project09.support.TestDb;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.NoSuchElementException;

import static org.junit.jupiter.api.Assertions.*;

class SectionServiceTest {

    JdbcTemplate jdbc;
    SectionService sections;

    @BeforeEach
    void setUp() {
        jdbc = TestDb.create();
        sections = new SectionService(jdbc);
    }

    @Test
    void normalizeLowercasesAndTrims() {
        assertEquals("hr-policies", SectionService.normalize("  HR-Policies "));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "  ", "-bad", "has space", "semi;colon", "ünï", "a/b", "x123456789012345678901234567890123456789012345678901"})
    void normalizeRejectsInvalidNames(String name) {
        assertThrows(IllegalArgumentException.class, () -> SectionService.normalize(name));
    }

    @Test
    void normalizeRejectsNull() {
        assertThrows(IllegalArgumentException.class, () -> SectionService.normalize(null));
    }

    @Test
    void createThenGetAndList() {
        SectionInfo s = sections.create("HR", "people docs");
        assertEquals("hr", s.name());
        assertEquals("people docs", s.description());
        assertEquals(0, s.documentCount());
        sections.create("legal", null);
        assertEquals(2, sections.list().size());
        assertEquals("hr", sections.list().get(0).name()); // ordered by name? 'hr' < 'legal'
    }

    @Test
    void duplicateNameIsRejected() {
        sections.create("hr", null);
        assertThrows(DuplicateKeyException.class, () -> sections.create("HR", null));
    }

    @Test
    void getUnknownSectionThrowsNotFound() {
        assertThrows(NoSuchElementException.class, () -> sections.get("nope"));
    }

    @Test
    void countsDocumentsAndReadyDocuments() {
        sections.create("hr", null);
        jdbc.update("INSERT INTO rag_document(id,section,name,status) VALUES ('1','hr','a.pdf','DONE')");
        jdbc.update("INSERT INTO rag_document(id,section,name,status) VALUES ('2','hr','b.pdf','EMBEDDING')");
        SectionInfo s = sections.get("hr");
        assertEquals(2, s.documentCount());
        assertEquals(1, s.readyDocumentCount());
    }
}
