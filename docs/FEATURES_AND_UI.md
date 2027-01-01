# Features and UI Standards - SenkoJE

## 1. Application Features

### 1.1. Dashboard

The Dashboard is the default landing page.

Display:

* Total decks.
* Total cards.
* Cards due today.
* New cards available.
* Reviews completed today.
* Daily study time.
* Current learning streak.
* Learning activity heatmap.
* Recent study activity.

All dashboard information must be derived from actual local database records.

Do not use hardcoded demonstration statistics in production builds.

### 1.2. Deck Management

Users must be able to:

* Create decks.
* Rename decks.
* Edit descriptions.
* Delete decks.
* Duplicate decks.
* Search and filter decks.
* Organize decks by language.
* Assign proficiency levels.
* Configure learning settings.

Supported target languages:

* `JA`: Japanese.
* `EN`: English.

Supported proficiency classifications:

* JLPT N5, N4, N3, N2, N1.
* CEFR A1, A2, B1, B2, C1, C2.
* Custom level.

A deck may contain vocabulary, phrases, or grammar cards. The card type must be explicit.

### 1.3. Card Management

Supported card types:

* Vocabulary.
* Phrase.
* Grammar.

Japanese card fields:

* Term.
* Kana reading.
* Furigana.
* Meaning.
* Part of speech.
* Kanji components.
* On'yomi.
* Kun'yomi.
* Pitch accent, if available.
* Example sentences.
* Example translations.
* JLPT level.
* Personal notes.

English card fields:

* Word or phrase.
* IPA transcription.
* Meaning.
* Part of speech.
* Collocations.
* Register.
* Example sentences.
* Example translations.
* CEFR level.
* Personal notes.

Users must be able to:

* Create cards.
* Edit cards.
* Delete cards.
* Search cards.
* Filter cards.
* Preview cards.
* Suspend and unsuspend cards.
* Browse cards independently of Study Mode.

Support multiple meanings and examples where necessary.

Use structured related records for repeatable information instead of storing every field inside an unrestricted JSON object.

### 1.4. Flashcard Study Mode

The study interface must prioritize concentration and readability.

Keyboard shortcuts:

| Key | Action |
| ----- | ----- |
| Space | Flip card |
| 1 | Again |
| 2 | Hard |
| 3 | Good |
| 4 | Easy |
| R | Replay audio |
| Esc | Exit study session |

Requirements:

* Display one card at a time.
* Allow users to reveal answers.
* Display rating buttons after revealing the answer.
* Show scheduling previews when available.
* Record review duration.
* Save progress immediately after each completed review.
* Prevent accidental duplicate submissions.
* Allow users to pause and resume a study session.

The application must not silently discard completed reviews when a session is closed.

#### Leech Detection and Management

To help learners spot and revise cards that repeatedly lapse during FSRS-6 reviews:

* **Per-deck configuration (`DeckSettingsDialog`):** Each deck configures `leech_threshold` (`0`-`99`, default `8`, where `0` disables detection) and `leech_action` (`TAG_ONLY` or `SUSPEND`, default `TAG_ONLY`).
* **Non-blocking Study banner (`FsrsStudyPaneController`):** When a review triggers a leech, a non-blocking banner appears with `Edit card` (opens `CardEditorDialog` for the exact card that lapsed while preserving its leech flag) and `Dismiss` actions. If the deck action is `SUSPEND`, the banner explicitly states that the card was suspended and the card is not requeued in the active session.
* **Card Browser (`CardBrowserController`):** Includes a `Leeches only` filter toggle, a compact `Leech` badge in the Status column and preview panel, and a contextual bulk action `Clear leech flag` for one or more selected leech cards.
* **Deck Detail (`DeckDetailController`):** Displays a clickable leech count chip in the deck header whenever a deck contains one or more flagged leeches (including suspended leeches); clicking it opens Card Browser filtered to that deck with `Leeches only` active.
* **Lifecycle rules:** Editing a card preserves `leechFlaggedAt`. Duplicating a deck copies the deck's leech settings and resets card leech flags to empty. Deck JSON exports intentionally omit card leech flags because leech state is per-learner review history.

### 1.5. Grammar Learning

Grammar cards must support:

* Grammar patterns.
* Meaning and usage.
* Formation rules.
* Example sentences.
* Translations.
* Difficulty level.
* Related vocabulary.
* Personal notes.

Grammar cards must use the same review engine as vocabulary cards, while allowing different presentation templates.

#### Built-in Grammar Library Conventions

