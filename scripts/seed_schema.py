#!/usr/bin/env python3
"""
Shared row schema for the VoidFit seed corpus.

Row data is authored with :func:`food`, which takes keyword arguments and emits
a fixed-position tuple. This exists because a 23-field positional tuple is
trivial to miscount; with keywords, a transposed value becomes a TypeError at
import time rather than a food with sugar in the sodium column.

Nothing here is food data — see ``seed_rows_*.py`` for that.
"""

from __future__ import annotations

# Positional layout of a row tuple. Order is frozen: the JSON writer in
# generate_seed_foods.py indexes rows through these constants.
F_NAME = 0
F_KCAL = 1
F_PROTEIN = 2
F_CARBS = 3
F_FAT = 4
F_FIBER = 5
F_SUGAR = 6
F_SATFAT = 7
F_SODIUM = 8
F_POTASSIUM = 9
F_CALCIUM = 10
F_IRON = 11
F_VITC = 12
F_VITA = 13
F_MAGNESIUM = 14
F_ZINC = 15
F_SERVING_G = 16
F_SERVING_DESC = 17
F_GRAMS_PER_COUNT = 18
F_CATEGORY = 19
F_DIET = 20
F_DESC = 21
F_POPULARITY = 22
F_ALCOHOL = 23

FIELD_COUNT = 24

# Grocery aisle per category, so the shopping list groups sensibly without every
# row repeating an aisle.
CATEGORY_AISLE = {
    "Grains & Cereals": "Pantry",
    "Breads & Roti": "Bakery",
    "Pulses & Legumes": "Pantry",
    "Dairy & Eggs": "Dairy",
    "Meat & Poultry": "Meat",
    "Fish & Seafood": "Meat",
    "Soy & Plant Protein": "Pantry",
    "Vegetables": "Produce",
    "Fruits": "Produce",
    "Nuts & Seeds": "Pantry",
    "Fats & Oils": "Pantry",
    "Condiments & Spices": "Pantry",
    "Beverages": "Beverages",
    "Snacks": "Snacks",
    "Prepared Dishes": "Frozen",
    "Supplements": "Health",
}

# Diet tokens understood by the app's filters.
DIET_TOKENS = {
    "VEGAN",
    "VEGETARIAN",
    "PESCATARIAN",
    "GLUTEN_FREE",
    "HIGH_PROTEIN",
    "LOW_CARB",
    "DAIRY_FREE",
}


def food(
    name: str,
    category: str,
    kcal: float,
    protein: float,
    carbs: float,
    fat: float,
    fiber: float = 0.0,
    sugar: float = 0.0,
    satfat: float = 0.0,
    sodium: float = 0.0,
    potassium: float = 0.0,
    calcium: float = 0.0,
    iron: float = 0.0,
    vitc: float = 0.0,
    vita: float = 0.0,
    magnesium: float = 0.0,
    zinc: float = 0.0,
    serving_g: float = 100.0,
    serving_desc: str | None = None,
    grams_per_count: float | None = None,
    diet: str = "",
    desc: str = "",
    popularity: int = 40,
    alcohol: float = 0.0,
) -> tuple:
    """
    Builds one row tuple.

    ``serving_desc`` defaults from ``serving_g`` so the common case stays terse;
    ``grams_per_count`` is only set for foods a person counts in pieces.
    ``alcohol`` is grams of ethanol per 100 g, which is why beer's energy total
    exceeds what its macros alone imply.
    """
    if category not in CATEGORY_AISLE:
        raise ValueError(f"{name}: unknown category {category!r}")
    for token in filter(None, (t.strip() for t in diet.split(","))):
        if token not in DIET_TOKENS:
            raise ValueError(f"{name}: unknown diet token {token!r}")
    if serving_desc is None:
        serving_desc = (
            f"1 serving ({int(serving_g)} g)" if serving_g != 100.0 else "100 g"
        )
    return (
        name.strip(),
        float(kcal),
        float(protein),
        float(carbs),
        float(fat),
        float(fiber),
        float(sugar),
        float(satfat),
        float(sodium),
        float(potassium),
        float(calcium),
        float(iron),
        float(vitc),
        float(vita),
        float(magnesium),
        float(zinc),
        float(serving_g),
        serving_desc,
        float(grams_per_count) if grams_per_count is not None else None,
        category,
        diet.strip(),
        desc.strip(),
        int(popularity),
        float(alcohol),
    )
