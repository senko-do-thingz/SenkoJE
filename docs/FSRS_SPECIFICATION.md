# FSRS-6 Scheduling Engine Specification - SenkoJE

## 1. Algorithm Selection

FSRS-6 is the only supported scheduling algorithm in SenkoJE.

Do not implement SM-2 as an alternative.

Use a verified FSRS-6 implementation or a carefully validated Java port of the reference algorithm.

The implementation must preserve algorithm compatibility, parameter definitions, rating mappings, scheduling behavior, and memory state transitions.

Do not invent scheduling formulas or modify algorithm parameters without a documented reason.

## 2. Core Concepts

FSRS uses three core memory concepts:

* Stability: how long a memory remains relatively stable.
* Difficulty: estimated difficulty of remembering an item.
* Retrievability: estimated probability of recalling an item at a given time.

Card ratings:

| Rating | Value | Meaning |
| ----- | ----- | ----- |
| Again | 1 | Failed recall |
| Hard | 2 | Difficult recall |
| Good | 3 | Successful recall |
| Easy | 4 | Very easy recall |

## 3. Review States

Supported states:

* `NEW`
* `LEARNING`
* `REVIEW`
* `RELEARNING`

The FSRS scheduler must determine valid transitions.

Do not manually change card states in JavaFX controllers.

## 4. Scheduling Configuration

Provide configurable settings:

| Setting | Purpose |
| ----- | ----- |
| Desired retention | Target recall probability |
| Maximum interval | Upper scheduling limit |
| Learning steps | Short-term learning intervals |
| Relearning steps | Recovery intervals after forgetting |
| New cards per day | Daily introduction limit |
| Maximum reviews per day | Daily review limit |
| Enable fuzzing | Spread due dates where supported |

Initial desired retention may default to `0.90`, but must remain configurable.

The application must document that desired retention affects workload and scheduling intervals.

## 5. FSRS Parameters

* Store algorithm parameters with an explicit version.
* Store the FSRS algorithm version used for each scheduling operation.
* Provide safe default parameters.
* Do not silently replace parameters during upgrades.
* Support future parameter optimization only after sufficient review history exists.
* Parameter optimization must never overwrite user data without confirmation.

## 6. Scheduling Requirements

The scheduler must:

1. Receive the current review state.
2. Receive the user's rating.
3. Determine elapsed time.
4. Calculate the next memory state.
5. Calculate the next review interval.
6. Apply configured scheduling limits.
7. Return the new review state.
8. Persist the result transactionally.

All four rating outcomes must have automated tests.

Use deterministic test inputs and reference test vectors to validate the Java implementation.

The scheduler must not depend on the system clock directly. Inject a clock or pass explicit timestamps to make tests reproducible.

## 7. Leech Detection

SenkoJE detects leech cards (cards that are repeatedly forgotten) through a pure domain policy (`LeechPolicy`) evaluated in `ReviewService` inside the same SQLite transaction that persists `review_states` and `review_logs`.

* **Trigger rule:** Applies only when a card in `REVIEW` state is rated `AGAIN` and the updated `lapses` count reaches `leech_threshold`, then repeats every `max(1, leech_threshold / 2)` additional lapses (matching standard SRS tools). Setting `leech_threshold = 0` disables leech detection for that deck.
* **Per-deck actions:**
  * `TAG_ONLY` (default): records `cards.leech_flagged_at` and notifies the study screen so the learner can edit or simplify the card.
  * `SUSPEND`: records `cards.leech_flagged_at` and suspends the card (`cards.suspended = 1`) in the same review transaction, preventing it from being requeued in the active session or future FSRS queues until unsuspended.
* **No effect on FSRS-6 math:** Leech detection never alters FSRS-6 stability, difficulty, retrievability, interval calculation, or parameter weights. `FsrsMath` and `FsrsScheduler` remain strictly unchanged.

## 8. Offline Parameter Optimizer Engine

