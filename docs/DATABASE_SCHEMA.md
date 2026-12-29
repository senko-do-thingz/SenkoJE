# Database Schema Specification - SenkoJE

## 1. Database Location

Use the operating system's application data directory.

Windows:

```text
%APPDATA%/SenkoJE/senkoje.db
```

macOS:

```text
~/Library/Application Support/SenkoJE/senkoje.db
```

Linux:

```text
~/.local/share/SenkoJE/senkoje.db
```

Never store the production database inside the installation directory or application JAR.

## 2. Database Tables

### 2.1. decks

| Column | Type | Description |
| ----- | ----- | ----- |
| id | INTEGER | Primary key |
| title | TEXT | Deck name |
| target_language | TEXT | JA / EN |
| definition_language | TEXT | vi / en |
| level | TEXT | JLPT / CEFR / custom |
| description | TEXT | Description |
| created_at | TEXT | Creation timestamp |
| updated_at | TEXT | Last modification |

### 2.2. deck_settings

| Column | Type | Description |
| ----- | ----- | ----- |
| deck_id | INTEGER | Primary key and foreign key |
| desired_retention | REAL | Target recall probability |
| maximum_interval | INTEGER | Maximum interval in days |
| new_cards_per_day | INTEGER | New card limit |
| maximum_reviews_per_day | INTEGER | Review limit |
| learning_steps | TEXT | Serialized step configuration |
| relearning_steps | TEXT | Serialized step configuration |
| enable_fuzzing | INTEGER | Boolean |
| leech_threshold | INTEGER | Lapses before flagging a card as a leech (0-99, 0 disables; default 8, added in V15) |
| leech_action | TEXT | Action when leech triggers: `TAG_ONLY` or `SUSPEND` (default `TAG_ONLY`, added in V15) |

Settings must be validated before persistence.

### 2.3. cards

| Column | Type | Description |
| ----- | ----- | ----- |
| id | INTEGER | Primary key |
| deck_id | INTEGER | Foreign key |
| card_type | TEXT | VOCABULARY / PHRASE / GRAMMAR |
| term | TEXT | Main content |
| reading | TEXT | Reading or pronunciation |
| meaning | TEXT | Primary definition |
| part_of_speech | TEXT | Part of speech |
| level | TEXT | Proficiency level |
| extra_data | TEXT | Optional structured JSON |
| notes | TEXT | Personal notes |
| suspended | INTEGER | Suspension flag |
| starred | INTEGER | Starred flag (0/1, added in V12) |
| leech_flagged_at | TEXT | ISO-8601 UTC timestamp when flagged as a leech, nullable (added in V15) |
| created_at | TEXT | Creation timestamp |
| updated_at | TEXT | Modification timestamp |

### 2.4. card_meanings

| Column | Type | Description |
| ----- | ----- | ----- |
| id | INTEGER | Primary key |
| card_id | INTEGER | Foreign key |
| language_code | TEXT | vi / en |
| meaning | TEXT | Definition |
| display_order | INTEGER | Display position |

### 2.5. card_examples

| Column | Type | Description |
| ----- | ----- | ----- |
| id | INTEGER | Primary key |
| card_id | INTEGER | Foreign key |
| sentence | TEXT | Original sentence |
| translation | TEXT | Translation |
| translation_language | TEXT | vi / en |
| display_order | INTEGER | Display position |

### 2.6. review_states

One current scheduling state per card.

| Column | Type | Description |
| ----- | ----- | ----- |
| card_id | INTEGER | Primary key and foreign key |
| state | TEXT | NEW / LEARNING / REVIEW / RELEARNING |
| stability | REAL | FSRS stability |
| difficulty | REAL | FSRS difficulty |
| step | INTEGER | Learning step, nullable |
| due_at | TEXT | Next review timestamp |
| last_reviewed_at | TEXT | Last review timestamp |
| scheduled_days | REAL | Previous scheduled interval |
| elapsed_days | REAL | Previous elapsed interval |
| repetitions | INTEGER | Total review count |
| lapses | INTEGER | Failed review count |
| updated_at | TEXT | Last state update |

### 2.7. review_logs

Immutable history of completed reviews.

