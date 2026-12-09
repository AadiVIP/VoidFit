"""
Fruits. Values are per 100 g of edible portion.

Tropical and Indian fruits lead because they are what actually gets eaten here;
temperate fruits follow. Sugar values are the natural fruit sugars, not added.
"""

from seed_schema import food

FRUIT = "Fruits"

ROWS = [
    # ------------------------------------------------------ indian fruit
    food(
        "Banana, ripe", FRUIT, 89, 1.1, 22.8, 0.3,
        fiber=2.6, sugar=12.2, satfat=0.1, sodium=1, potassium=358,
        calcium=5, iron=0.3, vitc=9, vita=3, magnesium=27, zinc=0.2,
        serving_g=118, serving_desc="1 medium (118 g)", grams_per_count=118,
        diet="VEGAN,VEGETARIAN,GLUTEN_FREE,DAIRY_FREE", popularity=88,
    ),
    food(
        "Mango, ripe", FRUIT, 60, 0.8, 15.0, 0.4,
        fiber=1.6, sugar=13.7, satfat=0.1, sodium=1, potassium=168,
        calcium=11, iron=0.2, vitc=36, vita=54, magnesium=10, zinc=0.1,
        serving_g=200, serving_desc="1 medium (200 g)", grams_per_count=200,
        diet="VEGAN,VEGETARIAN,GLUTEN_FREE,DAIRY_FREE", popularity=86,
    ),
    food(
        "Guava, raw", FRUIT, 68, 2.6, 14.3, 1.0,
        fiber=5.4, sugar=8.9, satfat=0.3, sodium=2, potassium=417,
        calcium=18, iron=0.3, vitc=228, vita=31, magnesium=22, zinc=0.2,
        serving_g=100, serving_desc="1 medium (100 g)", grams_per_count=100,
        diet="VEGAN,VEGETARIAN,GLUTEN_FREE,DAIRY_FREE", popularity=58,
        desc="One guava carries several times the vitamin C of an orange.",
    ),
    food(
        "Papaya, ripe", FRUIT, 43, 0.5, 10.8, 0.3,
        fiber=1.7, sugar=7.8, satfat=0.1, sodium=8, potassium=182,
        calcium=20, iron=0.3, vitc=61, vita=47, magnesium=21, zinc=0.1,
        serving_g=150, serving_desc="1 cup (150 g)",
        diet="VEGAN,VEGETARIAN,GLUTEN_FREE,DAIRY_FREE", popularity=60,
    ),
    food(
        "Orange, raw", FRUIT, 47, 0.9, 11.8, 0.1,
        fiber=2.4, sugar=9.4, satfat=0.0, sodium=0, potassium=181,
        calcium=40, iron=0.1, vitc=53, vita=11, magnesium=10, zinc=0.1,
        serving_g=140, serving_desc="1 medium (140 g)", grams_per_count=140,
        diet="VEGAN,VEGETARIAN,GLUTEN_FREE,DAIRY_FREE", popularity=66,
    ),
    food(
        "Apple, with skin", FRUIT, 52, 0.3, 13.8, 0.2,
        fiber=2.4, sugar=10.4, satfat=0.0, sodium=1, potassium=107,
        calcium=6, iron=0.1, vitc=5, vita=3, magnesium=5, zinc=0.0,
        serving_g=180, serving_desc="1 medium (180 g)", grams_per_count=180,
        diet="VEGAN,VEGETARIAN,GLUTEN_FREE,DAIRY_FREE", popularity=76,
    ),
    food(
        "Pomegranate, anar", FRUIT, 83, 1.7, 18.7, 1.2,
        fiber=4.0, sugar=13.7, satfat=0.1, sodium=3, potassium=236,
        calcium=10, iron=0.3, vitc=10, vita=0, magnesium=12, zinc=0.4,
        serving_g=100, serving_desc="1 cup arils (100 g)",
        diet="VEGAN,VEGETARIAN,GLUTEN_FREE,DAIRY_FREE", popularity=62,
    ),
    food(
        "Watermelon, raw", FRUIT, 30, 0.6, 7.6, 0.2,
        fiber=0.4, sugar=6.2, satfat=0.0, sodium=1, potassium=112,
        calcium=7, iron=0.2, vitc=8, vita=28, magnesium=10, zinc=0.1,
        serving_g=280, serving_desc="1 slice (280 g)",
        diet="VEGAN,VEGETARIAN,GLUTEN_FREE,DAIRY_FREE,LOW_CARB", popularity=64,
    ),
    food(
        "Muskmelon, cantaloupe", FRUIT, 34, 0.8, 8.2, 0.2,
        fiber=0.9, sugar=7.9, satfat=0.1, sodium=16, potassium=267,
        calcium=9, iron=0.2, vitc=37, vita=169, magnesium=12, zinc=0.2,
        serving_g=160, serving_desc="1 cup (160 g)",
        diet="VEGAN,VEGETARIAN,GLUTEN_FREE,DAIRY_FREE", popularity=46,
    ),
    food(
        "Grapes, raw", FRUIT, 69, 0.7, 18.1, 0.2,
        fiber=0.9, sugar=15.5, satfat=0.1, sodium=2, potassium=191,
        calcium=10, iron=0.4, vitc=4, vita=3, magnesium=7, zinc=0.1,
        serving_g=100, serving_desc="1 cup (100 g)",
        diet="VEGAN,VEGETARIAN,GLUTEN_FREE,DAIRY_FREE", popularity=54,
    ),
    food(
        "Chikoo, sapota", FRUIT, 83, 0.4, 20.0, 1.1,
        fiber=5.3, sugar=15.0, satfat=0.2, sodium=12, potassium=193,
        calcium=21, iron=0.8, vitc=15, vita=3, magnesium=12, zinc=0.1,
        serving_g=100, serving_desc="1 fruit (100 g)", grams_per_count=100,
        diet="VEGAN,VEGETARIAN,GLUTEN_FREE,DAIRY_FREE", popularity=40,
    ),
    food(
        "Pear, with skin", FRUIT, 57, 0.4, 15.2, 0.1,
        fiber=3.1, sugar=9.8, satfat=0.0, sodium=1, potassium=116,
        calcium=9, iron=0.2, vitc=4, vita=1, magnesium=7, zinc=0.1,
        serving_g=180, serving_desc="1 medium (180 g)", grams_per_count=180,
        diet="VEGAN,VEGETARIAN,GLUTEN_FREE,DAIRY_FREE", popularity=44,
    ),
    food(
        "Pineapple, raw", FRUIT, 50, 0.5, 13.1, 0.1,
        fiber=1.4, sugar=9.9, satfat=0.0, sodium=1, potassium=109,
        calcium=13, iron=0.3, vitc=48, vita=3, magnesium=12, zinc=0.1,
        serving_g=165, serving_desc="1 cup (165 g)",
        diet="VEGAN,VEGETARIAN,GLUTEN_FREE,DAIRY_FREE", popularity=50,
    ),
    food(
        "Strawberry, raw", FRUIT, 32, 0.7, 7.7, 0.3,
        fiber=2.0, sugar=4.9, satfat=0.0, sodium=1, potassium=153,
        calcium=16, iron=0.4, vitc=59, vita=1, magnesium=13, zinc=0.1,
        serving_g=150, serving_desc="1 cup (150 g)",
        diet="VEGAN,VEGETARIAN,GLUTEN_FREE,DAIRY_FREE,LOW_CARB", popularity=56,
    ),
    food(
        "Blueberry, raw", FRUIT, 57, 0.7, 14.5, 0.3,
        fiber=2.4, sugar=10.0, satfat=0.0, sodium=1, potassium=77,
        calcium=6, iron=0.3, vitc=10, vita=3, magnesium=6, zinc=0.2,
        serving_g=100, serving_desc="1 cup (100 g)",
        diet="VEGAN,VEGETARIAN,GLUTEN_FREE,DAIRY_FREE", popularity=48,
    ),
    food(
        "Dates, medjool", FRUIT, 277, 1.8, 75.0, 0.2,
        fiber=6.7, sugar=66.5, satfat=0.0, sodium=1, potassium=696,
        calcium=64, iron=0.9, vitc=0, vita=0, magnesium=54, zinc=0.4,
        serving_g=24, serving_desc="2 dates (24 g)", grams_per_count=12,
        diet="VEGAN,VEGETARIAN,GLUTEN_FREE,DAIRY_FREE", popularity=52,
        desc="Very high natural sugar; two dates is a realistic portion.",
    ),
    food(
        "Raisins, kishmish", FRUIT, 299, 3.1, 79.2, 0.5,
        fiber=3.7, sugar=59.2, satfat=0.1, sodium=11, potassium=749,
        calcium=50, iron=1.9, vitc=2, vita=0, magnesium=32, zinc=0.2,
        serving_g=30, serving_desc="2 tbsp (30 g)",
        diet="VEGAN,VEGETARIAN,GLUTEN_FREE,DAIRY_FREE", popularity=46,
    ),
    food(
        "Lemon, juice", FRUIT, 22, 1.1, 6.9, 0.2,
        fiber=0.3, sugar=2.5, satfat=0.0, sodium=1, potassium=103,
        calcium=6, iron=0.1, vitc=39, vita=0, magnesium=6, zinc=0.1,
        serving_g=15, serving_desc="1 tbsp (15 ml)",
        diet="VEGAN,VEGETARIAN,GLUTEN_FREE,DAIRY_FREE,LOW_CARB", popularity=42,
    ),
    food(
        "Avocado", FRUIT, 160, 2.0, 8.5, 14.7,
        fiber=6.7, sugar=0.7, satfat=2.1, sodium=7, potassium=485,
        calcium=12, iron=0.6, vitc=10, vita=7, magnesium=29, zinc=0.6,
        serving_g=100, serving_desc="1/2 fruit (100 g)",
        diet="VEGAN,VEGETARIAN,GLUTEN_FREE,DAIRY_FREE,LOW_CARB", popularity=60,
    ),

    food(
        "Litchi, lychee", FRUIT, 66, 0.8, 16.5, 0.4,
        fiber=1.3, sugar=15.2, satfat=0.1, sodium=1, potassium=171,
        calcium=5, iron=0.3, vitc=72, vita=0, magnesium=10, zinc=0.1,
        serving_g=100, serving_desc="8 fruits (100 g)",
        diet="VEGAN,VEGETARIAN,GLUTEN_FREE,DAIRY_FREE", popularity=54,
    ),
    food(
        "Kiwi", FRUIT, 61, 1.1, 14.7, 0.5,
        fiber=3.0, sugar=9.0, satfat=0.0, sodium=3, potassium=312,
        calcium=34, iron=0.3, vitc=93, vita=4, magnesium=17, zinc=0.1,
        serving_g=75, serving_desc="1 fruit (75 g)", grams_per_count=75,
        diet="VEGAN,VEGETARIAN,GLUTEN_FREE,DAIRY_FREE", popularity=46,
    ),
    food(
        "Peach", FRUIT, 39, 0.9, 9.5, 0.3,
        fiber=1.5, sugar=8.4, satfat=0.0, sodium=0, potassium=190,
        calcium=6, iron=0.3, vitc=7, vita=16, magnesium=9, zinc=0.2,
        serving_g=150, serving_desc="1 medium (150 g)", grams_per_count=150,
        diet="VEGAN,VEGETARIAN,GLUTEN_FREE,DAIRY_FREE", popularity=34,
    ),
    food(
        "Plum", FRUIT, 46, 0.7, 11.4, 0.3,
        fiber=1.4, sugar=9.9, satfat=0.0, sodium=0, potassium=157,
        calcium=6, iron=0.2, vitc=10, vita=17, magnesium=7, zinc=0.1,
        serving_g=70, serving_desc="1 medium (70 g)", grams_per_count=70,
        diet="VEGAN,VEGETARIAN,GLUTEN_FREE,DAIRY_FREE", popularity=32,
    ),
    food(
        "Amla, Indian gooseberry", FRUIT, 44, 0.9, 10.2, 0.6,
        fiber=4.3, sugar=3.0, satfat=0.1, sodium=1, potassium=198,
        calcium=25, iron=0.3, vitc=600, vita=3, magnesium=10, zinc=0.1,
        serving_g=50, serving_desc="1 fruit (50 g)", grams_per_count=50,
        diet="VEGAN,VEGETARIAN,GLUTEN_FREE,DAIRY_FREE", popularity=40,
        desc="Extremely high vitamin C; usually eaten as murabba or juice.",
    ),
    food(
        "Jamun, java plum", FRUIT, 60, 0.7, 15.6, 0.3,
        fiber=3.0, sugar=12.0, satfat=0.1, sodium=2, potassium=190,
        calcium=15, iron=0.4, vitc=18, vita=1, magnesium=12, zinc=0.2,
        serving_g=100, serving_desc="1 cup (100 g)",
        diet="VEGAN,VEGETARIAN,GLUTEN_FREE,DAIRY_FREE", popularity=38,
    ),
    food(
        "Sitaphal, custard apple", FRUIT, 94, 1.6, 23.6, 0.3,
        fiber=4.4, sugar=15.0, satfat=0.1, sodium=4, potassium=382,
        calcium=24, iron=0.4, vitc=36, vita=1, magnesium=21, zinc=0.2,
        serving_g=100, serving_desc="1/2 fruit (100 g)",
        diet="VEGAN,VEGETARIAN,GLUTEN_FREE,DAIRY_FREE", popularity=42,
    ),
    food(
        "Fig, anjeer, fresh", FRUIT, 74, 0.8, 19.2, 0.3,
        fiber=2.9, sugar=16.3, satfat=0.1, sodium=1, potassium=232,
        calcium=35, iron=0.4, vitc=2, vita=7, magnesium=17, zinc=0.2,
        serving_g=100, serving_desc="2 fruits (100 g)",
        diet="VEGAN,VEGETARIAN,GLUTEN_FREE,DAIRY_FREE", popularity=36,
    ),
]
