"""
Nuts, seeds, fats and oils, plus condiments. Values are per 100 g.

Oils are pure fat at about 900 kcal per 100 g, which is why the app's portion
picker defaults them to teaspoons. Getting a "tablespoon of oil" wrong by 3x is
a 300 kcal error in a single diary row.
"""

from seed_schema import food

NUTS = "Nuts & Seeds"
FATS = "Fats & Oils"
COND = "Condiments & Spices"

ROWS = [
    # ------------------------------------------------------------- nuts
    food(
        "Almonds", NUTS, 579, 21.2, 21.6, 49.9,
        fiber=12.5, sugar=4.4, satfat=3.8, sodium=1, potassium=733,
        calcium=269, iron=3.7, vitc=0, vita=0, magnesium=270, zinc=3.1,
        serving_g=28, serving_desc="23 almonds (28 g)",
        diet="VEGAN,VEGETARIAN,GLUTEN_FREE,DAIRY_FREE,HIGH_PROTEIN", popularity=80,
        desc="A one-ounce handful is 23 kernels.",
    ),
    food(
        "Walnuts", NUTS, 654, 15.2, 13.7, 65.2,
        fiber=6.7, sugar=2.6, satfat=6.1, sodium=2, potassium=441,
        calcium=98, iron=2.9, vitc=1, vita=1, magnesium=158, zinc=3.1,
        serving_g=28, serving_desc="14 halves (28 g)",
        diet="VEGAN,VEGETARIAN,GLUTEN_FREE,DAIRY_FREE", popularity=58,
    ),
    food(
        "Cashew nuts", NUTS, 553, 18.2, 30.2, 43.9,
        fiber=3.3, sugar=5.9, satfat=7.8, sodium=12, potassium=660,
        calcium=37, iron=6.7, vitc=0, vita=0, magnesium=292, zinc=5.8,
        serving_g=28, serving_desc="18 cashews (28 g)",
        diet="VEGAN,VEGETARIAN,GLUTEN_FREE,DAIRY_FREE", popularity=62,
    ),
    food(
        "Pistachios", NUTS, 560, 20.2, 27.2, 45.3,
        fiber=10.6, sugar=7.7, satfat=5.7, sodium=1, potassium=1025,
        calcium=105, iron=3.9, vitc=6, vita=13, magnesium=121, zinc=2.2,
        serving_g=28, serving_desc="49 kernels (28 g)",
        diet="VEGAN,VEGETARIAN,GLUTEN_FREE,DAIRY_FREE", popularity=50,
    ),
    food(
        "Peanuts, roasted", NUTS, 587, 24.4, 21.3, 49.7,
        fiber=8.5, sugar=4.0, satfat=6.3, sodium=6, potassium=634,
        calcium=54, iron=2.3, vitc=0, vita=0, magnesium=176, zinc=2.9,
        serving_g=30, serving_desc="1 handful (30 g)",
        diet="VEGAN,VEGETARIAN,GLUTEN_FREE,DAIRY_FREE,HIGH_PROTEIN", popularity=64,
    ),
    food(
        "Chia seeds", NUTS, 486, 16.5, 42.1, 30.7,
        fiber=34.4, sugar=0.0, satfat=3.3, sodium=16, potassium=407,
        calcium=631, iron=7.7, vitc=1, vita=0, magnesium=335, zinc=4.6,
        serving_g=15, serving_desc="1 tbsp (15 g)",
        diet="VEGAN,VEGETARIAN,GLUTEN_FREE,DAIRY_FREE", popularity=56,
    ),
    food(
        "Flax seeds, alsi", NUTS, 534, 18.3, 28.9, 42.2,
        fiber=27.3, sugar=1.5, satfat=3.7, sodium=30, potassium=813,
        calcium=255, iron=5.7, vitc=1, vita=0, magnesium=392, zinc=4.3,
        serving_g=10, serving_desc="1 tbsp (10 g)",
        diet="VEGAN,VEGETARIAN,GLUTEN_FREE,DAIRY_FREE", popularity=52,
    ),
    food(
        "Pumpkin seeds", NUTS, 559, 30.2, 10.7, 49.0,
        fiber=6.0, sugar=1.4, satfat=8.7, sodium=7, potassium=809,
        calcium=46, iron=8.8, vitc=2, vita=1, magnesium=592, zinc=7.8,
        serving_g=15, serving_desc="1 tbsp (15 g)",
        diet="VEGAN,VEGETARIAN,GLUTEN_FREE,DAIRY_FREE,HIGH_PROTEIN", popularity=48,
    ),
    food(
        "Sesame seeds, til", NUTS, 573, 17.7, 23.4, 49.7,
        fiber=11.8, sugar=0.3, satfat=7.0, sodium=11, potassium=468,
        calcium=975, iron=14.6, vitc=0, vita=1, magnesium=351, zinc=7.8,
        serving_g=10, serving_desc="1 tbsp (10 g)",
        diet="VEGAN,VEGETARIAN,GLUTEN_FREE,DAIRY_FREE", popularity=44,
    ),
    food(
        "Coconut, fresh, grated", NUTS, 354, 3.3, 15.2, 33.5,
        fiber=9.0, sugar=6.2, satfat=29.7, sodium=20, potassium=356,
        calcium=14, iron=2.4, vitc=3, vita=0, magnesium=32, zinc=1.1,
        serving_g=30, serving_desc="1/4 cup (30 g)",
        diet="VEGAN,VEGETARIAN,GLUTEN_FREE,DAIRY_FREE", popularity=42,
    ),
    # -------------------------------------------------------------- fats
    food(
        "Mustard oil", FATS, 884, 0.0, 0.0, 100.0,
        fiber=0.0, sugar=0.0, satfat=11.6, sodium=0, potassium=0,
        calcium=0, iron=0.0, vitc=0, vita=0, magnesium=0, zinc=0.0,
        serving_g=5, serving_desc="1 tsp (5 ml)",
        diet="VEGAN,VEGETARIAN,GLUTEN_FREE,DAIRY_FREE,LOW_CARB", popularity=70,
        desc="Kachi ghani mustard oil. Pure fat; measure in teaspoons.",
    ),
    food(
        "Sunflower oil", FATS, 884, 0.0, 0.0, 100.0,
        fiber=0.0, sugar=0.0, satfat=10.3, sodium=0, potassium=0,
        calcium=0, iron=0.0, vitc=0, vita=41, magnesium=0, zinc=0.0,
        serving_g=5, serving_desc="1 tsp (5 ml)",
        diet="VEGAN,VEGETARIAN,GLUTEN_FREE,DAIRY_FREE,LOW_CARB", popularity=66,
    ),
    food(
        "Coconut oil", FATS, 892, 0.0, 0.0, 99.1,
        fiber=0.0, sugar=0.0, satfat=82.5, sodium=0, potassium=0,
        calcium=1, iron=0.0, vitc=0, vita=0, magnesium=0, zinc=0.0,
        serving_g=5, serving_desc="1 tsp (5 ml)",
        diet="VEGAN,VEGETARIAN,GLUTEN_FREE,DAIRY_FREE,LOW_CARB", popularity=54,
    ),
    food(
        "Olive oil, extra virgin", FATS, 884, 0.0, 0.0, 100.0,
        fiber=0.0, sugar=0.0, satfat=13.8, sodium=2, potassium=1,
        calcium=1, iron=0.6, vitc=0, vita=0, magnesium=0, zinc=0.0,
        serving_g=5, serving_desc="1 tsp (5 ml)",
        diet="VEGAN,VEGETARIAN,GLUTEN_FREE,DAIRY_FREE,LOW_CARB", popularity=60,
    ),
    food(
        "Groundnut oil", FATS, 884, 0.0, 0.0, 100.0,
        fiber=0.0, sugar=0.0, satfat=17.0, sodium=0, potassium=0,
        calcium=0, iron=0.0, vitc=0, vita=0, magnesium=0, zinc=0.0,
        serving_g=5, serving_desc="1 tsp (5 ml)",
        diet="VEGAN,VEGETARIAN,GLUTEN_FREE,DAIRY_FREE,LOW_CARB", popularity=62,
    ),
    # --------------------------------------------------------- condiments
    food(
        "Sugar, white", COND, 400, 0.0, 100.0, 0.0,
        fiber=0.0, sugar=100.0, satfat=0.0, sodium=1, potassium=2,
        calcium=1, iron=0.0, vitc=0, vita=0, magnesium=0, zinc=0.0,
        serving_g=4, serving_desc="1 tsp (4 g)",
        diet="VEGAN,VEGETARIAN,GLUTEN_FREE,DAIRY_FREE", popularity=72,
    ),
    food(
        "Jaggery, gur", COND, 383, 0.4, 98.0, 0.1,
        fiber=0.0, sugar=95.0, satfat=0.0, sodium=30, potassium=105,
        calcium=80, iron=11.0, vitc=0, vita=0, magnesium=70, zinc=0.5,
        serving_g=10, serving_desc="1 tsp (10 g)",
        diet="VEGETARIAN,GLUTEN_FREE,DAIRY_FREE", popularity=48,
        desc="Unrefined cane sugar; same calories as sugar, trace minerals.",
    ),
    food(
        "Honey", COND, 304, 0.3, 82.4, 0.0,
        fiber=0.0, sugar=82.1, satfat=0.0, sodium=4, potassium=52,
        calcium=6, iron=0.4, vitc=1, vita=0, magnesium=2, zinc=0.2,
        serving_g=21, serving_desc="1 tbsp (21 g)",
        diet="VEGETARIAN,GLUTEN_FREE,DAIRY_FREE", popularity=58,
    ),
    food(
        "Salt", COND, 0, 0.0, 0.0, 0.0,
        fiber=0.0, sugar=0.0, satfat=0.0, sodium=38758, potassium=8,
        calcium=24, iron=0.3, vitc=0, vita=0, magnesium=1, zinc=0.1,
        serving_g=1, serving_desc="1 pinch (1 g)",
        diet="VEGAN,VEGETARIAN,GLUTEN_FREE,DAIRY_FREE", popularity=40,
        desc="Pure sodium chloride. Zero calories; nearly 39000 mg sodium per 100 g.",
    ),
    food(
        "Soy sauce", COND, 53, 8.1, 4.9, 0.6,
        fiber=0.8, sugar=0.4, satfat=0.1, sodium=5493, potassium=435,
        calcium=33, iron=1.5, vitc=0, vita=0, magnesium=74, zinc=0.9,
        serving_g=15, serving_desc="1 tbsp (15 ml)",
        diet="VEGAN,VEGETARIAN,DAIRY_FREE", popularity=44,
    ),
    food(
        "Tomato ketchup", COND, 112, 1.2, 26.0, 0.1,
        fiber=0.6, sugar=21.8, satfat=0.0, sodium=907, potassium=382,
        calcium=15, iron=0.4, vitc=4, vita=26, magnesium=15, zinc=0.2,
        serving_g=15, serving_desc="1 tbsp (15 g)",
        diet="VEGAN,VEGETARIAN,GLUTEN_FREE,DAIRY_FREE", popularity=56,
    ),
    food(
        "Turmeric powder, haldi", COND, 312, 9.7, 67.1, 3.3,
        fiber=22.7, sugar=3.2, satfat=1.7, sodium=27, potassium=2080,
        calcium=168, iron=55.0, vitc=0, vita=0, magnesium=208, zinc=4.4,
        serving_g=2, serving_desc="1 tsp (2 g)",
        diet="VEGAN,VEGETARIAN,GLUTEN_FREE,DAIRY_FREE", popularity=38,
    ),
    food(
        "Coconut milk, thick", COND, 230, 2.3, 5.5, 24.0,
        fiber=2.2, sugar=3.3, satfat=21.1, sodium=15, potassium=263,
        calcium=16, iron=1.6, vitc=1, vita=0, magnesium=37, zinc=0.7,
        serving_g=50, serving_desc="1/4 cup (50 ml)",
        diet="VEGAN,VEGETARIAN,GLUTEN_FREE,DAIRY_FREE", popularity=50,
    ),
]