| Column | Type | Description |
| ----- | ----- | ----- |
| id | INTEGER | Primary key |
| card_id | INTEGER | Foreign key |
| session_id | INTEGER | Associated study session |
| rating | INTEGER | 1-4 |
| reviewed_at | TEXT | Review timestamp |
| response_time_ms | INTEGER | Time spent answering |
| previous_state | TEXT | State before review |
| next_state | TEXT | State after review |
| previous_stability | REAL | Previous stability |
| next_stability | REAL | New stability |
| previous_difficulty | REAL | Previous difficulty |
| next_difficulty | REAL | New difficulty |
| elapsed_days | REAL | Actual elapsed time |
| scheduled_days | REAL | Computed interval |
| algorithm_version | TEXT | FSRS version |
| parameter_version | TEXT | Parameter set identifier |

Review logs must not be deleted when a card's scheduling state changes.

Deleting a card may remove its associated records through explicit cascade rules, with confirmation.

### 2.8. study_sessions

| Column | Type | Description |
| ----- | ----- | ----- |
| id | INTEGER | Primary key |
| deck_id | INTEGER | Associated deck, nullable |
| started_at | TEXT | Start timestamp |
| completed_at | TEXT | End timestamp |
| cards_reviewed | INTEGER | Number of completed reviews |
| duration_seconds | INTEGER | Session duration |

### 2.9. app_settings

| Column | Type | Description |
| ----- | ----- | ----- |
| setting_key | TEXT | Primary key |
| setting_value | TEXT | Stored value |
| updated_at | TEXT | Last modification |

Stores:

* Interface language.
* Theme.
* TTS settings.
* Global preferences.
* Window preferences.
* Other non-sensitive local configuration.

### 2.10. practice_sessions

Tracks non-FSRS practice sessions (Free Flashcards, Learn, Test, Match, Conjugation Drill, and Sentence Listening) separately from FSRS-6 review history (`study_sessions` and `review_logs`). Introduced in `V12` and rebuilt in `V14` to extend the `study_mode` and `prompt_direction` CHECK constraints.

| Column | Type | Description |
| ----- | ----- | ----- |
| id | INTEGER | Primary key (AUTOINCREMENT) |
| deck_id | INTEGER | Foreign key referencing `decks(id)` with `ON DELETE SET NULL`, nullable |
| target_language | TEXT | `JA` / `EN` |
| study_mode | TEXT | `FREE_FLASHCARD`, `LEARN`, `TEST`, `MATCH`, `CONJUGATION`, `LISTENING` |
| card_scope | TEXT | `FSRS_DUE`, `ALL_ACTIVE`, `STARRED_ONLY`, `UNMASTERED_ONLY` |
| prompt_direction | TEXT | `TERM_TO_MEANING`, `MEANING_TO_TERM`, `TERM_TO_READING`, `AUDIO_TO_TERM`, `DICTIONARY_TO_FORM`, `AUDIO_TO_SENTENCE`, `AUDIO_TO_MEANING` |
| total_items | INTEGER | Total items practiced (>= 0) |
| correct_items | INTEGER | Items answered correctly (>= 0) |
| score_percent | REAL | Score percentage in `[0.0, 100.0]` |
| duration_ms | INTEGER | Session duration in milliseconds (>= 0) |
| started_at | TEXT | Start timestamp (ISO-8601 UTC) |
| completed_at | TEXT | Completion timestamp (ISO-8601 UTC) |

Indexes on `practice_sessions`:

* `idx_practice_sessions_lang_completed` on `(target_language, completed_at)`
* `idx_practice_sessions_deck_mode` on `(deck_id, study_mode)`
* `idx_practice_sessions_match_best` on `(deck_id, study_mode, duration_ms)`

### 2.11. fsrs_parameter_sets

Stores per-language personalized 21-weight FSRS-6 parameter sets produced by the offline optimizer or manual import, along with validation metrics and activation state. Introduced in `V16`. Default FSRS-6 weights (`fsrs-6-default-v1`) are never stored in this table; having no active row (`is_active = 1`) for a language means that language uses `FsrsParameters.defaults()`.

| Column | Type | Description |
| ----- | ----- | ----- |
| id | INTEGER | Primary key (AUTOINCREMENT) |
| target_language | TEXT | `JA` / `EN` |
| parameter_version | TEXT | Unique version identifier (for example `fsrs-6-user-ja-20260501120000`) |
| weights | TEXT | 21 comma-separated doubles formatted in `Locale.ROOT` with full precision |
| source | TEXT | `OPTIMIZED` or `MANUAL_IMPORT` |
| review_count | INTEGER | Eligible training review count (>= 0) |
| card_count | INTEGER | Eligible card count (>= 0) |
| log_loss_before | REAL | Validation log loss before optimization, nullable |
| log_loss_after | REAL | Validation log loss after optimization, nullable |
| rmse_before | REAL | 20-bin validation RMSE before optimization, nullable |
| rmse_after | REAL | 20-bin validation RMSE after optimization, nullable |
| is_active | INTEGER | Activation flag (`0` or `1`, default `0`) |
| created_at | TEXT | Creation timestamp (ISO-8601 UTC) |

