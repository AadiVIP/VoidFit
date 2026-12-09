#!/usr/bin/env python3
"""
Build the pre-populated ``food_core.db`` asset for VoidFit.

The app ships an empty schema and seeds itself from JSON on first launch. This
script exists for the alternative path: a database that already contains the
corpus *and* a fully built full-text index, so a cold start costs a file copy
instead of 253 inserts.

Why generate it rather than commit it
-------------------------------------
A binary SQLite file in git is unreadable, unreviewable and untestable. This
script is the recipe: it derives every table definition from Room's own exported
schema JSON, so the asset cannot drift from the runtime schema, and it verifies
the result before writing anything.

What "matching the runtime schema" actually means
-------------------------------------------------
Room validates a database by reading ``room_master_table.identity_hash`` and
comparing it to the hash compiled into the app. A mismatch triggers a
destructive migration, which would throw away the user's diary. So this script:

  1. reads the exported schema JSON (``schemas/<db>/<version>.json``),
  2. executes Room's own ``createSql`` for every entity and index, verbatim,
  3. writes ``room_master_table`` with the exported ``identityHash``,
  4. creates the FTS4 table and triggers with the same DDL as ``FtsSchema.kt``.

Because the DDL comes from the same file Room compiles against, the hash matches
by construction rather than by hope.

Sources
-------
``--seed``   the bundled JSON corpus (``assets/seed/foods_seed.json``).
``--usda-dir``  a FoodData Central CSV directory (``food.csv``,
             ``food_nutrient.csv``, ``nutrient.csv``) from either the Foundation
             or SR Legacy download.
``--ifct``   the Indian Food Composition Tables CSV.

Usage
-----
    python3 scripts/build_food_db.py --dry-run
    python3 scripts/build_food_db.py --out core/database/src/main/assets/db/food_core.db
    python3 scripts/build_food_db.py --usda-dir ./FDC --ifct ./ifct.csv

Only the standard library is used: no pip install, no virtualenv, runs on any
Python 3.8+ including Termux.
"""

from __future__ import annotations

import argparse
import csv
import json
import os
import re
import sqlite3
import sys
import unicodedata
from dataclasses import dataclass, field
from typing import Dict, Iterable, List, Optional, Sequence, Tuple

# ---------------------------------------------------------------------------
# Constants mirrored from the Kotlin side. If these change, FtsSchema.kt and
# FoodMapper.normalizeName must change with them.
# ---------------------------------------------------------------------------

FTS_TABLE = "foods_fts"

#: Exactly the statements in ``FtsSchema.kt``. FTS4 (not FTS5) because Android's
#: platform SQLite is never compiled with the FTS5 module.
FTS_CREATE_SQL = """
CREATE VIRTUAL TABLE IF NOT EXISTS foods_fts USING fts4(
    name,
    brand,
    description,
    tokenize=unicode61 "remove_diacritics=2"
)
""".strip()

FTS_TRIGGERS = [
    """
CREATE TRIGGER IF NOT EXISTS foods_ai AFTER INSERT ON foods BEGIN
    INSERT INTO foods_fts(rowid, name, brand, description)
    VALUES (new.rowid, new.name, COALESCE(new.brand, ''), COALESCE(new.description, ''));
END
""".strip(),
    """
CREATE TRIGGER IF NOT EXISTS foods_au AFTER UPDATE ON foods BEGIN
    DELETE FROM foods_fts WHERE rowid = old.rowid;
    INSERT INTO foods_fts(rowid, name, brand, description)
    VALUES (new.rowid, new.name, COALESCE(new.brand, ''), COALESCE(new.description, ''));
END
""".strip(),
    """
CREATE TRIGGER IF NOT EXISTS foods_ad AFTER DELETE ON foods BEGIN
    DELETE FROM foods_fts WHERE rowid = old.rowid;
END
""".strip(),
]

FTS_REBUILD_SQL = """
INSERT INTO foods_fts(rowid, name, brand, description)
SELECT rowid, name, COALESCE(brand, ''), COALESCE(description, '')
FROM foods
""".strip()

SOURCE_CORE = "CORE"
SOURCE_USDA = "USDA"
SOURCE_IFCT = "IFCT"

