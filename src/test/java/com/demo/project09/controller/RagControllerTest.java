package com.demo.project09.controller;

import com.demo.project09.config.RagProperties;
import com.demo.project09.dto.AskResponse;
import com.demo.project09.dto.DocumentInfo;
import com.demo.project09.dto.SectionInfo;
import com.demo.project09.dto.Source;
import com.demo.project09.service.IngestionService;
import com.demo.project09.service.QuestionService;
import com.demo.project09.service.SectionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class RagControllerTest {

    QuestionService questions = mock(QuestionService.class);
    IngestionService ingestion = mock(IngestionService.class);
    SectionService sections = mock(SectionService.class);
    MockMvc mvc;

    static final SectionInfo HR = new SectionInfo("hr", "d", 1, 1, "2026-01-01T00:00:00Z");
    static final DocumentInfo DOC = new DocumentInfo("d1", "hr", "a.pdf", 10, "QUEUED", 0, 0, 0, null, "t");

    @BeforeEach
    void setUp() {
        RagController controller = new RagController(questions, ingestion, sections, new RagProperties(5, 0.4, 100));
        mvc = MockMvcBuilders.standaloneSetup(controller).setControllerAdvice(new ApiExceptionHandler()).build();
    }

    // ---------- sections ----------

    @Test
    void createSectionReturns201() throws Exception {
        when(sections.create("hr", "d")).thenReturn(HR);
        mvc.perform(post("/api/sections").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"hr\",\"description\":\"d\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("hr"));
    }

    @Test
    void createSectionBlankNameIs400() throws Exception {
        mvc.perform(post("/api/sections").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\" \"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void createSectionInvalidNameIs400() throws Exception {
        when(sections.create(eq("bad name"), any())).thenThrow(new IllegalArgumentException("Invalid section name"));
        mvc.perform(post("/api/sections").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"bad name\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Invalid section name"));
    }

    @Test
    void createDuplicateSectionIs409() throws Exception {
        when(sections.create(eq("hr"), any())).thenThrow(new DuplicateKeyException("dup"));
        mvc.perform(post("/api/sections").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"hr\"}"))
                .andExpect(status().isConflict());
    }

    @Test
    void listAndGetSections() throws Exception {
        when(sections.list()).thenReturn(List.of(HR));
        when(sections.get("hr")).thenReturn(HR);
        when(sections.get("nope")).thenThrow(new NoSuchElementException("Section not found: nope"));
        mvc.perform(get("/api/sections")).andExpect(status().isOk()).andExpect(jsonPath("$[0].name").value("hr"));
        mvc.perform(get("/api/sections/hr")).andExpect(status().isOk());
        mvc.perform(get("/api/sections/nope")).andExpect(status().isNotFound());
    }

    @Test
    void deleteSectionPassesForceFlagAndMapsConflict() throws Exception {
        mvc.perform(delete("/api/sections/hr")).andExpect(status().isNoContent());
        verify(ingestion).deleteSection("hr", false);
        mvc.perform(delete("/api/sections/hr").param("force", "true")).andExpect(status().isNoContent());
        verify(ingestion).deleteSection("hr", true);

        doThrow(new IllegalStateException("Section has 1 document(s)")).when(ingestion).deleteSection("full", false);
        mvc.perform(delete("/api/sections/full")).andExpect(status().isConflict());
    }

    // ---------- documents ----------

    @Test
    void uploadSeveralPdfsReturns202AndQueuesEach() throws Exception {
        when(ingestion.submitUpload(eq("hr"), any())).thenReturn(DOC);
        mvc.perform(multipart("/api/sections/hr/documents")
                        .file(new MockMultipartFile("files", "a.pdf", "application/pdf", new byte[]{1}))
                        .file(new MockMultipartFile("files", "b.pdf", "application/pdf", new byte[]{2})))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].status").value("QUEUED"));
        verify(ingestion, times(2)).submitUpload(eq("hr"), any());
    }

    @Test
    void uploadToUnknownSectionIs404AndBadFileIs400() throws Exception {
        when(ingestion.submitUpload(eq("nope"), any())).thenThrow(new NoSuchElementException("Section not found"));
        when(ingestion.submitUpload(eq("hr"), any())).thenThrow(new IllegalArgumentException("Only .pdf files"));
        MockMultipartFile f = new MockMultipartFile("files", "a.txt", "text/plain", new byte[]{1});
        mvc.perform(multipart("/api/sections/nope/documents").file(f)).andExpect(status().isNotFound());
        mvc.perform(multipart("/api/sections/hr/documents").file(f)).andExpect(status().isBadRequest());
    }

    @Test
    void uploadWithoutFilesIs400() throws Exception {
        mvc.perform(multipart("/api/sections/hr/documents")).andExpect(status().isBadRequest());
    }

    @Test
    void addFromUrlReturns202() throws Exception {
        when(ingestion.submitUrl("hr", "https://x/a.pdf")).thenReturn(DOC);
        mvc.perform(post("/api/sections/hr/documents/url").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"url\":\"https://x/a.pdf\"}"))
                .andExpect(status().isAccepted());
        mvc.perform(post("/api/sections/hr/documents/url").contentType(MediaType.APPLICATION_JSON)
                .content("{\"url\":\"\"}")).andExpect(status().isBadRequest());
    }

    @Test
    void listGetAndDownloadDocuments() throws Exception {
        when(ingestion.listBySection("hr")).thenReturn(List.of(DOC));
        when(ingestion.get("d1")).thenReturn(Optional.of(DOC));
        when(ingestion.get("missing")).thenReturn(Optional.empty());
        when(ingestion.content("d1")).thenReturn(Optional.of(new byte[]{'%', 'P', 'D', 'F'}));

        mvc.perform(get("/api/sections/hr/documents")).andExpect(jsonPath("$[0].id").value("d1"));
        mvc.perform(get("/api/documents/d1")).andExpect(status().isOk());
        mvc.perform(get("/api/documents/missing")).andExpect(status().isNotFound());
        mvc.perform(get("/api/documents/d1/file"))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_PDF))
                .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.containsString("a.pdf")))
                .andExpect(content().bytes(new byte[]{'%', 'P', 'D', 'F'}));
    }

    @Test
    void downloadBeforeContentStoredIs404() throws Exception {
        when(ingestion.get("d1")).thenReturn(Optional.of(DOC));
        when(ingestion.content("d1")).thenReturn(Optional.empty());
        mvc.perform(get("/api/documents/d1/file")).andExpect(status().isNotFound());
    }

    @Test
    void deleteDocumentStatuses() throws Exception {
        when(ingestion.delete("d1")).thenReturn(true);
        when(ingestion.delete("missing")).thenReturn(false);
        when(ingestion.delete("busy")).thenThrow(new IllegalStateException("still being processed"));
        mvc.perform(delete("/api/documents/d1")).andExpect(status().isNoContent());
        mvc.perform(delete("/api/documents/missing")).andExpect(status().isNotFound());
        mvc.perform(delete("/api/documents/busy")).andExpect(status().isConflict());
    }

    // ---------- ask ----------

    @Test
    void askAnswersFromTheNormalizedSection() throws Exception {
        when(sections.get("HR")).thenReturn(HR);
        when(ingestion.readyCount("hr")).thenReturn(1);
        when(questions.ask(eq("hr"), eq("How many days?"), isNull()))
                .thenReturn(new AskResponse("25", true, List.of(new Source("d1", "a.pdf", 3, 0.8, "snip"))));

        mvc.perform(post("/api/ask").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"section\":\"HR\",\"question\":\"How many days?\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.answer").value("25"))
                .andExpect(jsonPath("$.answered").value(true))
                .andExpect(jsonPath("$.sources[0].page").value(3));
    }

    @Test
    void askPassesDocumentIds() throws Exception {
        when(sections.get("hr")).thenReturn(HR);
        when(ingestion.readyCount("hr")).thenReturn(1);
        when(questions.ask(any(), any(), any())).thenReturn(new AskResponse("x", true, List.of()));

        mvc.perform(post("/api/ask").contentType(MediaType.APPLICATION_JSON)
                .content("{\"section\":\"hr\",\"question\":\"q\",\"documentIds\":[\"d1\",\"d2\"]}"));

        verify(questions).ask("hr", "q", List.of("d1", "d2"));
    }

    @Test
    void askRequiresSectionAndQuestion() throws Exception {
        mvc.perform(post("/api/ask").contentType(MediaType.APPLICATION_JSON).content("{\"question\":\"q\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/ask").contentType(MediaType.APPLICATION_JSON).content("{\"section\":\"hr\"}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(questions);
    }

    @Test
    void askRejectsTooLongQuestion() throws Exception {
        mvc.perform(post("/api/ask").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"section\":\"hr\",\"question\":\"" + "q".repeat(101) + "\"}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(questions);
    }

    @Test
    void askUnknownSectionIs404() throws Exception {
        when(sections.get("nope")).thenThrow(new NoSuchElementException("Section not found: nope"));
        mvc.perform(post("/api/ask").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"section\":\"nope\",\"question\":\"q\"}"))
                .andExpect(status().isNotFound());
        verifyNoInteractions(questions);
    }

    @Test
    void askSectionWithoutReadyDocumentsIs409() throws Exception {
        when(sections.get("hr")).thenReturn(HR);
        when(ingestion.readyCount("hr")).thenReturn(0);
        mvc.perform(post("/api/ask").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"section\":\"hr\",\"question\":\"q\"}"))
                .andExpect(status().isConflict());
        verifyNoInteractions(questions);
    }

    // ---------- search ----------

    @Test
    void searchRequiresSectionAndClampsTopK() throws Exception {
        when(sections.get("hr")).thenReturn(HR);
        when(questions.retrieve(any(), any(), anyInt(), anyDouble(), any())).thenReturn(List.of());
        when(questions.toSources(any())).thenReturn(List.of());

        mvc.perform(get("/api/search").param("q", "x")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/search").param("section", "hr").param("q", "x").param("topK", "999"))
                .andExpect(status().isOk());

        ArgumentCaptor<Integer> topK = ArgumentCaptor.forClass(Integer.class);
        verify(questions).retrieve(eq("hr"), eq("x"), topK.capture(), eq(0.0), any());
        org.junit.jupiter.api.Assertions.assertEquals(20, topK.getValue());
    }

    @Test
    void searchRejectsBlankQuery() throws Exception {
        mvc.perform(get("/api/search").param("section", "hr").param("q", " ")).andExpect(status().isBadRequest());
    }
}
