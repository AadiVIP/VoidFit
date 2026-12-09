"""
Dairy and eggs. Values are per 100 g or per 100 ml for liquids.

Indian dairy is fattier than the Western defaults people import into their
trackers: full-fat dahi is not the same food as Greek yogurt, and paneer is not
tofu. Both are listed so a diary entry cannot silently use the wrong one.
"""

from seed_schema import food

DAIRY = "Dairy & Eggs"

ROWS = [
    # ------------------------------------------------------------ milk
    food(
        "Milk, whole, full fat", DAIRY, 62, 3.2, 4.8, 3.5,
        fiber=0.0, sugar=4.8, satfat=2.1, sodium=44, potassium=150,
        calcium=120, iron=0.1, vitc=1, vita=46, magnesium=11, zinc=0.4,
        serving_g=240, serving_desc="1 glass (240 ml)",
        diet="VEGETARIAN,GLUTEN_FREE", popularity=85,
        desc="Standard Indian full-fat cow milk, about 3.5 percent fat.",
    ),
    food(
        "Milk, toned", DAIRY, 47, 3.2, 4.6, 1.7,
        fiber=0.0, sugar=4.6, satfat=1.0, sodium=44, potassium=150,
        calcium=120, iron=0.1, vitc=1, vita=42, magnesium=11, zinc=0.4,
        serving_g=240, serving_desc="1 glass (240 ml)",
        diet="VEGETARIAN,GLUTEN_FREE", popularity=80,
        desc="Toned milk, roughly 1.5 to 2 percent fat; the default in Indian homes.",
    ),
    food(
        "Milk, skimmed", DAIRY, 34, 3.4, 5.0, 0.1,
        fiber=0.0, sugar=5.0, satfat=0.1, sodium=42, potassium=156,
        calcium=122, iron=0.0, vitc=0, vita=1, magnesium=11, zinc=0.4,
        serving_g=240, serving_desc="1 glass (240 ml)",
        diet="VEGETARIAN,GLUTEN_FREE,HIGH_PROTEIN", popularity=55,
    ),
    food(
        "Curd, dahi, full fat", DAIRY, 98, 3.4, 4.5, 6.5,
        fiber=0.0, sugar=4.5, satfat=4.1, sodium=46, potassium=150,
        calcium=149, iron=0.1, vitc=1, vita=35, magnesium=12, zinc=0.4,
        serving_g=150, serving_desc="1 katori (150 g)",
        diet="VEGETARIAN,GLUTEN_FREE", popularity=88,
        desc="Whole-milk set curd. Thicker and richer than Western yogurt.",
    ),
    food(
        "Curd, dahi, low fat", DAIRY, 61, 3.5, 5.0, 2.5,
        fiber=0.0, sugar=5.0, satfat=1.6, sodium=46, potassium=155,
        calcium=150, iron=0.1, vitc=1, vita=2, magnesium=12, zinc=0.5,
        serving_g=150, serving_desc="1 katori (150 g)",
        diet="VEGETARIAN,GLUTEN_FREE,HIGH_PROTEIN", popularity=62,
    ),
    food(
        "Greek yogurt, plain, 0 percent", DAIRY, 59, 10.0, 3.4, 0.4,
        fiber=0.0, sugar=3.2, satfat=0.1, sodium=36, potassium=141,
        calcium=110, iron=0.1, vitc=0, vita=1, magnesium=11, zinc=0.5,
        serving_g=150, serving_desc="1 cup (150 g)",
        diet="VEGETARIAN,GLUTEN_FREE,HIGH_PROTEIN,LOW_CARB", popularity=70,
        desc="Strained yogurt, high protein; a different food from Indian dahi.",
    ),
    # ----------------------------------------------------------- paneer
    food(
        "Paneer, full fat", DAIRY, 296, 18.3, 3.4, 22.8,
        fiber=0.0, sugar=3.0, satfat=14.0, sodium=22, potassium=100,
        calcium=480, iron=0.2, vitc=0, vita=160, magnesium=25, zinc=0.9,
        serving_g=50, serving_desc="1 cube set (50 g)",
        diet="VEGETARIAN,GLUTEN_FREE,HIGH_PROTEIN,LOW_CARB", popularity=84,
        desc="Fresh Indian cheese made by curdling whole milk. High protein, high fat.",
    ),
    food(
        "Paneer, low fat", DAIRY, 210, 22.0, 4.0, 11.5,
        fiber=0.0, sugar=3.5, satfat=7.0, sodium=25, potassium=110,
        calcium=500, iron=0.2, vitc=0, vita=90, magnesium=28, zinc=1.0,
        serving_g=50, serving_desc="1 cube set (50 g)",
        diet="VEGETARIAN,GLUTEN_FREE,HIGH_PROTEIN,LOW_CARB", popularity=58,
        desc="Paneer made from toned milk; roughly sixty percent of the fat.",
    ),
    # -------------------------------------------------- cream, butter
    food(
        "Cream, fresh, 25 percent", DAIRY, 210, 3.0, 3.0, 21.0,
        fiber=0.0, sugar=3.0, satfat=13.0, sodium=38, potassium=100,
        calcium=80, iron=0.1, vitc=1, vita=180, magnesium=8, zinc=0.3,
        serving_g=30, serving_desc="2 tbsp (30 g)",
        diet="VEGETARIAN,GLUTEN_FREE", popularity=50,
    ),
    food(
        "Malai, clotted cream", DAIRY, 350, 2.5, 3.0, 37.0,
        fiber=0.0, sugar=3.0, satfat=23.0, sodium=40, potassium=95,
        calcium=75, iron=0.1, vitc=1, vita=300, magnesium=7, zinc=0.3,
        serving_g=20, serving_desc="1 tbsp (20 g)",
        diet="VEGETARIAN,GLUTEN_FREE", popularity=45,
        desc="Thick cream skimmed from boiled and cooled milk.",
    ),
    food(
        "Butter, salted", DAIRY, 717, 0.9, 0.1, 81.1,
        fiber=0.0, sugar=0.1, satfat=51.0, sodium=643, potassium=26,
        calcium=24, iron=0.0, vitc=0, vita=684, magnesium=2, zinc=0.1,
        serving_g=10, serving_desc="1 tsp (10 g)",
        diet="VEGETARIAN,GLUTEN_FREE,LOW_CARB", popularity=70,
    ),
    food(
        "Ghee, clarified butter", DAIRY, 900, 0.0, 0.0, 100.0,
        fiber=0.0, sugar=0.0, satfat=62.0, sodium=2, potassium=5,
        calcium=4, iron=0.0, vitc=0, vita=840, magnesium=0, zinc=0.0,
        serving_g=5, serving_desc="1 tsp (5 g)",
        diet="VEGETARIAN,GLUTEN_FREE,LOW_CARB", popularity=86,
        desc="Clarified butter. Pure fat: nine hundred calories per hundred grams.",
    ),
    food(
        "Cheese, cheddar", DAIRY, 403, 24.9, 1.3, 33.1,
        fiber=0.0, sugar=0.5, satfat=21.0, sodium=621, potassium=98,
        calcium=721, iron=0.7, vitc=0, vita=265, magnesium=28, zinc=3.1,
        serving_g=30, serving_desc="1 slice (30 g)", grams_per_count=30,
        diet="VEGETARIAN,GLUTEN_FREE,HIGH_PROTEIN,LOW_CARB", popularity=60,
    ),
    food(
        "Cheese, mozzarella", DAIRY, 280, 18.0, 3.0, 21.0,
        fiber=0.0, sugar=1.0, satfat=13.0, sodium=480, potassium=80,
        calcium=505, iron=0.2, vitc=0, vita=180, magnesium=20, zinc=2.5,
        serving_g=30, serving_desc="1 slice (30 g)", grams_per_count=30,
        diet="VEGETARIAN,GLUTEN_FREE,HIGH_PROTEIN,LOW_CARB", popularity=58,
    ),
    food(
        "Milk powder, whole", DAIRY, 496, 26.3, 38.0, 26.7,
        fiber=0.0, sugar=38.0, satfat=16.7, sodium=371, potassium=1330,
        calcium=912, iron=0.5, vitc=6, vita=260, magnesium=85, zinc=3.3,
        serving_g=25, serving_desc="1 scoop (25 g)",
        diet="VEGETARIAN,GLUTEN_FREE,HIGH_PROTEIN", popularity=40,
    ),
    # ------------------------------------------------------------ eggs
    food(
        "Egg, whole, chicken", DAIRY, 143, 12.6, 0.7, 9.5,
        fiber=0.0, sugar=0.4, satfat=3.1, sodium=142, potassium=138,
        calcium=56, iron=1.8, vitc=0, vita=160, magnesium=12, zinc=1.3,
        serving_g=50, serving_desc="1 large egg (50 g)", grams_per_count=50,
        diet="VEGETARIAN,GLUTEN_FREE,HIGH_PROTEIN,LOW_CARB", popularity=92,
        desc="Whole egg, boiled or fried without added fat. About 50 g each.",
    ),
    food(
        "Egg white, chicken", DAIRY, 52, 10.9, 0.7, 0.2,
        fiber=0.0, sugar=0.7, satfat=0.0, sodium=166, potassium=163,
        calcium=7, iron=0.1, vitc=0, vita=0, magnesium=11, zinc=0.0,
        serving_g=33, serving_desc="1 white (33 g)", grams_per_count=33,
        diet="VEGETARIAN,GLUTEN_FREE,HIGH_PROTEIN,LOW_CARB", popularity=72,
        desc="Egg white only. Pure protein with almost no fat.",
    ),
    food(
        "Egg yolk, chicken", DAIRY, 322, 15.9, 3.6, 26.5,
        fiber=0.0, sugar=0.6, satfat=9.6, sodium=48, potassium=109,
        calcium=129, iron=2.7, vitc=0, vita=381, magnesium=5, zinc=2.3,
        serving_g=17, serving_desc="1 yolk (17 g)", grams_per_count=17,
        diet="VEGETARIAN,GLUTEN_FREE,HIGH_PROTEIN,LOW_CARB", popularity=50,
    ),
    food(
        "Egg, boiled", DAIRY, 155, 12.6, 1.1, 10.6,
        fiber=0.0, sugar=1.1, satfat=3.3, sodium=124, potassium=126,
        calcium=50, iron=1.2, vitc=0, vita=149, magnesium=10, zinc=1.1,
        serving_g=50, serving_desc="1 boiled egg (50 g)", grams_per_count=50,
        diet="VEGETARIAN,GLUTEN_FREE,HIGH_PROTEIN,LOW_CARB", popularity=88,
    ),
    food(
        "Omelette, plain, 2 eggs", DAIRY, 168, 11.0, 1.5, 13.0,
        fiber=0.0, sugar=1.0, satfat=4.0, sodium=280, potassium=130,
        calcium=55, iron=1.5, vitc=0, vita=170, magnesium=11, zinc=1.2,
        serving_g=120, serving_desc="1 omelette (120 g)",
        diet="VEGETARIAN,GLUTEN_FREE,HIGH_PROTEIN,LOW_CARB", popularity=74,
        desc="Two eggs cooked with a little oil, no fillings.",
    ),

    food(
        "Milk, buffaloe, whole", DAIRY, 97, 3.6, 5.1, 6.9,
        fiber=0.0, sugar=5.1, satfat=4.5, sodium=52, potassium=160,
        calcium=130, iron=0.1, vitc=1, vita=50, magnesium=12, zinc=0.4,
        serving_g=240, serving_desc="1 glass (240 ml)",
        diet="VEGETARIAN,GLUTEN_FREE", popularity=70,
        desc="Buffalo milk, richer than cow milk; what most Indian curd is set from.",
    ),
    food(
        "Rabri", DAIRY, 240, 4.5, 20.0, 15.5,
        fiber=0.0, sugar=19.0, satfat=9.5, sodium=60, potassium=150,
        calcium=140, iron=0.1, vitc=1, vita=60, magnesium=12, zinc=0.5,
        serving_g=100, serving_desc="1 bowl (100 g)",
        diet="VEGETARIAN,GLUTEN_FREE", popularity=48,
        desc="Reduced sweetened milk with layers of cream.",
    ),
    food(
        "Kheer, rice pudding", DAIRY, 145, 3.2, 22.0, 4.8,
        fiber=0.3, sugar=16.0, satfat=3.0, sodium=55, potassium=130,
        calcium=115, iron=0.2, vitc=1, vita=40, magnesium=11, zinc=0.4,
        serving_g=150, serving_desc="1 bowl (150 g)",
        diet="VEGETARIAN,GLUTEN_FREE", popularity=58,
    ),
    food(
        "Shrikhand", DAIRY, 265, 6.0, 38.0, 9.5,
        fiber=0.0, sugar=35.0, satfat=6.0, sodium=60, potassium=150,
        calcium=150, iron=0.2, vitc=1, vita=45, magnesium=13, zinc=0.6,
        serving_g=100, serving_desc="1 bowl (100 g)",
        diet="VEGETARIAN,GLUTEN_FREE", popularity=50,
        desc="Strained curd sweetened with sugar and cardamom.",
    ),
    food(
        "Rasgulla", DAIRY, 210, 4.5, 42.0, 2.5,
        fiber=0.0, sugar=38.0, satfat=1.5, sodium=45, potassium=100,
        calcium=90, iron=0.1, vitc=0, vita=20, magnesium=8, zinc=0.3,
        serving_g=40, serving_desc="1 piece (40 g)", grams_per_count=40,
        diet="VEGETARIAN,GLUTEN_FREE", popularity=52,
    ),
    food(
        "Gulab jamun", DAIRY, 330, 4.0, 50.0, 12.5,
        fiber=0.3, sugar=42.0, satfat=6.5, sodium=70, potassium=110,
        calcium=80, iron=0.4, vitc=0, vita=40, magnesium=10, zinc=0.4,
        serving_g=40, serving_desc="1 piece (40 g)", grams_per_count=40,
        diet="VEGETARIAN", popularity=64,
        desc="Milk-solid dumpling fried and soaked in sugar syrup.",
    ),
    food(
        "Ice cream, vanilla", DAIRY, 207, 3.5, 24.0, 11.0,
        fiber=0.7, sugar=21.0, satfat=6.8, sodium=80, potassium=199,
        calcium=128, iron=0.1, vitc=1, vita=118, magnesium=14, zinc=0.7,
        serving_g=65, serving_desc="1 scoop (65 g)",
        diet="VEGETARIAN,GLUTEN_FREE", popularity=60,
    ),
]