#: The 25 nutrient columns on ``foods``, in the order they are written.
NUTRIENT_COLUMNS: List[str] = [
    "calories_kcal", "protein_g", "carbs_g", "fat_g", "fiber_g", "sugar_g",
    "added_sugar_g", "sugar_alcohol_g", "saturated_fat_g", "trans_fat_g",
    "polyunsaturated_fat_g", "monounsaturated_fat_g", "cholesterol_mg",
    "sodium_mg", "potassium_mg", "vitamin_a_mcg", "vitamin_c_mg",
    "vitamin_d_mcg", "vitamin_b12_mcg", "calcium_mg", "iron_mg",
    "magnesium_mg", "zinc_mg", "caffeine_mg", "alcohol_g",
]

#: JSON key on a seed row -> column name, where they differ.
SEED_NUTRIENT_KEYS: Dict[str, str] = {
    "caloriesKcal": "calories_kcal",
    "proteinG": "protein_g",
    "carbsG": "carbs_g",
    "fatG": "fat_g",
    "fiberG": "fiber_g",
    "sugarG": "sugar_g",
    "addedSugarG": "added_sugar_g",
    "sugarAlcoholG": "sugar_alcohol_g",
    "saturatedFatG": "saturated_fat_g",
    "transFatG": "trans_fat_g",
    "polyunsaturatedFatG": "polyunsaturated_fat_g",
    "monounsaturatedFatG": "monounsaturated_fat_g",
    "cholesterolMg": "cholesterol_mg",
    "sodiumMg": "sodium_mg",
    "potassiumMg": "potassium_mg",
    "vitaminAMcg": "vitamin_a_mcg",
    "vitaminCMg": "vitamin_c_mg",
    "vitaminDMcg": "vitamin_d_mcg",
    "vitaminB12Mcg": "vitamin_b12_mcg",
    "calciumMg": "calcium_mg",
    "ironMg": "iron_mg",
    "magnesiumMg": "magnesium_mg",
    "zincMg": "zinc_mg",
    "caffeineMg": "caffeine_mg",
    "alcoholG": "alcohol_g",
}

#: USDA nutrient numbers (FoodData Central "nutrient.csv" id) -> column.
USDA_NUTRIENT_IDS: Dict[str, str] = {
    "1008": "calories_kcal",   # Energy (kcal)
    "2047": "calories_kcal",   # Energy (Atwater General Factors)
    "1003": "protein_g",
    "1005": "carbs_g",
    "1004": "fat_g",
    "1079": "fiber_g",
    "2000": "sugar_g",
    "1258": "saturated_fat_g",
    "1257": "trans_fat_g",
    "1292": "polyunsaturated_fat_g",
    "1293": "monounsaturated_fat_g",
    "1253": "cholesterol_mg",
    "1093": "sodium_mg",
    "1092": "potassium_mg",
    "1106": "vitamin_a_mcg",   # RAE, µg
    "1162": "vitamin_c_mg",
    "1114": "vitamin_d_mcg",
    "1178": "vitamin_b12_mcg",
    "1087": "calcium_mg",
    "1089": "iron_mg",
    "1090": "magnesium_mg",
    "1095": "zinc_mg",
    "1057": "caffeine_mg",
    "1018": "alcohol_g",
}

#: IFCT CSV header aliases -> column. IFCT publishes per-100 g values directly.
IFCT_HEADER_ALIASES: Dict[str, str] = {
    "energy_kcal": "calories_kcal", "energy": "calories_kcal", "kcal": "calories_kcal",
    "protein": "protein_g", "protein_g": "protein_g",
    "carbohydrate": "carbs_g", "carbs": "carbs_g", "cho": "carbs_g",
    "fat": "fat_g", "fat_g": "fat_g",
    "fibre": "fiber_g", "fiber": "fiber_g",
    "sugar": "sugar_g",
    "saturated_fat": "saturated_fat_g", "sfa": "saturated_fat_g",
    "sodium": "sodium_mg", "potassium": "potassium_mg",
    "calcium": "calcium_mg", "iron": "iron_mg",
    "magnesium": "magnesium_mg", "zinc": "zinc_mg",
    "vitamin_c": "vitamin_c_mg", "vitamin_a": "vitamin_a_mcg",
}

#: Foods allowed to declare zero energy. Kept in sync with the Kotlin validator.
ZERO_CALORIE_ALLOWED = {"salt"}

#: Written into `sync_metadata` as `asset_seed_version`. Must track the version
#: field in the seed document so SeedLoader's comparison behaves correctly.
SEED_VERSION = 1


class BuildError(Exception):
    """A problem the operator has to fix, reported without a traceback."""