SenkoJE includes a pure Java, deterministic, 100% offline optimizer engine under `com.senkoje.domain.fsrs.optimizer` that fits the 21 FSRS-6 weights (`w0` to `w20`) to a user's historical review timeline without external machine learning dependencies.

### 8.1 Sequence Preparation

* Inputs are `ReviewHistoryItem` records containing card ID, explicit review timestamp, rating, and optional prior card state.
* `ReviewSequenceBuilder` groups reviews by card ID in deterministic ascending order and sorts each card chronologically.
* Elapsed intervals (`deltaDays`) are recomputed strictly from timestamps via `FsrsMath.elapsedDays`; stored `elapsed_days` values are never trusted.
* Cards with incomplete history (first recorded review not starting from `NEW`, or a subsequent `NEW` state appearing mid-history) and cards with fewer than 2 reviews are dropped.
* Every review after a card's first review produces a training sample `(historyPrefix, deltaDays, actualRecall)` where `actualRecall` is `0` for `AGAIN` and `1` for `HARD`, `GOOD`, or `EASY`.
* Same-day reviews (`deltaDays < 1.0`) are preserved and modeled via the FSRS-6 short-term stability formula (`w17`, `w18`, `w19`) directly through `FsrsMath`.

### 8.2 Loss Function and Evaluation Metrics

* `FsrsLossFunction` computes binary cross-entropy between the FSRS-6 predicted retrievability (`FsrsMath.retrievability` using decay `w20`) and actual binary recall, clamping probabilities to `[1e-7, 1 - 1e-7]` for numerical safety.
* Every FSRS-6 state transition (`initialMemoryState`, `nextMemoryState`, `retrievability`) is delegated directly to `FsrsMath`; no FSRS-6 equations are duplicated.
* Calibration quality is measured by 20-bin RMSE (`RMSE(bins)`) grouped by predicted retrievability on the validation split.
* Training includes L2 regularization toward the default FSRS-6 weights (`default strength = 1e-4`) to prevent overfitting on smaller review histories; reported validation log loss and RMSE remain unregularized.

### 8.3 Optimization Algorithm and Gradients

* `FsrsOptimizer` uses Adam (`beta1 = 0.9`, `beta2 = 0.999`, `epsilon = 1e-8`) with cosine learning rate annealing, configurable epochs (default `5`), target mini-batch size (default `512` reviews), initial learning rate (default `0.04`), and deterministic shuffling with a fixed seed (default `42`).
* Cards are split deterministically 80/20 by card ID into training and validation sets. The optimizer retains the epoch parameters achieving the lowest validation log loss.
* Gradients are computed via central finite differences (`h = 1e-5`, falling back to valid one-sided differences at parameter bounds) over linear-time card-sequence passes, paired with the exact analytic L2 penalty derivative. This preserves `FsrsMath` as the single source of truth while optimizing 10,000 reviews in under 1 second on a typical laptop.
* Cooperative cancellation (`BooleanSupplier`) and monotonic progress reporting (`DoubleConsumer`) allow background execution without blocking the UI thread.

### 8.4 Parameter Bounds Source

* `FsrsParameterBounds` clamps all 21 weights after every optimizer update using the official open-source FSRS-6 reference bounds:
  * `open-spaced-repetition/py-fsrs` v6.3.5 (`fsrs/scheduler.py`: `LOWER_BOUNDS_PARAMETERS`, `UPPER_BOUNDS_PARAMETERS`).
  * `open-spaced-repetition/fsrs-rs` v7.0.0 (`src/parameter_clipper_v6.rs`: `clip_fsrs6_parameters`, with `S_MIN = 0.001`, `INIT_S_MAX = 100.0`, `D_MIN = 1.0`, `D_MAX = 10.0`, static upper cap `2.0` for `w17`/`w18`, and `w19 >= 0.0`).
* All bounds strictly preserve `FsrsParameters` invariants (`w0..w3 >= 0.001 > 0` and `w20 >= 0.1 > 0`), and `NaN` values fall back to default weights before clamping.

