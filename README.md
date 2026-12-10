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
- [ ] **Phase 7 — Optional BYOK AI layer & final polish**
  - Encrypted provider settings, OpenAI-compatible client, meal photo scan, AI voice parser, vision OCR fallback, AI coach chat, full lint + release build

---

## Build & test

Requires JDK 17+ and the Android SDK (API 35).

```bash
# Fast: pure JVM domain engine only — no emulator, no Android SDK needed for the tests
./gradlew :core:domain:test

# Full verification gate: unit tests for every module + debug APK
./gradlew :core:domain:test testDebugUnitTest assembleDebug

# Validate and rebuild the bundled food database asset (standard library only)
python3 scripts/build_food_db.py --dry-run
python3 scripts/test_build_food_db.py
```

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

### Running on a device

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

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