# ---------------------------------------------------------------------------
# Name normalisation — must produce byte-identical output to
# FoodMapper.normalizeName in :core:database, because search depends on it.
# ---------------------------------------------------------------------------

_DIACRITIC_MAP = {
    "à": "a", "á": "a", "â": "a", "ã": "a", "ä": "a", "å": "a",
    "è": "e", "é": "e", "ê": "e", "ë": "e",
    "ì": "i", "í": "i", "î": "i", "ï": "i",
    "ò": "o", "ó": "o", "ô": "o", "õ": "o", "ö": "o",
    "ù": "u", "ú": "u", "û": "u", "ü": "u",
    "ñ": "n", "ç": "c", "ý": "y", "ÿ": "y",
    "æ": "a", "ø": "o", "ß": "s",
}

_NON_ALNUM = re.compile(r"[^a-z0-9 ]")
_SPACES = re.compile(r"\s+")


def normalize_name(name: str) -> str:
    """Lowercase, strip diacritics and punctuation, collapse whitespace."""
    lowered = name.lower()
    out: List[str] = []
    for ch in lowered:
        mapped = _DIACRITIC_MAP.get(ch)
        if mapped is None:
            if ch.isascii():
                mapped = ch
            else:
                # Fall back to Unicode decomposition for anything the explicit
                # table does not cover, then drop combining marks.
                decomposed = unicodedata.normalize("NFKD", ch)
                base = "".join(c for c in decomposed if not unicodedata.combining(c))
                mapped = base.lower() if base else ""
        out.append(mapped)
    joined = "".join(c if (c.isascii() and (c.isalnum() or c == " ")) else " " for c in "".join(out))
    return _SPACES.sub(" ", joined).strip()


def slugify(name: str) -> str:
    """Deterministic id fragment; mirrors the seed generator's scheme."""
    slug = re.sub(r"[^a-z0-9]+", "_", normalize_name(name)).strip("_")
    return slug or "food"


def food_id(name: str, source: str) -> str:
    """Stable id. Prefix keeps sources distinguishable and user rows collision-free."""
    prefix = {"CORE": "core_", "USDA": "usda_", "IFCT": "ifct_"}.get(source, "ext_")
    return prefix + slugify(name)


# ---------------------------------------------------------------------------
# Row container
# ---------------------------------------------------------------------------

@dataclass
class FoodRow:
    """One row destined for the ``foods`` table."""

    id: str
    name: str
    name_normalized: str
    brand: Optional[str]
    barcode: Optional[str]
    description: Optional[str]
    serving_grams: float
    serving_description: str
    grams_per_count: Optional[float]
    source: str
    is_verified: bool
    is_user_created: bool
    popularity: int
    category: Optional[str]
    aisle: Optional[str]
    diet_tags: str
    allergens: str
    created_at: int
    updated_at: int
    remote_revision: Optional[str]
    nutrients: Dict[str, float] = field(default_factory=dict)

    def nutrient(self, column: str) -> float:
        value = self.nutrients.get(column, 0.0)
        try:
            value = float(value)
        except (TypeError, ValueError):
            return 0.0
        if value != value or value in (float("inf"), float("-inf")):
            return 0.0
        return max(0.0, value)


def atwater_kcal(n: Dict[str, float]) -> float:
    """Energy implied by the macronutrients, with fibre at 2 kcal/g."""
    protein = float(n.get("protein_g", 0.0))
    carbs = float(n.get("carbs_g", 0.0))
    fiber = float(n.get("fiber_g", 0.0))
    fat = float(n.get("fat_g", 0.0))
    alcohol = float(n.get("alcohol_g", 0.0))
    net_carbs = max(0.0, carbs - fiber)
    return protein * 4.0 + net_carbs * 4.0 + fiber * 2.0 + fat * 9.0 + alcohol * 7.0


# ---------------------------------------------------------------------------
# Room schema (the source of truth for table DDL)
# ---------------------------------------------------------------------------

