# Chatbot

A monolithic full-stack chatbot web application supporting OpenAI and Ollama with Retrieval-Augmented Generation (RAG).

## Features

- **Dual AI backends** — switch between OpenAI (GPT models) and Ollama (local LLMs)
- **Streaming responses** — real-time token streaming via Server-Sent Events (SSE)
- **Chat sessions** — create, list, select, and delete persistent conversations
- **RAG (Retrieval-Augmented Generation)** — upload documents, get semantically relevant context injected into prompts
- **File support** — PDF, DOCX, DOC, TXT, MD, JSON, CSV, XML, YAML
- **Dark-themed UI** — browser-based chat interface with Markdown rendering and syntax highlighting
- **Embedded database** — H2 file-based persistence, no external DB setup required

## Tech Stack

| Layer | Technology |
|---|---|
| Language | Java 17 |
| Framework | Spring Boot 3.2.4 |
| Web | Spring MVC + Spring WebFlux (WebClient) |
| Database | JPA / Hibernate + H2 (embedded file-based) |
| File parsing | Apache PDFBox 3.0.1, Apache POI 5.2.5 |
| Frontend | Plain HTML/CSS/JS, marked.js, highlight.js |
| Build | Maven (with Maven Wrapper) |
| Container | Docker (multi-stage build) |

## Prerequisites

- **Java 17+** (for non-Docker runs)
- **Maven** (optional — the wrapper `mvnw`/`mvnw.cmd` is included)
- **Docker** (optional — for containerized deployment)
- **Ollama** (optional — only if you want to use local models)

## Quick Start

### Run with Maven (development)

```bash
# Windows
mvnw.cmd spring-boot:run

# Unix/Mac
./mvnw spring-boot:run
```

### Build and run as JAR

```bash
# Build
mvnw.cmd clean package -DskipTests

# Run
java -jar target/chatbot-1.0.0.jar
```

### Run with Docker

```bash
docker build -t chatbot .
docker run -p 8080:8080 chatbot
```

The application starts at **http://localhost:8080**.

## Configuration

All settings are in `src/main/resources/application.yml`:

| Property | Default | Description |
|---|---|---|
| `server.port` | `8080` | HTTP server port |
| `spring.datasource.url` | `jdbc:h2:file:./data/chatbot` | H2 database file path |

### OpenAI

Set your API key in the UI (top-right input field) when using the OpenAI provider. The available models are fetched live from the OpenAI API.

### Ollama

Ensure Ollama is running locally (default: `http://localhost:11434`). The URL can be changed in the UI. Models are fetched live from the Ollama API.

### Environment variables (Docker)

You can override application config via environment variables when running in Docker:

```bash
docker run -p 8080:8080 \
  -e SERVER_PORT=8080 \
  chatbot
```

## Usage

1. Open **http://localhost:8080** in your browser
2. Select your AI provider (OpenAI or Ollama)
3. If using OpenAI, enter your API key
4. Choose a model from the dropdown
5. Type a message and press Enter or click Send
6. Use the sidebar to manage chat sessions
7. Click the paperclip icon to upload documents (supports PDF, DOCX, DOC, TXT, MD, JSON, CSV, XML, YAML)
8. Toggle RAG on/off to include document context in responses

### API Endpoints

| Method | Endpoint | Description |
|---|---|---|
| `POST` | `/api/chat` | Non-streaming chat |
| `POST` | `/api/chat/stream` | Streaming chat via SSE |
| `GET` | `/api/models` | List available models |
| `GET` | `/api/sessions` | List chat sessions |
| `GET` | `/api/sessions/{id}/messages` | Get session messages |
| `DELETE` | `/api/sessions/{id}` | Delete a session |
| `POST` | `/api/documents/upload` | Upload a document |
| `GET` | `/api/documents` | List uploaded documents |
| `DELETE` | `/api/documents/{id}` | Delete a document |

### Database console

The H2 console is available at **http://localhost:8080/h2-console** with JDBC URL `jdbc:h2:file:./data/chatbot` and username `sa` (no password).

## Project Structure

```
src/
└── main/
    ├── java/com/chatbot/
    │   ├── ChatbotApplication.java          # Entry point
    │   ├── controller/
    │   │   └── ChatController.java          # REST API endpoints
    │   ├── service/
    │   │   ├── OpenAIService.java           # OpenAI chat + models
    │   │   ├── OllamaService.java           # Ollama chat + models
    │   │   ├── StreamingService.java        # SSE streaming
    │   │   ├── RagService.java              # Document chunking, embeddings, retrieval
    │   │   └── TextExtractor.java           # File text extraction
    │   ├── repository/                      # JPA repositories
    │   └── model/                           # JPA entities and DTOs
    └── resources/
        ├── application.yml                  # Configuration
        └── static/                          # Frontend assets
            ├── index.html
            ├── styles.css
            └── app.js
```
