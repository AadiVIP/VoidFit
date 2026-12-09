#!/usr/bin/env python3
"""
Tests for scripts/build_food_db.py.

Run directly:

    python3 scripts/test_build_food_db.py

or under pytest if it is available. Deliberately dependency-free so it runs in
the same environments the builder itself supports (including Termux).
"""

from __future__ import annotations

import json
import os
import shutil
import sqlite3
import subprocess
import sys
import tempfile
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
REPO = os.path.dirname(HERE)
BUILDER = os.path.join(HERE, "build_food_db.py")

sys.path.insert(0, HERE)
import build_food_db as builder  # noqa: E402


SCHEMA_PATH = os.path.join(
    REPO, "core", "database", "schemas",
    "com.voidstack.fitness.database.VoidFitDatabase", "1.json",
)
SEED_PATH = os.path.join(
    REPO, "core", "database", "src", "main", "assets", "seed", "foods_seed.json",
)


def _require(path: str, what: str) -> None:
    if not os.path.exists(path):
        raise unittest.SkipTest("%s not found at %s" % (what, path))


class NormalisationTest(unittest.TestCase):
    """normalize_name must match FoodMapper.normalizeName in Kotlin."""

    def test_lowercases_and_strips_punctuation(self):
        self.assertEqual(builder.normalize_name("Paneer, full fat"), "paneer full fat")
        self.assertEqual(builder.normalize_name("Jalapeño  Poppers!"), "jalapeno poppers")
        self.assertEqual(builder.normalize_name("Dal (toor) — 2% fat"), "dal toor 2 fat")

    def test_strips_diacritics(self):
        self.assertEqual(builder.normalize_name("Crème Brûlée"), "creme brulee")

    def test_collapses_whitespace(self):
        self.assertEqual(builder.normalize_name("chicken    breast"), "chicken breast")
        self.assertEqual(builder.normalize_name("  padded  "), "padded")

    def test_matches_known_kotlin_expectations(self):
        # These exact pairs are asserted in MapperTest.kt on the Kotlin side.
        cases = {
            "Crème Brûlée": "creme brulee",
            "Jalapeño  Poppers!": "jalapeno poppers",
            "Dal (toor) — 2% fat": "dal toor 2 fat",
            "chicken    breast": "chicken breast",
        }
        for raw, expected in cases.items():
            self.assertEqual(builder.normalize_name(raw), expected, raw)


class IdTest(unittest.TestCase):
    def test_ids_are_deterministic_and_prefixed(self):
        self.assertEqual(
            builder.food_id("Chicken breast", "CORE"), builder.food_id("Chicken breast", "CORE")
        )
        self.assertTrue(builder.food_id("Chicken breast", "CORE").startswith("core_"))
        self.assertTrue(builder.food_id("Chicken breast", "USDA").startswith("usda_"))
        self.assertTrue(builder.food_id("Chicken breast", "IFCT").startswith("ifct_"))

    def test_ids_differ_across_sources(self):
        self.assertNotEqual(
            builder.food_id("Rice", "CORE"), builder.food_id("Rice", "USDA")
        )


class SchemaTest(unittest.TestCase):
    def setUp(self):
        _require(SCHEMA_PATH, "Room schema")

    def test_loads_every_table(self):
        schema = builder.RoomSchema.load(SCHEMA_PATH)
        self.assertEqual(schema.version, 1)
        self.assertEqual(len(schema.table_names()), 18)
        self.assertIn("foods", schema.table_names())
        self.assertIn("diary_entries", schema.table_names())

    def test_identity_hash_is_present(self):
        schema = builder.RoomSchema.load(SCHEMA_PATH)
        self.assertRegex(schema.identity_hash, r"^[0-9a-f]{32}$")

    def test_missing_schema_is_a_clear_error(self):
        with self.assertRaises(builder.BuildError):
            builder.RoomSchema.load("/nonexistent/schema.json")


