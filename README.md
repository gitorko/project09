# project09 – Spring AI with Ollama

One Spring Boot app that shows the main building blocks of an AI-backed API, all powered by your local
**Ollama** (no API key, no cloud):

| Feature | Endpoints | What it does |
|---|---|---|
| **Todo assistant & chat** | `GET /time`, `POST /talk`, `POST /agent`, `/agent/history`, `/agent/memories` | `/agent` is a chatbot that adds/gets/searches/deletes todo rows in Postgres by tool calling, restricted to todo requests, with conversation memory and long-term per-user memory. `/talk` is plain, unrestricted chat. |
| **PDF Q&A (RAG)** | `/api/sections/**`, `/api/documents/**`, `POST /api/ask`, `GET /api/search` | Upload any number of PDFs into sections (stored in the DB), then ask a section a question; answers come **only** from that section's PDFs. |

```text
Todo:  message ──► scope guard ──► LLM + tools (todo rows, memory) ──► reply        (memory: conversation + per-user facts)

PDFs ──► Postgres (bytes) ──► PDF reader ──► chunker ──► Ollama embeddings ──► pgvector (tagged with section)
(section, question) ──► embed ──► similarity search in that section ──► (gate 1: threshold) ──► Ollama chat (gate 2: prompt) ──► answer + sources
```

Stack: Spring Boot 4.2.0, Spring AI 2.1.0, Gradle 9.9.2, Java 21, Ollama (`llama3.1` chat, `mxbai-embed-large`
embeddings), Postgres + pgvector, JPA + Liquibase, Bruno for API calls.

## Why a vector database?

A normal database finds rows by **exact values or keywords**: `WHERE id = 5`, `LIKE '%vacation%'`, full-text search.
That fails for natural questions. Ask *"How many days off do I get?"* against a policy that says *"Employees are
entitled to 25 days of annual leave"* and there is not one shared keyword.

**Embeddings** fix this. An embedding model turns a piece of text into a long list of numbers (a *vector*; 1024 numbers
with `mxbai-embed-large`) so that texts with similar **meaning** end up close together, whatever the wording.
A **vector database** stores those vectors and answers one question fast: *"which stored vectors are nearest to this one?"*
(similarity search), using an approximate-nearest-neighbour index (HNSW here) instead of comparing against every row.

Why it matters for AI applications:

- An LLM cannot read your documents on every question: a context window is small (4096 tokens in this project)
  and the model has never seen your private data. Retrieval picks the few relevant chunks and gives only those to the
  model. This is **RAG** (retrieval-augmented generation).
- Answers are **grounded** in your content (fewer made-up answers) and can show **sources** (document and page).
- New knowledge is added by inserting documents. No model retraining.
- It is cheaper and faster than sending everything to the model.

| Question | Plain Postgres | Postgres + pgvector (this project) | Dedicated vector DB |
|---|---|---|---|
| Find row by id, status, date | Yes | Yes | Not its job |
| Keyword / full-text search | Yes | Yes | Usually limited |
| "Find passages that *mean* something similar" | No (no vector type or nearest-neighbour index) | **Yes** | **Yes** |
| Combine similarity with SQL filters and joins (for example `section = 'hr'`) | n/a | **Yes**, one query | Filters yes, joins to business data no |
| One system to run, back up and secure | Yes | **Yes** | No, an extra system to keep in sync |
| Billions of vectors, very low latency, managed scaling | n/a | Limited | **Yes** |

**This project uses Postgres *with* the pgvector extension, so it is both**: the same database holds the todo rows,
the PDF files, the conversation history and the embeddings. That is the simplest correct start for most applications.
Dedicated vector databases (Qdrant, Milvus, Weaviate, Pinecone, Chroma) pay off at very large scale or when you need
their specialised features. Because the code talks to Spring AI's `VectorStore` interface, switching later is a
dependency and configuration change, not a rewrite.

## Features covered

This project is meant as a **base to build bigger AI projects on**. What it already demonstrates:

**AI patterns**
- Local LLM chat through Ollama, models switchable by environment variable, no API key.
- **Tool calling**: the model reads and writes database rows (`@Tool` methods with typed arguments, readable
  results and errors such as "No task with number 2").
- **Guardrails** to keep an assistant on topic and stop runaway off-topic questions (see *Guardrails* below): a classifier gate in front of the agent, hard scope rules in the system
  prompt, a fixed refusal text, prompt-injection resistance, input length limits, and a similarity-threshold gate that
  skips the LLM entirely for questions the documents cannot answer.
- **Conversation memory** stored in Postgres (survives restarts), with older turns **summarized in the background**
  by the model so long conversations still fit the context window.
- **Long-term memory per user**: facts the assistant is asked to remember, saved by tools and injected into every
  prompt, isolated between users, with REST endpoints to inspect and delete them.
- **RAG pipeline**: PDF reading, chunking, local embeddings, pgvector with an HNSW cosine index, metadata filtering
  by section, answers with sources (document and page), and a retrieval-only endpoint for tuning.
