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

- JDK 21. Check the version:

  ```bash
  java --version     # openjdk 21
  ```

- Rancher Desktop (or Docker) running
- [Ollama](https://ollama.com/) running (`ollama serve`; the desktop app does this for you)
- [Bruno](https://www.usebruno.com/)

## Step-by-step

### 1. Ollama

Download and install Ollama: [https://ollama.com/](https://ollama.com/)

Pull the models (or test the chat model interactively with `ollama run llama3.1`):

```bash
ollama pull llama3.1
ollama pull mxbai-embed-large
```

The app also pulls them at startup if missing (`spring.ai.ollama.init.pull-model-strategy: when_missing`).
Memory is limited? Use a smaller chat model, e.g. `export OLLAMA_CHAT_MODEL=llama3.2:3b`
(it must support tool calling for `/agent`; answer quality for PDFs will be lower).

### 2. Postgres DB (with pgvector)

The PDF feature stores embeddings with the **pgvector** extension, so the plain `postgres:14` image from the
earlier version of this project is no longer enough: use the `pgvector/pgvector` image (it is Postgres plus the
extension). One database holds the todo table, the section/document tables, the PDF bytes and the vectors.
Liquibase creates the tables; Spring AI creates the `vector_store` table.

**Option A – docker compose (simplest)**

```bash
docker compose up -d      # or: nerdctl compose up -d
docker compose ps         # wait until "healthy"
```

**Option B – plain `docker run` (no compose)**

```bash
docker run -p 5432:5432 --name pg-container \
  -e POSTGRES_DB=ragdb -e POSTGRES_USER=rag -e POSTGRES_PASSWORD=rag \
  -d pgvector/pgvector:pg16
docker ps
docker exec -it pg-container psql -U rag -d ragdb      # optional: open a SQL shell, \q to leave

docker stop pg-container
docker start pg-container
```

`POSTGRES_USER` becomes the container's superuser, which Spring AI needs on first start to run
`CREATE EXTENSION vector`. The app connects with these defaults: database `ragdb`, user `rag`, password `rag`.

**Prefer your own database name / user?** (for example the old `test-db` / `test`)

```bash
docker run -p 5432:5432 --name pg-container \
  -e POSTGRES_DB=test-db -e POSTGRES_USER=test -e POSTGRES_PASSWORD='test@123' \
  -d pgvector/pgvector:pg16

export DB_NAME=test-db DB_USER=test DB_PASSWORD='test@123'   # then start the app (step 3)
```

If you create the user yourself with `CREATE USER` instead of `POSTGRES_USER`, it must be allowed to create
extensions (simplest: `ALTER USER test WITH SUPERUSER;`), otherwise startup fails with a permission error on
`CREATE EXTENSION`.

### 3. Run (dev mode)

```bash
./gradlew clean build
./gradlew bootRun
```

`build` also runs the unit tests (no database or Ollama needed for them).

Check: `curl localhost:8080/actuator/health`

### 4. Todo assistant & chat (original features)

Open the Bruno collection (`bruno/` → *Open Collection*, environment **Local**), folder **Todo and Chat**:
*Get Time, Talk, Todo Agent - Get All / Add New / Search / Get by Number / Delete Task*.
Request bodies are plain text, e.g. `please add a todo task to buy eggs from grocery store`.

`/agent` only serves todo requests. Anything else (for example *what is the capital of india?*) gets the fixed reply
*"I can only help with your todo tasks: add, list, get, search or delete them."* This is enforced twice: a small
classifier call in front of the agent (`todo.guard.enabled`, default `true`; it costs one extra short LLM call per
message) and a hard scope rule in the agent's system prompt. Try the **Out Of Scope** and **Prompt Injection**
requests in the folder.

Conversations are separated by the optional `X-Conversation-Id` header (letters, digits, `-`, `_`, max 64;
default `default`). Previously every caller shared one fixed conversation (id `10`).

`/talk` is the original general chat and answers anything – the restrictions apply to `/agent` and `/api/ask`.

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
| `DB_NAME` | `ragdb` |
| `DB_USER` | `rag` |
| `DB_PASSWORD` | `rag` |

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

Nothing from the original project was dropped except where noted:

- Upgraded from Spring Boot 3.4.1 / Spring AI `1.0.0-SNAPSHOT` / Gradle 8.11 to Spring Boot 4.2.0 / Spring AI 2.1.0 /
  Gradle 9.9.2 (Boot 3.4 is out of support). Boot 4 renames: `spring-boot-starter-webmvc`, and Liquibase now needs
  `spring-boot-starter-liquibase`. Spring AI 2 dropped the `.options` segment from `spring.ai.ollama.*` properties.
  The snapshot/milestone Maven repositories are gone because release versions are used.
- Spring AI deprecated the whole `ChatMemory` API (removal in 3.0), so conversation memory now uses the session API
  (`SessionService` + `SessionAdvisors`), keeping the last 25 turns per conversation, in memory.
- `HomeController` was renamed `AssistantController`; the endpoints `/time`, `/talk`, `/agent` are unchanged.
- The todo tools changed from `@Bean Function`s to `@Tool` methods (`TodoTools`) and gained *get by number*;
  tools now return readable results such as "No task with number 2".
- `searchTodo` now returns a list (it used to throw when a keyword matched 2+ tasks) and matches case-insensitively.
- `/agent` got the scope guard and per-conversation ids (see step 4).
- The old, never-populated `SimpleVectorStore` and its RAG advisor were removed from the todo agent; pgvector is
  now the single vector store, used only by the PDF feature.
- Postgres: the image changed from `postgres:14` to `pgvector/pgvector:pg16` (pgvector is required) and the default
  database from `test-db`/`test` to `ragdb`/`rag`; override with `DB_NAME`, `DB_USER`, `DB_PASSWORD`. The manual
  `docker run` steps are kept in step 2. The Hikari pool settings are unchanged.
- The Postman collection was converted to Bruno (all 7 original requests are in `bruno/Todo and Chat`).

## Status

`./gradlew build` succeeds with 91 unit tests (H2 for the JDBC services, mocked models, standalone MockMvc).
Not covered by automated tests: the full Spring startup against real Postgres/Ollama, the JPQL todo search query,
and how well your chosen Ollama model follows the scope-guard prompts. Check those with the Bruno requests.
