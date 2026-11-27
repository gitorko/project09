package com.demo.project09.controller;

import com.demo.project09.config.RagProperties;
import com.demo.project09.dto.AskRequest;
import com.demo.project09.dto.AskResponse;
import com.demo.project09.dto.CreateSectionRequest;
import com.demo.project09.dto.DocumentInfo;
import com.demo.project09.dto.SectionInfo;
import com.demo.project09.dto.Source;
import com.demo.project09.dto.UrlRequest;
import com.demo.project09.service.IngestionService;
import com.demo.project09.service.QuestionService;
import com.demo.project09.service.SectionService;
import jakarta.validation.Valid;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

@RestController
@RequestMapping("/api")
public class RagController {

    private final QuestionService questions;
    private final IngestionService ingestion;
    private final SectionService sections;
    private final RagProperties props;

    public RagController(QuestionService questions, IngestionService ingestion, SectionService sections,
                         RagProperties props) {
        this.questions = questions;
        this.ingestion = ingestion;
        this.sections = sections;
        this.props = props;
    }

    // ---------- sections ----------

    @PostMapping("/sections")
    public ResponseEntity<SectionInfo> createSection(@Valid @RequestBody CreateSectionRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(sections.create(request.name(), request.description()));
    }

    @GetMapping("/sections")
    public List<SectionInfo> listSections() {
        return sections.list();
    }

    @GetMapping("/sections/{section}")
    public SectionInfo getSection(@PathVariable String section) {
        return sections.get(section);
    }

    /** A non-empty section needs force=true; this deletes all of its documents. */
    @DeleteMapping("/sections/{section}")
    public ResponseEntity<Void> deleteSection(@PathVariable String section,
                                              @RequestParam(defaultValue = "false") boolean force) {
        ingestion.deleteSection(section, force);
        return ResponseEntity.noContent().build();
    }

    // ---------- documents (always inside a section) ----------

    /** Upload one or more PDFs (multipart field "files") into a section. Indexing is asynchronous. */
    @PostMapping("/sections/{section}/documents")
    public ResponseEntity<List<DocumentInfo>> upload(@PathVariable String section,
                                                     @RequestParam("files") List<MultipartFile> files)
            throws IOException {
        List<DocumentInfo> result = new ArrayList<>();
        for (MultipartFile f : files) {
            result.add(ingestion.submitUpload(section, f));
        }
        return ResponseEntity.accepted().body(result);
    }

    /** Download a PDF from an http(s) URL into a section. */
    @PostMapping("/sections/{section}/documents/url")
    public ResponseEntity<DocumentInfo> fromUrl(@PathVariable String section,
                                                @Valid @RequestBody UrlRequest request) {
        return ResponseEntity.accepted().body(ingestion.submitUrl(section, request.url()));
    }

    @GetMapping("/sections/{section}/documents")
    public List<DocumentInfo> listDocuments(@PathVariable String section) {
        return ingestion.listBySection(section);
    }

    @GetMapping("/documents/{id}")
    public DocumentInfo getDocument(@PathVariable String id) {
        return ingestion.get(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    /** Download the original PDF as stored in the database. */
    @GetMapping("/documents/{id}/file")
    public ResponseEntity<byte[]> downloadDocument(@PathVariable String id) {
        DocumentInfo doc = getDocument(id);
        byte[] bytes = ingestion.content(id).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "PDF content not stored (yet)"));
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(doc.name()).build().toString())
                .body(bytes);
    }

    @DeleteMapping("/documents/{id}")
    public ResponseEntity<Void> deleteDocument(@PathVariable String id) {
        return ingestion.delete(id) ? ResponseEntity.noContent().build() : ResponseEntity.notFound().build();
    }

    // ---------- questions ----------

    @PostMapping("/ask")
    public AskResponse ask(@Valid @RequestBody AskRequest request) {
        checkLength(request.question());
        String section = sections.get(request.section()).name(); // 404 if unknown
        if (ingestion.readyCount(section) == 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Section '" + section + "' has no document in status DONE yet.");
        }
        return questions.ask(section, request.question(), request.documentIds());
    }

    /** Retrieval only (no LLM), within one section. Useful for tuning rag.similarity-threshold. */
    @GetMapping("/search")
    public List<Source> search(@RequestParam String section,
                               @RequestParam String q,
                               @RequestParam(defaultValue = "5") int topK,
                               @RequestParam(defaultValue = "0.0") double threshold,
                               @RequestParam(required = false) List<String> documentId) {
        checkLength(q);
        String s = sections.get(section).name();
        return questions.toSources(
                questions.retrieve(s, q, Math.min(Math.max(topK, 1), 20), threshold, documentId));
    }

    private void checkLength(String text) {
        if (text.isBlank() || text.length() > props.maxQuestionLength()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "question must be 1-" + props.maxQuestionLength() + " characters");
        }
    }
}
