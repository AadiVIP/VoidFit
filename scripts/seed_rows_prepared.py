"""
Prepared dishes, snacks and beverages. Values are per 100 g of the dish as
served, including its cooking fat — these are the composite foods people log
when they eat out or cook a family recipe.

Portions are given as realistic servings, not 100 g, because nobody eats 100 g
of biryani and calls it a meal.
"""

from seed_schema import food

PREP = "Prepared Dishes"
SNACK = "Snacks"
DRINK = "Beverages"

ROWS = [
    # -------------------------------------------------- indian mains
    food(
        "Biryani, chicken", PREP, 190, 9.0, 22.0, 7.5,
        fiber=1.2, sugar=2.0, satfat=2.4, sodium=430, potassium=200,
        calcium=25, iron=1.2, vitc=4, vita=20, magnesium=22, zinc=1.0,
        serving_g=300, serving_desc="1 plate (300 g)",
        diet="GLUTEN_FREE,HIGH_PROTEIN", popularity=88,
        desc="Basmati rice layered with spiced chicken and fried onion.",
    ),
    food(
        "Pulao, vegetable", PREP, 165, 3.5, 24.0, 6.0,
        fiber=1.8, sugar=2.0, satfat=0.9, sodium=380, potassium=160,
        calcium=22, iron=0.9, vitc=8, vita=60, magnesium=20, zinc=0.5,
        serving_g=250, serving_desc="1 bowl (250 g)",
        diet="VEGETARIAN,GLUTEN_FREE", popularity=70,
    ),
    food(
        "Upma, rava", PREP, 155, 3.5, 22.0, 5.5,
        fiber=1.5, sugar=1.0, satfat=1.0, sodium=350, potassium=110,
        calcium=18, iron=0.9, vitc=5, vita=20, magnesium=18, zinc=0.4,
        serving_g=200, serving_desc="1 bowl (200 g)",
        diet="VEGETARIAN", popularity=72,
        desc="Semolina cooked with mustard seeds, curry leaves and vegetables.",
    ),
    food(
        "Poha, cooked", PREP, 145, 2.5, 24.0, 4.5,
        fiber=1.2, sugar=2.0, satfat=0.8, sodium=320, potassium=120,
        calcium=15, iron=1.0, vitc=10, vita=30, magnesium=15, zinc=0.4,
        serving_g=180, serving_desc="1 plate (180 g)",
        diet="VEGETARIAN,GLUTEN_FREE", popularity=74,
        desc="Flattened rice with turmeric, peanuts and lemon.",
    ),
    food(
        "Dosa with potato filling, masala dosa", PREP, 175, 4.0, 25.0, 6.5,
        fiber=1.8, sugar=1.5, satfat=1.2, sodium=340, potassium=150,
        calcium=18, iron=1.0, vitc=8, vita=15, magnesium=16, zinc=0.5,
        serving_g=180, serving_desc="1 dosa (180 g)",
        diet="VEGETARIAN,GLUTEN_FREE", popularity=80,
    ),
    food(
        "Chole bhature", PREP, 285, 7.0, 33.0, 14.0,
        fiber=3.5, sugar=2.5, satfat=3.5, sodium=520, potassium=230,
        calcium=40, iron=1.6, vitc=5, vita=20, magnesium=28, zinc=0.8,
        serving_g=250, serving_desc="1 plate (250 g)",
        diet="VEGETARIAN", popularity=76,
        desc="Fried leavened bread with spiced chickpeas. Calorie-dense.",
    ),
    food(
        "Idli with sambar", PREP, 110, 3.8, 18.0, 2.2,
        fiber=1.5, sugar=1.5, satfat=0.5, sodium=330, potassium=110,
        calcium=20, iron=0.8, vitc=8, vita=8, magnesium=15, zinc=0.4,
        serving_g=250, serving_desc="2 idli with sambar (250 g)",
        diet="VEGETARIAN,GLUTEN_FREE", popularity=78,
    ),
    food(
        "Samosa, fried", SNACK, 308, 5.0, 32.0, 17.5,
        fiber=2.0, sugar=2.0, satfat=4.5, sodium=480, potassium=180,
        calcium=25, iron=1.4, vitc=5, vita=15, magnesium=22, zinc=0.6,
        serving_g=60, serving_desc="1 samosa (60 g)", grams_per_count=60,
        diet="VEGETARIAN", popularity=84,
        desc="Deep-fried pastry with spiced potato and pea filling.",
    ),
    food(
        "Pakora, mixed vegetable", SNACK, 315, 7.0, 30.0, 18.0,
        fiber=4.0, sugar=2.0, satfat=3.0, sodium=450, potassium=250,
        calcium=40, iron=2.0, vitc=12, vita=40, magnesium=30, zinc=0.9,
        serving_g=100, serving_desc="4 pieces (100 g)",
        diet="VEGETARIAN", popularity=66,
        desc="Vegetables in gram-flour batter, deep-fried.",
    ),
    food(
        "Pav bhaji", PREP, 160, 4.0, 21.0, 6.5,
        fiber=3.0, sugar=3.0, satfat=2.5, sodium=460, potassium=280,
        calcium=35, iron=1.2, vitc=15, vita=45, magnesium=25, zinc=0.6,
        serving_g=300, serving_desc="1 plate (300 g)",
        diet="VEGETARIAN", popularity=68,
    ),
    food(
        "Aloo paratha", PREP, 265, 5.5, 35.0, 11.5,
        fiber=3.0, sugar=1.5, satfat=5.0, sodium=420, potassium=210,
        calcium=30, iron=1.8, vitc=8, vita=30, magnesium=35, zinc=0.7,
        serving_g=100, serving_desc="1 paratha (100 g)", grams_per_count=100,
        diet="VEGETARIAN", popularity=82,
        desc="Wheat flatbread stuffed with spiced potato, pan-fried in ghee.",
    ),
    # --------------------------------------------------- global mains
    food(
        "Chicken sandwich, grilled", PREP, 195, 12.0, 21.0, 7.0,
        fiber=1.5, sugar=3.0, satfat=1.5, sodium=520, potassium=220,
        calcium=40, iron=1.2, vitc=4, vita=20, magnesium=20, zinc=0.9,
        serving_g=180, serving_desc="1 sandwich (180 g)",
        diet="HIGH_PROTEIN", popularity=58,
    ),
    food(
        "Pizza, cheese, thin crust", PREP, 250, 11.0, 28.0, 10.0,
        fiber=2.0, sugar=4.0, satfat=5.0, sodium=560, potassium=180,
        calcium=180, iron=1.5, vitc=3, vita=80, magnesium=22, zinc=1.3,
        serving_g=120, serving_desc="1 slice (120 g)", grams_per_count=120,
        diet="VEGETARIAN", popularity=64,
    ),
    food(
        "Pasta with tomato sauce", PREP, 140, 5.0, 24.0, 2.5,
        fiber=2.5, sugar=4.0, satfat=0.5, sodium=340, potassium=220,
        calcium=35, iron=1.4, vitc=8, vita=25, magnesium=24, zinc=0.7,
        serving_g=250, serving_desc="1 bowl (250 g)",
        diet="VEGETARIAN,DAIRY_FREE", popularity=56,
    ),
    food(
        "Grilled chicken salad", PREP, 120, 12.0, 5.0, 5.5,
        fiber=1.8, sugar=2.5, satfat=1.2, sodium=320, potassium=280,
        calcium=30, iron=1.0, vitc=15, vita=120, magnesium=22, zinc=0.8,
        serving_g=250, serving_desc="1 bowl (250 g)",
        diet="GLUTEN_FREE,HIGH_PROTEIN,LOW_CARB", popularity=62,
    ),
    food(
        "Oats with milk and banana", PREP, 120, 4.5, 19.0, 2.5,
        fiber=2.5, sugar=8.0, satfat=1.2, sodium=45, potassium=250,
        calcium=100, iron=0.9, vitc=4, vita=30, magnesium=40, zinc=0.7,
        serving_g=300, serving_desc="1 bowl (300 g)",
        diet="VEGETARIAN", popularity=70,
        desc="Rolled oats simmered in toned milk with a sliced banana.",
    ),
    # -------------------------------------------------------- snacks
    food(
        "Potato chips", SNACK, 536, 7.0, 53.0, 34.0,
        fiber=4.4, sugar=0.5, satfat=3.1, sodium=525, potassium=1200,
        calcium=24, iron=1.6, vitc=31, vita=0, magnesium=67, zinc=1.2,
        serving_g=30, serving_desc="1 small pack (30 g)",
        diet="VEGAN,VEGETARIAN,GLUTEN_FREE,DAIRY_FREE", popularity=66,
    ),
    food(
        "Biscuit, glucose", SNACK, 448, 7.0, 72.0, 14.5,
        fiber=2.5, sugar=22.0, satfat=7.0, sodium=440, potassium=120,
        calcium=30, iron=2.5, vitc=0, vita=0, magnesium=25, zinc=0.6,
        serving_g=10, serving_desc="2 biscuits (10 g)", grams_per_count=5,
        diet="VEGETARIAN", popularity=60,
    ),
    food(
        "Dark chocolate, 70 percent", SNACK, 598, 7.8, 45.9, 42.6,
        fiber=10.9, sugar=24.0, satfat=24.5, sodium=20, potassium=715,
        calcium=73, iron=11.9, vitc=0, vita=2, magnesium=228, zinc=3.3,
        serving_g=20, serving_desc="2 squares (20 g)",
        diet="VEGETARIAN,GLUTEN_FREE", popularity=54,
    ),
    food(
        "Namkeen, bhujia", SNACK, 545, 12.0, 42.0, 37.0,
        fiber=3.0, sugar=1.5, satfat=5.0, sodium=980, potassium=350,
        calcium=60, iron=3.0, vitc=0, vita=5, magnesium=80, zinc=1.5,
        serving_g=30, serving_desc="1 handful (30 g)",
        diet="VEGETARIAN,GLUTEN_FREE", popularity=58,
        desc="Gram-flour savoury snack, deep-fried and heavily salted.",
    ),
    food(
        "Peanut chikki", SNACK, 480, 12.0, 52.0, 25.0,
        fiber=4.0, sugar=38.0, satfat=4.5, sodium=60, potassium=380,
        calcium=60, iron=2.0, vitc=0, vita=0, magnesium=110, zinc=1.8,
        serving_g=25, serving_desc="1 piece (25 g)", grams_per_count=25,
        diet="VEGETARIAN,GLUTEN_FREE", popularity=46,
    ),
    # ---------------------------------------------------- beverages
    food(
        "Tea, with milk and sugar", DRINK, 50, 1.2, 7.5, 1.6,
        fiber=0.0, sugar=7.0, satfat=1.0, sodium=20, potassium=60,
        calcium=40, iron=0.1, vitc=0, vita=15, magnesium=5, zinc=0.1,
        serving_g=150, serving_desc="1 cup (150 ml)",
        diet="VEGETARIAN,GLUTEN_FREE", popularity=90,
        desc="Indian chai: half milk, one teaspoon sugar. Adds up fast at four cups a day.",
    ),
    food(
        "Coffee, black, no sugar", DRINK, 2, 0.1, 0.0, 0.0,
        fiber=0.0, sugar=0.0, satfat=0.0, sodium=2, potassium=49,
        calcium=2, iron=0.0, vitc=0, vita=0, magnesium=3, zinc=0.0,
        serving_g=240, serving_desc="1 cup (240 ml)",
        diet="VEGAN,VEGETARIAN,GLUTEN_FREE,DAIRY_FREE,LOW_CARB", popularity=86,
    ),
    food(
        "Coffee with milk and sugar", DRINK, 45, 1.5, 6.5, 1.5,
        fiber=0.0, sugar=6.0, satfat=0.9, sodium=22, potassium=70,
        calcium=45, iron=0.1, vitc=0, vita=15, magnesium=6, zinc=0.1,
        serving_g=200, serving_desc="1 cup (200 ml)",
        diet="VEGETARIAN,GLUTEN_FREE", popularity=78,
    ),
    food(
        "Green tea, unsweetened", DRINK, 1, 0.2, 0.0, 0.0,
        fiber=0.0, sugar=0.0, satfat=0.0, sodium=2, potassium=20,
        calcium=1, iron=0.0, vitc=0, vita=0, magnesium=1, zinc=0.0,
        serving_g=240, serving_desc="1 cup (240 ml)",
        diet="VEGAN,VEGETARIAN,GLUTEN_FREE,DAIRY_FREE,LOW_CARB", popularity=56,
    ),
    food(
        "Lassi, sweet", DRINK, 90, 2.5, 12.0, 3.0,
        fiber=0.0, sugar=11.0, satfat=1.9, sodium=45, potassium=140,
        calcium=110, iron=0.1, vitc=1, vita=25, magnesium=10, zinc=0.3,
        serving_g=250, serving_desc="1 glass (250 ml)",
        diet="VEGETARIAN,GLUTEN_FREE", popularity=68,
    ),
    food(
        "Buttermilk, chaas", DRINK, 40, 3.0, 4.5, 1.0,
        fiber=0.0, sugar=4.0, satfat=0.6, sodium=105, potassium=150,
        calcium=115, iron=0.1, vitc=1, vita=10, magnesium=11, zinc=0.4,
        serving_g=250, serving_desc="1 glass (250 ml)",
        diet="VEGETARIAN,GLUTEN_FREE,HIGH_PROTEIN,LOW_CARB", popularity=70,
        desc="Spiced diluted curd drink with cumin and curry leaves.",
    ),
    food(
        "Coconut water", DRINK, 19, 0.7, 3.7, 0.2,
        fiber=1.1, sugar=2.6, satfat=0.2, sodium=105, potassium=250,
        calcium=24, iron=0.3, vitc=2, vita=0, magnesium=25, zinc=0.1,
        serving_g=250, serving_desc="1 glass (250 ml)",
        diet="VEGAN,VEGETARIAN,GLUTEN_FREE,DAIRY_FREE,LOW_CARB", popularity=58,
    ),
    food(
        "Cola, regular", DRINK, 42, 0.0, 10.6, 0.0,
        fiber=0.0, sugar=10.6, satfat=0.0, sodium=11, potassium=2,
        calcium=2, iron=0.0, vitc=0, vita=0, magnesium=0, zinc=0.0,
        serving_g=330, serving_desc="1 can (330 ml)",
        diet="VEGAN,VEGETARIAN,GLUTEN_FREE,DAIRY_FREE", popularity=64,
    ),
    food(
        "Orange juice, fresh", DRINK, 45, 0.7, 10.4, 0.2,
        fiber=0.2, sugar=8.4, satfat=0.0, sodium=1, potassium=200,
        calcium=11, iron=0.2, vitc=50, vita=10, magnesium=11, zinc=0.1,
        serving_g=240, serving_desc="1 glass (240 ml)",
        diet="VEGAN,VEGETARIAN,GLUTEN_FREE,DAIRY_FREE", popularity=52,
    ),
    food(
        "Protein shake, whey in milk", DRINK, 65, 7.5, 4.5, 1.5,
        fiber=0.0, sugar=4.0, satfat=1.0, sodium=60, potassium=180,
        calcium=150, iron=0.2, vitc=1, vita=20, magnesium=25, zinc=0.8,
        serving_g=350, serving_desc="1 shaker (350 ml)",
        diet="VEGETARIAN,GLUTEN_FREE,HIGH_PROTEIN,LOW_CARB", popularity=80,
        desc="One scoop of whey blended into toned milk.",
    ),
    food(
        "Beer, regular", DRINK, 43, 0.5, 3.6, 0.0,
        fiber=0.0, sugar=0.0, satfat=0.0, sodium=4, potassium=27,
        calcium=4, iron=0.0, vitc=0, vita=0, magnesium=6, zinc=0.0,
        serving_g=330, serving_desc="1 bottle (330 ml)",
        diet="VEGAN,VEGETARIAN,GLUTEN_FREE,DAIRY_FREE", popularity=48,
        desc="About 4.5 percent alcohol by volume. Alcohol contributes 7 kcal per gram.",
        alcohol=3.6,
    ),
]
