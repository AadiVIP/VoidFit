"""
Soy, plant protein and supplements. Values are per 100 g of dry powder or
prepared product.

Whey and soy protein isolates are the two powders that actually get logged in
India, and their labels differ from US defaults, so the values here follow the
standard 80 percent concentrate/isolate profile rather than a specific brand.
"""

from seed_schema import food

PLANT = "Soy & Plant Protein"
SUPP = "Supplements"

ROWS = [
    # -------------------------------------------------------------- soy
    food(
        "Tofu, firm", PLANT, 144, 17.3, 2.8, 8.7,
        fiber=2.3, sugar=0.6, satfat=1.3, sodium=14, potassium=237,
        calcium=683, iron=2.7, vitc=0, vita=0, magnesium=58, zinc=1.6,
        serving_g=100, serving_desc="1 block (100 g)",
        diet="VEGAN,VEGETARIAN,GLUTEN_FREE,DAIRY_FREE,HIGH_PROTEIN,LOW_CARB",
        popularity=66,
        desc="Soybean curd set with calcium salts; absorbs any marinade.",
    ),
    food(
        "Tofu, silken", PLANT, 55, 5.3, 2.0, 2.7,
        fiber=0.3, sugar=0.6, satfat=0.4, sodium=5, potassium=120,
        calcium=30, iron=0.8, vitc=0, vita=0, magnesium=25, zinc=0.6,
        serving_g=100, serving_desc="1 block (100 g)",
        diet="VEGAN,VEGETARIAN,GLUTEN_FREE,DAIRY_FREE,LOW_CARB", popularity=42,
    ),
    food(
        "Soy chunks, dry", PLANT, 336, 52.0, 33.0, 0.5,
        fiber=13.0, sugar=6.0, satfat=0.1, sodium=20, potassium=1980,
        calcium=340, iron=9.0, vitc=0, vita=0, magnesium=290, zinc=4.0,
        serving_g=25, serving_desc="1 serving dry (25 g)",
        diet="VEGAN,VEGETARIAN,GLUTEN_FREE,DAIRY_FREE,HIGH_PROTEIN,LOW_CARB",
        popularity=72,
        desc="Textured soy protein. Doubles or triples in weight when soaked.",
    ),
    food(
        "Soy chunks, cooked", PLANT, 105, 16.0, 10.5, 0.2,
        fiber=4.0, sugar=2.0, satfat=0.1, sodium=90, potassium=620,
        calcium=110, iron=2.9, vitc=0, vita=0, magnesium=95, zinc=1.3,
        serving_g=150, serving_desc="1 bowl (150 g)",
        diet="VEGAN,VEGETARIAN,GLUTEN_FREE,DAIRY_FREE,HIGH_PROTEIN,LOW_CARB",
        popularity=64,
        desc="Soy chunks after soaking and squeezing; the form that gets cooked.",
    ),
    food(
        "Soy milk, unsweetened", PLANT, 33, 3.3, 1.7, 1.8,
        fiber=0.6, sugar=0.4, satfat=0.2, sodium=51, potassium=123,
        calcium=120, iron=0.6, vitc=0, vita=0, magnesium=15, zinc=0.4,
        serving_g=240, serving_desc="1 glass (240 ml)",
        diet="VEGAN,VEGETARIAN,GLUTEN_FREE,DAIRY_FREE", popularity=48,
    ),
    food(
        "Soya flour, defatted", PLANT, 330, 50.0, 30.0, 1.5,
        fiber=20.0, sugar=6.0, satfat=0.3, sodium=20, potassium=2000,
        calcium=240, iron=9.0, vitc=0, vita=0, magnesium=290, zinc=5.0,
        serving_g=20, serving_desc="2 tbsp (20 g)",
        diet="VEGAN,VEGETARIAN,GLUTEN_FREE,DAIRY_FREE,HIGH_PROTEIN", popularity=38,
    ),
    food(
        "Tempeh", PLANT, 192, 20.3, 7.6, 10.8,
        fiber=5.0, sugar=0.5, satfat=2.2, sodium=9, potassium=412,
        calcium=111, iron=2.7, vitc=0, vita=0, magnesium=81, zinc=1.1,
        serving_g=100, serving_desc="1 serving (100 g)",
        diet="VEGAN,VEGETARIAN,GLUTEN_FREE,DAIRY_FREE,HIGH_PROTEIN", popularity=36,
    ),
    # ---------------------------------------------------- plant milks
    food(
        "Almond milk, unsweetened", PLANT, 15, 0.6, 0.6, 1.2,
        fiber=0.3, sugar=0.3, satfat=0.1, sodium=60, potassium=67,
        calcium=120, iron=0.3, vitc=0, vita=0, magnesium=7, zinc=0.1,
        serving_g=240, serving_desc="1 glass (240 ml)",
        diet="VEGAN,VEGETARIAN,GLUTEN_FREE,DAIRY_FREE,LOW_CARB", popularity=44,
    ),
    food(
        "Oat milk, unsweetened", PLANT, 45, 1.0, 6.5, 1.5,
        fiber=0.8, sugar=3.3, satfat=0.2, sodium=50, potassium=70,
        calcium=120, iron=0.2, vitc=0, vita=0, magnesium=8, zinc=0.2,
        serving_g=240, serving_desc="1 glass (240 ml)",
        diet="VEGAN,VEGETARIAN,DAIRY_FREE", popularity=46,
    ),
    # ------------------------------------------------------- powders
    food(
        "Whey protein concentrate, 80 percent", SUPP, 380, 78.0, 8.0, 5.0,
        fiber=0.0, sugar=5.0, satfat=3.0, sodium=200, potassium=500,
        calcium=400, iron=1.0, vitc=0, vita=0, magnesium=60, zinc=2.0,
        serving_g=30, serving_desc="1 scoop (30 g)",
        diet="VEGETARIAN,GLUTEN_FREE,HIGH_PROTEIN,LOW_CARB", popularity=88,
        desc="Standard 80 percent whey concentrate. One scoop is about 24 g protein.",
    ),
    food(
        "Whey protein isolate, 90 percent", SUPP, 370, 88.0, 2.0, 1.0,
        fiber=0.0, sugar=1.0, satfat=0.3, sodium=180, potassium=450,
        calcium=500, iron=0.8, vitc=0, vita=0, magnesium=55, zinc=1.8,
        serving_g=30, serving_desc="1 scoop (30 g)",
        diet="VEGETARIAN,GLUTEN_FREE,HIGH_PROTEIN,LOW_CARB", popularity=82,
        desc="Filtered isolate, lactose-free, minimal carbs and fat.",
    ),
    food(
        "Pea protein isolate", SUPP, 375, 80.0, 5.0, 5.0,
        fiber=3.0, sugar=1.0, satfat=0.8, sodium=700, potassium=200,
        calcium=100, iron=8.0, vitc=0, vita=0, magnesium=60, zinc=3.0,
        serving_g=30, serving_desc="1 scoop (30 g)",
        diet="VEGAN,VEGETARIAN,GLUTEN_FREE,DAIRY_FREE,HIGH_PROTEIN,LOW_CARB",
        popularity=54,
    ),
    food(
        "Soy protein isolate", SUPP, 375, 88.0, 2.0, 1.5,
        fiber=1.0, sugar=0.5, satfat=0.3, sodium=900, potassium=200,
        calcium=180, iron=9.0, vitc=0, vita=0, magnesium=50, zinc=3.5,
        serving_g=30, serving_desc="1 scoop (30 g)",
        diet="VEGAN,VEGETARIAN,GLUTEN_FREE,DAIRY_FREE,HIGH_PROTEIN,LOW_CARB",
        popularity=46,
    ),
    food(
        "Casein protein", SUPP, 375, 80.0, 6.0, 3.0,
        fiber=0.0, sugar=3.0, satfat=1.8, sodium=400, potassium=450,
        calcium=1200, iron=0.5, vitc=0, vita=0, magnesium=60, zinc=3.0,
        serving_g=30, serving_desc="1 scoop (30 g)",
        diet="VEGETARIAN,GLUTEN_FREE,HIGH_PROTEIN,LOW_CARB", popularity=44,
        desc="Slow-digesting milk protein, taken before bed.",
    ),
    food(
        "Protein bar, whey", SUPP, 380, 30.0, 40.0, 10.0,
        fiber=8.0, sugar=8.0, satfat=4.0, sodium=300, potassium=300,
        calcium=250, iron=2.0, vitc=0, vita=0, magnesium=60, zinc=2.0,
        serving_g=60, serving_desc="1 bar (60 g)", grams_per_count=60,
        diet="VEGETARIAN,HIGH_PROTEIN", popularity=58,
    ),
    food(
        "Peanut butter, natural", SUPP, 588, 25.0, 20.0, 50.0,
        fiber=6.0, sugar=9.0, satfat=10.0, sodium=17, potassium=649,
        calcium=43, iron=1.9, vitc=0, vita=0, magnesium=154, zinc=2.5,
        serving_g=32, serving_desc="2 tbsp (32 g)",
        diet="VEGAN,VEGETARIAN,GLUTEN_FREE,DAIRY_FREE,HIGH_PROTEIN", popularity=76,
        desc="Ground peanuts only, no palm oil or sugar added.",
    ),

    food(
        "Soya granules, dry", PLANT, 340, 51.0, 31.0, 1.0,
        fiber=13.0, sugar=5.0, satfat=0.2, sodium=25, potassium=1900,
        calcium=330, iron=9.0, vitc=0, vita=0, magnesium=280, zinc=4.2,
        serving_g=25, serving_desc="1 serving dry (25 g)",
        diet="VEGAN,VEGETARIAN,GLUTEN_FREE,DAIRY_FREE,HIGH_PROTEIN,LOW_CARB",
        popularity=56,
        desc="Finely textured soy protein for keema-style dishes.",
    ),
    food(
        "Soya chaap, cooked", PLANT, 200, 22.0, 10.0, 8.0,
        fiber=3.0, sugar=2.0, satfat=1.2, sodium=420, potassium=350,
        calcium=120, iron=3.0, vitc=0, vita=0, magnesium=90, zinc=1.6,
        serving_g=150, serving_desc="2 sticks (150 g)",
        diet="VEGETARIAN,GLUTEN_FREE,HIGH_PROTEIN", popularity=50,
    ),
    food(
        "Edamame, cooked", PLANT, 121, 11.9, 8.9, 5.2,
        fiber=5.2, sugar=2.2, satfat=0.6, sodium=6, potassium=436,
        calcium=63, iron=2.3, vitc=6, vita=9, magnesium=64, zinc=1.4,
        serving_g=100, serving_desc="1 cup (100 g)",
        diet="VEGAN,VEGETARIAN,GLUTEN_FREE,DAIRY_FREE,HIGH_PROTEIN", popularity=52,
    ),
    food(
        "Black bean, cooked", PLANT, 132, 8.9, 23.7, 0.5,
        fiber=8.7, sugar=0.3, satfat=0.1, sodium=1, potassium=355,
        calcium=27, iron=2.1, vitc=0, vita=0, magnesium=70, zinc=1.1,
        serving_g=150, serving_desc="1 cup (150 g)",
        diet="VEGAN,VEGETARIAN,GLUTEN_FREE,DAIRY_FREE,HIGH_PROTEIN", popularity=48,
    ),
    food(
        "Lentil soup", PLANT, 90, 5.5, 14.0, 1.5,
        fiber=3.5, sugar=1.5, satfat=0.3, sodium=300, potassium=210,
        calcium=25, iron=1.8, vitc=5, vita=10, magnesium=25, zinc=0.7,
        serving_g=250, serving_desc="1 bowl (250 g)",
        diet="VEGAN,VEGETARIAN,DAIRY_FREE,HIGH_PROTEIN", popularity=44,
    ),
    food(
        "Nutritional yeast", PLANT, 385, 45.0, 36.0, 5.0,
        fiber=20.0, sugar=2.0, satfat=0.6, sodium=60, potassium=1600,
        calcium=60, iron=8.0, vitc=0, vita=0, magnesium=120, zinc=8.0,
        serving_g=5, serving_desc="1 tbsp (5 g)",
        diet="VEGAN,VEGETARIAN,GLUTEN_FREE,DAIRY_FREE,HIGH_PROTEIN", popularity=34,
    ),
]