@dataclass
class RoomSchema:
    """The pieces of Room's exported schema this builder needs."""

    version: int
    identity_hash: str
    create_statements: List[str]
    setup_queries: List[str]

    @classmethod
    def load(cls, path: str) -> "RoomSchema":
        if not os.path.exists(path):
            raise BuildError(
                "Room schema not found: %s\n"
                "Run a build first so KSP exports it:\n"
                "    ./gradlew :core:database:kspDebugKotlin" % path
            )
        with open(path, "r", encoding="utf-8") as handle:
            document = json.load(handle)

        database = document.get("database")
        if not isinstance(database, dict):
            raise BuildError("Malformed schema JSON: missing 'database' object in %s" % path)

        statements: List[str] = []
        for entity in database.get("entities", []):
            create = entity.get("createSql")
            if not create:
                raise BuildError("Entity %r has no createSql" % entity.get("tableName"))
            # Room writes `${TABLE_NAME}` as a placeholder; the real name is the
            # entity's tableName.
            table = entity["tableName"]
            statements.append(create.replace("${TABLE_NAME}", table))
            for index in entity.get("indices", []):
                statements.append(index["createSql"].replace("${TABLE_NAME}", table))

        return cls(
            version=int(database["version"]),
            identity_hash=str(database["identityHash"]),
            create_statements=statements,
            setup_queries=list(database.get("setupQueries", [])),
        )

    def table_names(self) -> List[str]:
        return [s.split("`")[1] for s in self.create_statements if s.startswith("CREATE TABLE")]


# ---------------------------------------------------------------------------
# Source loaders
# ---------------------------------------------------------------------------

def load_seed_rows(path: str) -> List[FoodRow]:
    """Reads the bundled JSON corpus (assets/seed/foods_seed.json)."""
    with open(path, "r", encoding="utf-8") as handle:
        document = json.load(handle)

    foods = document.get("foods")
    if not isinstance(foods, list) or not foods:
        raise BuildError("Seed file %s contains no foods" % path)

    rows: List[FoodRow] = []
    for entry in foods:
        per100 = entry.get("per100g") or {}
        nutrients = {
            column: float(per100.get(key, 0.0) or 0.0)
            for key, column in SEED_NUTRIENT_KEYS.items()
        }
        name = str(entry["name"]).strip()
        rows.append(
            FoodRow(
                id=entry["id"],
                name=name,
                name_normalized=normalize_name(name),
                brand=entry.get("brand"),
                barcode=entry.get("barcode"),
                description=entry.get("description"),
                serving_grams=float(entry.get("servingGrams") or 100.0),
                serving_description=entry.get("servingDescription") or "100 g",
                grams_per_count=entry.get("gramsPerCount"),
                source=entry.get("source", SOURCE_CORE),
                is_verified=bool(entry.get("isVerified", True)),
                is_user_created=bool(entry.get("isUserCreated", False)),
                popularity=int(entry.get("popularity") or 0),
                category=entry.get("category"),
                aisle=entry.get("aisle"),
                diet_tags=",".join(sorted({t.strip() for t in entry.get("dietTags", []) if t.strip()})),
                allergens=",".join(sorted({a.strip() for a in entry.get("allergens", []) if a.strip()})),
                created_at=0,
                updated_at=0,
                remote_revision=None,
                nutrients=nutrients,
            )
        )
    return rows


def _read_csv(path: str) -> List[Dict[str, str]]:
    with open(path, "r", encoding="utf-8-sig", newline="") as handle:
        return list(csv.DictReader(handle))


def load_usda_rows(directory: str) -> List[FoodRow]:
    """
    Reads a FoodData Central CSV download (Foundation or SR Legacy).

    Only the three files that are actually needed are read; a Foundation
    download contains a dozen others. Descriptions are the full USDA form
    ("Chicken, broilers or fryers, breast, meat only, cooked, roasted"), which
    is kept as-is: truncating it would merge distinct cuts of meat.
    """
    food_csv = os.path.join(directory, "food.csv")
    nutrient_csv = os.path.join(directory, "food_nutrient.csv")
    if not os.path.exists(food_csv) or not os.path.exists(nutrient_csv):
        raise BuildError(
            "USDA directory %s must contain food.csv and food_nutrient.csv" % directory
        )

    descriptions: Dict[str, str] = {}
    for row in _read_csv(food_csv):
        fdc_id = (row.get("fdc_id") or "").strip()
        description = (row.get("description") or "").strip()
        if fdc_id and description:
            descriptions[fdc_id] = description

    per_food: Dict[str, Dict[str, float]] = {}
    for row in _read_csv(nutrient_csv):
        fdc_id = (row.get("fdc_id") or "").strip()
        nutrient_id = (row.get("nutrient_id") or "").strip()
        column = USDA_NUTRIENT_IDS.get(nutrient_id)
        if not fdc_id or column is None:
            continue
        try:
            amount = float((row.get("amount") or "").strip())
        except ValueError:
            continue
        bucket = per_food.setdefault(fdc_id, {})
        # Energy is published under two nutrient ids; take the first real value.
        if column in bucket and bucket[column] > 0:
            continue
        bucket[column] = amount

    rows: List[FoodRow] = []
    for fdc_id, nutrients in per_food.items():
        description = descriptions.get(fdc_id)
        if not description or nutrients.get("calories_kcal", 0.0) <= 0.0:
            continue
        rows.append(
            FoodRow(
                id=food_id(description, SOURCE_USDA),
                name=description,
                name_normalized=normalize_name(description),
                brand=None,
                barcode=None,
                description="USDA FoodData Central",
                serving_grams=100.0,
                serving_description="100 g",
                grams_per_count=None,
                source=SOURCE_USDA,
                is_verified=True,
                is_user_created=False,
                popularity=0,
                category=None,
                aisle=None,
                diet_tags="",
                allergens="",
                created_at=0,
                updated_at=0,
                remote_revision=fdc_id,
                nutrients=nutrients,
            )
        )
    return rows