### 8.5 Acceptance Rule and Limitations

* Minimum data threshold: at least `1000` eligible training reviews and `100` valid cards (`FsrsOptimizer.MIN_TRAINING_REVIEWS`, `FsrsOptimizer.MIN_CARDS`). Below this threshold, the engine returns `OptimizationResult.Status.INSUFFICIENT_DATA` without fitting.
* Acceptance threshold: an optimization result is marked `accepted = true` only when validation log loss improves by at least `1%` relative (`(before - after) / before >= 0.01`).
* Parameter version strings (for example `fsrs-6-user-<language>-<yyyyMMddHHmmss>`) are constructed by the caller and passed into the engine.
* Limitations:
  * Non-FSRS practice modes (such as Conjugation Drill and Sentence Listening) do not write FSRS review logs and are excluded from optimization.
  * Because `FsrsParameterBounds` uses static upper caps for `w17` and `w18` (`2.0`) rather than dynamic relearning-step caps, callers with atypical multi-step relearning schedules rely on `FsrsMath` clamping for stability safety.
  * Optimization reflects past review habits only; users should review validation metrics before activating fitted parameters.

## 9. Per-Language Active Parameters and Rollback

SenkoJE isolates personalized FSRS-6 parameter sets per learning language (`JA` and `EN`) so Japanese and English review histories never cross-contaminate scheduling weights.

### 9.1 Storage and Default Fallback

* Personalized parameter sets are persisted in `fsrs_parameter_sets` (`V16`) with `weights` serialized as 21 comma-separated doubles in `Locale.ROOT` full IEEE-754 precision.
* The default parameter set (`fsrs-6-default-v1`) is never stored in `fsrs_parameter_sets`. When no row has `is_active = 1` for a given `target_language`, `FsrsSchedulerProvider` resolves `FsrsParameters.defaults()`.
* A partial unique index (`idx_fsrs_parameter_sets_active` on `target_language WHERE is_active = 1`) enforces at most one active parameter set per learning language at the database level.

### 9.2 Runtime Resolution and Audit Trail

* `FsrsSchedulerProvider` caches one `FsrsScheduler` per `TargetLanguage` (`JA`, `EN`) with synchronized miss-load and invalidation so activation changes never serve stale weights.
* `ReviewService` resolves the active `FsrsScheduler` by the reviewed card's deck `target_language` for both `previewReview` and `submitReview`.
* Every persisted row in `review_logs.parameter_version` records the exact `parameter_version` of the `FsrsScheduler` that computed that review (`fsrs-6-default-v1` or `fsrs-6-user-<ja|en>-<yyyyMMddHHmmss>`).
* `StatisticsService` also resolves active language parameters through `FsrsSchedulerProvider` so current retrievability histograms use the active `w20` decay and the Statistics screen displays the active `parameter_version`.

### 9.3 Optimization Workflow, Activation, and Rollback

* `FsrsOptimizationService` streams `ReviewHistoryItem` records filtered by `decks.target_language`, runs `FsrsOptimizer` off the JavaFX Application Thread with cooperative cancellation and progress callbacks, and persists an inactive row (`is_active = 0`) only when optimization completes with `accepted == true`.
* Activation (`activate(id)`) runs inside a single SQLite transaction that deactivates any previously active row for the same language before activating the target row, then invalidates `FsrsSchedulerProvider` for that language. The new weights take effect on the very next review without restarting the application.
* Learners can roll back at any time by activating an older saved entry from the History list or clicking `Reset to defaults` (`deactivateAllForLanguage` + cache invalidation), with explicit confirmation before changing active scheduling weights.
* Full SQLite backups (`SqliteBackupService` via `VACUUM INTO`) automatically include `fsrs_parameter_sets`; restoring a backup invalidates all cached schedulers immediately. Individual deck JSON exports intentionally exclude `fsrs_parameter_sets`.
