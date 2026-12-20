# VoidFit

**An open-source, ad-free, Material 3 Android nutrition & fitness tracker built for full MyFitnessPal parity — with a deterministic offline math engine, bidirectional Health Connect sync, and strictly optional BYOK AI.**

[![License: AGPL-3.0-or-later](https://img.shields.io/badge/License-AGPL--3.0--or--later-blue.svg)](LICENSE)
![Platform](https://img.shields.io/badge/platform-Android%208.0%2B%20(API%2026)-3ddc84)
![Kotlin](https://img.shields.io/badge/Kotlin-2.0-7f52ff)
![Compose](https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285f4)

---

## Overview

VoidFit is a complete calorie, macro, and fitness tracker that runs entirely on your device. No accounts, no ads, no telemetry, no subscription tiers — every MyFitnessPal Free, Premium, and Premium+ capability is implemented as first-class open-source code.

Food search, barcode scanning, label OCR, meal planning, grocery aggregation, fasting timers, TDEE adaptation, and analytics all run through unit-tested offline algorithms. There are no external servers and no API keys required to use the app.

---

## Architecture principles

**1. Offline-first.** Your diary, goals, recipes, and photos live in a local Room database. Network access is only used for optional packaged-food lookups (Open Food Facts) and the optional AI layer. Every feature degrades cleanly to offline behaviour.

**2. Deterministic math-first.** All nutrition and energy calculations live in `:core:domain` — a **pure JVM Kotlin module with zero Android dependencies**. That means the entire engine is validated by fast JVM unit tests, with no emulator and no device. This covers:

| Engine | Responsibility |
|---|---|
| `EnergyCalculator` | Mifflin-St Jeor, Katch-McArdle, Schofield (minors), Harris-Benedict revised, TDEE, BMI, Deurenberg body fat |
| `GoalCalculator` | Calorie targets, weekly rate presets, target-weight/date solving, safety floors, pace warnings |
| `MacroCalculator` | % ↔ gram targets, protein-first splits, per-day cycling, per-meal targets, net carbs |
| `AdaptiveTdee` | EWMA trend weight, least-squares trend slope, observed-TDEE check-in with compliance gating |
| `DiaryCalculator` | Exercise-credit modes, per-day targets, meal rollups, adherence, streaks |
| `MealPlanSolver` | Deterministic coordinate-descent meal planner with diet/allergen filters and capacity-aware repeat limits |
| `RecipeCalculator` | Raw-weight to cooked-yield portioning, per-serving and per-100 g nutrition |
| `GroceryListBuilder` | Unit-normalised ingredient aggregation grouped by aisle |
| `FoodSearchRanker` | BM25 ranking plus Levenshtein typo fallback |
| `VoiceFoodParser` | Regex/token natural-language logging ("200g boiled rice and 2 eggs") |
| `NutritionLabelParser` | On-device OCR text → structured nutrients, with kJ conversion and drift detection |
| `FastingCalculator` | Protocol timers, metabolic stages, streaks, diary integration |
| `ExerciseCalculator` | MET cardio, strength volume estimates, 1RM, step conversion |
| `UnitConverter` | Mass/volume/count with explicit density and per-count resolution |
| `FoodAnalysis` | Deterministic nutrient rankings, weekly digest, rule-based coach |
| `DataExporter` | Versioned JSON backup plus spreadsheet-ready CSV |

**3. Strictly optional BYOK AI.** AI is **disabled by default**. When enabled, it sits behind a pluggable `AiProvider` interface pointing at any OpenAI-compatible endpoint (OpenRouter, Gemini, NVIDIA NIM, OpenAI, local Ollama). AI output **never writes to the database directly** — it returns strict JSON, is matched against the local food database, and is presented in an editable confirmation sheet before anything is saved. Turning AI off never removes a feature; every AI path has a deterministic fallback.

---

## Tech stack

- **Language:** Kotlin 2.0, Coroutines, Flow, Kotlinx Serialization, Kotlinx Datetime
- **UI:** Jetpack Compose + **Material 3** (Material You dynamic colour, dark/light/AMOLED themes, predictive back)
- **Architecture:** Clean Architecture, MVI/MVVM, pure-Kotlin domain module
- **Storage:** Room (SQLite with an **FTS4** full-text index), DataStore, Keystore-encrypted secrets
- **DI:** Hilt (KSP, no KAPT)
- **Networking:** Ktor Client
- **Camera & scanning:** CameraX + ZXing for offline barcodes, ML Kit on-device OCR for labels
- **Health & background:** Health Connect client, WorkManager
- **Build:** Gradle Kotlin DSL, centralized version catalog, KSP
- **Minimum:** Android 8.0 (API 26) · **Target:** API 35

---

## Roadmap

- [x] **Phase 1 — Project scaffold & pure domain math engine**
  - Gradle Kotlin DSL project, version catalog, Material 3 theme, Hilt/Compose app shell
  - Complete `:core:domain` engine: BMR/TDEE, goal + safety floors, macros (%, grams, per-day cycling, per-meal, net carbs), EWMA adaptive TDEE, meal-plan solver, recipe/grocery math, BM25 + fuzzy food ranking, voice parser, nutrition-label parser, fasting, exercise METs, unit conversion, analytics, CSV/JSON export
  - **307 passing `:core:domain` unit tests**
- [x] **Phase 2 — Database (Room + FTS4), seed data & food pipeline**
  - Full Room schema (18 entities / 19 tables) with KSP schema export and a clean bidirectional mapper layer onto `:core:domain`
  - **FTS4** full-text index with `unicode61 remove_diacritics`, kept in sync by insert/update/delete triggers. (Not FTS5: Android's platform SQLite is never compiled with the FTS5 module — `no such module: fts5` — so FTS4 is the only option that works on a real device without shipping a bundled SQLite binary.)
  - **253 verified offline seed foods** covering global staples and Indian foods (roti/phulka/paratha, rice, dal varieties, rajma, chole, paneer, curd, ghee, poha, upma, idli, dosa, sambar, sattu, besan, soy chunks, tofu, and more), validated by an Atwater energy cross-check and structural invariants
  - `scripts/build_food_db.py` — stdlib-only Python 3 builder that ingests USDA FoodData Central and IFCT, derives its DDL from Room's own exported schema so the identity hash matches by construction, and emits a pre-populated `food_core.db` with the index pre-built and verified
  - Open Food Facts client (`User-Agent: VoidFit/1.0`) with barcode lookup, text search, serving/100 g normalisation, and automatic cache-on-fetch so repeat scans and searches work fully offline
  - **492 passing unit tests** (307 domain + 126 database + 59 data), plus 41 Python builder tests
- [x] **Phase 3 — Core diary, dashboard, onboarding & scanning**
  - Material 3 app shell: five-tab navigation (Dashboard, Diary, Plans, Progress, More), Material You dynamic colour, light/dark/AMOLED themes, predictive back, and a global quick-add sheet (search, barcode, label OCR, voice log, calories/macros, water, weight)
  - Onboarding wizard with profile stats, BMR formula selection, safety-floored goals, percentage or exact-gram macros, net-carbs mode, exercise credit, per-weekday calorie cycling, and per-meal splits — re-runnable from More without losing non-goal settings
  - Dashboard calorie ring, macro bars with four presets (*Calories & Macros*, *Heart Healthy*, *Carb Conscious*, *Custom*), water widget, streak badge, fasting chip, and weigh-in card
  - Diary with date switching, collapsible meals, timestamps, edit/move/delete, whole-day and per-meal copy, multi-day batch logging, day-specific goal overrides, and quick-add calories/macros
  - Offline FTS4 food search with ranking plus live Open Food Facts search cached for later offline use; Recent/Frequent/Custom/Saved Meals/Recipes tabs
  - Deterministic voice/text quick log (`VoiceFoodParser` → local food index → editable confirmation), full custom-food/saved-meal/recipe CRUD, and a recipe builder with cooked-yield maths
  - CameraX + ZXing barcode scanner (torch, permission flow, local-first then Open Food Facts auto-cache) and on-device ML Kit label OCR that only prefills an editable form — never auto-saves
  - **571 passing unit tests** (307 domain + 126 database + 59 data + 79 app), plus 41 Python builder tests
- [x] **Phase 4 — Exercise, body progress, fasting, analytics & export**
  - Cardio catalog with MET burn estimates, manual overrides, quota-aware strength logger with warm-up exclusion and volume totals, and a per-day steps card that stays out of the workout calorie sum
  - Exercise credit feeds Dashboard and Diary through the `0%`/`50%`/`100%` adjustment, with entry points from the dashboard card, diary day bar, and quick-add sheet
  - Progress tab with a Canvas weight chart (raw weigh-ins, EWMA trend, target line, `7D`/`30D`/`90D`/`All`), body measurements with unit switching and deltas, and a private photo timeline with two-photo compare
  - Fasting presets and custom hours with a live elapsed/remaining ring, editable bounds, history streak/compliance, and a non-blocking diary guard that offers to end the fast
  - Food analysis rankings for calories, protein, carbs, fat, sugar, sodium, saturated fat and fibre over `7D`/`30D`, weekly and monthly digests, rule-based coach insights, and a one-tap adaptive-TDEE goal update
  - SAF JSON backup/restore with validation-before-write, Replace/Merge modes, and a four-sheet CSV ZIP archive
- [x] **Phase 5 — Premium+ meal planner & grocery list**
  - Plans hub with four Material 3 tabs — weekly meal plan, grocery list, recipe library and saved-meal library — plus a preferences sheet for diet style (omnivore, vegetarian, eggitarian, vegan, high-protein, low-carb), allergen exclusions, prep-time cap, meals per day and meal-prep mode
  - Seven-day planner with a day selector, target-vs-planned calorie and macro bars per day, a weekly summary header, and one-tap generation through `MealPlanSolver` against the user's live per-day goals
  - Slot-level editing: swap from the solver's own filtered candidates, scale servings, remove a meal, assign into an empty slot, or re-roll a single day without wiping the rest of the week
  - Solver notices are persisted with the plan and surfaced in an honest Material 3 banner — `PARTIAL` weeks and repeat-cap relaxations are never swallowed
  - Bundled library of **30 starter recipes** covering all six diet styles across breakfast, lunch, dinner and snacks, built exclusively from the 253 seeded `food_*` rows; the idempotent DataStore-flagged seeder verifies every food id before inserting and can be re-run from Plans when the library is empty
  - Meal-prep mode reuses each cooked recipe across a configurable batch window and shows batch totals ("Prep 4 servings on Mon") alongside the plan
  - One-tap log-to-diary for a slot or a whole planned day, with a duplicate-log confirmation guard and the Phase 4 active-fast prompt firing through the normal diary listener
  - Grocery list aggregated from the active plan (including meal-prep serving scaling), normalised to g/kg, grouped by aisle, with check/uncheck and strikethrough, manual items, edit/delete, Clear Checked, and Rebuild from Meal Plan that preserves manual rows unless explicitly cleared
  - **648 passing unit tests** (307 domain + 126 database + 59 data + 156 app), plus 41 Python builder tests
- [x] **Phase 6 — Health Connect bidirectional sync**
  - Full sync centre under More → Health Connect: SDK availability banner with Play Store/settings actions, a per-record-type permission matrix using `PermissionController.createRequestPermissionResultContract()`, and independent toggles for meals, water, body metrics, workout imports, steps, smart-scale weight and background sync
  - Deterministic writes — each diary entry becomes its own `NutritionRecord` with the exact food name, meal type, calories, macros and every logged micronutrient; water, weight, body fat, profile height and calculated BMR map to their native record types, all with stable `clientRecordId`s, monotonic versions and a guaranteed 60-second interval
  - Local deletes propagate to Health Connect by client record id when sync is enabled, while every write hook stays asynchronous so a Room edit can never fail or block on the platform
  - Reads cover exercise sessions, active and total calories, daily steps and optional smart-scale weight/body-fat; VoidFit's own records are filtered by `dataOrigin`, active-calorie windows are attributed to the session they overlap most, total-calorie records that overlap a known window are skipped, and steps keep the strongest source per day instead of summing phone and watch
  - Incremental sync stores one change token per group (`FITNESS`, `BODY`) plus a signature of the record types it covers; a changed grant or toggle triggers a bounded 30-day backfill, an expired token does the same, and `DeletionChange` removes the imported row (recomputing step totals when a contributing record disappears)
  - WorkManager `HiltWorker` runs every 6 hours (1-hour flex, battery-not-low) only while the Background toggle is on, degrades to a foreground/manual sync when the background-read permission is missing, and is cancelled immediately when sync is switched off
  - Health Connect rationale activity explains read scope, write scope and on-device privacy, wired to both `ACTION_SHOW_PERMISSIONS_RATIONALE` and the `VIEW_PERMISSION_USAGE` / `HEALTH_PERMISSIONS` activity alias
  - **709 passing unit tests** (307 domain + 126 database + 59 data + 217 app), plus 41 Python builder tests
- [x] **Phase 7 — Optional BYOK AI layer & final polish**
  - **Off by default, and structurally inert when off.** A master switch in More → AI features gates every enhancement. With it off there is no AI UI anywhere (the More rows still describe the feature, but no screen, sheet or entry point appears), no client is ever constructed, and zero network calls leave the device — the app is byte-for-byte the fully offline Phase 6 build.
  - Encrypted key storage using the **Android Keystore directly**: an AES-256-GCM key generated in the TEE with a fresh IV per write, only ciphertext in a private prefs file, never `EncryptedSharedPreferences` (deprecated). The ciphertext file is excluded from both backup rule sets, because a blob restored from another device's keystore is undecryptable and a silently vanished key is better than a first-launch crash.
  - **Five one-tap presets** — OpenRouter, Google Gemini (OpenAI-compatible), NVIDIA NIM, OpenAI and Local Ollama/Custom — that prefill a base URL and model hints but leave every field editable, plus separate text and vision model ids so photo scan can be enabled independently
  - **Test Connection** reports the real HTTP outcome as a sentence a user can act on: 401 → key rejected, 404 → model id typo, 429 → rate limit or no credit, timeout → wrong URL or flat network, plus the measured latency in ms. It works *before* the master switch is on, which is the only sane order for a "try it, then trust it" flow
  - **`AiProvider` is a transport-free interface in `:core:domain`**; the one HTTP implementation speaks the OpenAI `/chat/completions` dialect on the existing Ktor/OkHttp stack, with 15 s connect / 60 s socket timeouts and a hard per-request ceiling. Every provider failure collapses into an `AiErrorKind` — no raw server body, no stack trace, and the API key only ever travels in a header
  - A tolerant JSON extractor strips markdown fences, leading prose and trailing commentary, and is brace-*and* quote-aware so a food name containing `}` cannot cut the payload in half; a per-item tolerant reader accepts grams as a number, a string or a decimal-comma string and falls back to one serving rather than failing the meal
  - **AI Safety Boundary:** model output never writes to Room. Every AI answer becomes an immutable draft, is matched against the local FTS4 index first, and is then handed to an editable confirmation sheet. A row with a local match logs through `DiaryRepository.logFood`; a row with no match keeps the model's numbers only as a visibly badged *Alternative estimate*, logged via `quickAdd` with `(AI estimate)` in the label so a later diary review can always tell measured data from a guess
  - **(A) Optional AI voice/text logging** — the Phase 3 `VoiceFoodParser` path is untouched and is what runs whenever AI is off or fails; on success the model's breakdown is matched locally and rendered through the same review rows, with a quiet one-line notice on fallback rather than an error
  - **(B) Meal photo scan**, visible only when a vision model is configured — system photo picker, downscaled to 1024 px on the long edge at JPEG quality 82 with power-of-two subsampling during decode, base64 without a data-URI prefix, then the same review sheet
  - **(C) Label OCR stays ML Kit-first, always** — the vision model is offered as a secondary *Parse with Vision AI* action only when the on-device read came up short, and it returns the same `ParsedLabel` type so it prefills the identical editable Custom Food form. Nothing is ever auto-saved
  - **(D) AI coach chat** from Progress and More, fed a compact token-budgeted 14-day JSON summary built entirely from numbers and food names — no profile rows, no identifiers, no keys, every list capped and every number rounded — with a deterministic digest card rendered above the transcript so the screen is useful before any request, a visible not-medical-advice line, and a conversation reset
  - Lint clean (`lintDebug`, 0 errors) after fixing three real findings — two invalid backup exclusions and an unused `Scaffold` padding parameter in the diary — and an R8-minified `assembleRelease` that builds with tightened keep rules for Kotlinx Serialization, Room entities, Health Connect models and the AI wire/enum types
  - **824 passing unit tests** (359 domain + 126 database + 75 data + 264 app), plus 41 Python builder tests

---

## Building from Source

> **Using the app?** You do not need any of this. Download the APK from
> [Releases](https://github.com/AadiVIP/VoidFit/releases) and install it — no
> Android SDK, no manual file downloads.

### Requirements

| Tool | Version | Notes |
| --- | --- | --- |
| JDK | 17 or newer | 21 is what CI and releases are built with |
| Android SDK | Platform 35, Build-Tools 35.x | `ANDROID_HOME` must be set |
| Python | 3.8+ | Only for the food-database builder; stdlib only, no pip installs |

No emulator or physical device is needed to run the tests — every unit test is a
JVM test (the app module's use Robolectric), so the whole gate runs on a headless
box.

### First build

```bash
git clone https://github.com/AadiVIP/VoidFit.git && cd VoidFit

export ANDROID_HOME=/path/to/android-sdk
export JAVA_HOME=/path/to/jdk-21

# 1. Fast check: the domain engine alone. No Android SDK required.
./gradlew :core:domain:test

# 2. Full gate: every module's unit tests, lint, and a debug APK.
./gradlew :core:domain:test testDebugUnitTest lintDebug assembleDebug

# 3. Minified release build (unsigned unless a keystore is configured).
./gradlew assembleRelease

# Or the full local release path: gate, ABI splits, checksums, into dist/.
./scripts/build_release.sh
```

Artefacts:

| Output | Path |
| --- | --- |
| Debug APK | `app/build/outputs/apk/debug/app-debug.apk` |
| Release APKs (unsigned) | `app/build/outputs/apk/release/` |
| Lint report | `app/build/reports/lint-results-debug.html` |
| HTML test reports | `<module>/build/reports/tests/` |

A plain `./gradlew assembleDebug` and `./gradlew assembleRelease` each emit a
**single** APK. Per-ABI release APKs are opt-in — see below.

---

## Signed Local Release Builds

Releases are built and signed **locally**. There is no CI pipeline and no
artefact ever leaves your machine except when you publish it yourself.

### 1. Create a keystore (once, outside the repo)

```bash
keytool -genkeypair -v \
    -keystore ~/keys/voidfit-release.jks \
    -alias voidfit \
    -keyalg RSA -keysize 4096 -validity 10000 \
    -storepass 'your-store-password' \
    -keypass 'your-store-password' \
    -dname "CN=VoidFit, O=VoidFit, C=IN"
```

Store it **outside** the repository — typically `~/keys/`. With a 10,000-day
validity this key outlives every device you own; lose it and you cannot ship an
update to anyone who installed a build signed with it.

### 2. Supply the credentials

Either a gitignored `keystore.properties` in the repo root:

```properties
storeFile=~/keys/voidfit-release.jks
storePassword=your-store-password
keyAlias=voidfit
keyPassword=your-store-password
```

or environment variables, which take precedence:

```bash
export VOIDFIT_KEYSTORE_PATH=~/keys/voidfit-release.jks
export VOIDFIT_STORE_PASSWORD=your-store-password
export VOIDFIT_KEY_ALIAS=voidfit
export VOIDFIT_KEY_PASSWORD=your-store-password
```

Both are gitignored. If **neither** is present the build still succeeds and
produces an **unsigned** APK — a contributor who just cloned the repo gets a
working artefact, not a Gradle configuration failure.

### 3. Build

```bash
./scripts/build_release.sh              # tests + lint, then build
./scripts/build_release.sh --skip-tests # build only
```

The script runs the full verification gate, then builds
`:app:assembleRelease -PabiSplits=true`, which emits three APKs:

| APK | ABIs | Typical size |
| --- | --- | --- |
| `VoidFit-v1.0.0-arm64-v8a.apk` | 64-bit ARM — every phone since ~2017 | ~17 MB |
| `VoidFit-v1.0.0-armeabi-v7a.apk` | 32-bit ARM — older low-end devices | ~13 MB |
| `VoidFit-v1.0.0-universal.apk` | all of the above, one file | ~46 MB |

`x86`/`x86_64` are intentionally **not** shipped: they only exist here because a
couple of dependencies carry emulator slices, and no real device uses them.

Outputs land in `dist/` (gitignored) with an `-unsigned` suffix when signing is
not configured, plus a `SHA256SUMS.txt`:

```bash
sha256sum -c dist/SHA256SUMS.txt   # verify after downloading or moving
```

The script verifies each APK with `apksigner verify` when the tool is on `PATH`
(or in `$ANDROID_HOME/build-tools`), prints exact sizes in MB, and finally prints
the ready-to-run `gh release create v1.0.0 ...` command — **without running it**.
Install and test on a device first; a tag is easy to create and hard to retract.

### Why ABI splits are opt-in

They are gated behind `-PabiSplits=true` (read via
`providers.gradleProperty`, which is configuration-cache safe) precisely so that
`./gradlew assembleDebug` keeps producing one installable `app-debug.apk`. A
developer running the app once does not want to juggle three files.

---

## Running on a device

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

**Android 8.0 (API 26) is the minimum.** Health Connect requires Android 9+ for
the app and Android 14+ for the platform app (see below).

---

## Populating Full USDA + IFCT Food Database

> **Using the app?** Nothing here is needed. The released APK already ships with
> the 253-food database in `assets/db/food_core.db`, prepopulated on first
> launch. This section is only for contributors rebuilding a larger database
> from the raw USDA and IFCT datasets.

The shipped app contains **253 curated, verified foods** — enough to be useful
out of the box, not enough to be complete. The full build path generates a
pre-populated SQLite asset from USDA FoodData Central and the Indian Food
Composition Tables.

### 1. Download the sources

- **USDA FoodData Central** — <https://fdc.nal.usda.gov/download-datasets.html>
  Grab the *Foundation* and *SR Legacy* CSV bundles. SR Legacy is discontinued
  but remains the most complete per-100 g dataset ever published.
- **IFCT 2017** — the Indian Food Composition Tables are distributed as a PDF
  from NIN Hyderabad. Convert the tables you need to CSV yourself; the licence
  does not permit redistribution of the raw PDF, which is why it is not bundled.

Unzip everything into one directory, e.g. `~/fooddata/`:

```
~/fooddata/
  food.csv
  food_nutrient.csv
  nutrient.csv
  food_portion.csv
  ifct.csv            # your own extraction: name,kcal,protein,carbs,fat,...
```

### 2. Build the asset

```bash
# Validate the pipeline against the bundled sample without writing anything
python3 scripts/build_food_db.py --dry-run

# Build the real database
python3 scripts/build_food_db.py \
    --usda ~/fooddata \
    --ifct ~/fooddata/ifct.csv \
    --out core/database/src/main/assets/food_core.db

# Run the builder's own test suite (41 tests, stdlib only)
python3 scripts/test_build_food_db.py
```

The builder derives its DDL from Room's own exported schema
(`core/database/schemas/.../1.json`), so the generated file's identity hash
matches the app's by construction — a mismatch here is the classic cause of
`Room cannot verify the data integrity` at first launch.

It also runs an **Atwater energy cross-check** on every row (4/4/9 kcal per gram
of protein/carb/fat, ±20 % tolerance) and rejects rows with impossible values, so
a bad source row fails the build rather than silently corrupting a user's diary.

### 3. Verify

```bash
./gradlew :core:database:test     # PrepopulatedAssetTest must stay green
```

`PrepopulatedAssetTest` asserts the asset opens, the FTS4 index is populated, a
handful of known foods resolve, and the schema hash matches. **If it fails, do
not ship the asset.**

### Notes

- The database is ~40 MB for full USDA + IFCT. Add it to a Play Asset Delivery
  module if the APK size matters; the app reads it from `assets/` either way.
- Re-running the builder is idempotent — same inputs, same output bytes.
- `scripts/build_food_db.py` uses only the standard library (no pandas, no
  SQLAlchemy) so it runs on any machine with Python 3.8+.

---

## Android Health Connect Setup

VoidFit syncs nutrition, water, body metrics, workouts and steps with Health
Connect **entirely on-device**. Nothing goes to a server.

### Which Android version does what

| Android version | Health Connect availability |
| --- | --- |
| 8.x (API 26–27) | Not available. The More → Health Connect screen explains this. |
| 9–13 (API 28–33) | Needs the **Health Connect app** from the Play Store. VoidFit detects it and offers an install link. |
| 14+ (API 34+) | **Built into the OS.** No separate app; permissions live in Settings → Apps → Health Connect. |

On Android 13 and below, if Health Connect is not installed the sync centre shows
an availability banner with a Play Store action rather than a dead toggle.

### Enabling sync

1. **More → Health Connect**
2. Tap **Grant permissions** — this opens the Health Connect permission sheet
3. Enable the individual toggles you want:
   - **Nutrition** — each diary entry becomes its own `NutritionRecord`
   - **Water** — daily hydration total
   - **Body metrics** — weight, body fat, height, calculated BMR
   - **Workouts** — imports exercise sessions as activities
   - **Steps** — daily step totals, strongest source wins
   - **Smart scale** — optional body-composition import
4. **Background sync** is off by default. Turning it on schedules a WorkManager
   job every 6 hours (1-hour flex, battery-not-low) and degrades to a manual
   foreground sync if the background-read permission is missing

### What syncs, and how conflicts resolve

- **Writes are deterministic.** Every record carries a stable `clientRecordId`,
  a monotonic version and a guaranteed 60-second interval, so Health Connect
  deduplicates instead of accumulating duplicates.
- **VoidFit never imports its own records.** Reads filter by `dataOrigin`.
- **Local deletes propagate** by client record id when sync is enabled. Every
  write hook is asynchronous — a Room edit can never block or fail on the
  platform.
- **Incremental sync** stores one change token per group (`FITNESS`, `BODY`).
  A changed grant or toggle, or an expired token, triggers a bounded 30-day
  backfill rather than a full history walk.

### Troubleshooting

| Symptom | Cause | Fix |
| --- | --- | --- |
| "Health Connect not available" on Android 13 | App not installed | Install it from the Play Store via the banner |
| Permissions granted but nothing imports | Background toggle on, background-read missing | Run a manual sync, or re-grant |
| Duplicate workouts | Second tracker writing the same session | VoidFit keeps the strongest source per day; check the other app |
| Steps look doubled | Phone and watch both reporting | Expected — VoidFit picks one source, it does not sum |

---

## Optional BYOK AI Setup

Everything in VoidFit works without this. The AI layer is **off by default**,
completely optional, and every feature it adds has a deterministic fallback.

### What it unlocks

| Feature | Without AI | With AI |
| --- | --- | --- |
| Voice/text logging | `VoiceFoodParser` — handles "200 g rice and 2 eggs" | Handles free-form prose and odd phrasing |
| Meal photo scan | Not available | Estimates foods and weights from a photo |
| Label OCR | ML Kit, on-device | Optional second read when ML Kit fails |
| Coach | 14-day digest + rule-based insights | Ask follow-up questions about your logs |

### Setup

1. **More → AI features**
2. Pick a preset — the base URL and model hints prefill automatically:

   | Preset | Base URL |
   | --- | --- |
   | OpenRouter | `https://openrouter.ai/api/v1` |
   | Google Gemini (OpenAI-compatible) | `https://generativelanguage.googleapis.com/v1beta/openai` |
   | NVIDIA NIM | `https://integrate.api.nvidia.com/v1` |
   | OpenAI | `https://api.openai.com/v1` |
   | Local Ollama / Custom | `http://127.0.0.1:11434/v1` |

3. Enter your **API key** and tap **Save key**. It is encrypted with an AES-256
   key held in the Android Keystore and never leaves the device except as an
   `Authorization` header to the provider you configured.
4. Set a **text model id** and, if you want photo scan, a **vision model id**.
5. Tap **Test Connection** — you get the real HTTP result and latency, not a
   spinner that means nothing.
6. Flip **Enable optional AI features** on.

### Local models

Ollama and any OpenAI-compatible local server work with **no key**. Plain HTTP
is permitted only for `127.0.0.1`, `localhost`, `10.0.2.2` and `[::1]` — a hosted
`http://` endpoint is rejected by the network security config, so a key can never
be sent in the clear by accident. For a LAN box, put it behind an HTTPS reverse
proxy or a VPN.

### Privacy, stated plainly

- The key is **never** written to DataStore, a log, an exception message, a bug
  report or the JSON backup. Only ciphertext exists at rest.
- AI output **never** writes to the diary. It produces an editable draft, which
  is matched against your local food database first, and every row is confirmed
  by you.
- Numbers the model invented are labelled **Alternative estimate** and logged
  with `(AI estimate)` in the name, so a later review can always tell them apart.
- The coach context is a capped 14-day summary of numbers and food names — no
  profile rows, no identifiers, no keys.
- Turning AI off returns the app to being fully offline. No client is
  constructed and no request is ever made.

---

## License & Branding

### Source code — GNU AGPL v3.0 or later

VoidFit is free software licensed under the **GNU Affero General Public License v3.0 or later** (`AGPL-3.0-or-later`).

**Copyright (C) 2026 Aadi Shekhar**

You may use, study, modify, and redistribute this software. In return, the AGPL requires that:

- Anyone who **distributes a modified APK** (or any binary) must also make the **complete corresponding source code** of their modified version available under the same `AGPL-3.0-or-later` license.
- Anyone who **runs a modified version as a network service** — for example, hosting a sync server built on this code — must offer that service's users access to the **complete modified source code**, per Section 13 of the AGPL.

See the full text in [`LICENSE`](LICENSE). Third-party component licenses and data terms are listed in [`NOTICE`](NOTICE).

### Trademark / branding notice

The **VoidFit** name, application icon, and branding are **reserved** by the copyright holder. The license grants rights to the source code, not to the project's identity.

Forks and redistributions **must**:

- use a **distinct app name** that is not "VoidFit" and does not imply affiliation with this project;
- use a **distinct package ID**, not `com.voidstack.fitness`;
- use a **distinct launcher icon** and visual identity.

You may not publish a fork under the VoidFit name or icon on any store in a way that impersonates an official release. See [`NOTICE`](NOTICE) for the full policy.

---

## Data sources

- **USDA FoodData Central** — public domain nutrition data
- **IFCT (Indian Food Composition Tables)** — National Institute of Nutrition, Hyderabad
- **Open Food Facts** — Open Database License (ODbL) 1.0

Open Food Facts-derived data remains under the ODbL. The AGPL applies to VoidFit's own code.

---

*Built to be owned by the person using it.*