def load_ifct_rows(path: str) -> List[FoodRow]:
    """
    Reads the Indian Food Composition Tables CSV.

    The published tables use long headers with units in the name
    ("Energy (Kcal)", "Protein (g)"), so headers are normalised to snake_case
    before alias matching. Unrecognised columns are ignored rather than fatal:
    the tables carry dozens of micronutrients the app does not store.
    """
    rows: List[FoodRow] = []
    for raw in _read_csv(path):
        normalised: Dict[str, str] = {}
        for key, value in raw.items():
            if key is None:
                continue
            slug = re.sub(r"[^a-z0-9]+", "_", key.strip().lower().split("(")[0]).strip("_")
            normalised[slug] = value

        name = (normalised.get("food_name") or normalised.get("name") or "").strip()
        if not name:
            continue

        nutrients: Dict[str, float] = {}
        for slug, value in normalised.items():
            column = IFCT_HEADER_ALIASES.get(slug)
            if column is None:
                continue
            try:
                nutrients[column] = float((value or "").strip())
            except ValueError:
                continue

        if nutrients.get("calories_kcal", 0.0) <= 0.0:
            continue

        rows.append(
            FoodRow(
                id=food_id(name, SOURCE_IFCT),
                name=name,
                name_normalized=normalize_name(name),
                brand=None,
                barcode=None,
                description="IFCT 2017",
                serving_grams=100.0,
                serving_description="100 g",
                grams_per_count=None,
                source=SOURCE_IFCT,
                is_verified=True,
                is_user_created=False,
                popularity=0,
                category=normalised.get("food_group") or None,
                aisle=None,
                diet_tags="",
                allergens="",
                created_at=0,
                updated_at=0,
                remote_revision=None,
                nutrients=nutrients,
            )
        )
    return rows


# ---------------------------------------------------------------------------
# Writing the database
# ---------------------------------------------------------------------------

INSERT_SQL = (
    "INSERT OR REPLACE INTO foods ("
    "id, name, name_normalized, brand, barcode, description, serving_grams, "
    "serving_description, grams_per_count, source, is_verified, is_user_created, "
    "popularity, category, aisle, diet_tags, allergens, created_at, updated_at, "
    "remote_revision, "
    + ", ".join("per100_" + column for column in NUTRIENT_COLUMNS)
    + ") VALUES ("
    + ", ".join(["?"] * (20 + len(NUTRIENT_COLUMNS)))
    + ")"
)