The offline built-in grammar library (`curriculum/grammar/ja_n5.json`..`ja_n1.json` and `curriculum/grammar/en_a1.json`..`en_c2.json`) contains **596 grammar points** across all 11 proficiency levels (**430 Japanese JLPT points**: `N5` = 55, `N4` = 75, `N3` = 100, `N2` = 100, `N1` = 100; **166 English CEFR points**: `A1` = 24, `A2` = 30, `B1` = 32, `B2` = 32, `C1` = 28, `C2` = 20), each with at least 3 verified bilingual (`vi`/`en`) example sentences (with pure-Kana readings for Japanese). It follows these structural rules:

* **ID format:** Every grammar point ID must match `^(ja|en)_(n[1-5]|[abc][1-2])_[a-z0-9_]+$` (ASCII lowercase `snake_case`) with the `<lang>_<level>_` prefix matching the point's target language and proficiency level.
* **ID immutability:** Never rename or delete any of the 98 legacy built-in grammar point IDs so saved references, grammar cards, and external links remain stable.
* **Granularity policy:** Each grammar point represents one concrete grammar pattern with zero duplication across levels so presentation and practice templates map cleanly without bundling unrelated structures.
* **Schema boundary:** Keep exercise or generator-specific fields out of the core grammar JSON resources; generator metadata lives in separate files under `src/main/resources/generator/` linked by `grammar_point_id`.
* **Per-level counts and generator badge UX (`CurriculumLibraryController`):** The Grammar Guide level filter displays live per-level totals (for example `All (430)` / `N1 (100)` for Japanese and `All (166)` / `C2 (20)` for English), and each list item supported by `SentenceGeneratorService` renders a compact `.library-generator-supported-badge` indicator (`Tạo câu` / `Generator`) with a localized tooltip.

#### Random Sentence Generator (Grammar Library)

Within the Grammar Guide detail pane (`CurriculumLibraryController`), grammar points supported by `SentenceGeneratorService` display an offline Random Sentence Practice section below the illustrative examples:

* **Complete 100% multi-language offline coverage (`596/596`):** Covers all **430/430 JLPT `N5`-`N1`** Japanese grammar points and all **166/166 CEFR `A1`-`C2`** English grammar points. Core lower and intermediate levels combine productive slot-based templates (`ja_templates*.json` powered by the pure-JDK `Conjugator` with chained conjugation and literal Furigana support; `en_templates*.json` powered by the pure-JDK `EnglishInflector` handling pluralization, third-person singular, present participle, irregular/regular past forms, comparatives/superlatives, phonetic `a`/`an` selection, and subject-verb agreement) with curated fixed-sentence pools, while upper levels (`N2`, `N1`, `B2`, `C1`, `C2`) use curated fixed-sentence pools (`ja_fixed_n2.json`, `ja_fixed_n1.json`, `en_fixed_b2.json`, `en_fixed_c1.json`, `en_fixed_c2.json`) providing 5 distinct bilingual sentences per point tagged across two vocabulary levels (`N3`/`N2` for `N2`, `N2`/`N1` for `N1`, `B1`/`B2` for `B2`, `B2`/`C1` for `C1`, `C1`/`C2` for `C2`). Curated Japanese sentences use bracketed `漢字[かんじ]` Furigana notation that aligns round-trip with `FuriganaSegmentBuilder` and automatically enriches dictionary-matched runs into inspectable `SentenceToken` segments at load time. Japanese and English datasets load lazily and independently via `OfflineSentenceGeneratorDatasetLoader`.
* **Availability gating:** Unsupported grammar points keep the generator section completely hidden (`visible=false, managed=false`). Support checks and generation run off the JavaFX Application Thread via `BackgroundTaskExecutor` with stale-request cancellation when switching grammar points rapidly.
* **Random sentence generation:** Generates an initial sentence automatically on selection and provides a `Random Sentence` button that retries up to 8 times to avoid repeating the immediately preceding surface sentence.
* **Independent vocabulary level filter:** Filters generated vocabulary strictly within the active target language's proficiency scale (JLPT `N5`-`N1` for Japanese, CEFR `A1`-`C2` for English), stored independently from the grammar point's own level across selections.
* **Japanese Furigana, JLPT-aware filter, and bilingual translations:** Japanese sentences render through `FuriganaView` with a `Show Furigana` toggle and a JLPT-aware Furigana filter (`Show all` or `Hide N5`-`N1 and below`, both hidden for English, where `SentenceGeneratorService` returns empty Furigana segments and renders the sentence directly in `#grammarGeneratorPlainSentenceLabel`). `JlptFuriganaFilter` evaluates each Kanji via offline Jouyou JLPT data (`KanjiLookupService.findOfflineJlptLevel`) off the FX thread, hides ruby readings only when every Kanji in a segment part is at or below the chosen JLPT level (preserving mixed-level compounds, unknown-level Kanji, and handling `々` iteration marks), and updates the display without regenerating the sentence. Translations follow the active interface language (`vi`/`en`) on live locale switches without regenerating the displayed sentence, and the translation row is hidden cleanly when neither translation is present.
* **Offline TTS playback with voice gating:** Displays a split Listen button paired with `TtsSpeedDropdownButton` to read the generated sentence offline via `TtsManager`. Active voice availability is probed off the FX thread per target language; when unavailable, both buttons are disabled with a localized tooltip and inline reason banner. Active generator playback is stopped automatically when regenerating or switching grammar points.
* **Click-to-inspect vocabulary and Kanji:** Generated slot tokens carry enriched base-form, part-of-speech, level, and bilingual gloss metadata (`SentenceToken`) mapped 1-to-1 to inspectable `FuriganaView` segments without invoking Kuromoji. Clicking a Japanese word opens an inline inspector card using direct `DictionaryLookupService.findByEntryKey` lookup (or a clean inline fallback for generator-only/conjugated tokens), displaying dictionary form notes, localized part-of-speech/level/Han-Viet badges, meanings, and clickable Kanji chips that open `KanjiDetailDialog`. The inspector refreshes live on `vi`/`en` switches and clears on close, regeneration, or grammar-point change.
* **Save generated sentence to deck:** A `Save to Deck` action opens `CardEditorDialog` prefilled as `CardType.PHRASE` (filtered to decks matching the grammar point's target language) with the sentence surface, reading, active-UI translation, full unfiltered bracket Furigana notation for Japanese, and grammar level. Confirmed cards persist to SQLite via `CardService` with live-localized confirmation feedback.
* **Localized unavailability feedback:** When vocabulary at the selected level is insufficient or blocked, the card shows a clear localized banner suggesting the minimum required proficiency level when available.

### 1.6. Reading Sandbox

Users can paste Japanese or English text into a dedicated workspace.

Japanese processing:

* Tokenization.
* Reading extraction.
* Furigana display.
* Part-of-speech information.
* Click-to-inspect vocabulary.
* Add selected vocabulary to an existing or new deck.

English processing:

* Sentence segmentation.
* Basic tokenization.
* Word selection.
* Dictionary lookup when an offline dictionary is available.
* Add selected vocabulary to a deck.

Kuromoji must operate locally (lazy-loaded on first use to keep startup fast).

Do not claim that tokenization alone provides complete semantic understanding, dictionary definitions, or pitch accent information.

### 1.7. Dictation and Typing Practice

Support:

* Listening and typing.
* Japanese Kana input.
* Japanese Kanji input.
* English spelling practice.
* Case-insensitive English comparison where appropriate.
* Configurable punctuation handling.
* Optional strict character matching.

Japanese validation must not incorrectly treat different valid readings or orthographic variants as equivalent without explicit rules.

### 1.8. Text-to-Speech

Define a provider-based TTS abstraction:

```text
TtsService
    |
    +-- SystemTtsProvider
    |
    +-- BundledOfflineTtsProvider
    |
    +-- UnsupportedTtsProvider
```

Requirements:

* Japanese and English voice selection.
* Speech rate configuration with 8 fine-grained presets (`0.5x`, `0.6x`, `0.75x`, `0.85x`, `1.0x`, `1.25x`, `1.5x`, `2.0x`) shared by `TtsSpeedSelector` and `TtsSpeedDropdownButton`, plus preservation of custom saved rates.
* Language-calibrated speech pacing and SSML punctuation breaks on Windows (`TtsSsmlBuilder`): logarithmic SAPI5 rate mapping (`3^(Rate/10)`) with a `-2` step calibration for Japanese (`1.0x` JA -> `-2`, `1.0x` EN -> `0`), leading `60ms` anti-clip silence, and clause/sentence/mid-dot `<break>` tags (`110ms`/`170ms`/`280ms` for JA; `130ms`/`240ms` for EN while preserving decimals and abbreviations). macOS `say` (`150` WPM JA, `180` WPM EN) and Linux `espeak-ng` (`145` WPM JA, `170` WPM EN) apply matching language-calibrated baselines.
* Background worker warm-up and silent focal WAV pre-synthesis: `TtsManager` runs a lazy single-thread daemon prefetch worker (`warmUpAsync`, `prefetchAsync`) with latest-wins coalescing for the active focal item (never bulk lists). On Windows, `WindowsPersistentTtsWorker` synthesizes SSML into in-memory WAV bytes (`SYNTH` with clean `MemoryStream` plain-text fallback), caches entries in the bounded LRU `TtsAudioCache` (24 entries / 8 MB total / 2 MB max entry), deduplicates in-flight requests, and plays through `WaveAudioPlayer` (`JavaxSoundWavePlayer`) with transparent fallback to direct worker `SPEAK` if no Java sound output line is available. Stopping audio cancels playback immediately without killing the warm PowerShell worker.
* Split-button playback controls (`.tts-speak-split-group`): both the speaker half and `TtsSpeedDropdownButton` render full 4-sided `1px` borders overlapped via CSS `-fx-spacing: -1` to form a crisp `1px` center seam at rest, using `Node.setViewOrder(...)` (via `TtsSpeedDropdownButton.configureSplitGroup`) and `.tts-speed-dropdown-btn-open` to elevate the hovered, pressed, focused, or open half without reordering `HBox` children.
* Graceful handling of unavailable voices.
* No mandatory online TTS services.

JavaFX Media APIs provide media playback, not a complete cross-platform TTS engine.

Therefore, TTS providers must be implemented and tested independently.

The application must explicitly report when offline speech synthesis is unavailable.

Do not claim universal offline TTS support until verified on the target operating systems.

### 1.9. Sentence Listening Practice Mode

SenkoJE provides an offline Sentence Listening mode (`PracticeMode.LISTENING`) available for both Japanese (`JA`) and English (`EN`) decks from the Study Workspace launcher and Deck Detail screen.

Sentence pool and filtering:

* Draws example sentences from `card_examples` of the selected single deck via batch loading (`findExamplesByDeckId`), excluding suspended cards and deduplicating repeated sentences.
* Filters sentences by language-specific length bounds: 4 to 60 characters for Japanese (`JA`), and 3 to 25 words for English (`EN`).
* Skips examples without a translation when the Meaning sub-mode is selected.

Sub-modes (chosen on the setup card):

* **Dictation (`AUDIO_TO_SENTENCE`):** Plays the sentence via offline TTS and grades typed input using `SentenceDictationGrader` (pass threshold: 90% similarity).
  * **English (`EN`):** Case-insensitive and punctuation-insensitive comparison with word-level diff highlighting.
  * **Japanese (`JA`):** Compares normalized Kana readings extracted off the JavaFX Application Thread via `JapaneseTokenizerService` (accepting Kanji or Kana input, ignoring punctuation and full-width/half-width differences) with character-level diff highlighting on the original sentence.
* **Meaning (`AUDIO_TO_MEANING`):** Plays the sentence and asks the learner to select the matching translation among up to 4 unique options built from other examples in the same deck, prioritizing distractors of similar translation length.

Mandatory TTS gating and playback controls:

* Checks `TtsManager.listActiveVoices(targetLanguage)` off the JavaFX Application Thread. When no offline voice is available for the deck's target language, the Deck Detail tile, Study launcher, and listening screen show a disabled state with the localized reason and a direct link to Settings TTS.
* Supports keyboard shortcuts `R` (replay at the `TtsSpeedSelector` rate), `Shift+R` (slow replay at `0.75x`), `1`-`4` (select Meaning options), `Enter` (check / continue), and `Esc` (exit with confirmation when answers exist).
* Applies replay debounce and cancels stale audio playback immediately when advancing to the next sentence or exiting the session.

Session persistence:

* Displays a summary with per-sentence scores, audio replay buttons, and `Retry Missed`.
* Records completed sessions in `practice_sessions` with `study_mode = 'LISTENING'` and `prompt_direction` set to `AUDIO_TO_SENTENCE` or `AUDIO_TO_MEANING`.
* Never writes FSRS-6 reviews or modifies `review_states`, `review_logs`, or `card_learn_progress`.

## 2. Internationalization

### 2.1. Interface Languages

Supported interface languages:

* Vietnamese (`vi`).
* English (`en`).

The application must switch interface language without restarting.

### 2.2. Study Definition Language

Interface language and study definition language must remain independent.

Example:

```text
Interface Language: English
Target Language: Japanese
Definition Language: Vietnamese
Proficiency Level: JLPT N2
```

### 2.3. Resource Structure

```text
src/main/resources/
    i18n/
        messages_vi.properties
        messages_en.properties
```

Use standard Java ResourceBundle or an equivalent JavaFX-compatible localization solution.

All UI labels, buttons, menus, alerts, tooltips, and validation messages must use localization keys.

Do not hardcode translated strings in controllers.

### 2.4. Unicode and Typography

Unicode is mandatory for learning content.

The application must correctly display:

* Vietnamese diacritics.
* Kanji.
* Hiragana.
* Katakana.
* Romaji.
* IPA.
* Common mathematical and linguistic notation.

Recommended fonts:

* Inter for Latin and Vietnamese.
* Noto Sans JP for Japanese.
* Appropriate fallback fonts for missing glyphs.

Font fallback must be tested on supported operating systems.

## 3. UI/UX Design Standards

### 3.1. Theme

Supported themes:

* Dark Mode.
* Light Mode.

Dark Mode is the default on first launch.

Remember the user's selected theme across restarts.

### 3.2. Main Navigation

Use a collapsible left sidebar.

Navigation items:

1. Dashboard.
2. Statistics.
3. Decks.
4. Study.
5. Reading Sandbox.
6. Dictionary.
7. 214 Radicals (Japanese learning mode only).
8. Library and Grammar.
9. Card Browser.
10. Import / Export.
11. Settings.

### 3.3. Main Application Screens

#### Dashboard

* Daily learning overview.
* Due review count.
* Study streak.
* Learning activity.
* Recent sessions.

#### Statistics

* Dedicated FSRS-6 insights screen (`StatisticsController`, `statistics-view.fxml`) accessed directly below Dashboard in the sidebar and scoped strictly to the active learning language (`JA` or `EN`).
* Top filter bar with deck selector (`All decks` plus decks of the active learning language only) and period selector (`Last 7 days`, `Last 30 days`, `Last 90 days`, `Last 365 days`, `All time`).
* Six-card KPI row displaying overall true retention, young retention (`< 21` days), mature retention (`>= 21` days), reviews in period, average seconds per review, and real leech count (`cards.leech_flagged_at IS NOT NULL`), paired with a full-width active FSRS-6 parameter version KPI strip showing whether the active learning language uses default (`fsrs-6-default-v1`) or personalized parameters.
* Built-in JavaFX charts styled for Dark and Light themes with localized tooltips: 30-day due forecast (`StackedBarChart` splitting Review vs Learning with overdue cards folded into today), daily review activity (`BarChart`), and active-card histograms for stability, difficulty (1-10), and current retrievability (0%-100%).
* Horizontal six-segment card maturity breakdown bar (`New`, `Learning`, `Relearning`, `Young`, `Mature`, `Suspended`) with localized counts and percentages.
* Non-blocking background loading via `BackgroundTaskExecutor` with stale-request cancellation, clear loading and empty-review states while keeping filters active, and live `vi`/`en` switching without restart.

#### Deck Library

* Deck cards or rows.
* Search.
* Language filter.
* Proficiency filter.
* Create and edit actions.

#### Card Browser

* Searchable card table.
* Filtering by type and level.
* Bulk selection.
* Edit and delete actions.
* Card preview.

#### Study Workspace

* Minimalist card presentation.
* Clear answer reveal.
* Rating controls.
* Keyboard shortcuts.
* Audio playback.

#### Reading Sandbox

* Text input.
* Reading display.
* Tokenization.
* Vocabulary inspection.
* Add-to-deck action.

#### Dictionary

* Offline Japanese (JA), Kanji (KANJI), and English (EN) lookup aligned to the active learning language.
* Kanji tab (JA learning language only) includes JLPT, grade, stroke count, multi-radical filter (`KanjiRadicalPickerPane`), and a `Draw` button next to the search field for offline handwriting Kanji search (`HandwritingInputPane`).
* Clicking a handwriting candidate in Dictionary Kanji mode inserts the Kanji into the search field and runs the search; clicking a candidate inside the multi-radical picker `Draw` tab opens the Kanji detail dialog.

#### Radicals

* Available exclusively in Japanese (`JA`) learning mode and hidden completely in English (`EN`) mode.
* Provides Study Radicals (214 Kangxi radicals with embedded stroke-order animation and practice whiteboard), Overview progress Bento, and a `Draw` tab powered by `HandwritingInputPane` where clicking any recognized candidate opens `KanjiDetailDialog`.

#### Settings

* Interface language.
* Theme.
* TTS provider and voice.
* Speech speed.
* SRS configuration and **FSRS-6 Personalization** (inside the FSRS-6 Schedule tab):
  * Scoped per active learning language (`JA` or `EN`), displaying the active parameter version (`Default` or `Personalized`), eligible training review and card counts against the minimum requirements (`1,000` eligible reviews and `100` valid cards), and clear guidance when more review history is needed.
  * `Optimize now` runs the offline FSRS-6 optimizer on `BackgroundTaskExecutor` with a live progress bar and cooperative `Cancel` (also cancelled safely on navigating away from Settings or switching learning language).
  * Displays an optimization result card with localized validation log loss and 20-bin RMSE before/after and `Apply` / `Discard` actions (`Apply` is disabled with an explanation when validation log loss does not improve by at least 1%; `Apply` requires confirmation and activates immediately without restart; `Discard` dismisses the card while keeping accepted inactive runs in history).
  * Displays the last 10 saved parameter sets for the active language with `Activate` (confirmation required) and `Reset to defaults` (confirmation required) for safe rollback.
* Backup and restore (full SQLite backups include personalized FSRS-6 parameter sets; restoring clears cached schedulers immediately; individual deck JSON exports exclude parameter sets).
* Application information.

### 3.4. Visual Guidelines

* Prioritize readability.
* Avoid unnecessary animations.
* Keep navigation consistent.
* Provide clear empty states.
* Provide clear error states.
* Support keyboard navigation.
* Avoid blocking the JavaFX Application Thread with expensive operations.
* Use background tasks for file processing, NLP, and database operations where appropriate.
* Follow JavaFX accessibility best practices.

## 4. Data Management and Portability

### 4.1. Import Formats

Required:

* CSV.
* JSON.

Optional:

* Anki `.apkg`.

Import requirements:

* Validate files before modifying the database.
* Preview import results.
* Detect malformed records.
* Report skipped and rejected records.
* Prevent accidental duplicate imports where possible.
* Use transactions for atomic imports.
* Never silently overwrite existing user data.

### 4.2. Anki Importer

An `.apkg` importer may:

1. Inspect the archive.
2. Extract its contents into a temporary directory.
3. Read the embedded SQLite collection.
4. Parse notes, cards, templates, and scheduling history where supported.
5. Convert supported fields into SenkoJE entities.
6. Report unsupported structures.
7. Import validated data.

Do not assume all Anki note types can be converted losslessly.

Preserve the original source archive when users request it.

### 4.3. Export

Support:

* Individual deck JSON export.
* CSV vocabulary export.
* Full database backup.

### 4.4. Backup and Restore

Requirements:

* Provide one-click backup.
* Provide one-click restore.
* Validate backup files.
* Verify database integrity after restore.
* Create a safety backup before replacing the current database.
* Handle interrupted operations safely.

Do not simply copy an actively written SQLite database file without accounting for SQLite journal or WAL state.

Use SQLite's online backup mechanism or an equivalent safe backup procedure.

## 5. Japanese Language Processing

### 5.1. Kuromoji

Use Kuromoji for offline Japanese morphological analysis.

Supported capabilities:

* Tokenization.
* Part-of-speech extraction.
* Reading extraction.
* Furigana assistance.
* Token-level inspection.

### 5.2. Furigana

Requirements:

* Display readings above appropriate Kanji segments.
* Preserve original text.
* Handle punctuation.
* Handle mixed Kanji and Kana.
* Handle conjugated words.
* Allow users to correct ambiguous readings.

Do not claim perfect Furigana generation for all Japanese text.

### 5.3. Dictionary Data

Dictionary integration is a separate concern from tokenization.

Any bundled dictionary must:

* Work offline.
* Have documented provenance.
* Have a compatible redistribution license.
* Include attribution where required.
* Be stored separately from application code where appropriate.

Pitch accent information must come from a verified source that explicitly provides pitch accent data.

Do not infer pitch accent from Kuromoji alone.

### 5.4. Japanese Conjugation Engine

The offline conjugation engine (`com.senkoje.domain.conjugation`) conjugates Japanese verbs and adjectives in parallel for both surface form (preserving Kanji stems and changing only okurigana) and Hiragana reading.

Supported word classes (`WordClass`):

* `GODAN`: Group 1 verbs across all nine endings (`う く ぐ す つ ぬ ぶ む る`), including mandatory exceptions (`行く` te/ta/tara, `ある` plain negative `ない`/`なかった`, `問う`/`請う` u-onbin `問うて`/`問うた`/`問うたら`, and honorific godan verbs `いらっしゃる`, `おっしゃる`, `くださる`, `なさる`, `ござる` with polite stem `い` and imperative `い`).
* `ICHIDAN`: Group 2 verbs, including the irregular imperative `くれ` for `くれる`.
* `SURU`: Standalone `する` and `noun + する` compounds (for example `勉強する`).
* `KURU`: `来る` / `くる` (and compounds ending in `来る` / `くる`), shifting readings across `く`, `こ`, and `き` while preserving Kanji `来`.
* `I_ADJECTIVE`: i-adjectives, including the `いい` / `良い` exception switching to the `よ` stem in inflected forms (`よくない`, `よかった`, `よくて`, `よければ`, `よかったら`).
* `NA_ADJECTIVE`: na-adjective stems (for example `静か`, `元気`).

Supported conjugation forms (`ConjugationForm`) and drill scope separation:

* Full engine support (`ConjugationForm.supportedForms(WordClass)`):
  * Verbs support 19 forms: the 17 drill forms (`POLITE_PRESENT`, `POLITE_NEGATIVE`, `POLITE_PAST`, `POLITE_PAST_NEGATIVE`, `PLAIN_NEGATIVE`, `PLAIN_PAST`, `PLAIN_PAST_NEGATIVE`, `TE_FORM`, `POTENTIAL`, `PASSIVE`, `CAUSATIVE`, `CAUSATIVE_PASSIVE`, `VOLITIONAL`, `IMPERATIVE`, `CONDITIONAL_BA`, `CONDITIONAL_TARA`, `DESIRE_TAI`) plus `DICTIONARY` (base dictionary form) and `MASU_STEM` (renyoukei stem, respecting honorific godan `い` stems such as `いらっしゃい` / `ください` and preserving Kanji `来` with reading `き` for `来る`).
  * Adjectives (`I_ADJECTIVE` and `NA_ADJECTIVE`) support 13 forms: the 10 drill forms (`POLITE_PRESENT`, `POLITE_NEGATIVE`, `POLITE_PAST`, `POLITE_PAST_NEGATIVE`, `PLAIN_NEGATIVE`, `PLAIN_PAST`, `PLAIN_PAST_NEGATIVE`, `TE_FORM`, `CONDITIONAL_BA`, `CONDITIONAL_TARA`) plus `DICTIONARY`, `ADVERBIAL` (`く` with the `いい`/`良い` `よ` stem exception for i-adjectives; `に` for na-adjectives), and `PRENOMINAL` (`い` for i-adjectives; `な` for na-adjectives).
  * `NA_ADJECTIVE` `DICTIONARY` stem convention: consistent with `ConjugationTarget` storing na-adjective stems without `だ`/`な` (for example `静か`, `元気`), `DICTIONARY` returns the stored stem with `ConjugationRule.DICTIONARY_BASE`.
* Conjugation Drill v1 scope (`ConjugationForm.drillForms(WordClass)` / `ConjugationForm.allDrillForms()` / `isDrillForm()`):
  * Preserves the exact 17 verb forms and 10 adjective forms exposed in the Conjugation Drill UI checklist; generator-only forms (`DICTIONARY`, `MASU_STEM`, `ADVERBIAL`, `PRENOMINAL`) are excluded from the drill setup card.
* Pure-Java chained inflection (`Conjugator.conjugateDesireTai` and `Conjugator.conjugateChained`):
  * Automatically derives intermediate word classes across multi-step inflections: verb + `DESIRE_TAI` transitions to `I_ADJECTIVE` (for example `食べる` -> `食べたくない`, `食べたかった`, `食べたく`), and verb + `POTENTIAL` / `PASSIVE` / `CAUSATIVE` / `CAUSATIVE_PASSIVE` transitions to `ICHIDAN` (for example `書く` -> `書けます`, `来る` -> `来られない`, `勉強する` -> `勉強させられた`). Invalid or empty chains throw `IllegalArgumentException`.

Canonical outputs and accepted answer alternatives (`ConjugationAnswerChecker`):

* Both Kanji-surface and Hiragana answers are accepted by default (or Hiragana-only when Kana-only mode is selected), with optional Romaji tolerance through `ReadingNormalizer`.
* Ichidan and `来る` potential: canonical output is always `られる` (`食べられる`, `来られる`); `ら抜き` forms (`食べれる`, `来れる`) are accepted as alternative answers only and are never produced as canonical.
* Na-adjective negative and conditional forms: canonical outputs use `じゃない`, `じゃないです`, `じゃなかった`, `じゃなかったです`, and `なら`; `ではない`, `じゃありません`, `ではないです`, `ではありません`, `ではなかった`, `じゃありませんでした`, `ではなかったです`, `ではありませんでした`, `ならば`, and `であれば` are accepted as alternative answers.
* I-adjective polite negative forms: canonical outputs use `くないです` and `くなかったです`; `くありません` and `くありませんでした` are accepted as alternative answers (and `よいです` is accepted alongside `いいです`).
* Godan causative-passive: canonical output is `a-stem + せられる`; the shortened `a-stem + される` form is accepted as an alternative for non-`す` endings only (never for `す`-ending verbs such as `話す`).
* Additional documented alternatives: `出来る` alongside `できる` for `する` potential, formal `せよ` alongside `しろ` for `する` imperative, and literary `よ` alongside `ろ` for regular ichidan imperative (excluding `くれる`).

Known limitations of offline word class resolution (`KuromojiWordClassResolver`):

* Classification succeeds only when a term tokenizes in Kuromoji IPADIC to a single known dictionary-form token (`基本形`, or `名詞,形容動詞語幹` for na-adjectives) or a `noun + する` pair.
* Ambiguous inputs always return unsupported (`Optional.empty()`) instead of guessing. No "ends with iru/eru means ichidan" heuristic is used.
* Pure-Kana cross-class homophones (such as `かえる`, `きる`, `いる`, `くる`), cross-class Kanji homographs in IPADIC (such as `過ぎる`, `居る`, `為る`), multi-token phrases, already-conjugated forms, unknown words, and single-Kanji literary suru/zuru verbs (such as `愛する`, `論ずる`) are intentionally reported as unsupported in v1.

#### Conjugation Drill Mode (Japanese Decks Only)

The Conjugation Drill mode (`ConjugationDrillController`, `study-conjugation-pane.fxml`) is registered in the Study Workspace mode router and as a dedicated launch tile in Deck Detail for Japanese (`JA`) decks only. When the active learning language or deck is English (`EN`), the mode pill and launch tile are hidden completely.

Capabilities:

* **Single-deck setup card:** Grouped conjugation form checklist (`Polite`, `Plain`, `Te / Conditional`, `Potential / Passive / Causative`, `Other`), question count (`10`, `20`, `All`), card scope (`ALL_ACTIVE`, `FSRS_DUE`, `STARRED_ONLY`, `UNMASTERED_ONLY`), answer script (`Kanji or Kana` or `Kana only`), and Romaji tolerance toggle initialized from existing typing preferences.
* **Background word-class resolution:** Evaluates every `VOCABULARY` card off the JavaFX Application Thread via `WordClassResolver`, caches results for the session, displays `X eligible / Y unsupported`, and disables Start with an explanation when no eligible cards exist.
* **Interactive drill screen:** Displays the dictionary form with Furigana via `FuriganaView`, card meaning, localized target form badge, and answer input with the `TextInputControl` focus guard (`Enter` to check/advance, `Tab` to reveal one more Kana hint, `Esc` to exit with confirmation once at least one question has been answered).
* **Immediate grammar feedback:** Shows canonical answer, documented accepted alternatives, a localized rule explanation keyed by `ConjugationRule` (`conjugation.rule.*`), optional Japanese TTS pronunciation gated by `listActiveVoices(JA)`, and an `Override: I was right` action.
* **Summary and persistence:** Reports overall score, accuracy per form, skipped unsupported card count, and missed items with a `Retry Missed` action. Persists completed sessions only to `practice_sessions` (`study_mode = 'CONJUGATION'`, `prompt_direction = 'DICTIONARY_TO_FORM'`) without writing FSRS reviews or `card_learn_progress`.

### 5.5. Offline Handwriting Kanji Recognition

SenkoJE includes a pure Java offline handwriting Kanji recognition engine (`HandwritingRecognizer`) powered by the bundled KanjiVG stroke-order dataset (`kanji_strokes.json`).

Capabilities:

* Fully offline geometric matching with no network calls or external native dependencies.
* Aspect-ratio-preserving bounding-box normalization into the 109x109 KanjiVG coordinate space, keeping single-stroke and thin inputs (such as `一`, `乙`, and vertical strokes like `丨`) geometrically stable.
* Ranked `RecognitionCandidate` results with similarity scores normalized to `[0.0, 1.0]`.
* Lazy one-time initialization through the shared `OfflineKanjiDatasetService` instance without parsing `kanji_strokes.json` more than once.

Known limitations:

* **Jouyou Kanji set only:** Recognition candidates come exclusively from the 2,136 Jouyou Kanji included in `kanji_strokes.json`. Non-Jouyou Kanji, Kana, and Latin symbols are not indexed as targets.
* **Stroke-count tolerance:** Candidates are filtered to within `+-2` strokes of the input stroke count by default (configurable), with a score bonus for exact stroke-count matches. Severely merged or split strokes outside this window will not match the target Kanji.
* **Stroke-order tolerance:** Alignment combines Damerau-Levenshtein sequence dynamic programming (with skip/insert and adjacent-swap transitions) with order-independent minimum-cost stroke matching. Swapping two strokes (adjacent or non-adjacent) still recovers the target Kanji while preserving a slight ranking preference for standard KanjiVG stroke order. Reversing the drawing direction of individual strokes is penalized because stroke direction vectors are scored.
* **Background execution:** First-use feature precomputation and recognition calls must be executed off the JavaFX Application Thread via `BackgroundTaskExecutor`.

Handwriting Kanji Search UI (`HandwritingInputPane`):

* Reuses the shared `StrokeDrawingSurface` drawing surface and Dark/Light canvas theme tokens from `KanjiPracticeCanvas` with `Undo stroke`, `Clear`, and a live candidate strip of up to 10 Jouyou Kanji chips updated via debounced background recognition with stale-generation cancellation.
* Exposed exclusively in Japanese (`JA`) learning mode via:
  * **Dictionary Kanji tab:** `Draw` toggle button next to the search field (inserts clicked candidate into the search field and runs search), plus a `Draw` tab alongside the multi-radical picker inside `KanjiRadicalPickerPane` (opens `KanjiDetailDialog`).
  * **Radicals screen:** `Draw` tab alongside Study Radicals and Overview (opens `KanjiDetailDialog` for clicked candidates).
* Keyboard shortcuts: `Ctrl+Z` (or `Cmd+Z` on macOS) undoes the last stroke outside text inputs; `Esc` closes the handwriting pad or returns to the primary tab.
