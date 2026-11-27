package com.demo.project09.service;

import com.demo.project09.dto.DocumentInfo;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.reader.pdf.PagePdfDocumentReader;
import org.springframework.ai.reader.pdf.config.PdfDocumentReaderConfig;
import org.springframework.ai.transformer.splitter.TokenTextSplitter;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Stores PDFs (bytes in Postgres) grouped by section and indexes them into the vector store.
 * All reading of PDF content happens on a single background thread ("pdf-ingest"), one document at a time;
 * REST requests only enqueue work.
 */
@Service
public class IngestionService {

    private static final Logger log = LoggerFactory.getLogger(IngestionService.class);
    private static final int BATCH = 100;
    private static final String COLS =
            "id, section, name, size_bytes, status, pages, chunks_total, chunks_stored, message, created_at";

    private final VectorStore vectorStore;
    private final JdbcTemplate jdbc;
    private final SectionService sections;
    private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "pdf-ingest");
        t.setDaemon(true);
        return t;
    });

    public IngestionService(VectorStore vectorStore, JdbcTemplate jdbc, SectionService sections) {
        this.vectorStore = vectorStore;
        this.jdbc = jdbc;
        this.sections = sections;
    }

    /** Jobs interrupted by a restart can never finish. */
    @PostConstruct
    void failInterruptedJobs() {
        jdbc.update("UPDATE rag_document SET status='FAILED', message='Interrupted by restart' "
                + "WHERE status NOT IN ('DONE','FAILED')");
    }

    @PreDestroy
    void shutdown() {
        executor.shutdownNow();
    }

    // ---------- queries ----------

    public List<DocumentInfo> listBySection(String section) {
        String s = sections.get(section).name();
        return jdbc.query("SELECT " + COLS + " FROM rag_document WHERE section=? ORDER BY created_at DESC",
                (rs, i) -> map(rs), s);
    }

    public Optional<DocumentInfo> get(String id) {
        return jdbc.query("SELECT " + COLS + " FROM rag_document WHERE id=?", (rs, i) -> map(rs), id)
                .stream().findFirst();
    }

    public int readyCount(String section) {
        Integer n = jdbc.queryForObject(
                "SELECT count(*) FROM rag_document WHERE section=? AND status='DONE'", Integer.class, section);
        return n == null ? 0 : n;
    }

    public Optional<byte[]> content(String id) {
        return jdbc.query("SELECT content FROM rag_document_content WHERE document_id=?",
                (rs, i) -> rs.getBytes(1), id).stream().findFirst();
    }

    private static DocumentInfo map(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new DocumentInfo(rs.getString("id"), rs.getString("section"), rs.getString("name"),
                rs.getLong("size_bytes"), rs.getString("status"), rs.getInt("pages"),
                rs.getInt("chunks_total"), rs.getInt("chunks_stored"), rs.getString("message"),
                rs.getTimestamp("created_at").toInstant().toString());
    }

    // ---------- commands ----------

    /**
     * Accept an uploaded PDF. The request thread only copies the upload to a staging file and registers the
     * document as QUEUED; reading, validating, hashing, storing in the DB and indexing run on the background thread.
     */
    public DocumentInfo submitUpload(String sectionName, MultipartFile file) throws IOException {
        String section = sections.get(sectionName).name();
        String name = file.getOriginalFilename();
        if (name == null || !name.toLowerCase().endsWith(".pdf")) {
            throw new IllegalArgumentException("Only .pdf files are supported: " + name);
        }
        // The servlet's temp copy is deleted when the request ends, so stage it for the background job.
        Path staged = Files.createTempFile("rag-upload-", ".pdf");
        String id = UUID.randomUUID().toString();
        try {
            file.transferTo(staged);
            jdbc.update("INSERT INTO rag_document(id,section,name,size_bytes,status) VALUES (?,?,?,?,'QUEUED')",
                    id, section, name, file.getSize());
        } catch (IOException | RuntimeException e) {
            Files.deleteIfExists(staged);
            throw e;
        }
        executor.submit(() -> process(id, section, name, staged, null));
        return get(id).orElseThrow();
    }

    /** Queue a PDF to be downloaded from an http(s) URL (trusted/local use). Download also runs in the background. */
    public DocumentInfo submitUrl(String sectionName, String url) {
        String section = sections.get(sectionName).name();
        URI uri = URI.create(url);
        if (uri.getScheme() == null || !(uri.getScheme().equals("http") || uri.getScheme().equals("https"))) {
            throw new IllegalArgumentException("Only http(s) URLs are supported");
        }
        String path = uri.getPath() == null ? "" : uri.getPath();
        String name = path.substring(path.lastIndexOf('/') + 1);
        if (name.isBlank()) {
            name = uri.getHost() + ".pdf";
        }
        String id = UUID.randomUUID().toString();
        jdbc.update("INSERT INTO rag_document(id,section,name,status) VALUES (?,?,?,'QUEUED')", id, section, name);
        String finalName = name;
        executor.submit(() -> process(id, section, finalName, null, url));
        return get(id).orElseThrow();
    }

    /** @return false if the document does not exist; throws IllegalStateException if still processing */
    public boolean delete(String id) {
        Optional<DocumentInfo> doc = get(id);
        if (doc.isEmpty()) {
            return false;
        }
        String st = doc.get().status();
        if (!st.equals("DONE") && !st.equals("FAILED")) {
            throw new IllegalStateException("Document is still being processed (" + st + ")");
        }
        deleteVectors(id);
        jdbc.update("DELETE FROM rag_document WHERE id=?", id); // content row cascades
        return true;
    }

    /** Delete a section. A non-empty section requires force=true and deletes all its documents. */
    public void deleteSection(String sectionName, boolean force) {
        String section = sections.get(sectionName).name();
        List<DocumentInfo> docs = listBySection(section);
        if (!docs.isEmpty() && !force) {
            throw new IllegalStateException("Section has " + docs.size() + " document(s). Use force=true to delete them too.");
        }
        for (DocumentInfo d : docs) {
            delete(d.id()); // throws if one is still processing
        }
        jdbc.update("DELETE FROM rag_section WHERE name=?", section);
    }

    // ---------- processing ----------

    /** Runs on the background thread. Exactly one of {@code staged} / {@code url} is set. */
    private void process(String id, String section, String name, Path staged, String url) {
        Path pdf = staged;
        try {
            if (url != null) {
                setStatus(id, "DOWNLOADING", null);
                pdf = Files.createTempFile("rag-url-", ".pdf");
                try (InputStream in = URI.create(url).toURL().openStream()) {
                    Files.copy(in, pdf, StandardCopyOption.REPLACE_EXISTING);
                }
            }

            // Validate, fingerprint and store the original bytes in the database.
            setStatus(id, "READING", null);
            String sha;
            try (InputStream in = Files.newInputStream(pdf)) {
                sha = checkPdfAndHash(in);
            }
            Optional<DocumentInfo> dup = bySha(section, sha);
            if (dup.isPresent()) {
                setStatus(id, "FAILED", "Duplicate of document " + dup.get().id() + " in this section");
                return;
            }
            long size = Files.size(pdf);
            jdbc.update("UPDATE rag_document SET sha256=?, size_bytes=? WHERE id=?", sha, size, id);
            try (InputStream in = Files.newInputStream(pdf)) {
                storeContent(id, in, size);
            }

            setStatus(id, "PARSING", null);
            List<Document> pages = new PagePdfDocumentReader(new FileSystemResource(pdf),
                    PdfDocumentReaderConfig.builder().withPagesPerDocument(1).build()).get().stream()
                    .map(d -> d.mutate()
                            .metadata("doc_id", id)
                            .metadata("doc_name", name)
                            .metadata("section", section)
                            .build())
                    .toList();

            // Keep chunks small: better retrieval precision and fits the embedding model input limit.
            List<Document> chunks = TokenTextSplitter.builder()
                    .withChunkSize(300)
                    .withMinChunkSizeChars(150)
                    .withMinChunkLengthToEmbed(5)
                    .withMaxNumChunks(20000)
                    .withKeepSeparator(true)
                    .build()
                    .apply(pages);
            int total = chunks.size();
            jdbc.update("UPDATE rag_document SET status='EMBEDDING', pages=?, chunks_total=? WHERE id=?",
                    pages.size(), total, id);
            log.info("[{}] {}: {} pages, {} chunks", section, name, pages.size(), total);

            int stored = 0;
            for (int i = 0; i < total; i += BATCH) {
                List<Document> batch = new ArrayList<>(chunks.subList(i, Math.min(i + BATCH, total)));
                vectorStore.add(batch);
                stored += batch.size();
                jdbc.update("UPDATE rag_document SET chunks_stored=? WHERE id=?", stored, id);
            }
            setStatus(id, "DONE", total == 0 ? "No extractable text (scanned PDF? OCR is not supported)" : null);
        } catch (Exception e) {
            log.error("Ingestion of {} failed", name, e);
            deleteVectors(id);
            setStatus(id, "FAILED", e.toString());
        } finally {
            deleteQuietly(pdf);
            deleteQuietly(staged);
        }
    }

    private static void deleteQuietly(Path p) {
        if (p == null) {
            return;
        }
        try {
            Files.deleteIfExists(p);
        } catch (IOException ignored) {
            // temp file; the OS cleans it up eventually
        }
    }

    private void deleteVectors(String docId) {
        vectorStore.delete(new FilterExpressionBuilder().eq("doc_id", docId).build());
    }

    private void setStatus(String id, String status, String message) {
        jdbc.update("UPDATE rag_document SET status=?, message=? WHERE id=?", status, message, id);
    }

    private void storeContent(String id, InputStream in, long size) {
        jdbc.update("INSERT INTO rag_document_content(document_id, content) VALUES (?, ?)", ps -> {
            ps.setString(1, id);
            ps.setBinaryStream(2, in, (int) size);
        });
    }

    private Optional<DocumentInfo> bySha(String section, String sha) {
        return jdbc.query("SELECT " + COLS + " FROM rag_document WHERE section=? AND sha256=?",
                (rs, i) -> map(rs), section, sha).stream().findFirst();
    }

    /** Verifies the "%PDF" header and returns the SHA-256 of the whole stream. */
    private static String checkPdfAndHash(InputStream raw) throws IOException {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            try (DigestInputStream in = new DigestInputStream(raw, md)) {
                byte[] magic = in.readNBytes(4);
                if (!new String(magic, StandardCharsets.ISO_8859_1).equals("%PDF")) {
                    throw new IllegalArgumentException("Not a valid PDF file");
                }
                in.transferTo(OutputStream.nullOutputStream());
            }
            return HexFormat.of().formatHex(md.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