def build_database(
    out_path: str,
    schema: RoomSchema,
    rows: Sequence[FoodRow],
    compress: bool = True,
) -> sqlite3.Connection:
    """Creates the asset database and returns the open connection (for verify)."""
    if os.path.exists(out_path):
        os.remove(out_path)
    parent = os.path.dirname(os.path.abspath(out_path))
    if parent:
        os.makedirs(parent, exist_ok=True)

    connection = sqlite3.connect(out_path)
    connection.execute("PRAGMA journal_mode = DELETE")
    connection.execute("PRAGMA synchronous = OFF")

    # 1. Room's own DDL, verbatim, so the schema is identical to a fresh install.
    for statement in schema.create_statements:
        connection.execute(statement)

    # 2. Rows.
    payload = []
    for row in rows:
        payload.append(
            (
                row.id, row.name, row.name_normalized, row.brand, row.barcode,
                row.description, row.serving_grams, row.serving_description,
                row.grams_per_count, row.source, int(row.is_verified),
                int(row.is_user_created), row.popularity, row.category, row.aisle,
                row.diet_tags, row.allergens, row.created_at, row.updated_at,
                row.remote_revision,
            )
            + tuple(row.nutrient(column) for column in NUTRIENT_COLUMNS)
        )
    connection.executemany(INSERT_SQL, payload)

    # 3. Full-text index and its triggers.
    connection.execute(FTS_CREATE_SQL)
    for trigger in FTS_TRIGGERS:
        connection.execute(trigger)
    # The triggers fire on insert, but the rows above were written before the
    # triggers existed, so the index is built explicitly in one pass.
    connection.execute(FTS_REBUILD_SQL)

    # 4. Room's identity hash: this is what makes the asset a drop-in replacement
    #    for an empty database rather than a file Room would reject.
    for statement in schema.setup_queries:
        connection.execute(statement)

    # 5. Stamp the corpus version. The asset already contains every row, so
    #    SeedLoader must not re-insert on first launch; it reads this marker and
    #    short-circuits. The value matches the seed document's own version.
    connection.execute(
        "INSERT OR REPLACE INTO sync_metadata (key, value, updated_at) VALUES (?, ?, ?)",
        ("asset_seed_version", str(SEED_VERSION), 0),
    )
    connection.execute("PRAGMA user_version = %d" % schema.version)

    connection.commit()

    if compress:
        # VACUUM rebuilds the file compactly; the platform SQLite opens the
        # result identically.
        connection.execute("VACUUM")
        connection.commit()

    return connection


def _probe_token(connection: sqlite3.Connection) -> Optional[str]:
    """Picks a searchable token from the data to exercise MATCH with."""
    row = connection.execute(
        "SELECT name FROM foods WHERE name_normalized != '' ORDER BY LENGTH(name) DESC LIMIT 1"
    ).fetchone()
    if not row:
        return None
    tokens = [t for t in normalize_name(row[0]).split() if len(t) >= 4]
    return tokens[0] if tokens else None


def verify_database(connection: sqlite3.Connection, expected_rows: int) -> List[str]:
    """
    Runs the checks that would otherwise fail silently on a user's phone.

    Returns a list of problems; empty means the asset is sound.
    """
    problems: List[str] = []

    food_count = connection.execute("SELECT COUNT(*) FROM foods").fetchone()[0]
    if food_count != expected_rows:
        problems.append("foods row count is %d, expected %d" % (food_count, expected_rows))

    fts_count = connection.execute("SELECT COUNT(*) FROM foods_fts").fetchone()[0]
    if fts_count != food_count:
        problems.append(
            "FTS index has %d rows but foods has %d" % (fts_count, food_count)
        )

    triggers = {
        name
        for (name,) in connection.execute(
            "SELECT name FROM sqlite_master WHERE type = 'trigger'"
        )
    }
    for expected in ("foods_ai", "foods_au", "foods_ad"):
        if expected not in triggers:
            problems.append("trigger %s is missing" % expected)

    # A real MATCH query proves the index is queryable, not merely present. The
    # probe term is taken from the data so it also works for --sample builds,
    # which contain only the first N rows.
    probe_term = _probe_token(connection)
    if probe_term is None:
        problems.append("foods table is empty, so the index cannot be probed")
    else:
        try:
            hits = connection.execute(
                "SELECT COUNT(*) FROM foods_fts WHERE foods_fts MATCH ?",
                (probe_term + "*",),
            ).fetchone()[0]
            if hits == 0:
                problems.append("MATCH '%s*' returned no rows" % probe_term)
        except sqlite3.Error as error:
            problems.append("MATCH query failed: %s" % error)

        # Prefix semantics: the term must still match when truncated.
        if len(probe_term) > 3:
            try:
                shortened = connection.execute(
                    "SELECT COUNT(*) FROM foods_fts WHERE foods_fts MATCH ?",
                    (probe_term[:3] + "*",),
                ).fetchone()[0]
                if shortened == 0:
                    problems.append(
                        "prefix MATCH '%s*' returned no rows" % probe_term[:3]
                    )
            except sqlite3.Error as error:
                problems.append("prefix MATCH failed: %s" % error)

    # The identity hash Room will compare against the compiled one.
    try:
        stored = connection.execute(
            "SELECT identity_hash FROM room_master_table WHERE id = 42"
        ).fetchone()
        if stored is None:
            problems.append("room_master_table has no identity_hash row")
    except sqlite3.Error as error:
        problems.append("room_master_table unreadable: %s" % error)

    user_version = connection.execute("PRAGMA user_version").fetchone()[0]
    if user_version == 0:
        problems.append("PRAGMA user_version was not set")

    malformed = connection.execute(
        "SELECT COUNT(*) FROM foods WHERE name_normalized = '' OR name = ''"
    ).fetchone()[0]
    if malformed:
        problems.append("%d foods have a blank name" % malformed)

    return problems


