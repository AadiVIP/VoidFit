"""
Pulses, legumes and dals. Values are per 100 g.

Split into two ideas deliberately:

  * *Dry* rows (toor dal, chana, rajma) are what you buy and weigh raw.
  * *Cooked* rows (dal tadka, chole) include the water they absorb, which triples
    their weight and cuts their calorie density by the same factor. Logging dry
    values against a bowl of cooked dal is the single most common nutrition
    mistake in Indian tracking, so both forms ship.
"""

from seed_schema import food

PULSE = "Pulses & Legumes"

ROWS = [
    # --------------------------------------------------------- dry dals
    food(
        "Toor dal, arhar, dry", PULSE, 343, 22.3, 57.6, 1.7,
        fiber=9.5, sugar=0.0, satfat=0.3, sodium=15, potassium=1100,
        calcium=73, iron=5.0, vita=2, magnesium=120, zinc=2.5,
        serving_g=50, serving_desc="1 katori raw (50 g)",
        diet="VEGAN,VEGETARIAN,GLUTEN_FREE,HIGH_PROTEIN", popularity=88,
        desc="Split pigeon peas, uncooked. The everyday yellow dal.",
    ),
    food(
        "Moong dal, yellow, dry", PULSE, 347, 24.0, 59.0, 1.2,
        fiber=7.6, sugar=0.0, satfat=0.3, sodium=15, potassium=1250,
        calcium=75, iron=4.4, vita=3, magnesium=95, zinc=2.4,
        serving_g=50, serving_desc="1 katori raw (50 g)",
        diet="VEGAN,VEGETARIAN,GLUTEN_FREE,HIGH_PROTEIN", popularity=78,
        desc="Split and hulled mung beans, easiest dal to digest.",
    ),
    food(
        "Moong, whole, green gram, dry", PULSE, 341, 23.9, 62.6, 1.2,
        fiber=16.3, sugar=0.0, satfat=0.3, sodium=15, potassium=1246,
        calcium=132, iron=6.7, vita=3, magnesium=189, zinc=2.7,
        serving_g=50, serving_desc="1 katori raw (50 g)",
        diet="VEGAN,VEGETARIAN,GLUTEN_FREE,HIGH_PROTEIN", popularity=62,
        desc="Whole green mung beans with the hull on; base of khichdi and sprout salad.",
    ),
    food(
        "Chana dal, split bengal gram, dry", PULSE, 364, 20.8, 59.8, 5.3,
        fiber=10.8, sugar=0.0, satfat=0.6, sodium=20, potassium=1050,
        calcium=56, iron=5.3, vita=3, magnesium=140, zinc=3.0,
        serving_g=50, serving_desc="1 katori raw (50 g)",
        diet="VEGAN,VEGETARIAN,GLUTEN_FREE,HIGH_PROTEIN", popularity=70,
    ),
    food(
        "Urad dal, black gram, dry", PULSE, 341, 25.2, 59.6, 1.4,
        fiber=11.0, sugar=0.0, satfat=0.3, sodium=38, potassium=1050,
        calcium=138, iron=7.6, vita=2, magnesium=180, zinc=3.4,
        serving_g=50, serving_desc="1 katori raw (50 g)",
        diet="VEGAN,VEGETARIAN,GLUTEN_FREE,HIGH_PROTEIN", popularity=58,
        desc="Split black gram; the fermenting half of idli and dosa batter.",
    ),
    food(
        "Masoor dal, red lentil, dry", PULSE, 343, 25.0, 59.0, 1.1,
        fiber=10.8, sugar=0.0, satfat=0.2, sodium=6, potassium=955,
        calcium=56, iron=7.5, vita=2, magnesium=122, zinc=3.3,
        serving_g=50, serving_desc="1 katori raw (50 g)",
        diet="VEGAN,VEGETARIAN,GLUTEN_FREE,HIGH_PROTEIN", popularity=72,
        desc="Red lentils, cook fast without soaking.",
    ),
    food(
        "Rajma, kidney beans, dry", PULSE, 333, 23.6, 60.0, 0.8,
        fiber=15.2, sugar=0.0, satfat=0.2, sodium=12, potassium=1360,
        calcium=143, iron=8.2, vita=5, magnesium=160, zinc=2.9,
        serving_g=50, serving_desc="1 katori raw (50 g)",
        diet="VEGAN,VEGETARIAN,GLUTEN_FREE,HIGH_PROTEIN", popularity=82,
        desc="Dry kidney beans. Must be soaked and boiled thoroughly.",
    ),
    food(
        "Kabuli chana, chickpeas, dry", PULSE, 364, 19.3, 61.0, 6.0,
        fiber=17.4, sugar=0.0, satfat=0.6, sodium=24, potassium=875,
        calcium=105, iron=6.2, vita=4, magnesium=115, zinc=3.4,
        serving_g=50, serving_desc="1 katori raw (50 g)",
        diet="VEGAN,VEGETARIAN,GLUTEN_FREE,HIGH_PROTEIN", popularity=78,
        desc="Large white chickpeas, the base of chole and hummus.",
    ),
    food(
        "Kala chana, black chickpeas, dry", PULSE, 360, 18.6, 61.0, 5.3,
        fiber=15.0, sugar=0.0, satfat=0.6, sodium=20, potassium=870,
        calcium=100, iron=6.5, vita=4, magnesium=120, zinc=3.2,
        serving_g=50, serving_desc="1 katori raw (50 g)",
        diet="VEGAN,VEGETARIAN,GLUTEN_FREE", popularity=55,
        desc="Dark, small chickpeas with a nuttier bite; used for sundal and chaat.",
    ),
    food(
        "Lobia, black-eyed peas, dry", PULSE, 336, 23.5, 60.0, 1.3,
        fiber=10.6, sugar=0.0, satfat=0.3, sodium=16, potassium=1112,
        calcium=110, iron=7.0, vita=2, magnesium=184, zinc=3.0,
        serving_g=50, serving_desc="1 katori raw (50 g)",
        diet="VEGAN,VEGETARIAN,GLUTEN_FREE,HIGH_PROTEIN", popularity=45,
    ),
    food(
        "Soybean, dry", PULSE, 446, 36.5, 30.2, 19.9,
        fiber=9.3, sugar=7.3, satfat=2.9, sodium=2, potassium=1797,
        calcium=277, iron=15.7, vita=6, magnesium=280, zinc=4.9,
        serving_g=40, serving_desc="1 serving (40 g)",
        diet="VEGAN,VEGETARIAN,GLUTEN_FREE,HIGH_PROTEIN", popularity=40,
        desc="Whole dry soybeans, exceptional protein; must be cooked thoroughly.",
    ),
    # ------------------------------------------------------ cooked dals
    food(
        "Dal, toor, cooked (tadka)", PULSE, 118, 6.5, 17.5, 2.6,
        fiber=3.0, sugar=0.6, satfat=0.5, sodium=310, potassium=280,
        calcium=25, iron=1.6, vita=12, magnesium=35, zinc=0.8,
        serving_g=200, serving_desc="1 bowl (200 g)",
        diet="VEGETARIAN,GLUTEN_FREE", popularity=90,
        desc="Boiled toor dal with a ghee-and-cumin tadka, lightly salted.",
    ),
    food(
        "Dal, moong, cooked", PULSE, 105, 7.0, 16.0, 1.5,
        fiber=2.5, sugar=0.5, satfat=0.3, sodium=260, potassium=270,
        calcium=22, iron=1.4, vita=10, magnesium=30, zinc=0.7,
        serving_g=200, serving_desc="1 bowl (200 g)",
        diet="VEGETARIAN,GLUTEN_FREE", popularity=70,
        desc="Yellow moong dal, boiled soft with a light tempering.",
    ),
    food(
        "Dal, masoor, cooked", PULSE, 116, 7.6, 17.0, 1.9,
        fiber=3.5, sugar=0.5, satfat=0.4, sodium=280, potassium=250,
        calcium=20, iron=2.0, vita=8, magnesium=28, zinc=0.8,
        serving_g=200, serving_desc="1 bowl (200 g)",
        diet="VEGETARIAN,GLUTEN_FREE", popularity=62,
    ),
    food(
        "Dal makhani", PULSE, 146, 6.5, 15.0, 7.0,
        fiber=3.5, sugar=1.5, satfat=4.0, sodium=400, potassium=260,
        calcium=45, iron=1.8, vita=6, magnesium=30, zinc=0.8,
        serving_g=180, serving_desc="1 bowl (180 g)",
        diet="VEGETARIAN,GLUTEN_FREE", popularity=80,
        desc="Black urad dal slow-cooked with butter and cream; restaurant-heavy.",
    ),
    food(
        "Rajma, cooked curry", PULSE, 127, 7.0, 18.0, 3.2,
        fiber=5.0, sugar=1.2, satfat=0.6, sodium=350, potassium=320,
        calcium=40, iron=2.2, vita=5, magnesium=40, zinc=0.9,
        serving_g=200, serving_desc="1 bowl (200 g)",
        diet="VEGETARIAN,GLUTEN_FREE,HIGH_PROTEIN", popularity=84,
        desc="Kidney beans simmered in onion-tomato masala.",
    ),
    food(
        "Chole, chickpea curry", PULSE, 135, 6.8, 18.0, 4.0,
        fiber=5.5, sugar=1.5, satfat=0.7, sodium=380, potassium=300,
        calcium=45, iron=2.4, vita=5, magnesium=38, zinc=1.0,
        serving_g=200, serving_desc="1 bowl (200 g)",
        diet="VEGETARIAN,GLUTEN_FREE,HIGH_PROTEIN", popularity=86,
    ),
    food(
        "Sambar", PULSE, 74, 3.5, 10.5, 2.0,
        fiber=2.5, sugar=1.5, satfat=0.5, sodium=330, potassium=200,
        calcium=30, iron=1.2, vita=10, magnesium=22, zinc=0.5,
        serving_g=200, serving_desc="1 bowl (200 g)",
        diet="VEGETARIAN,GLUTEN_FREE", popularity=80,
        desc="Toor dal with tamarind, vegetables and sambar powder.",
    ),
    food(
        "Khichdi, moong dal and rice", PULSE, 128, 4.5, 21.0, 2.8,
        fiber=2.5, sugar=0.4, satfat=0.6, sodium=300, potassium=180,
        calcium=20, iron=1.0, vita=6, magnesium=30, zinc=0.6,
        serving_g=250, serving_desc="1 bowl (250 g)",
        diet="VEGETARIAN,GLUTEN_FREE", popularity=76,
        desc="One-pot rice and moong dal with cumin and ghee. Comfort food.",
    ),
    food(
        "Chana chaat, boiled", PULSE, 155, 8.0, 22.0, 3.5,
        fiber=6.0, sugar=2.0, satfat=0.5, sodium=420, potassium=340,
        calcium=50, iron=2.5, vita=8, magnesium=45, zinc=1.2,
        serving_g=150, serving_desc="1 bowl (150 g)",
        diet="VEGAN,VEGETARIAN,GLUTEN_FREE,HIGH_PROTEIN", popularity=58,
        desc="Boiled chickpeas with onion, lemon and chaat masala.",
    ),
    food(
        "Sprouts, moong, raw", PULSE, 30, 3.0, 5.0, 0.2,
        fiber=1.8, sugar=0.5, satfat=0.1, sodium=6, potassium=120,
        calcium=20, iron=1.0, vita=15, magnesium=25, zinc=0.5,
        serving_g=100, serving_desc="1 bowl (100 g)",
        diet="VEGAN,VEGETARIAN,GLUTEN_FREE", popularity=60,
        desc="Sprouted mung beans, eaten raw in salads or lightly steamed.",
    ),
    food(
        "Hummus", PULSE, 166, 8.0, 14.5, 9.5,
        fiber=6.0, sugar=0.5, satfat=1.4, sodium=380, potassium=230,
        calcium=40, iron=2.4, vita=4, magnesium=70, zinc=1.6,
        serving_g=50, serving_desc="2 tbsp (50 g)",
        diet="VEGAN,VEGETARIAN,GLUTEN_FREE", popularity=52,
        desc="Chickpea and tahini dip with lemon and garlic.",
    ),
]