class SeedTest(unittest.TestCase):
    def setUp(self):
        _require(SEED_PATH, "seed corpus")

    def test_loads_the_whole_corpus(self):
        rows = builder.load_seed_rows(SEED_PATH)
        self.assertGreaterEqual(len(rows), 250)

    def test_every_row_validates(self):
        rows = builder.load_seed_rows(SEED_PATH)
        errors, _warnings = builder.validate_rows(rows)
        self.assertEqual(errors, [])

    def test_nutrients_are_populated(self):
        rows = builder.load_seed_rows(SEED_PATH)
        chicken = next(r for r in rows if "Chicken breast" in r.name)
        self.assertGreater(chicken.nutrient("calories_kcal"), 0.0)
        self.assertGreater(chicken.nutrient("protein_g"), 0.0)

    def test_normalised_names_are_computed_not_trusted(self):
        rows = builder.load_seed_rows(SEED_PATH)
        for row in rows:
            self.assertEqual(row.name_normalized, builder.normalize_name(row.name))


class BuildTest(unittest.TestCase):
    def setUp(self):
        _require(SCHEMA_PATH, "Room schema")
        _require(SEED_PATH, "seed corpus")
        self.tmp = tempfile.mkdtemp(prefix="voidfit-db-")
        self.db_path = os.path.join(self.tmp, "food_core.db")

    def tearDown(self):
        shutil.rmtree(self.tmp, ignore_errors=True)

    def _build(self, limit=None, compress=False):
        schema = builder.RoomSchema.load(SCHEMA_PATH)
        rows = builder.load_seed_rows(SEED_PATH)
        if limit is not None:
            rows = rows[:limit]
        connection = builder.build_database(
            self.db_path, schema, rows, compress=compress,
        )
        return connection, rows, schema

    def test_builds_a_queryable_database(self):
        connection, rows, _schema = self._build()
        try:
            self.assertEqual(
                connection.execute("SELECT COUNT(*) FROM foods").fetchone()[0], len(rows)
            )
            self.assertEqual(
                connection.execute("SELECT COUNT(*) FROM foods_fts").fetchone()[0], len(rows)
            )
        finally:
            connection.close()

    def test_fts_index_answers_a_prefix_query(self):
        connection, _rows, _schema = self._build()
        try:
            hits = connection.execute(
                "SELECT f.name FROM foods f "
                "JOIN foods_fts ON f.rowid = foods_fts.rowid "
                "WHERE foods_fts MATCH ?",
                ("chicken*",),
            ).fetchall()
            self.assertTrue(any("Chicken" in h[0] for h in hits), hits)
        finally:
            connection.close()

    def test_index_is_fts4(self):
        connection, _rows, _schema = self._build(limit=10)
        try:
            sql = connection.execute(
                "SELECT sql FROM sqlite_master WHERE name = 'foods_fts'"
            ).fetchone()[0].lower()
            self.assertIn("using fts4", sql)
            self.assertNotIn("fts5", sql)
        finally:
            connection.close()

    def test_identity_hash_matches_room(self):
        connection, _rows, schema = self._build(limit=10)
        try:
            stored = connection.execute(
                "SELECT identity_hash FROM room_master_table WHERE id = 42"
            ).fetchone()[0]
            self.assertEqual(stored, schema.identity_hash)
        finally:
            connection.close()

    def test_user_version_is_set(self):
        connection, _rows, schema = self._build(limit=10)
        try:
            self.assertEqual(
                connection.execute("PRAGMA user_version").fetchone()[0], schema.version
            )
        finally:
            connection.close()

    def test_all_triggers_exist(self):
        connection, _rows, _schema = self._build(limit=10)
        try:
            names = {
                n for (n,) in connection.execute(
                    "SELECT name FROM sqlite_master WHERE type = 'trigger'"
                )
            }
            self.assertEqual(names, {"foods_ai", "foods_au", "foods_ad"})
        finally:
            connection.close()

    def test_verification_passes_on_a_real_build(self):
        connection, rows, _schema = self._build(limit=50)
        try:
            self.assertEqual(builder.verify_database(connection, len(rows)), [])
        finally:
            connection.close()

    def test_verification_detects_a_missing_index(self):
        connection, rows, _schema = self._build(limit=20)
        try:
            connection.execute("DELETE FROM foods_fts")
            problems = builder.verify_database(connection, len(rows))
            self.assertTrue(any("FTS index" in p for p in problems), problems)
        finally:
            connection.close()

    def test_triggers_keep_the_index_in_sync(self):
        connection, _rows, _schema = self._build(limit=5)
        try:
            # Every nutrient column is NOT NULL, so the fixture must supply them.
            columns = ", ".join("per100_" + c for c in builder.NUTRIENT_COLUMNS)
            placeholders = ", ".join("0" for _ in builder.NUTRIENT_COLUMNS)
            connection.execute(
                "INSERT INTO foods (id, name, name_normalized, serving_grams, "
                "serving_description, source, is_verified, is_user_created, popularity, "
                "diet_tags, allergens, created_at, updated_at, " + columns + ") VALUES "
                "('t1','Triggered tofu','triggered tofu',100,'100 g','USER',0,1,0,'','',0,0, "
                + placeholders + ")"
            )
            hits = connection.execute(
                "SELECT COUNT(*) FROM foods_fts WHERE foods_fts MATCH 'tofu*'"
            ).fetchone()[0]
            self.assertEqual(hits, 1)

            connection.execute("UPDATE foods SET name = 'Triggered tempeh' WHERE id = 't1'")
            self.assertEqual(
                connection.execute(
                    "SELECT COUNT(*) FROM foods_fts WHERE foods_fts MATCH 'tofu*'"
                ).fetchone()[0],
                0,
            )
            self.assertEqual(
                connection.execute(
                    "SELECT COUNT(*) FROM foods_fts WHERE foods_fts MATCH 'tempeh*'"
                ).fetchone()[0],
                1,
            )

            connection.execute("DELETE FROM foods WHERE id = 't1'")
            self.assertEqual(
                connection.execute(
                    "SELECT COUNT(*) FROM foods_fts WHERE foods_fts MATCH 'tempeh*'"
                ).fetchone()[0],
                0,
            )
        finally:
            connection.close()

    def test_compressed_build_is_smaller(self):
        plain = os.path.join(self.tmp, "plain.db")
        vacuumed = os.path.join(self.tmp, "vacuumed.db")
        schema = builder.RoomSchema.load(SCHEMA_PATH)
        rows = builder.load_seed_rows(SEED_PATH)

        builder.build_database(plain, schema, rows, compress=False).close()
        builder.build_database(vacuumed, schema, rows, compress=True).close()

        self.assertLess(os.path.getsize(vacuumed), os.path.getsize(plain) * 1.05)