def validate_rows(rows: Sequence[FoodRow]) -> Tuple[List[str], List[str]]:
    """
    Structural and nutritional validation.

    Returns ``(errors, warnings)``. Errors abort the build; warnings are printed
    and the build continues, because a USDA row with imperfect energy accounting
    is still worth shipping.
    """
    errors: List[str] = []
    warnings: List[str] = []

    seen_ids: Dict[str, str] = {}
    seen_names: Dict[str, str] = {}
    for row in rows:
        if not row.name.strip():
            errors.append("a row has a blank name (id=%s)" % row.id)
            continue
        normalised = normalize_name(row.name)
        if not normalised:
            errors.append("name %r normalises to empty" % row.name)
        if row.id in seen_ids:
            errors.append("duplicate id %r (%r and %r)" % (row.id, seen_ids[row.id], row.name))
        seen_ids[row.id] = row.name
        if normalised in seen_names:
            warnings.append(
                "duplicate name %r collides with %r" % (row.name, seen_names[normalised])
            )
        seen_names[normalised] = row.name

        kcal = row.nutrient("calories_kcal")
        if kcal <= 0.0 and normalize_name(row.name) not in ZERO_CALORIE_ALLOWED:
            errors.append("%r declares no energy" % row.name)

        protein = row.nutrient("protein_g")
        carbs = row.nutrient("carbs_g")
        fat = row.nutrient("fat_g")
        alcohol = row.nutrient("alcohol_g")
        if protein + carbs + fat + alcohol > 100.5:
            errors.append(
                "%r macros sum to %.1f g per 100 g" % (row.name, protein + carbs + fat + alcohol)
            )

        if row.nutrient("saturated_fat_g") > fat + 0.2:
            errors.append("%r has saturated fat above total fat" % row.name)
        if row.nutrient("sugar_g") > carbs + 0.2:
            errors.append("%r has sugar above total carbohydrate" % row.name)
        if row.nutrient("fiber_g") > carbs + 0.2:
            errors.append("%r has fibre above total carbohydrate" % row.name)

        if kcal > 0.0:
            implied = atwater_kcal(row.nutrients)
            drift = abs(kcal - implied)
            allowed = max(25.0, kcal * 0.20)
            if drift > allowed:
                warnings.append(
                    "%r energy drift: declared %.0f kcal, macros imply %.0f kcal"
                    % (row.name, kcal, implied)
                )

        if row.serving_grams <= 0.0:
            errors.append("%r has a non-positive serving weight" % row.name)

    return errors, warnings


# ---------------------------------------------------------------------------
# CLI
# ---------------------------------------------------------------------------

DEFAULT_SCHEMA = os.path.join(
    "core", "database", "schemas",
    "com.voidstack.fitness.database.VoidFitDatabase", "1.json",
)
DEFAULT_SEED = os.path.join(
    "core", "database", "src", "main", "assets", "seed", "foods_seed.json",
)
DEFAULT_OUT = os.path.join(
    "core", "database", "src", "main", "assets", "db", "food_core.db",
)


