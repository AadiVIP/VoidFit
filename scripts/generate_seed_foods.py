#!/usr/bin/env python3
"""
Builds the bundled starter food corpus for VoidFit.

This is the AUTHORING SOURCE for
``core/database/src/main/assets/seed/foods_seed.json``. It is checked in and
re-runnable so the data can be reviewed, corrected and audited like code rather
than living as an opaque JSON blob.

Why a generator instead of hand-written JSON:

  * Every row is validated against an Atwater energy model before it is written,
    so a typo that changes a macro value cannot ship a silently-wrong calorie
    count.
  * Structural invariants are asserted (saturated fat <= total fat,
    sugar <= carbs, fibre <= carbs, no negative values), which catches
    transposed columns.
  * Ids are derived deterministically from names, so re-running the generator
    produces a byte-identical file and never churns git history.

Data provenance: values are per 100 g of the food *as eaten*, drawn from USDA
FoodData Central (Foundation Foods, SR Legacy) and IFCT 2017 (Indian Food
Composition Tables, National Institute of Nutrition, Hyderabad). Dry staples
(rice, dal, oats) are given in their dry form and say so in the description,
because that is how a kitchen scale measures them.

Usage:
    python3 scripts/generate_seed_foods.py                 # write the asset
    python3 scripts/generate_seed_foods.py --check         # verify only
    python3 scripts/generate_seed_foods.py --print-summary # counts per category
"""

from __future__ import annotations

import argparse
import json
import re
import sys
from pathlib import Path

from seed_schema import (
    CATEGORY_AISLE,
    F_ALCOHOL,
    F_CALCIUM,
    F_CARBS,
    F_CATEGORY,
    F_DESC,
    F_DIET,
    F_FAT,
    F_FIBER,
    F_GRAMS_PER_COUNT,
    F_IRON,
    F_KCAL,
    F_MAGNESIUM,
    F_NAME,
    F_POPULARITY,
    F_POTASSIUM,
    F_PROTEIN,
    F_SATFAT,
    F_SERVING_DESC,
    F_SERVING_G,
    F_SODIUM,
    F_SUGAR,
    F_VITA,
    F_VITC,
    F_ZINC,
    FIELD_COUNT,
)

ROOT = Path(__file__).resolve().parent.parent
ASSET_PATH = ROOT / "core/database/src/main/assets/seed/foods_seed.json"

SEED_VERSION = 1

# Atwater factors for the consistency check. Fibre counts at 2 kcal/g because
# both USDA and IFCT compute energy that way; using 0 kcal/g would reject
# correct high-fibre rows (dal, oats, vegetables) as inconsistent.
KCAL_PROTEIN = 4.0
KCAL_CARB = 4.0
KCAL_FIBER = 2.0
KCAL_FAT = 9.0
KCAL_ALCOHOL = 7.0

# Foods that are legitimately calorie-free (salt, black tea, water) are exempt
# from the positive-energy requirement but still must not claim macros.
ZERO_CALORIE_ALLOWED = {"Salt", "Black tea, unsweetened"}

# Published values are rounded to the nearest 5-10 kcal, so a little drift is
# normal. Anything beyond this is a data error, not rounding.
ENERGY_ABS_TOL = 25.0
ENERGY_REL_TOL = 0.20


def slugify(name: str) -> str:
    """'Chapati (whole wheat)' -> 'chapati_whole_wheat'."""
    return re.sub(r"[^a-z0-9]+", "_", name.lower()).strip("_")


def implied_energy(row: tuple) -> float:
    protein = row[F_PROTEIN]
    carbs = row[F_CARBS]
    fiber = row[F_FIBER]
    fat = row[F_FAT]
    alcohol = row[F_ALCOHOL]
    net_carbs = max(0.0, carbs - fiber)
    return (
        protein * KCAL_PROTEIN
        + net_carbs * KCAL_CARB
        + fiber * KCAL_FIBER
        + fat * KCAL_FAT
        + alcohol * KCAL_ALCOHOL
    )


