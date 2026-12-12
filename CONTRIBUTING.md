# Contributing to SenkoJE

Thank you for your interest in contributing to **SenkoJE**, an offline-first desktop application for learning Japanese and English maintained by **senko-do-thingz**.

Please review and follow all guidelines below before opening an issue or Pull Request.

---

## 1. Licensing and Project Scope

* **Non-Commercial License:** All contributions are submitted under the repository's [Custom Non-Commercial License](LICENSE). Do not submit code or assets with incompatible licensing terms.
* **Offline-First Principle:** SenkoJE must remain 100% local and offline-first. Do not introduce cloud accounts, telemetry, analytics, advertisements, payment integrations, or mandatory network requests.
* **Native Desktop Stack Only:** Use Java 25 LTS, JavaFX 25 (FXML + Java controllers + JavaFX CSS), SQLite, Flyway, FSRS-6, and Kuromoji. Do not introduce Spring Boot, embedded HTTP servers, WebView, Electron, React, or Node.js.

## 2. Architecture and Code Quality

* **Strict Layer Isolation:** Keep `com.senkoje.domain` pure Java with zero imports from `javafx.*`, `java.sql.*`, `org.sqlite.*`, `org.apache.commons.csv.*`, or `com.atilika.kuromoji.*`.
* **JavaFX Thread Safety:** Never run blocking database queries, file I/O, or Kuromoji NLP operations on the JavaFX Application Thread. Always offload heavy work to background threads and update UI controls via `Platform.runLater(...)`.
* **Reuse Existing Services:** Inspect existing domain services, repositories, and UI components before adding new classes.

## 3. Language, Commenting, and Formatting Rules

* **100% English Identifiers and Git Metadata:** All package names, class names, methods, variables, constants, database tables/columns, FXML IDs, localization keys, branch names, commit messages, and Pull Request titles/descriptions must be written in clear English.
* **100% Vietnamese Comments and Javadocs:** All inline comments, block comments, and Javadoc explanations in Java source files must be written in standard Vietnamese with full diacritics.
* **No Emojis or Decorative Symbols:** Never use emojis or decorative Unicode symbols in source code, comments, localization files, documentation, commits, or Pull Requests.
* **No Em-Dashes or En-Dashes:** Always use standard ASCII hyphens (`-`) instead of em-dashes or en-dashes across all code, comments, UI strings, and Markdown documentation.
* **Bilingual UI and Themes:** Any UI change must provide both Vietnamese (`src/main/resources/i18n/messages_vi.properties`) and English (`src/main/resources/i18n/messages_en.properties`) localization keys and support both Dark Mode (default) and Light Mode.

## 4. Development Setup and Testing

### Prerequisites

* JDK 25 LTS
* Maven 3.9+
* Git

### Local Verification

Run targeted tests for your modified modules before pushing:

```bash
mvn -B test "-Dtest=YourTargetTest"
```

When modifying build, packaging, or runtime dependencies, verify the `jlink` runtime image and headless smoke test:

```bash
mvn -B verify -Pjlink "-Dtest=RuntimeSmokeTestTest"
```

## 5. Git and Pull Request Workflow

1. Sync with the latest `main` branch before starting work. Never commit directly to `main`.
2. Create one dedicated branch per task using a clear prefix (`feat/`, `fix/`, `chore/`, `ci/`, `docs/`, `test/`).
3. Keep commits focused and write concise English commit messages.
4. Push your branch and open a Pull Request targeting `main` with a simple English title and bullet-point summary of changes and local verification.
5. Wait for all GitHub Actions CI checks (Ubuntu, Windows, macOS) to pass and for review by the maintainer (`senko-do-thingz`). Pull Requests are never auto-merged.