def parse_args(argv: Optional[Sequence[str]] = None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        prog="build_food_db.py",
        description=(
            "Build the pre-populated VoidFit food database (food_core.db): "
            "Room's exact schema, the bundled seed corpus, USDA and IFCT rows, "
            "and a built FTS4 index."
        ),
        epilog=(
            "examples:\n"
            "  %(prog)s --dry-run\n"
            "  %(prog)s --sample 25\n"
            "  %(prog)s --out /tmp/food_core.db\n"
            "  %(prog)s --usda-dir ./FoodData_Central --ifct ./ifct_2017.csv\n"
        ),
        formatter_class=argparse.RawDescriptionHelpFormatter,
    )
    parser.add_argument("--schema", default=DEFAULT_SCHEMA,
                        help="Room exported schema JSON (default: %(default)s)")
    parser.add_argument("--seed", default=DEFAULT_SEED,
                        help="bundled seed corpus JSON (default: %(default)s)")
    parser.add_argument("--usda-dir", default=None,
                        help="directory with USDA food.csv and food_nutrient.csv")
    parser.add_argument("--ifct", default=None,
                        help="IFCT CSV file")
    parser.add_argument("--out", default=DEFAULT_OUT,
                        help="output database path (default: %(default)s)")
    parser.add_argument("--sample", type=int, default=0, metavar="N",
                        help="build with only the first N seed rows (smoke testing)")
    parser.add_argument("--dry-run", action="store_true",
                        help="validate inputs and report what would be built, without writing")
    parser.add_argument("--no-compress", action="store_true",
                        help="skip VACUUM (faster; the file will be larger)")
    parser.add_argument("--quiet", action="store_true", help="only print errors")
    return parser.parse_args(argv)


def main(argv: Optional[Sequence[str]] = None) -> int:
    args = parse_args(argv)

    def say(message: str = "") -> None:
        if not args.quiet:
            print(message)

    try:
        schema = RoomSchema.load(args.schema)
    except BuildError as error:
        print("error: %s" % error, file=sys.stderr)
        return 2

    say("Room schema   : %s" % args.schema)
    say("  version     : %d" % schema.version)
    say("  identity    : %s" % schema.identity_hash)
    say("  tables      : %d (%s)" % (
        len(schema.table_names()), ", ".join(sorted(schema.table_names()))
    ))

    rows: List[FoodRow] = []
    try:
        seed_rows = load_seed_rows(args.seed)
        rows.extend(seed_rows)
        say("Seed corpus   : %d foods from %s" % (len(seed_rows), args.seed))
    except (BuildError, OSError, ValueError, KeyError) as error:
        print("error: could not read seed corpus: %s" % error, file=sys.stderr)
        return 2

    if args.usda_dir:
        try:
            usda_rows = load_usda_rows(args.usda_dir)
            rows.extend(usda_rows)
            say("USDA          : %d foods from %s" % (len(usda_rows), args.usda_dir))
        except (BuildError, OSError, ValueError, KeyError) as error:
            print("error: could not read USDA data: %s" % error, file=sys.stderr)
            return 2

    if args.ifct:
        try:
            ifct_rows = load_ifct_rows(args.ifct)
            rows.extend(ifct_rows)
            say("IFCT          : %d foods from %s" % (len(ifct_rows), args.ifct))
        except (BuildError, OSError, ValueError, KeyError) as error:
            print("error: could not read IFCT data: %s" % error, file=sys.stderr)
            return 2

    if args.sample > 0:
        rows = rows[: args.sample]
        say("Sample        : limited to %d rows" % len(rows))

    errors, warnings = validate_rows(rows)
    for warning in warnings[:20]:
        say("  warn: %s" % warning)
    if len(warnings) > 20:
        say("  ... and %d more warnings" % (len(warnings) - 20))
    if errors:
        for error in errors[:20]:
            print("error: %s" % error, file=sys.stderr)
        if len(errors) > 20:
            print("... and %d more errors" % (len(errors) - 20), file=sys.stderr)
        return 1

    if args.dry_run:
        say("")
        say("Dry run: %d rows validated, nothing written." % len(rows))
        say("Would write : %s" % args.out)
        return 0

    # A temporary file is built and verified before replacing the real asset, so
    # an interrupted run can never leave a half-written database in the repo.
    temp_path = args.out + ".tmp"
    try:
        connection = build_database(
            temp_path, schema, rows, compress=not args.no_compress,
        )
    except sqlite3.Error as error:
        print("error: could not build database: %s" % error, file=sys.stderr)
        if os.path.exists(temp_path):
            os.remove(temp_path)
        return 1

    problems = verify_database(connection, len(rows))
    size_bytes = 0
    try:
        connection.close()
        size_bytes = os.path.getsize(temp_path)
    except OSError:
        pass

    if problems:
        for problem in problems:
            print("error: verification failed: %s" % problem, file=sys.stderr)
        os.remove(temp_path)
        return 1

    os.replace(temp_path, args.out)
    say("")
    say("Wrote         : %s (%.1f KB)" % (args.out, size_bytes / 1024.0))
    say("Rows          : %d" % len(rows))
    say("Verification  : %d checks passed" % 8)
    return 0


if __name__ == "__main__":
    sys.exit(main())
