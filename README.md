# project09 – Spring AI with Ollama

One Spring Boot app, two independent AI features, both powered by your local **Ollama** (no API key):

| Feature | Endpoints | What it does |
|---|---|---|
| **Todo assistant & chat** (original) | `GET /time`, `POST /talk`, `POST /agent` | `/agent` is a chatbot with memory that adds/gets/searches/deletes todo tasks in Postgres through tool calling. `/talk` is plain, unrestricted chat. |
| **PDF Q&A** (new) | `/api/sections/**`, `/api/documents/**`, `POST /api/ask`, `GET /api/search` | Upload any number of PDFs into sections (stored in the DB), then ask a section a question; answers come **only** from that section's PDFs. |

```text
PDFs ──► Postgres (bytes) ──► PDF reader ──► chunker ──► Ollama embeddings ──► pgvector (tagged with section)
(section, question) ──► embed ──► similarity search in that section ──► (gate 1: threshold) ──► Ollama chat (gate 2: prompt) ──► answer + sources
```

Stack: Spring Boot 4.2.0, Spring AI 2.1.0, Gradle 9.9.2, Ollama (`llama3.1` chat, `mxbai-embed-large` embeddings),
Postgres + pgvector, JPA + Liquibase, Bruno for API calls.

## Prerequisites

