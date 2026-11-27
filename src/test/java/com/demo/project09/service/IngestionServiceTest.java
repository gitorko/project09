package com.demo.project09.service;

import com.demo.project09.dto.DocumentInfo;
import com.demo.project09.support.TestDb;
import com.demo.project09.support.TestPdf;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;

import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.concurrent.atomic.AtomicReference;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class IngestionServiceTest {

    JdbcTemplate jdbc;
    VectorStore vectorStore;
    SectionService sections;
    IngestionService service;

    @BeforeEach
    void setUp() {
        jdbc = TestDb.create();
        vectorStore = mock(VectorStore.class);
        sections = new SectionService(jdbc);
        service = new IngestionService(vectorStore, jdbc, sections);
        sections.create("hr", null);
        sections.create("legal", null);
    }

    @AfterEach
    void tearDown() {
        service.shutdown();
    }

    private static MockMultipartFile pdf(String filename, byte[] bytes) {
        return new MockMultipartFile("files", filename, "application/pdf", bytes);
    }

    private DocumentInfo awaitTerminal(String id) {
        await().atMost(Duration.ofSeconds(60)).until(() -> {
            String st = service.get(id).orElseThrow().status();
            return st.equals("DONE") || st.equals("FAILED");
        });
        return service.get(id).orElseThrow();
    }

    // ---------- upload: request-thread behaviour ----------

    @Test
    void rejectsNonPdfFilenameBeforeQueueing() {
        assertThrows(IllegalArgumentException.class,
                () -> service.submitUpload("hr", pdf("notes.txt", new byte[]{1})));
        assertEquals(0, service.listBySection("hr").size());
    }

    @Test
    void rejectsUnknownSection() {
        assertThrows(NoSuchElementException.class,
                () -> service.submitUpload("nope", pdf("a.pdf", TestPdf.withText("hello"))));
    }

    @Test
    void uploadReturnsImmediatelyAsQueuedOrLater() throws Exception {
        DocumentInfo d = service.submitUpload("hr", pdf("a.pdf", TestPdf.withText("hello world")));
        assertNotNull(d.id());
        assertEquals("hr", d.section());
        assertEquals("a.pdf", d.name());
        assertNotEquals("FAILED", d.status());
    }

    // ---------- upload: background pipeline ----------

    @Test
    void fullPipelineRunsOnBackgroundThreadAndStoresPdfInDb() throws Exception {
        AtomicReference<String> thread = new AtomicReference<>();
        doAnswer(inv -> {
            thread.set(Thread.currentThread().getName());
            return null;
        }).when(vectorStore).add(any());
        byte[] bytes = TestPdf.withText("Vacation policy: employees get 25 days per year.");

        DocumentInfo queued = service.submitUpload("hr", pdf("policy.pdf", bytes));
        DocumentInfo done = awaitTerminal(queued.id());

        assertEquals("DONE", done.status(), done.message());
        assertEquals(1, done.pages());
        assertTrue(done.chunksStored() > 0);
        assertEquals(done.chunksTotal(), done.chunksStored());
        assertEquals("pdf-ingest", thread.get());
        assertNotEquals(Thread.currentThread().getName(), thread.get());
        assertArrayEquals(bytes, service.content(queued.id()).orElseThrow());
        assertEquals(bytes.length, done.sizeBytes());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<Document>> added = ArgumentCaptor.forClass(List.class);
        verify(vectorStore, atLeastOnce()).add(added.capture());
        Document chunk = added.getValue().get(0);
        assertEquals("hr", chunk.getMetadata().get("section"));
        assertEquals(queued.id(), chunk.getMetadata().get("doc_id"));
        assertEquals("policy.pdf", chunk.getMetadata().get("doc_name"));
        assertNotNull(chunk.getMetadata().get("page_number"));
        assertTrue(chunk.getText().contains("Vacation"));
    }

    @Test
    void invalidPdfBytesFailInBackgroundAndCleanUpVectors() throws Exception {
        DocumentInfo d = service.submitUpload("hr", pdf("fake.pdf", "this is not a pdf".getBytes()));
        DocumentInfo done = awaitTerminal(d.id());
        assertEquals("FAILED", done.status());
        assertTrue(done.message().contains("Not a valid PDF"));
        assertTrue(service.content(d.id()).isEmpty());
        verify(vectorStore, never()).add(any());
    }

    @Test
    void duplicateInSameSectionFailsButSameFileInOtherSectionWorks() throws Exception {
        byte[] bytes = TestPdf.withText("same content");
        DocumentInfo first = awaitTerminal(service.submitUpload("hr", pdf("a.pdf", bytes)).id());
        DocumentInfo dup = awaitTerminal(service.submitUpload("hr", pdf("b.pdf", bytes)).id());
        DocumentInfo other = awaitTerminal(service.submitUpload("legal", pdf("a.pdf", bytes)).id());

        assertEquals("DONE", first.status(), first.message());
        assertEquals("FAILED", dup.status());
        assertTrue(dup.message().contains("Duplicate of document " + first.id()));
        assertEquals("DONE", other.status(), other.message());
    }

    @Test
    void emptyTextPdfIsDoneWithAWarning() throws Exception {
        DocumentInfo d = awaitTerminal(service.submitUpload("hr", pdf("blank.pdf", TestPdf.withText(" "))).id());
        assertEquals("DONE", d.status(), d.message());
        assertEquals(0, d.chunksTotal());
        assertNotNull(d.message());
    }

    // ---------- URL ----------

    @Test
    void rejectsNonHttpUrls() {
        assertThrows(IllegalArgumentException.class, () -> service.submitUrl("hr", "file:///etc/passwd"));
        assertThrows(IllegalArgumentException.class, () -> service.submitUrl("hr", "ftp://host/a.pdf"));
        assertThrows(NoSuchElementException.class, () -> service.submitUrl("nope", "https://x/a.pdf"));
    }

    @Test
    void downloadsFromUrlInBackground() throws Exception {
        byte[] bytes = TestPdf.withText("downloaded document text");
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/files/doc.pdf", ex -> {
            ex.sendResponseHeaders(200, bytes.length);
            ex.getResponseBody().write(bytes);
            ex.close();
        });
        server.start();
        try {
            String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/files/doc.pdf";
            DocumentInfo d = service.submitUrl("hr", url);
            assertEquals("doc.pdf", d.name());
            DocumentInfo done = awaitTerminal(d.id());
            assertEquals("DONE", done.status(), done.message());
            assertArrayEquals(bytes, service.content(d.id()).orElseThrow());
        } finally {
            server.stop(0);
        }
    }

    @Test
    void unreachableUrlEndsFailed() throws Exception {
        DocumentInfo d = service.submitUrl("hr", "http://127.0.0.1:1/none.pdf");
        assertEquals("FAILED", awaitTerminal(d.id()).status());
    }

    // ---------- queries / deletes ----------

    @Test
    void listAndGet() throws Exception {
        DocumentInfo d = awaitTerminal(service.submitUpload("hr", pdf("a.pdf", TestPdf.withText("x y z"))).id());
        assertEquals(1, service.listBySection("hr").size());
        assertEquals(0, service.listBySection("legal").size());
        assertEquals(1, service.readyCount("hr"));
        assertEquals(0, service.readyCount("legal"));
        assertTrue(service.get(d.id()).isPresent());
        assertTrue(service.get("missing").isEmpty());
        assertTrue(service.content("missing").isEmpty());
        assertThrows(NoSuchElementException.class, () -> service.listBySection("nope"));
    }

    @Test
    void deleteRemovesRowContentAndVectors() throws Exception {
        DocumentInfo d = awaitTerminal(service.submitUpload("hr", pdf("a.pdf", TestPdf.withText("some text"))).id());
        assertTrue(service.delete(d.id()));
        assertTrue(service.get(d.id()).isEmpty());
        assertTrue(service.content(d.id()).isEmpty());
        verify(vectorStore).delete(any(org.springframework.ai.vectorstore.filter.Filter.Expression.class));
        assertFalse(service.delete(d.id()));
    }

    @Test
    void cannotDeleteWhileProcessing() {
        jdbc.update("INSERT INTO rag_document(id,section,name,status) VALUES ('p1','hr','a.pdf','EMBEDDING')");
        assertThrows(IllegalStateException.class, () -> service.delete("p1"));
    }

    @Test
    void deleteSectionRequiresForceWhenNotEmpty() throws Exception {
        awaitTerminal(service.submitUpload("hr", pdf("a.pdf", TestPdf.withText("some text"))).id());
        assertThrows(IllegalStateException.class, () -> service.deleteSection("hr", false));
        assertEquals(1, service.listBySection("hr").size());

        service.deleteSection("hr", true);
        assertThrows(NoSuchElementException.class, () -> sections.get("hr"));
    }

    @Test
    void emptySectionDeletesWithoutForce() {
        service.deleteSection("legal", false);
        assertThrows(NoSuchElementException.class, () -> sections.get("legal"));
    }

    @Test
    void interruptedJobsAreMarkedFailedOnStartup() {
        jdbc.update("INSERT INTO rag_document(id,section,name,status) VALUES ('q1','hr','a.pdf','QUEUED')");
        jdbc.update("INSERT INTO rag_document(id,section,name,status) VALUES ('d1','hr','b.pdf','DONE')");
        service.failInterruptedJobs();
        assertEquals("FAILED", service.get("q1").orElseThrow().status());
        assertEquals("DONE", service.get("d1").orElseThrow().status());
    }
}