Indexes on `fsrs_parameter_sets`:

* `idx_fsrs_parameter_sets_active` (partial unique index): `ON fsrs_parameter_sets(target_language) WHERE is_active = 1` (enforces at most one active parameter set per learning language)
* `idx_fsrs_parameter_sets_lang_created`: `ON fsrs_parameter_sets(target_language, created_at DESC)` (supports recent history queries per language)

## 3. Database Constraints

Mandatory requirements:

* Enable SQLite foreign keys for every connection.
* Use prepared statements.
* Use transactions for multi-table operations.
* Add indexes for common filtering and scheduling queries.
* Enforce unique constraints where logically necessary.
* Validate JSON before storing structured data.
* Avoid unnecessary denormalization.
* Never execute SQL from JavaFX controllers.

Foreign key enforcement must be enabled and verified on every database connection.

## 4. Recommended Indexes

```sql
-- Tạo chỉ mục tối ưu tốc độ truy vấn thẻ theo bộ thẻ và loại thẻ
CREATE INDEX idx_cards_deck_id
ON cards(deck_id);

CREATE INDEX idx_cards_type
ON cards(card_type);

CREATE INDEX idx_cards_deck_leech
ON cards(deck_id, leech_flagged_at);

-- Tạo chỉ mục tối ưu truy vấn lịch ôn tập FSRS-6
CREATE INDEX idx_review_due
ON review_states(due_at);

CREATE INDEX idx_review_state
ON review_states(state);

-- Tạo chỉ mục tối ưu thống kê lịch sử học tập
CREATE INDEX idx_review_logs_card_date
ON review_logs(card_id, reviewed_at);

CREATE INDEX idx_review_logs_date
ON review_logs(reviewed_at);
```

## 5. Database Migrations

Use Flyway.

Migration files:

```text
src/main/resources/db/migration/
    V1__create_core_schema.sql
    V2__add_card_content_tables.sql
    V3__add_fsrs_review_history.sql
    V4__add_study_sessions.sql
    V5__add_application_settings.sql
    V6__add_kanji_cache.sql
    V7__add_offline_dictionary.sql
    V8__add_installed_curriculum_packs.sql
    V9__add_dictionary_online_cache.sql
    V10__add_radical_progress.sql
    V11__expand_kanji_cache_metadata.sql
    V12__add_starred_and_practice_tables.sql
    V13__add_deck_folders.sql
    V14__extend_practice_modes.sql
    V15__add_leech_detection.sql
    V16__add_fsrs_parameter_sets.sql
```

Migration notes:

* `V14__extend_practice_modes.sql` rebuilds `practice_sessions` via a temporary table (`practice_sessions_new`), explicit column-list copy, table swap, and recreation of all three indexes because SQLite does not support altering `CHECK` constraints in place. No foreign keys reference `practice_sessions`.
* `V15__add_leech_detection.sql` adds `leech_threshold` (`DEFAULT 8`, `CHECK (leech_threshold BETWEEN 0 AND 99)`) and `leech_action` (`DEFAULT 'TAG_ONLY'`, `CHECK (leech_action IN ('TAG_ONLY', 'SUSPEND'))`) to `deck_settings`, adds nullable `leech_flagged_at` to `cards`, and creates `idx_cards_deck_leech` on `(deck_id, leech_flagged_at)`. Leech state is per-learner review metadata: it is reset to `NULL` on duplicated cards and is intentionally excluded from deck JSON exports.
* `V16__add_fsrs_parameter_sets.sql` creates `fsrs_parameter_sets` with CHECK constraints for `target_language` (`JA`, `EN`), `source` (`OPTIMIZED`, `MANUAL_IMPORT`), non-negative counts, and `is_active` (`0`, `1`), plus partial unique index `idx_fsrs_parameter_sets_active` and history index `idx_fsrs_parameter_sets_lang_created`. Parameter sets are included automatically in full SQLite database backups (`VACUUM INTO`) and intentionally excluded from individual deck JSON exports.

The actual migration sequence must match the implemented schema.

Never modify a migration that has already been released to users.

Always create a new migration for schema changes.