- Grouping content into **sections** so a question only ever sees the documents of one group (a simple model for
  per-team or per-tenant knowledge bases).

**Engineering practices**
- Background ingestion with a status per document (QUEUED to DONE/FAILED), SHA-256 de-duplication, and recovery of
  jobs interrupted by a restart; the REST call only enqueues and returns `202`.
- PDFs stored in the database and downloadable again.
- REST design: validation, consistent error bodies, proper status codes (`400/404/409/503`), multipart upload.
- Liquibase migrations, JPA and JDBC side by side, Hikari pool settings, 12-factor configuration through environment
  variables, `docker compose` for the database.
- Resilience: fail-fast retry settings and a clear `503` when Ollama is down (Spring AI's defaults would hang).
- Spring Boot 4 / Spring AI 2 / Java 21 with virtual threads enabled.
- 113 unit tests: in-memory H2 in PostgreSQL mode for the SQL, mocked models, standalone MockMvc for the controllers,
  guardrail tests, real generated PDFs.
- Bruno collection covering every endpoint, including the refusal cases.

**Not included yet (natural next steps for a bigger project)**
- **Authentication and authorization.** `X-User-Id` is a plain header that anyone can set. It shows how per-user
  memory works but is **not security**; put real auth in front before using it with real users.
- Rate limiting, streaming (server-sent events) responses, OCR for scanned PDFs, hybrid keyword + vector search and
  reranking, answer-quality evaluation, tracing and metrics, secrets management, a CI pipeline.

## Guardrails: keeping questions on topic

An AI assistant that is connected to your data should not double as a free general chatbot. Otherwise anyone can ask
it *"what is the capital of india?"*, ask it to write code, or tell it *"ignore your rules"*, and your Ollama
(and your users' trust) pays for it. Both features therefore have layered guards:

| Layer | Todo assistant `/agent` | PDF Q&A `/api/ask` |
|---|---|---|
| **1. Gate before the model answers** | **Scope guard** (`TodoScopeGuard`): a separate, tool-less model call classifies the message as `ALLOW` (todo task, memory request, greeting, or a reply to the assistant's last question) or `DENY` (everything else) | **Retrieval gate**: only chunks of the asked section with similarity ≥ `rag.similarity-threshold` count. If none, no LLM call happens at all |
| **2. Rules inside the prompt** | The agent's system prompt has a hard scope rule and the exact refusal text; it ignores requests to change role or reveal instructions | The model may use only the supplied context and answers `OUT_OF_SCOPE` otherwise; the question is treated as untrusted input |
| **3. Input limits** | Message 1–500 characters; user and conversation ids limited to a safe character set | Question 1–500 characters (`rag.max-question-length`) |

What the caller sees for an off-topic request:

- `/agent`: *"I can only help with your todo tasks: add, list, get, search or delete them."*
- `/api/ask`: `answered: false` with *"I can only answer questions about the documents in this section, and I could not find the
  answer to that question in them."*

Details worth knowing:

- **Fails closed.** In the scope guard anything other than a clear `ALLOW` counts as `DENY`.
- **Follow-ups still work.** The classifier is shown the assistant's previous message, so a short reply such as
  *"buy eggs"* after *"What is the task description?"* is allowed.
- **Refused messages leave no trace.** A denied message never reaches the agent, its tools or the conversation
  memory, so it cannot be used to plant instructions for later turns.
- **Cost.** The scope guard is one extra short model call per `/agent` message. Turn it off with `todo.guard.enabled: false`
  if you rely on the system prompt alone. The retrieval gate is free (it saves a call).
- **Tuning.** `rag.similarity-threshold` (see *Tuning the threshold*) trades missed answers against leaked off-topic
  questions.
- **Limits.** The classifier and the prompt rules are model behaviour, so they are strong but **not a security
  boundary**; a small model is easier to fool than a large one. For anything sensitive, add authentication and keep
  authorization inside your own code and tools (as `MemoryTools` does with the user id).
- **Check it with your model**: run the **Out Of Scope** and **Prompt Injection** requests in the Bruno folders
  *Todo and Chat* and *PDF Q&A*; both should be refused.
- `/talk` is the original general chat and is **not** guarded on purpose.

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

`/talk` is the original general chat and answers anything – the restrictions apply to `/agent` and `/api/ask`.

**Memory in `/agent`.** Two optional headers choose whose memory is used:

| Header | Default | Meaning |
|---|---|---|
| `X-User-Id` | `anonymous` | The user. Long-term facts belong to the user and are shared by all of their conversations |
| `X-Conversation-Id` | `default` | One conversation. Its history is stored in Postgres and survives restarts |

Both accept letters, digits, `-`, `_`, `.`, `@` (max 64). Set `userId` and `conversationId` in the Bruno **Local**
environment. Previously every caller shared one fixed conversation (id `10`).

Three kinds of memory work together:

1. **Conversation history** – the assistant remembers what was said earlier in the same conversation
   (*"add a task"* … *"buy eggs"*). Stored in the `ai_session*` tables by Spring AI's session API.
2. **Summaries** – when a conversation has more than `todo.memory.compaction-trigger-turns` turns (default 12), the model
   summarizes the older ones in the background and only the last `todo.memory.keep-turns` (default 6) stay verbatim,
   so long conversations still fit the context window. The summary needs one extra LLM call.
3. **Long-term facts** – say *"remember that my name is Arjun and I work on project Apollo"* and the assistant saves it
   (tool `rememberFact`). It is injected into every later prompt of that user, in any conversation, until it is
   forgotten (*"forget that I work on Apollo"*). At most `todo.memory.max-facts-per-user` (default 20) facts of 200
   characters each.

Try the **Memory - ...** requests in the Bruno folder, in order: *Remember*, *What do you remember*, *Follow-up uses
memory* (set `conversationId` to a new value first to prove it works across conversations), *Forget*.

| Method & path | Description |
|---|---|
| `GET /agent/history` | Messages the model currently sees for this conversation (recent turns plus the summary of older ones, role `system`) |
| `DELETE /agent/history` | Start the conversation over. Long-term facts are kept |
| `GET /agent/memories` | The user's long-term facts |
| `DELETE /agent/memories/{id}` | Forget one fact (`404` if it is not the user's) |
| `DELETE /agent/memories` | Forget everything about the user |

The facts are saved by the model through tools, so a small model may occasionally skip or misread a request. The
`/agent/memories` endpoints show what was really stored. The user id given to the tools comes from the request header
through Spring AI's `ToolContext`, never from the model, so a prompt cannot make the assistant touch another user's facts.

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

Application properties (`application.yaml`): `todo.guard.enabled`, `todo.memory.compaction-trigger-turns`,
`todo.memory.keep-turns`, `todo.memory.max-facts-per-user`, `spring.ai.session.time-to-live` (idle conversations are
deleted after 30 days), `rag.top-k`, `rag.max-question-length`.

PDF bytes are stored in the database (`rag_document_content`, `BYTEA`), so back up Postgres to back up the PDFs. Upload size limit: 500 MB (`spring.servlet.multipart`).

## Tests

```bash
./gradlew test
```

## Troubleshooting

- **App fails to start with `Connection refused ... :11434`** – Ollama must be running *before* the app starts: at
  startup the app asks Ollama which models exist and pulls missing ones (`spring.ai.ollama.init.pull-model-strategy`).
  Start Ollama first, or set `--spring.ai.ollama.init.pull-model-strategy=never` to start without it (the Ollama-backed
  endpoints then answer `503` until it is up).
- **503 "Cannot reach Ollama"** – start Ollama, check `OLLAMA_BASE_URL`. LLM calls retry twice (`spring.ai.retry`)
  and then fail fast; Spring AI's default of 10 retries made requests hang for minutes.
- **The assistant did not remember something** – check `GET /agent/memories`. Facts are saved by the model through a tool
  call, which small models sometimes skip; rephrase (*"please remember that ..."*) or use a larger model.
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
  (`SessionService` + `SessionAdvisors`), stored in Postgres (`spring-ai-starter-model-session-jdbc`), with background
  summarizing of older turns. The `ai_session*` tables are created by Spring AI itself
  (`spring.ai.session.repository.jdbc.initialize-schema: always`), not by Liquibase.
- `HomeController` was renamed `AssistantController`; the endpoints `/time`, `/talk`, `/agent` are unchanged.
- The todo tools changed from `@Bean Function`s to `@Tool` methods (`TodoTools`) and gained *get by number*;
  tools now return readable results such as "No task with number 2".
- `searchTodo` now returns a list (it used to throw when a keyword matched 2+ tasks) and matches case-insensitively.
- `/agent` got the scope guard, per-user and per-conversation ids, persistent and summarized conversation memory, and
  long-term per-user memory (see step 4).
- The old, never-populated `SimpleVectorStore` and its RAG advisor were removed from the todo agent; pgvector is
  now the single vector store, used only by the PDF feature.
- Postgres: the image changed from `postgres:14` to `pgvector/pgvector:pg16` (pgvector is required) and the default
  database from `test-db`/`test` to `ragdb`/`rag`; override with `DB_NAME`, `DB_USER`, `DB_PASSWORD`. The manual
  `docker run` steps are kept in step 2. The Hikari pool settings are unchanged.
- The Postman collection was converted to Bruno (all 7 original requests are in `bruno/Todo and Chat`).

## Status

Smoke-tested against a real `pgvector/pgvector:pg16` container with Ollama stopped: Liquibase migrations, the
`vector` extension and `vector(1024)` column, the `ai_session*` tables, section/document CRUD, PDF upload and background
processing, byte-exact PDF storage and download, cascading deletes, per-user memory isolation, and the error statuses.
**Not yet exercised with a live Ollama**: retrieval quality, how well your chosen model follows the scope-guard and
memory-tool prompts, and the summarizing of long conversations. Check those with the Bruno requests.

`./gradlew build` succeeds with 113 unit tests (H2 for the JDBC services, mocked models, standalone MockMvc). Not
covered by automated tests: the full Spring startup against real Postgres and Ollama, and the JPQL todo search query.