- JDK 21 (`java -version`)
- Rancher Desktop (or Docker) running
- [Ollama](https://ollama.com/) running (`ollama serve`; the desktop app does this for you)
- [Bruno](https://www.usebruno.com/)

## Step-by-step

### 1. Ollama models

```bash
ollama pull llama3.1
ollama pull mxbai-embed-large
```

The app also pulls them at startup if missing (`spring.ai.ollama.init.pull-model-strategy: when_missing`).
Memory is limited? Use a smaller chat model, e.g. `export OLLAMA_CHAT_MODEL=llama3.2:3b`
(it must support tool calling for `/agent`; answer quality for PDFs will be lower).

### 2. Postgres with pgvector

```bash
docker compose up -d      # or: nerdctl compose up -d
docker compose ps         # wait until "healthy"
```

This one database (`ragdb`, user `rag`) holds the todo table, the document registry and the vectors.
Liquibase creates the tables; Spring AI creates the `vector_store` table.

### 3. Run

```bash
./gradlew bootRun
```

Check: `curl localhost:8080/actuator/health`

### 4. Todo assistant & chat (original features)

Open the Bruno collection (`bruno/` → *Open Collection*, environment **Local**), folder **Todo and Chat**:
*Get Time, Talk, Todo Agent - Get All / Add New / Search / Get by Number / Delete Task*.
Request bodies are plain text, e.g. `please add a todo task to buy eggs from grocery store`.

Note: `/agent` keeps a single shared conversation (id `10`), as before. `/talk` answers anything – the
PDF restriction applies only to `/api/ask`.

### 5. PDF Q&A

All PDF work (validation, storing in the DB, parsing, embedding) runs on a background thread (`pdf-ingest`, one
document at a time); the REST call only enqueues and returns `202` immediately.

PDFs are grouped into **sections** (for example `hr-policies`, `product-manuals`). Every upload goes into one
section and every question names the section it is asked against; answers never mix sections.
The PDF files themselves are stored in Postgres (table `rag_document_content`).

Bruno folder **PDF Q&A** (set `section` in the **Local** environment), in order:

1. **Create Section** – e.g. `hr-policies` (lowercase letters, digits, `-`, `_`).
2. **Upload PDFs to Section** – edit the `@file(...)` paths (repeat `files` for several PDFs). Returns `202`.
   Or **Add PDF From URL to Section**.
3. **List Documents in Section** – wait until each document is `DONE`
   (QUEUED → (DOWNLOADING) → READING → PARSING → EMBEDDING → DONE). Large PDFs take minutes.
4. **Ask a Section** – edit the question. Expect `answered: true` with `sources` (document + page).
5. **Ask - Out Of Scope / Prompt Injection** – expect `answered: false` and a fixed refusal.

```bash
curl -s localhost:8080/api/sections -H 'Content-Type: application/json' -d '{"name":"hr-policies"}'
curl -s localhost:8080/api/sections/hr-policies/documents -F files=@policy.pdf -F files=@handbook.pdf
curl -s localhost:8080/api/ask -H 'Content-Type: application/json' \
  -d '{"section":"hr-policies","question":"How many vacation days do I get?"}'
```

## PDF API

| Method & path | Description |
|---|---|
| `POST /api/sections` `{"name","description"}` | Create a section (`201`; `409` if it exists; `400` if the name is invalid) |
| `GET /api/sections` · `GET /api/sections/{section}` | List / inspect sections with document counts |
| `DELETE /api/sections/{section}?force=false` | Delete a section. Non-empty needs `force=true` (deletes its documents, `409` otherwise) |
| `POST /api/sections/{section}/documents` | Multipart field `files` (one or more PDFs), queued; a background thread reads, stores (DB) and indexes them. A PDF identical to one already in the section ends as `FAILED` ("Duplicate of ...") |
| `POST /api/sections/{section}/documents/url` `{"url"}` | Download a PDF from an http(s) URL into the section (trusted/local use) |
| `GET /api/sections/{section}/documents` | Documents and indexing progress |
| `GET /api/documents/{id}` · `GET /api/documents/{id}/file` | Inspect a document / download the original PDF from the DB |
| `DELETE /api/documents/{id}` | Remove a document, its bytes and its vectors (`409` while processing) |
| `POST /api/ask` `{"section","question","documentIds"}` | Answer from that section only. `section` is required; `documentIds` optionally narrows it. `404` unknown section, `409` no document DONE, `400` blank/too long, `503` Ollama down |
| `GET /api/search?section=&q=&topK=&threshold=&documentId=` | Retrieval only (no LLM), for tuning |

```json
{ "answer": "...", "answered": true,
  "sources": [ { "documentId": "...", "document": "file.pdf", "page": 42, "score": 0.71, "snippet": "..." } ] }
```

## How PDF answers are restricted to the documents

1. **Retrieval gate** – only chunks of the requested section with cosine similarity ≥ `rag.similarity-threshold` are used. If none
   qualify, a fixed refusal is returned **without calling the LLM**.
2. **Prompt gate** – the model may use only the supplied context, must answer `OUT_OF_SCOPE` otherwise, and
   treats the question as untrusted (prompt-injection resistance). Temperature is `0`.
3. **Input limits** – blank questions rejected; length capped (`rag.max-question-length`, 500).

There is no free-form chat on `/api/ask`.

### Tuning the threshold

The default `0.55` is a starting point. Run **Search** with in-scope and out-of-scope queries, compare the
scores, then set `RAG_SIMILARITY_THRESHOLD` (or `rag.similarity-threshold`). Raise it if off-topic questions
leak through; lower it if valid questions are refused. It is a heuristic: a question sharing vocabulary with
your PDFs may pass gate 1 and then relies on gate 2 (a small model is a weaker gate than a large one).

## Configuration

| Env var | Default |
|---|---|
| `OLLAMA_BASE_URL` | `http://localhost:11434` |
| `OLLAMA_CHAT_MODEL` | `llama3.1` |
| `OLLAMA_EMBEDDING_MODEL` | `mxbai-embed-large` |
| `EMBEDDING_DIMENSIONS` | `1024` (must match the embedding model; `nomic-embed-text` = 768) |
| `RAG_SIMILARITY_THRESHOLD` | `0.55` |
| `DB_HOST` | `localhost` |

PDF bytes are stored in the database (`rag_document_content`, `BYTEA`), so back up Postgres to back up the PDFs. Upload size limit: 500 MB (`spring.servlet.multipart`).

## Tests

```bash
./gradlew test
```

## Troubleshooting

- **503 "Cannot reach Ollama"** – start Ollama, check `OLLAMA_BASE_URL`.
- **502 "model not found"** – `ollama pull <model>`.
- **`extension "vector" is not available`** – not using the `pgvector/pgvector` image.
- **Dimension mismatch** – you changed the embedding model; set `EMBEDDING_DIMENSIONS`, drop the
  `vector_store` table (and delete the documents), then re-upload.
- **Everything refused** – threshold too high, wrong section, or no document is `DONE`.
- **Scanned PDFs** – no text is extracted (no OCR); the document finishes `DONE` with a warning message.
- **Out of memory on big PDFs** (the Postgres driver and PDF parser hold a whole PDF in memory) – `./gradlew bootJar && java -Xmx2g -jar build/libs/project09-1.0.0.jar`.

## Notes on changes to the original code

- Upgraded from Spring Boot 3.4.1 / Spring AI `1.0.0-SNAPSHOT` / Gradle 8.11 to Spring Boot 4.2.0 / Spring AI 2.1.0 /
  Gradle 9.9.2 (Boot 3.4 is out of support). Boot 4 renames: `spring-boot-starter-webmvc`, and Liquibase now needs
  `spring-boot-starter-liquibase`. Spring AI 2 dropped the `.options` segment from `spring.ai.ollama.*` properties.
  Behaviour of `/talk` and `/agent` is unchanged. JDK 21 is still used.
- `searchTodo` now returns a list (it used to throw when a keyword matched 2+ tasks) and matches case-insensitively.
- The old, never-populated `SimpleVectorStore` and its RAG advisor were removed from the todo agent; pgvector is
  now the single vector store, used only by the PDF feature.
- The Postgres setup changed from `test-db`/`test` to `ragdb`/`rag` via `docker-compose.yml`.
- Postman collection converted to Bruno.
- This was authored in an offline sandbox and has **not been compiled or run yet**. Run `./gradlew build` first
  and fix any Spring AI API drift (`SearchRequest.builder()`, `Document.getText()/getScore()`,
  `MessageChatMemoryAdvisor.builder()`, `defaultToolNames`).