def validate_row(row: tuple, index: int, seen: dict[str, int]) -> list[str]:
    """Returns human-readable problems for one row; empty means valid."""
    problems: list[str] = []
    if len(row) != FIELD_COUNT:
        return [f"row {index}: expected {FIELD_COUNT} fields, got {len(row)}"]

    name = row[F_NAME]
    if not isinstance(name, str) or not name.strip():
        return [f"row {index}: empty name"]

    key = name.strip().lower()
    if key in seen:
        problems.append(f"row {index}: duplicate name {name!r} (also row {seen[key]})")
    else:
        seen[key] = index

    numeric = {
        "kcal": row[F_KCAL],
        "protein": row[F_PROTEIN],
        "carbs": row[F_CARBS],
        "fat": row[F_FAT],
        "fiber": row[F_FIBER],
        "sugar": row[F_SUGAR],
        "satfat": row[F_SATFAT],
        "sodium": row[F_SODIUM],
        "potassium": row[F_POTASSIUM],
        "calcium": row[F_CALCIUM],
        "iron": row[F_IRON],
        "vitc": row[F_VITC],
        "vita": row[F_VITA],
        "magnesium": row[F_MAGNESIUM],
        "zinc": row[F_ZINC],
        "serving_g": row[F_SERVING_G],
    }
    for field, value in numeric.items():
        if isinstance(value, bool) or not isinstance(value, (int, float)):
            problems.append(f"row {index} ({name}): {field} not numeric: {value!r}")
        elif value < 0:
            problems.append(f"row {index} ({name}): {field} negative: {value}")
    if problems:
        return problems

    if row[F_SERVING_G] <= 0:
        problems.append(f"row {index} ({name}): serving_g must be positive")
    if row[F_SATFAT] > row[F_FAT] + 0.06:
        problems.append(
            f"row {index} ({name}): satfat {row[F_SATFAT]} > total fat {row[F_FAT]}"
        )
    if row[F_SUGAR] > row[F_CARBS] + 0.06:
        problems.append(
            f"row {index} ({name}): sugar {row[F_SUGAR]} > carbs {row[F_CARBS]}"
        )
    if row[F_FIBER] > row[F_CARBS] + 0.06:
        problems.append(
            f"row {index} ({name}): fiber {row[F_FIBER]} > carbs {row[F_CARBS]}"
        )
    if row[F_PROTEIN] + row[F_CARBS] + row[F_FAT] > 100.0:
        problems.append(
            f"row {index} ({name}): macros sum above 100 g "
            f"({row[F_PROTEIN]}+{row[F_CARBS]}+{row[F_FAT]})"
        )

    declared = row[F_KCAL]
    computed = implied_energy(row)
    if declared <= 0:
        if name.strip() not in ZERO_CALORIE_ALLOWED:
            problems.append(f"row {index} ({name}): zero calories")
    else:
        drift = abs(declared - computed)
        allowed = max(ENERGY_ABS_TOL, declared * ENERGY_REL_TOL)
        if drift > allowed:
            problems.append(
                f"row {index} ({name}): energy drift {drift:.0f} kcal "
                f"(declared {declared:g}, Atwater {computed:.0f}, allowed {allowed:.0f})"
            )

    if row[F_CATEGORY] not in CATEGORY_AISLE:
        problems.append(f"row {index} ({name}): unknown category {row[F_CATEGORY]!r}")

    return problems


def row_to_food(row: tuple, food_id: str) -> dict:
    """Converts a positional row into the JSON shape the Kotlin loader reads."""
    grams_per_count = row[F_GRAMS_PER_COUNT]
    return {
        "id": food_id,
        "name": row[F_NAME],
        "brand": None,
        "barcode": None,
        "description": row[F_DESC],
        "servingGrams": row[F_SERVING_G],
        "servingDescription": row[F_SERVING_DESC],
        "gramsPerCount": grams_per_count,
        "per100g": {
            "caloriesKcal": row[F_KCAL],
            "proteinG": row[F_PROTEIN],
            "carbsG": row[F_CARBS],
            "fatG": row[F_FAT],
            "fiberG": row[F_FIBER],
            "sugarG": row[F_SUGAR],
            "addedSugarG": 0.0,
            "sugarAlcoholG": 0.0,
            "saturatedFatG": row[F_SATFAT],
            "transFatG": 0.0,
            "polyunsaturatedFatG": 0.0,
            "monounsaturatedFatG": 0.0,
            "cholesterolMg": 0.0,
            "sodiumMg": row[F_SODIUM],
            "potassiumMg": row[F_POTASSIUM],
            "vitaminAMcg": row[F_VITA],
            "vitaminCMg": row[F_VITC],
            "vitaminDMcg": 0.0,
            "vitaminB12Mcg": 0.0,
            "calciumMg": row[F_CALCIUM],
            "ironMg": row[F_IRON],
            "magnesiumMg": row[F_MAGNESIUM],
            "zincMg": row[F_ZINC],
            "caffeineMg": 0.0,
            "alcoholG": row[F_ALCOHOL],
        },
        "source": "CORE",
        "isVerified": True,
        "isUserCreated": False,
        "popularity": int(row[F_POPULARITY]),
        "category": row[F_CATEGORY],
        "aisle": CATEGORY_AISLE[row[F_CATEGORY]],
        "dietTags": [t.strip() for t in row[F_DIET].split(",") if t.strip()],
        "allergens": [],
    }