class ValidationTest(unittest.TestCase):
    def _row(self, **nutrients):
        base = {column: 0.0 for column in builder.NUTRIENT_COLUMNS}
        base.update(nutrients)
        return builder.FoodRow(
            id="core_test", name="Test food", name_normalized="test food",
            brand=None, barcode=None, description=None, serving_grams=100.0,
            serving_description="100 g", grams_per_count=None, source="CORE",
            is_verified=True, is_user_created=False, popularity=0, category=None,
            aisle=None, diet_tags="", allergens="", created_at=0, updated_at=0,
            remote_revision=None, nutrients=base,
        )

    def test_balanced_food_passes(self):
        row = self._row(calories_kcal=200.0, protein_g=10.0, carbs_g=25.0, fat_g=8.0)
        errors, _warnings = builder.validate_rows([row])
        self.assertEqual(errors, [])

    def test_zero_calorie_food_is_rejected_unless_allowlisted(self):
        row = self._row()
        errors, _ = builder.validate_rows([row])
        self.assertTrue(any("no energy" in e for e in errors), errors)

        salt = self._row()
        salt.name = "Salt"
        salt.name_normalized = "salt"
        errors, _ = builder.validate_rows([salt])
        self.assertEqual(errors, [])

    def test_impossible_macros_are_rejected(self):
        row = self._row(calories_kcal=500.0, protein_g=60.0, carbs_g=60.0, fat_g=60.0)
        errors, _ = builder.validate_rows([row])
        self.assertTrue(any("macros sum" in e for e in errors), errors)

    def test_saturated_fat_above_total_fat_is_rejected(self):
        row = self._row(calories_kcal=100.0, fat_g=5.0, saturated_fat_g=9.0)
        errors, _ = builder.validate_rows([row])
        self.assertTrue(any("saturated fat" in e for e in errors), errors)

    def test_duplicate_ids_are_rejected(self):
        a = self._row(calories_kcal=100.0, protein_g=5.0)
        b = self._row(calories_kcal=100.0, protein_g=5.0)
        b.name = "Different name"
        b.name_normalized = "different name"
        errors, _ = builder.validate_rows([a, b])
        self.assertTrue(any("duplicate id" in e for e in errors), errors)

    def test_energy_drift_is_only_a_warning(self):
        # 300 kcal declared but macros imply ~100 kcal.
        row = self._row(calories_kcal=300.0, protein_g=25.0)
        errors, warnings = builder.validate_rows([row])
        self.assertEqual(errors, [])
        self.assertTrue(any("energy drift" in w for w in warnings), warnings)


class UsdaTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.mkdtemp(prefix="voidfit-usda-")

    def tearDown(self):
        shutil.rmtree(self.tmp, ignore_errors=True)

    def _write(self, name, text):
        path = os.path.join(self.tmp, name)
        with open(path, "w", encoding="utf-8") as handle:
            handle.write(text)
        return path

    def test_parses_a_minimal_download(self):
        self._write(
            "food.csv",
            "fdc_id,description\n"
            "1001,\"Chicken, broilers or fryers, breast, meat only, cooked, roasted\"\n"
            "1002,\"Rice, white, long-grain, regular, cooked\"\n",
        )
        self._write(
            "food_nutrient.csv",
            "fdc_id,nutrient_id,amount\n"
            "1001,1008,165\n1001,1003,31\n1001,1004,3.6\n1001,1093,74\n"
            "1002,1008,130\n1002,1003,2.7\n1002,1004,0.3\n",
        )
        rows = builder.load_usda_rows(self.tmp)
        self.assertEqual(len(rows), 2)
        chicken = next(r for r in rows if "Chicken" in r.name)
        self.assertAlmostEqual(chicken.nutrient("calories_kcal"), 165.0)
        self.assertAlmostEqual(chicken.nutrient("protein_g"), 31.0)
        self.assertAlmostEqual(chicken.nutrient("sodium_mg"), 74.0)
        self.assertEqual(chicken.source, builder.SOURCE_USDA)

    def test_rows_without_energy_are_skipped(self):
        self._write("food.csv", "fdc_id,description\n1001,Water\n")
        self._write("food_nutrient.csv", "fdc_id,nutrient_id,amount\n1001,1003,0\n")
        self.assertEqual(builder.load_usda_rows(self.tmp), [])

    def test_missing_files_is_a_clear_error(self):
        with self.assertRaises(builder.BuildError):
            builder.load_usda_rows(self.tmp)

    def test_unknown_nutrient_ids_are_ignored(self):
        self._write("food.csv", "fdc_id,description\n1001,Test food\n")
        self._write(
            "food_nutrient.csv",
            "fdc_id,nutrient_id,amount\n1001,1008,100\n1001,9999,50\n",
        )
        rows = builder.load_usda_rows(self.tmp)
        self.assertEqual(len(rows), 1)
        self.assertAlmostEqual(rows[0].nutrient("calories_kcal"), 100.0)


class IfctTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.mkdtemp(prefix="voidfit-ifct-")

    def tearDown(self):
        shutil.rmtree(self.tmp, ignore_errors=True)

    def test_parses_long_headers(self):
        path = os.path.join(self.tmp, "ifct.csv")
        with open(path, "w", encoding="utf-8") as handle:
            handle.write(
                "Food Name,Food Group,Energy (Kcal),Protein (g),"
                "Carbohydrate (g),Fat (g),Fibre (g)\n"
                "Rajma,Legumes,333,22.5,60.1,1.3,4.8\n"
            )
        rows = builder.load_ifct_rows(path)
        self.assertEqual(len(rows), 1)
        row = rows[0]
        self.assertEqual(row.name, "Rajma")
        self.assertAlmostEqual(row.nutrient("calories_kcal"), 333.0)
        self.assertAlmostEqual(row.nutrient("fiber_g"), 4.8)
        self.assertEqual(row.category, "Legumes")
        self.assertEqual(row.source, builder.SOURCE_IFCT)

    def test_blank_names_are_skipped(self):
        path = os.path.join(self.tmp, "ifct.csv")
        with open(path, "w", encoding="utf-8") as handle:
            handle.write("Food Name,Energy (Kcal)\n,100\nReal food,200\n")
        rows = builder.load_ifct_rows(path)
        self.assertEqual([r.name for r in rows], ["Real food"])


class CliTest(unittest.TestCase):
    """End-to-end through the command line, which is how the build runs it."""

    def setUp(self):
        _require(SCHEMA_PATH, "Room schema")
        _require(SEED_PATH, "seed corpus")
        self.tmp = tempfile.mkdtemp(prefix="voidfit-cli-")

    def tearDown(self):
        shutil.rmtree(self.tmp, ignore_errors=True)

    def _run(self, *args):
        return subprocess.run(
            [sys.executable, BUILDER] + list(args),
            capture_output=True, text=True, cwd=REPO,
        )

    def test_help_works(self):
        result = self._run("--help")
        self.assertEqual(result.returncode, 0)
        self.assertIn("--usda-dir", result.stdout)
        self.assertIn("--dry-run", result.stdout)

    def test_dry_run_writes_nothing(self):
        out = os.path.join(self.tmp, "should_not_exist.db")
        result = self._run("--dry-run", "--out", out)
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertFalse(os.path.exists(out))
        self.assertIn("253", result.stdout)

    def test_sample_build_succeeds(self):
        out = os.path.join(self.tmp, "sample.db")
        result = self._run("--sample", "25", "--out", out)
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertTrue(os.path.exists(out))

        connection = sqlite3.connect(out)
        try:
            self.assertEqual(
                connection.execute("SELECT COUNT(*) FROM foods").fetchone()[0], 25
            )
        finally:
            connection.close()

    def test_full_build_succeeds(self):
        out = os.path.join(self.tmp, "full.db")
        result = self._run("--out", out)
        self.assertEqual(result.returncode, 0, result.stderr)

        connection = sqlite3.connect(out)
        try:
            self.assertGreaterEqual(
                connection.execute("SELECT COUNT(*) FROM foods").fetchone()[0], 250
            )
            self.assertEqual(
                connection.execute("SELECT COUNT(*) FROM foods_fts").fetchone()[0],
                connection.execute("SELECT COUNT(*) FROM foods").fetchone()[0],
            )
        finally:
            connection.close()

    def test_missing_schema_fails_with_a_message(self):
        result = self._run("--schema", "/nonexistent.json", "--dry-run")
        self.assertEqual(result.returncode, 2)
        self.assertIn("Room schema not found", result.stderr)

    def test_committed_asset_is_up_to_date(self):
        """
        The shipped asset must match what the current builder produces.

        A stale binary in git is invisible until a user hits it, so the build is
        reproduced and compared against the committed file.
        """
        asset = os.path.join(
            REPO, "core", "database", "src", "main", "assets", "db", "food_core.db"
        )
        if not os.path.exists(asset):
            self.skipTest("no committed asset to compare")

        fresh = os.path.join(self.tmp, "fresh.db")
        result = self._run("--out", fresh)
        self.assertEqual(result.returncode, 0, result.stderr)

        def fingerprint(path):
            connection = sqlite3.connect(path)
            try:
                foods = connection.execute(
                    "SELECT id, name, per100_calories_kcal, per100_protein_g "
                    "FROM foods ORDER BY id"
                ).fetchall()
                count = connection.execute("SELECT COUNT(*) FROM foods_fts").fetchone()[0]
                return foods, count
            finally:
                connection.close()

        self.assertEqual(fingerprint(fresh), fingerprint(asset))


if __name__ == "__main__":
    unittest.main(verbosity=2)
