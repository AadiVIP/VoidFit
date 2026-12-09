"""
Meat, poultry and fish. Values are per 100 g of cooked edible portion unless the
name says raw, because that is what a plate weighs.

Indian context matters here: chicken is usually skinless thigh or breast from a
curry cut, and fish is rohu or surmai far more often than salmon. The Western
defaults (chicken breast, salmon) are included too because gym diets use them.
"""

from seed_schema import food

MEAT = "Meat & Poultry"
FISH = "Fish & Seafood"

ROWS = [
    # ---------------------------------------------------------- chicken
    food(
        "Chicken breast, skinless, raw", MEAT, 165, 31.0, 0.0, 3.6,
        fiber=0.0, sugar=0.0, satfat=1.0, sodium=74, potassium=256,
        calcium=15, iron=1.0, vitc=0, vita=6, magnesium=29, zinc=1.0,
        serving_g=150, serving_desc="1 piece (150 g)", grams_per_count=150,
        diet="GLUTEN_FREE,HIGH_PROTEIN,LOW_CARB", popularity=95,
        desc="Boneless skinless breast, raw weight. The gym staple.",
    ),
    food(
        "Chicken breast, cooked", MEAT, 189, 35.0, 0.0, 4.0,
        fiber=0.0, sugar=0.0, satfat=1.1, sodium=63, potassium=330,
        calcium=16, iron=1.1, vitc=0, vita=6, magnesium=32, zinc=1.2,
        serving_g=120, serving_desc="1 piece (120 g)", grams_per_count=120,
        diet="GLUTEN_FREE,HIGH_PROTEIN,LOW_CARB", popularity=92,
    ),
    food(
        "Chicken thigh, skinless, cooked", MEAT, 209, 26.0, 0.0, 11.0,
        fiber=0.0, sugar=0.0, satfat=3.0, sodium=88, potassium=250,
        calcium=12, iron=1.3, vitc=0, vita=20, magnesium=23, zinc=2.5,
        serving_g=100, serving_desc="1 piece (100 g)", grams_per_count=100,
        diet="GLUTEN_FREE,HIGH_PROTEIN,LOW_CARB", popularity=80,
        desc="Dark meat, juicier and fattier than breast. Standard curry cut.",
    ),
    food(
        "Chicken curry, home style", MEAT, 175, 14.0, 4.5, 11.0,
        fiber=1.0, sugar=1.5, satfat=3.2, sodium=420, potassium=250,
        calcium=25, iron=1.5, vitc=4, vita=30, magnesium=25, zinc=1.8,
        serving_g=200, serving_desc="1 bowl (200 g)",
        diet="GLUTEN_FREE,HIGH_PROTEIN", popularity=85,
        desc="Chicken simmered in onion-tomato masala with oil.",
    ),
    food(
        "Chicken tikka, grilled", MEAT, 190, 22.0, 3.0, 10.0,
        fiber=0.3, sugar=1.0, satfat=2.6, sodium=480, potassium=280,
        calcium=30, iron=1.4, vitc=2, vita=25, magnesium=26, zinc=1.6,
        serving_g=150, serving_desc="6 pieces (150 g)",
        diet="GLUTEN_FREE,HIGH_PROTEIN,LOW_CARB", popularity=76,
        desc="Yogurt-marinated chicken cooked in a tandoor or on a grill.",
    ),
    food(
        "Turkey breast, cooked", MEAT, 135, 30.0, 0.0, 0.9,
        fiber=0.0, sugar=0.0, satfat=0.3, sodium=55, potassium=300,
        calcium=10, iron=1.0, vitc=0, vita=3, magnesium=27, zinc=1.7,
        serving_g=120, serving_desc="1 piece (120 g)",
        diet="GLUTEN_FREE,HIGH_PROTEIN,LOW_CARB", popularity=45,
    ),
    # -------------------------------------------------------------- egg/meat
    food(
        "Mutton, goat, cooked", MEAT, 244, 25.0, 0.0, 16.0,
        fiber=0.0, sugar=0.0, satfat=6.5, sodium=76, potassium=320,
        calcium=18, iron=2.9, vitc=0, vita=0, magnesium=25, zinc=4.5,
        serving_g=100, serving_desc="1 piece (100 g)", grams_per_count=100,
        diet="GLUTEN_FREE,HIGH_PROTEIN,LOW_CARB", popularity=62,
        desc="Goat meat, the standard Indian mutton. Leaner than lamb.",
    ),
    food(
        "Mutton curry, home style", MEAT, 230, 16.0, 4.0, 17.0,
        fiber=1.0, sugar=1.5, satfat=6.8, sodium=450, potassium=300,
        calcium=22, iron=2.4, vitc=3, vita=15, magnesium=24, zinc=3.5,
        serving_g=200, serving_desc="1 bowl (200 g)",
        diet="GLUTEN_FREE,HIGH_PROTEIN", popularity=64,
    ),
    food(
        "Beef, lean, cooked", MEAT, 217, 26.0, 0.0, 12.0,
        fiber=0.0, sugar=0.0, satfat=4.5, sodium=60, potassium=320,
        calcium=18, iron=2.6, vitc=0, vita=0, magnesium=22, zinc=5.5,
        serving_g=120, serving_desc="1 piece (120 g)",
        diet="GLUTEN_FREE,HIGH_PROTEIN,LOW_CARB", popularity=50,
    ),
    food(
        "Pork, lean, cooked", MEAT, 242, 27.0, 0.0, 14.0,
        fiber=0.0, sugar=0.0, satfat=5.0, sodium=62, potassium=370,
        calcium=15, iron=0.9, vitc=0, vita=2, magnesium=25, zinc=2.5,
        serving_g=120, serving_desc="1 piece (120 g)",
        diet="GLUTEN_FREE,HIGH_PROTEIN,LOW_CARB", popularity=35,
    ),
    food(
        "Bacon, cooked", MEAT, 541, 37.0, 1.4, 42.0,
        fiber=0.0, sugar=1.0, satfat=14.0, sodium=1717, potassium=565,
        calcium=11, iron=1.4, vitc=0, vita=11, magnesium=33, zinc=3.5,
        serving_g=15, serving_desc="1 slice (15 g)", grams_per_count=15,
        diet="GLUTEN_FREE,HIGH_PROTEIN,LOW_CARB", popularity=48,
    ),
    # -------------------------------------------------------------- fish
    food(
        "Rohu fish, cooked", FISH, 122, 21.0, 0.0, 4.0,
        fiber=0.0, sugar=0.0, satfat=0.9, sodium=60, potassium=320,
        calcium=60, iron=0.9, vitc=0, vita=15, magnesium=30, zinc=0.8,
        serving_g=120, serving_desc="1 piece (120 g)", grams_per_count=120,
        diet="PESCATARIAN,GLUTEN_FREE,HIGH_PROTEIN,LOW_CARB", popularity=58,
        desc="Common Indian river carp, usually curried or fried.",
    ),
    food(
        "Surmai, kingfish, cooked", FISH, 145, 22.0, 0.0, 6.0,
        fiber=0.0, sugar=0.0, satfat=1.8, sodium=85, potassium=380,
        calcium=35, iron=1.0, vitc=0, vita=40, magnesium=35, zinc=0.7,
        serving_g=120, serving_desc="1 piece (120 g)",
        diet="PESCATARIAN,GLUTEN_FREE,HIGH_PROTEIN,LOW_CARB", popularity=50,
        desc="King mackerel, a meaty coastal fish for frying and curry.",
    ),
    food(
        "Salmon, cooked", FISH, 208, 22.0, 0.0, 13.0,
        fiber=0.0, sugar=0.0, satfat=3.0, sodium=59, potassium=363,
        calcium=12, iron=0.5, vitc=0, vita=12, magnesium=30, zinc=0.6,
        serving_g=120, serving_desc="1 fillet (120 g)",
        diet="PESCATARIAN,GLUTEN_FREE,HIGH_PROTEIN,LOW_CARB", popularity=68,
        desc="Oily fish, high in omega-3 and vitamin D.",
    ),
    food(
        "Tuna, canned in water", FISH, 116, 26.0, 0.0, 1.0,
        fiber=0.0, sugar=0.0, satfat=0.3, sodium=338, potassium=237,
        calcium=10, iron=1.0, vitc=0, vita=5, magnesium=30, zinc=0.7,
        serving_g=100, serving_desc="1 tin drained (100 g)",
        diet="PESCATARIAN,GLUTEN_FREE,HIGH_PROTEIN,LOW_CARB", popularity=60,
    ),
    food(
        "Prawns, cooked", FISH, 99, 24.0, 0.2, 0.3,
        fiber=0.0, sugar=0.0, satfat=0.1, sodium=111, potassium=259,
        calcium=70, iron=0.5, vitc=0, vita=54, magnesium=39, zinc=1.6,
        serving_g=100, serving_desc="1 serving (100 g)",
        diet="PESCATARIAN,GLUTEN_FREE,HIGH_PROTEIN,LOW_CARB", popularity=56,
    ),
    food(
        "Sardines, canned in oil", FISH, 208, 25.0, 0.0, 11.5,
        fiber=0.0, sugar=0.0, satfat=1.5, sodium=505, potassium=397,
        calcium=382, iron=2.9, vitc=0, vita=32, magnesium=39, zinc=1.3,
        serving_g=50, serving_desc="1 tin (50 g)",
        diet="PESCATARIAN,GLUTEN_FREE,HIGH_PROTEIN,LOW_CARB", popularity=38,
    ),
    food(
        "Fish curry, home style", FISH, 130, 13.0, 3.0, 7.0,
        fiber=0.8, sugar=1.0, satfat=1.8, sodium=430, potassium=300,
        calcium=55, iron=1.0, vitc=4, vita=20, magnesium=30, zinc=0.8,
        serving_g=200, serving_desc="1 bowl (200 g)",
        diet="PESCATARIAN,GLUTEN_FREE,HIGH_PROTEIN", popularity=54,
        desc="Fish simmered in a tangy coconut or tomato masala.",
    ),
]