def collect_rows() -> list[tuple]:
    """Imports each data module in a fixed order so output is deterministic."""
    import seed_rows_dairy_eggs as dairy
    import seed_rows_fruits as fruits
    import seed_rows_grains as grains
    import seed_rows_meat_fish as meat
    import seed_rows_nuts_fats as nuts
    import seed_rows_plant_protein as plant
    import seed_rows_prepared as prepared
    import seed_rows_pulses as pulses
    import seed_rows_vegetables as vegetables

    rows: list[tuple] = []
    for module in (
        grains,
        pulses,
        dairy,
        meat,
        plant,
        vegetables,
        fruits,
        nuts,
        prepared,
    ):
        rows.extend(module.ROWS)
    return rows


def build_document(rows: list[tuple]) -> dict:
    seen: dict[str, int] = {}
    problems: list[str] = []
    foods: list[dict] = []
    used_ids: dict[str, int] = {}

    for index, row in enumerate(rows):
        problems.extend(validate_row(row, index, seen))
        if len(row) != FIELD_COUNT:
            continue
        base_id = "core_" + slugify(row[F_NAME])
        count = used_ids.get(base_id, 0) + 1
        used_ids[base_id] = count
        food_id = base_id if count == 1 else f"{base_id}_{count}"
        foods.append(row_to_food(row, food_id))

    if problems:
        for problem in problems:
            print(f"  ERROR {problem}", file=sys.stderr)
        raise SystemExit(f"{len(problems)} validation problem(s); asset not written")

    foods.sort(key=lambda f: (f["category"], f["name"]))
    return {
        "version": SEED_VERSION,
        "count": len(foods),
        "source": (
            "USDA FoodData Central (Foundation Foods, SR Legacy) and IFCT 2017, "
            "normalised to per-100 g edible portion"
        ),
        "foods": foods,
    }


def main() -> int:
    parser = argparse.ArgumentParser(
        description="Generate and validate the bundled VoidFit food corpus.",
    )
    parser.add_argument(
        "--check",
        action="store_true",
        help="validate rows and compare against the committed asset; write nothing",
    )
    parser.add_argument(
        "--print-summary",
        action="store_true",
        help="print per-category counts after a successful build",
    )
    parser.add_argument(
        "--output",
        type=Path,
        default=ASSET_PATH,
        help="destination JSON path",
    )
    args = parser.parse_args()

    document = build_document(collect_rows())
    payload = json.dumps(document, indent=2, ensure_ascii=False) + "\n"

    if args.check:
        if not args.output.exists():
            print(f"MISSING {args.output}", file=sys.stderr)
            return 1
        if args.output.read_text(encoding="utf-8") != payload:
            print(
                f"STALE {args.output}: regenerate with scripts/generate_seed_foods.py",
                file=sys.stderr,
            )
            return 1
        print(f"OK {len(document['foods'])} foods, asset up to date")
        return 0

    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(payload, encoding="utf-8")

    if args.print_summary:
        counts: dict[str, int] = {}
        for food in document["foods"]:
            counts[food["category"]] = counts.get(food["category"], 0) + 1
        for category in sorted(counts):
            print(f"  {category:22s} {counts[category]:3d}")
        print(f"  {'TOTAL':22s} {len(document['foods']):3d}")

    try:
        shown = args.output.relative_to(ROOT)
    except ValueError:
        shown = args.output
    print(f"wrote {shown} ({len(document['foods'])} foods)")
    return 0


if __name__ == "__main__":
    sys.exit(main())
