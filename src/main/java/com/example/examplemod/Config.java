package com.example.examplemod;

import net.neoforged.neoforge.common.ModConfigSpec;

public class Config {

    public static final ModConfigSpec SPEC;

    public static final ModConfigSpec.BooleanValue ENABLE_CUSTOM_AI;

    public static final ModConfigSpec.BooleanValue ENABLE_CHANGE_MOBS_RANGE;

    public static final ModConfigSpec.BooleanValue ENABLE_MOB_TERRAFORMING;
    public static final ModConfigSpec.ConfigValue<String> OVERWORLD_DIG_BLOCK;
    public static final ModConfigSpec.ConfigValue<String> NETHER_DIG_BLOCK;
    public static final ModConfigSpec.ConfigValue<String> END_DIG_BLOCK;
    public static final ModConfigSpec.IntValue PLACED_BLOCK_LIFETIME_SECONDS;
    public static final ModConfigSpec.BooleanValue PLACED_BLOCK_DROPS_WHEN_BROKEN;

    // Фаза 1 "зони переслідування вгору" (площа гравця + радіус атаки) — див. TowerZoneData.
    public static final ModConfigSpec.IntValue TOWER_ZONE_SCAN_RADIUS;
    public static final ModConfigSpec.IntValue TOWER_ZONE_GAP_MERGE_BLOCKS;
    public static final ModConfigSpec.IntValue TOWER_ZONE_REACH_CAP;
    public static final ModConfigSpec.IntValue TOWER_ZONE_FLAT_PATCH_RADIUS;

    // Фаза 4, клатч (див. MobClutchRecovery) - шанс УСПІШНО виконати кожну конкретну спробу.
    public static final ModConfigSpec.DoubleValue CLUTCH_FIRST_ATTEMPT_CHANCE;
    public static final ModConfigSpec.DoubleValue CLUTCH_SECOND_ATTEMPT_CHANCE;
    public static final ModConfigSpec.DoubleValue CLUTCH_FINAL_ATTEMPT_CHANCE;

    // Фаза 4, нейтралізація гравецьких хазардів (див. PlacedHazardRegistry).
    public static final ModConfigSpec.IntValue PLAYER_HAZARD_MEMORY_SECONDS;

    // "у ванілі у гравця є задержка перед установкою блока" - той самий принцип для мобів,
    // рахується на рівні самого API постановки блоку (EnemyBreak_N_BuildUtils.placeBlock).
    public static final ModConfigSpec.IntValue MOB_PLACE_DELAY_TICKS;
    // v21: окремий темп для вежі/стіни (TOWER_STRUCTURE) і для мосту (BRIDGE_*): див. TerraformRules.placeGapTicks.
    public static final ModConfigSpec.IntValue TOWER_PLACE_DELAY_TICKS;
    public static final ModConfigSpec.IntValue BRIDGE_PLACE_DELAY_MIN_TICKS;
    public static final ModConfigSpec.IntValue BRIDGE_PLACE_DELAY_MAX_TICKS;

    // Форм-орієнтована ходьба (TerrainShape): моби ходять по неповних блоках, не падають крізь відкриті люки.
    public static final ModConfigSpec.BooleanValue ENABLE_SHAPE_AWARE_WALKING;
    public static final ModConfigSpec.ConfigValue<String> SHAPE_WALK_BLACKLIST;

    public static final ModConfigSpec.IntValue UNREACHABLE_RECOMPUTE_INTERVAL_TICKS;

    // v20: стрибки з урахуванням шкоди від падіння (GapJumpNodeEvaluator / FallDamage) і режим вежі "спершу стрибок".
    public static final ModConfigSpec.BooleanValue FALL_DAMAGE_AWARE_JUMPS;
    public static final ModConfigSpec.IntValue JUMP_DOWN_MAX_BLOCKS;
    public static final ModConfigSpec.DoubleValue FALL_DAMAGE_RESERVE_HP;
    public static final ModConfigSpec.DoubleValue FALL_DAMAGE_COST_PER_HP;
    // v22: спуски "пішки" (ванільні ребра зриву з краю), керування падінням, ресинхронізація вузлів шляху.
    public static final ModConfigSpec.BooleanValue DROP_DAMAGE_AWARE;
    public static final ModConfigSpec.BooleanValue DROP_AIR_STEERING;
    public static final ModConfigSpec.BooleanValue PATH_RESYNC;
    // v23: м'які приземлення (вода/сіно/драбини/ліжко...) як ЦІЛІ стрибка RNJ і спуски через RNJ.
    public static final ModConfigSpec.BooleanValue SOFT_LANDING_SEARCH;
    public static final ModConfigSpec.IntValue SOFT_LANDING_MAX_DEPTH;
    public static final ModConfigSpec.DoubleValue SOFT_LANDING_PRIORITY;
    public static final ModConfigSpec.BooleanValue DROP_VIA_RNJ;
    // v24: сходи (гальмо, щоб моб не летів над сходинками) і перевірка розбігу для стрибків у м'яке приземлення.
    public static final ModConfigSpec.BooleanValue STAIR_DESCENT_BRAKE;
    public static final ModConfigSpec.DoubleValue STAIR_DESCENT_MAX_SPEED;
    public static final ModConfigSpec.BooleanValue SOFT_LANDING_RUNUP_CHECK;
    // v31: розбіг для ЗВИЧАЙНИХ стрибків у графі шляхів, запобіжник виконавця (недолітає - не стрибати) і пам'ять невдалих стрибків.
    public static final ModConfigSpec.BooleanValue JUMP_RUNUP_CHECK;
    public static final ModConfigSpec.DoubleValue JUMP_UNDERSHOOT_VETO;
    public static final ModConfigSpec.IntValue JUMP_FAILURE_MEMORY_TICKS;
    // v25: спуски по сходинках (твердих блоках) - логи зі стовпом і бетонними сходинками.
    public static final ModConfigSpec.BooleanValue WALK_OFF_ANY_DEPTH;
    public static final ModConfigSpec.IntValue WALK_OFF_MAX_DEPTH;
    public static final ModConfigSpec.BooleanValue HOP_WALK_OFF_DAMAGE;
    public static final ModConfigSpec.BooleanValue CORRIDOR_GLANCE;
    public static final ModConfigSpec.BooleanValue RNJ_HANDOFF_HOLD;
    public static final ModConfigSpec.BooleanValue TOWER_JUMP_FIRST;
    // v31: вежа - горизонтальна дальність проби стрибка, виправдання паркуром лише за прогресом, кутовий стовпчик стіни.
    public static final ModConfigSpec.BooleanValue TOWER_JUMP_REACH_CHECK;
    public static final ModConfigSpec.BooleanValue PARKOUR_JUSTIFY_NEEDS_PROGRESS;
    public static final ModConfigSpec.BooleanValue TOWER_WALL_CORNER;
    // v27: ЗОНА приземлення спуску збігом (розбіг і політ уперед на ту саму підлогу) і біг без паузи після приземлення.
    public static final ModConfigSpec.BooleanValue LANDING_ZONE;
    public static final ModConfigSpec.DoubleValue LANDING_ZONE_MAX_REACH;
    public static final ModConfigSpec.IntValue LANDING_CARRY_TICKS;
    // v29: режим плавання (поза, хітбокс 0.6) - лише в втопленика і лише коли хітбокс повністю у воді; решта мобів плаває ванільно.
    public static final ModConfigSpec.BooleanValue DROWNED_SWIM_NEEDS_SUBMERSION;
    // v29: моб, що не переслідує (блукає), НЕ планує спусків/стрибків, після яких отримає шкоду від падіння.
    public static final ModConfigSpec.BooleanValue WANDER_NO_FALL_DAMAGE;
    // v26: спуск ВИСТУПАМИ на стіні (LedgePlanner/LedgeDescent): стрибок виконує RNJ, блок ставить placeBlock з Break_N_Build.
    public static final ModConfigSpec.BooleanValue LEDGE_DESCENT;
    public static final ModConfigSpec.IntValue LEDGE_STAGE_BLOCKS;
    public static final ModConfigSpec.IntValue LEDGE_MAX_STAGES;
    public static final ModConfigSpec.DoubleValue LEDGE_STAGE_COST;
    public static final ModConfigSpec.DoubleValue LEDGE_MIN_DAMAGE;
    public static final ModConfigSpec.BooleanValue LEDGE_BREAK_FALLBACK;
    public static final ModConfigSpec.DoubleValue LEDGE_BREAK_COST;
    public static final ModConfigSpec.IntValue LEDGE_SETTLE_TICKS;
    public static final ModConfigSpec.DoubleValue LEDGE_PLACE_MAX_ABOVE;
    public static final ModConfigSpec.DoubleValue LEDGE_PLACE_MIN_ABOVE;
    public static final ModConfigSpec.DoubleValue LEDGE_SMALL_DAMAGE_MAX;
    public static final ModConfigSpec.DoubleValue LEDGE_HEALTHY_FRACTION;

    // Дебаг (див. com.example.examplemod.debug.DebugLog): окремий файл logs/betterenemiesai-debug.log.
    public static final ModConfigSpec.BooleanValue DEBUG_ENABLED;
    public static final ModConfigSpec.BooleanValue DEBUG_WATCHDOG;
    public static final ModConfigSpec.BooleanValue DEBUG_FLOOR_MIXIN;
    public static final ModConfigSpec.BooleanValue DEBUG_VERBOSE_JUMP;
    public static final ModConfigSpec.IntValue DEBUG_MAX_FILE_MB;
    // v30: дебаг Break_N_Build (будівництво/копання/вежа/пріоритети цілей) - у ТОМУ САМОМУ файлі, що й паркур.
    public static final ModConfigSpec.BooleanValue DEBUG_BUILD;
    public static final ModConfigSpec.BooleanValue DEBUG_BUILD_TICK;
    public static final ModConfigSpec.BooleanValue DEBUG_BUILD_MAPS;
    public static final ModConfigSpec.IntValue DEBUG_BUILD_TRACE_MOBS;

    static {
        ModConfigSpec.Builder builder = new ModConfigSpec.Builder();

        builder.push("Global_AI_Settings");

        ENABLE_CUSTOM_AI = builder
                .comment("Увімкнути/Вимкнути кастомний штучний інтелект (війну фракцій) (true/false)")
                .define("enableCustomAI", true);
        builder.pop();

        builder.push("Change_Mobs_Vision_Range");

        ENABLE_CHANGE_MOBS_RANGE = builder
                .comment("Увімкнути/Вимкнути кастомний радіус бачення мобів (true/false)")
                .define("enableSpecialFeature", true);
        builder.pop();

        builder.push("Mob_Terraforming");

        ENABLE_MOB_TERRAFORMING = builder
                .comment("Увімкнути/Вимкнути копання та будівництво мобами (true/false). ",
                        "Незалежно від цього значення, поважається ванільний геймрул mobGriefing — ",
                        "якщо він вимкнений на сервері, ця система теж не діятиме.")
                .define("enableMobTerraforming", true);

        OVERWORLD_DIG_BLOCK = builder
                .comment("ID блоку, який моби ставлять/копають у Звичайному світі.")
                .define("overworldDigBlock", "minecraft:cobblestone");
        NETHER_DIG_BLOCK = builder
                .comment("ID блоку, який моби ставлять/копають у Незері.")
                .define("netherDigBlock", "minecraft:nether_bricks");
        END_DIG_BLOCK = builder
                .comment("ID блоку, який моби ставлять/копають в Енді.")
                .define("endDigBlock", "minecraft:end_stone");

        PLACED_BLOCK_LIFETIME_SECONDS = builder
                .comment("Через скільки секунд блок, поставлений мобом (міст/вежа), зникає сам.")
                .defineInRange("placedBlockLifetimeSeconds", 30, 1, 24000);

        PLACED_BLOCK_DROPS_WHEN_BROKEN = builder
                .comment("Чи випадає предмет, якщо гравець зламає блок, поставлений мобом ",
                        "(поки той ще не зник сам) (true/false).")
                .define("placedBlockDropsWhenBroken", false);

        builder.pop();

        builder.push("Tower_Assault_Zone");

        TOWER_ZONE_SCAN_RADIUS = builder
                .comment("Радіус (у блоках) від гравця, в межах якого моб сканує його площу ",
                        "(платформу), щоб порахувати зону, яку треба обходити під час підйому.")
                .defineInRange("towerZoneScanRadius", 12, 4, 24);

        TOWER_ZONE_GAP_MERGE_BLOCKS = builder
                .comment("Максимальний розрив (у блоках) між сусідніми ділянками площі, який ",
                        "сканування ще вважає з'єднаним (гравець міг перестрибнути).")
                .defineInRange("towerZoneGapMergeBlocks", 4, 0, 8);

        TOWER_ZONE_REACH_CAP = builder
                .comment("Стеля (у блоках) на РОЗМІР буферної зони навколо площі гравця. НЕ ",
                        "обмежує саму перевірку 'чи гравець зараз дістане мене' (та завжди ",
                        "рахується з реального, некапнутого значення атрибута reach) — лише те, ",
                        "наскільки великий периметр моб ЗАЗДАЛЕГІДЬ планує обходити. Захист від ",
                        "того, що модовий предмет з reach=64 змусить моба будувати структуру на ",
                        "десятки блоків в обхід.")
                .defineInRange("towerZoneReachCap", 8, 3, 20);

        TOWER_ZONE_FLAT_PATCH_RADIUS = builder
                .comment("Радіус (у блоках) суцільної рівної площадки, яку моб шукає для короткого ",
                        "'пробити стелю просто під гравцем і застрибнути' заходу (TowerClimbGoal, ",
                        "стадії TO_7X7/CROSS_AND_DIG) — сам механізм і код і далі звуться '7x7' ",
                        "(це радіус 3, оригінальне значення), але ЖИВИЙ ТЕСТ показав: вимога РІВНО ",
                        "7x7 без жодного розриву на реальних площадках гравця майже ніколи не ",
                        "виконується (нерівність, огорожа, площадка менша за 7x7) — тому цей ",
                        "короткий шлях лишався готовим, але без жодного шансу увімкнутись, і моб ",
                        "завжди йшов довшим шляхом (підйом аж до даху зони, тоді міст зверху). ",
                        "Радіус 1 = 3x3 — той самий мінімум, що й так реально потрібен самому ",
                        "CROSS_AND_DIG (хрест-підпору він добудовує сам; менший радіус лише про ",
                        "впевненість, що звичайна навігація туди дійде).")
                .defineInRange("towerZoneFlatPatchRadius", 1, 1, 3);

        TOWER_JUMP_FIRST = builder
                .comment("Вежа (TowerClimbGoal): спершу СТРИБОК. Моб будує вежу вгору й після КОЖНОГО шару (і кожного блока мосту)",
                        "одразу перевіряє СВІЖИМ шляхом, чи вже можна допригнути до гравця через Run_N_Jump; щойно маршрут зі",
                        "стрибком є - вежа зупиняється й моб стрибає. Міст до гравця зверху й поштовх 'падіння на гравця' лишаються",
                        "ФОЛБЕКОМ - на випадок, коли стрибком дістатись не виходить. false - стара поведінка (шлях перевіряється",
                        "лише за звичайним розкладом, до 40 тіків із тротлінгом).")
                .define("towerJumpFirst", true);

        TOWER_JUMP_REACH_CHECK = builder
                .comment("Вежа: перед пробою 'чи вже можна допригнути' (towerJumpFirst) перевіряється й ГОРИЗОНТАЛЬНА дальність, а не лише висота.",
                        "Якщо гравець так далеко, що з вежі фізично не долетіти (навіть із запасом на розбіг у 1 клітинку), шар одразу без проби:",
                        "стіна наперед добудовується як звичайно, власні блоки стіни НЕ ламаються. false - лише висота (як було до v31).")
                .define("towerJumpReachCheck", true);

        PARKOUR_JUSTIFY_NEEDS_PROGRESS = builder
                .comment("Частковий шлях (A* не дійшов до гравця) зі стрибком чи спуском 'виправдовує' паркур і зупиняє вежу лише тоді, коли його КІНЕЦЬ",
                        "не нижчий за ціль на 2+ блоки. Інакше це не маршрут до цілі, а спуск на землю: вежа раніше кидала роботу, моб зсковзував з неї й падав",
                        "на 10-15 блоків (логи: STOP TowerClimbGoal з isPathBlocked=false при canReach=false). false - як було до v31.")
                .define("parkourJustifyNeedsProgress", true);

        TOWER_WALL_CORNER = builder
                .comment("Вежа: будувати КУТОВИЙ стовпчик діагональної стіни. Стіна ставила його ОСТАННІМ, коли два бічні стовпчики вже закривали йому грані",
                        "з боку очей, тож він майже ніколи не ставився (НЕМАЄ-ПРЯМОЇ-ВИДИМОСТІ, ~1.6 с очікування на кожен шар, потім 'СТІНА-ЗДАЮСЬ').",
                        "false (за замовчуванням) - стіна з одного-двох бічних стовпчиків без кута; між ними лишається діагональна щілина.")
                .define("towerWallCorner", false);

        builder.pop();

        builder.push("Clutch");

        CLUTCH_FIRST_ATTEMPT_CHANCE = builder
                .comment("Шанс, що моб, щойно збитий з опори (наприклад стрілою), одразу ",
                        "успішно підставить блок під себе (миттєва 'рефлекторна' спроба).")
                .defineInRange("clutchFirstAttemptChance", 0.70, 0.0, 1.0);

        CLUTCH_SECOND_ATTEMPT_CHANCE = builder
                .comment("Те саме, друга спроба (якщо перша не спрацювала/не мала до чого ",
                        "приліпитись) - моб уже летить далі, тому надійність нижча.")
                .defineInRange("clutchSecondAttemptChance", 0.20, 0.0, 1.0);

        CLUTCH_FINAL_ATTEMPT_CHANCE = builder
                .comment("Обидві миттєві спроби провалились - моб націлюється на розраховану ",
                        "точку падіння заздалегідь (більше часу на підготовку - вищий шанс).")
                .defineInRange("clutchFinalAttemptChance", 0.90, 0.0, 1.0);

        builder.pop();

        builder.push("Placed_Hazards");

        PLAYER_HAZARD_MEMORY_SECONDS = builder
                .comment("Скільки секунд моб 'пам'ятає', що конкретний блок лави/води/вогню ",
                        "поставив саме гравець (а не природний) - і тому може його нейтралізувати.")
                .defineInRange("playerHazardMemorySeconds", 300, 10, 3600);

        builder.pop();

        builder.push("Mob_Place_Delay");

        MOB_PLACE_DELAY_TICKS = builder
                .comment("Мінімальна кількість тіків між постановками блоків ОДНИМ мобом - те ",
                        "саме, що затримка гравця перед установкою блока у ванілі (~4 тіки).",
                        "Діє для решти причин (клатч, аварійна підлога, перекриття хазардів); для вежі й мосту - значення нижче.")
                .defineInRange("mobPlaceDelayTicks", 4, 0, 40);

        TOWER_PLACE_DELAY_TICKS = builder
                .comment("Вежа (піларинг): мінімум тіків між двома блоками стіни/хреста одного моба. Блоки ставляться ПО ОДНОМУ",
                        "(не кілька за тік): стіна з боку гравця -> стрибок -> у польоті добудова стіни вгору й блок під ногами.",
                        "2 тіки - швидкий гравець, що спамить ПКМ; більше значення - повільніша стіна. Блок під ногами у польоті",
                        "(PILLAR_FLOOR) цим не стримується - йому досить 1 тіку розриву, щоб моб не пропустив вікно стрибка.")
                .defineInRange("towerPlaceDelayTicks", 2, 1, 20);

        BRIDGE_PLACE_DELAY_MIN_TICKS = builder
                .comment("Міст (горизонтальне будівництво): мінімум тіків між двома блоками. Фактична затримка щоразу",
                        "випадкова в діапазоні [min..max]: 4-5 тіків - схоже на 'ніндзя-брідж', але трохи повільніше й без присідання.")
                .defineInRange("bridgePlaceDelayMinTicks", 4, 1, 40);

        BRIDGE_PLACE_DELAY_MAX_TICKS = builder
                .comment("Міст: максимум тіків між двома блоками (якщо менший за bridgePlaceDelayMinTicks - береться min).")
                .defineInRange("bridgePlaceDelayMaxTicks", 5, 1, 40);

        builder.pop();

        builder.push("Shape_Aware_Walking");

        ENABLE_SHAPE_AWARE_WALKING = builder
                .comment("Моби (УСІ наземні, включно з модовими) враховують реальну форму колізії блоків:",
                        "ходять по плитах, горщиках, килимах, краю відкритих люків (притискаючись до стіни/краю,",
                        "щоб не впасти) - замість грубого 'блок суцільний / порожній'. (true/false)")
                .define("enableShapeAwareWalking", true);

        SHAPE_WALK_BLACKLIST = builder
                .comment("ID типів мобів через кому, до яких ця система НЕ застосовується",
                        "(наприклад: minecraft:iron_golem,somemod:weird_mob). Порожньо - застосовується до всіх.")
                .define("shapeWalkBlacklist", "");

        UNREACHABLE_RECOMPUTE_INTERVAL_TICKS = builder
                .comment("Інтервал (у тіках) між повторними спробами порахувати шлях до цілі,",
                        "яку path-finder щойно визнав недосяжною.")
                .defineInRange("unreachableRecomputeIntervalTicks", 40, 1, 1200);


        builder.pop();

        builder.push("Fall_Damage_Jumps");

        FALL_DAMAGE_AWARE_JUMPS = builder
                .comment("Стрибки вниз враховують ШКОДУ ВІД ПАДІННЯ: нижній предел динамічний (замість фіксованих -3 блоків),",
                        "у вартість шляху додається штраф за шкоду (безпечне приземлення завжди вигідніше), а смертельні",
                        "приземлення відсікаються. Беруться до уваги здоров'я, золоті серця, ефекти (Опір, Повільне падіння,",
                        "Стрибучість), чари спорядження (Невагомість, Захист) і блок приземлення (вода, сіно, мед, слайм, ліжко,",
                        "павутиння). Бронею падіння НЕ зменшується - так у ваніллі. false - стара логіка (-3 без штрафів).")
                .define("fallDamageAwareJumps", true);

        JUMP_DOWN_MAX_BLOCKS = builder
                .comment("Стеля динамічного нижнього предела: на скільки блоків НИЖЧЕ відриву моб узагалі розглядає приземлення.",
                        "Справжній предел - менший із цього числа й того, що моб переживе. Рівні глибше -3 скануються лише коли",
                        "мілкі приземлення НЕ безкоштовні (є шкода) або їх нема зовсім - щоб не вантажити пошук шляху.")
                .defineInRange("jumpDownMaxBlocks", 8, 3, 24);

        FALL_DAMAGE_RESERVE_HP = builder
                .comment("Скільки HP моб мусить мати ПІСЛЯ падіння, щоб стрибок схвалили. 1.0 = 'аби вижив'.")
                .defineInRange("fallDamageReserveHp", 1.0D, 0.0D, 20.0D);

        FALL_DAMAGE_COST_PER_HP = builder
                .comment("Штраф у вартості шляху за кожен 1 HP шкоди від падіння (1 блок ходьби = 1.0). 6 - моб обійде до ~6 блоків",
                        "заради півсерця; 0 - шкода не впливає на вибір маршруту (лишається лише відсікання смертельних).")
                .defineInRange("fallDamageCostPerHp", 6.0D, 0.0D, 100.0D);

        DROP_DAMAGE_AWARE = builder
                .comment("Ванільні ребра спуску (моб просто сходить з краю й падає) теж враховують шкоду, як і стрибки: смертельне падіння",
                        "(з HP, чарами, зіллями) відкидається, шкідливе дорожчає на fallDamageCostPerHp за 1 HP, а вода/сіно/драбина лишаються",
                        "безкоштовними. Тому моб спускається сходами/уступами нижче або цілить у воду, а не кидається з усієї висоти.",
                        "false - стара поведінка (спуск коштував як звичайний крок).")
                .define("dropDamageAware", true);

        WANDER_NO_FALL_DAMAGE = builder
                .comment("Моб, що НЕ переслідує гравця (блукає), не планує спусків і стрибків, після яких отримав би шкоду від падіння: сходить лише з безпечної висоти",
                        "(3 блоки за замовчуванням, з урахуванням атрибута/ефектів), як у ванілі. Раніше блукаючий зомбі міг зійти зі стовпа на 5 блоків і втратити HP,",
                        "бо граф рахував шкоду лише «дорогою», а не забороною. Переслідувачі, як і раніше, можуть іти на шкоду, якщо вона не смертельна.",
                        "false - стара поведінка (шкода лише дорожчає у вартості шляху).")
                .define("wanderNoFallDamage", true);

        DROP_AIR_STEERING = builder
                .comment("Моб, який планово зістрибує на МЯКЕ приземлення (вода, сіно, мед, ліжко, драбина, ліани), підходить до краю ПОВІЛЬНО",
                        "(без спринту) і в польоті підтягується до центру клітинки приземлення - інакше з інерцією промахується повз 1 блок води.",
                        "Діє лише на мобів, що переслідують гравця. false - ванільний рух.",
                        "v24: працює ЛИШЕ коли dropViaRnj=false (це запасна милиця; з dropViaRnj=true такі спуски веде RNJ без повільного підходу).")
                .define("dropAirSteering", true);

        PATH_RESYNC = builder
                .comment("Якщо моб пройшов кілька вузлів шляху повз (збіг по сходах, проскочив уступ) і лишився далі ніж за 2 блоки від поточного",
                        "вузла, шлях переключається на найближчий вузол попереду - інакше моб тупцює під сходинкою до перерахунку шляху",
                        "(зависання на ~10 с). Діє лише на мобів, що переслідують гравця. false - ванільна логіка.")
                .define("pathResync", true);

        SOFT_LANDING_SEARCH = builder
                .comment("Моб, що переслідує гравця, який стоїть НИЖЧЕ, шукає навколо м'які приземлення (вода, сіно, драбини/ліани/риштування,",
                        "ліжко; запасні - мед, слайм, павутиння; виключено все біля лави, вогню, кактуса) і стрибає туди через RNJ.",
                        "Радіус досяжності не вгадується: його рахує фізика RNJ для кожної глибини. false - лише старі стрибкові ребра.")
                .define("softLandingSearch", true);

        SOFT_LANDING_MAX_DEPTH = builder
                .comment("Найбільша глибина (блоків під вузлом відриву), на якій шукаємо м'які приземлення. Глибші ігноруються.")
                .defineInRange("softLandingMaxDepth", 32, 8, 64);

        SOFT_LANDING_PRIORITY = builder
                .comment("Перевага м'якого приземлення над спуском пішки (в \"блоках шляху\"): конкуруючі спуски з вузла, звідки м'яке",
                        "приземлення досяжне, дорожчають на це число - моб стрибає з поточної платформи, якщо об'їзд не більший за нього.",
                        "0 - без переваги.")
                .defineInRange("softLandingPriority", 8.0D, 0.0D, 50.0D);

        DROP_VIA_RNJ = builder
                .comment("Нетривіальні спуски на сусідню клітинку (падіння більше за безпечну висоту) виконує RNJ: розбіг/збіг з краю на",
                        "потрібній швидкості й повітряне керування, а не звичайна ходьба. false - старий шлях: ванільний рух + dropAirSteering.")
                .define("dropViaRnj", true);

        STAIR_DESCENT_BRAKE = builder
                .comment("На СХОДАХ (два і більше спуски по 1 блоку підряд на шляху) заагрений моб обмежує швидкість, щоб іти сходинка за сходинкою:",
                        "на повному бігу (зомбі ~0.78 бл/тік) він летить над сходинками, і будь-який бічний поштовх виносить його зі сходів завширшки 1.",
                        "Гальмо вмикається за ~2.5 блока до першого спуску й знімається після останньої сходинки. false - ванільна швидкість.")
                .define("stairDescentBrake", true);

        STAIR_DESCENT_MAX_SPEED = builder
                .comment("Найбільший зсув моба за тік на сходах (блоків/тік; 0.20 = 4 бл/с, 20 тіків = 1 с). За моделлю сходинка 1x1 надійно",
                        "береться до ~0.22; вище - моб починає перелітати сходинки. Менше значення - повільніше, але надійніше.")
                .defineInRange("stairDescentMaxSpeed", 0.20D, 0.05D, 0.6D);

        SOFT_LANDING_RUNUP_CHECK = builder
                .comment("Стрибок у м'яке приземлення НЕ впритик (через RNJ) враховує розбіг: скільки блоків рівної опори позаду краю є, щоб розігнатись.",
                        "Моб розганяється з нуля до ~90% повної швидкості за ~2.3 блока; на коротшому розбігу дальність стрибка менша, і вузол-кандидат",
                        "відкидається, якщо не долітає. false - дальність рахується від повної швидкості (як було в v23).")
                .define("softLandingRunUpCheck", true);

        JUMP_RUNUP_CHECK = builder
                .comment("Звичайні стрибки через проміжок (RNJ-граф) враховують РОЗБІГ так само, як стрибки в м'яке: скільки блоків опори є позаду краю,",
                        "щоб розігнатись. Без цього граф міряв дальність від УСТАЛЕНОЇ швидкості (≈6.6 бл) і планував діагональ 5x5 з вежі, де розбігу",
                        "0-1 клітинка (реально долітає ≈3-5 бл) - моб стрибав і падав. Від 5 клітинок розбігу нічого не змінюється.",
                        "false - дальність від повної швидкості без розбігу (як було до v31).")
                .define("jumpRunUpCheck", true);

        JUMP_UNDERSHOOT_VETO = builder
                .comment("Запобіжник виконавця (GapJumpAssistGoal): якщо за ВЛАСНОЮ моделлю рівний або висхідний стрибок не долітає більше ніж на стільки блоків,",
                        "моб НЕ стрибає: ребро (край -> приземлення) йде в пам'ять невдач, шлях перераховується. Прогноз і раніше писався в лог,",
                        "але на рішення не впливав. Модель трохи песимістична (у двох зразках з логу занижувала дальність ≈1 бл), тому запас за замовчуванням 1.0.",
                        "0 - вимкнено (стрибати завжди, як було до v31).")
                .defineInRange("jumpUndershootVeto", 1.0D, 0.0D, 6.0D);

        JUMP_FAILURE_MEMORY_TICKS = builder
                .comment("Скільки тіків моб пам'ятає невдале (відхилене запобіжником або фактично схиблене) ребро стрибка й не планує його знову.",
                        "Без пам'яті той самий стрибок планувався заново й падав по три рази поспіль. 20 тіків = 1 с. 0 - не пам'ятати.")
                .defineInRange("jumpFailureMemoryTicks", 600, 0, 12000);

        WALK_OFF_ANY_DEPTH = builder
                .comment("Спуск зі збігом на СУСІДНЮ клітинку (в т.ч. діагональну за кутом блока) на ТВЕРДИЙ блок будь-якої глибини, яку моб переживе,",
                        "- ребром RNJ, а не лише там, де дотягується ванільний getMaxFallDistance() (він залежить від HP: 12 при повному, 3-8 після падіння,",
                        "тож після першого стрибка частина ребер зникала й моб ЗАСТРЯГАВ на сходинці). Потрібно dropViaRnj=true.")
                .define("walkOffAnyDepth", true);

        WALK_OFF_MAX_DEPTH = builder
                .comment("Найбільша глибина (блоків) для спуску з walkOffAnyDepth. Смертельні падіння відкидаються окремо за профілем моба.")
                .defineInRange("walkOffMaxDepth", 16, 4, 40);

        HOP_WALK_OFF_DAMAGE = builder
                .comment("Шкоду від стрибка вниз на БЛИЗЬКУ платформу (до ~3 блоків) A* рахує як від ЗБІГУ З КРАЮ (без апекса стрибка 1.25 бл), якщо RNJ",
                        "виконає його збігом без стрибка і розбігу з блока вистачає. Раніше A* завжди додавав апекс (+2 HP на кожну сходинку), хоч моб",
                        "сходив з краю й падав лише на різницю рівнів, тому сходинки здавались невигідними. false - як у v24.")
                .define("hopWalkOffDamage", true);

        CORRIDOR_GLANCE = builder
                .comment("Стрибок вниз (від 2 блоків) терпить ДОТИЧНЕ зачеплення кута блока до 0.1 бл (хітбокс 0.6 бл ковзне, а не застрягне).",
                        "Без цього коридор стрибка зі сходинки на сходинку, що стоїть упритул до стовпа, завжди «заблокований» стовпом. false - як у v24.")
                .define("corridorGlance", true);

        RNJ_HANDOFF_HOLD = builder
                .comment("Поки RNJ ще не стартував, а в шляху вже готовий збіг/стрибок з поточного краю, моб СТОЇТЬ (до 3 тіків) замість того, щоб бігти",
                        "до краю на повній швидкості: GoalSelector вибирає нові цілі раз на 2 тіки, і з маленької опори (стовп, сходинка 1x1) моб",
                        "встигав вилетіти за край ДО старту керування (в логу: «ЗАПІЗНІЛЕ КЕРУВАННЯ», +0.9 бл і швидкість 0.3 бл/тік).")
                .define("rnjHandoffHold", true);

        LANDING_ZONE = builder
                .comment("Спуск збігом на сусідню клітинку (DropNode) цілиться не в центр цієї клітинки, а в ЗОНУ приземлення: вузли шляху за нею та їхні сусідки",
                        "в конусі від осі спуску, на тій самій підлозі (та сама висота, твердий безпечний блок, чисте повітря над ними). Моб розбігається й летить",
                        "уперед, а повітряне керування (сила гравця: W/A/S/D) щотіку обирає клітинку зони, що найкраще просуває вздовж ходу шляху, з тих, до яких ще",
                        "вистачає запасу керування; коли часу лишається менше, ціль відкочується ближче (зрештою до клітинки спуску). Шкода від падіння та сама",
                        "(та сама висота). false - як у v26: моб гальмує на краю (майже стає) і падає в сусідню клітинку. Не діє для кутових спусків, м'яких",
                        "приземлень, спуску виступами й широких мобів.")
                .define("landingZone", true);

        LANDING_ZONE_MAX_REACH = builder
                .comment("Найбільша відстань (блоків по горизонталі від центру краю), на яку зона приземлення простягається вздовж шляху.",
                        "Реальна дальність залежить від висоти падіння: з 10 блоків спринт + керування дають до ~5 блоків, з 3 блоків - до ~3.")
                .defineInRange("landingZoneMaxReach", 6.0D, 1.5D, 12.0D);

        LANDING_CARRY_TICKS = builder
                .comment("Скільки тіків після приземлення зі спуску по зоні моб ще біжить уперед, поки Pursuit не поклав новий шлях: без цього він ~2-3 тіки",
                        "стояв (ціль завершується й скидає шлях). Біг припиняється, щойно попереду нема підлоги. 0 - вимкнено (як у v26).")
                .defineInRange("landingCarryTicks", 4, 0, 10);

        builder.pop();

        builder.push("Swimming");

        DROWNED_SWIM_NEEDS_SUBMERSION = builder
                .comment("Режим плавання (поза, хітбокс 0.6) є ЛИШЕ в втопленика, і лише поки його хітбокс ПОВНІСТЮ у воді - і для входу в режим, і для утримання в ньому.",
                        "Щойно частина хітбокса вистромилась над водою, втопленик встає (наземна навігація). Решта мобів плаває, як у ванілі (без режиму плавання й без спринту у воді).",
                        "false - ванільне правило втопленика: режим плавання вмикається вже від самого дотику до води (мілководдя).")
                .define("drownedSwimNeedsSubmersion", true);

        builder.pop();

        builder.push("Ledge_Descent");

        LEDGE_DESCENT = builder
                .comment("Спуск ВИСТУПАМИ на стіні. З краю (стовп, урвище, дах), де прямий спуск завдав би шкоди чи вбив би моба, він сходить убік або за кут,",
                        "у польоті ставить блок ДО СТІНИ (ніколи в повітрі), приземляється на нього без шкоди, сходить далі й так ступінь за ступенем до підлоги.",
                        "Стрибок виконує RNJ, блок ставиться тим самим placeBlock, що й у Break_N_Build (той самий блок, таймер зникнення блоків, вимикачі",
                        "enableMobTerraforming і mobGriefing). Потрібно dropViaRnj=true. false - як у v25 (моб із малим HP на висоті застрягає).")
                .define("ledgeDescent", true);

        LEDGE_STAGE_BLOCKS = builder
                .comment("Висота одного ступеня, блоків: наскільки нижче опори ставиться виступ. Не більше безпечної висоти падіння моба (3 за замовчуванням,",
                        "з урахуванням атрибута/ефектів). Рівно 3 - без запасу: якщо на виступах з'явиться шкода в півсерця, поставте 2.")
                .defineInRange("ledgeStageBlocks", 3, 1, 6);

        LEDGE_MAX_STAGES = builder
                .comment("Найбільше кроків у плані спуску (запобіжник): 16 ступенів по 3 блоки ~ 48 блоків висоти.")
                .defineInRange("ledgeMaxStages", 16, 1, 40);

        LEDGE_STAGE_COST = builder
                .comment("Ціна одного виступа в графі A* (у блоках шляху понад саму відстань). Більше - моб охочіше стрибає зі шкодою замість виступів.")
                .defineInRange("ledgeStageCost", 4.0D, 0.0D, 100.0D);

        LEDGE_MIN_DAMAGE = builder
                .comment("Від якої шкоди (HP) прямого падіння моб узагалі розглядає виступи: дрібніша шкода (з урахуванням броні й ефектів) - просто стрибок.",
                        "0.5 - з будь-якого падіння, що б'є (4 блоки = 1 HP). Падіння, смертельне для моба, - завжди виступами, якщо їх можна поставити.")
                .defineInRange("ledgeMinDamage", 0.5D, 0.0D, 40.0D);

        LEDGE_SMALL_DAMAGE_MAX = builder
                .comment("Верхня межа ДРІБНОЇ шкоди (HP) від прямого падіння. Падіння на ledgeMinDamage..ledgeSmallDamageMax HP (0.5-1 HP, тобто 4 блоки) ЗДОРОВИЙ моб",
                        "(HP вище ledgeHealthyFraction) бере замість виступів: стрибок має пріоритет. Поставте 2, щоб до дрібних належали й 5 блоків.")
                .defineInRange("ledgeSmallDamageMax", 1.0D, 0.0D, 40.0D);

        LEDGE_HEALTHY_FRACTION = builder
                .comment("Частка максимуму HP, вище якої моб здоровий: поки HP > цієї частки, дрібне падіння (ledgeMinDamage..ledgeSmallDamageMax) має ПРІОРИТЕТ над виступами.",
                        "На цій частці й нижче пріоритет, як зазвичай, у виступів. 1.0 - виступи в пріоритеті завжди; 0 - дрібні падіння завжди стрибком.")
                .defineInRange("ledgeHealthyFraction", 0.8D, 0.0D, 1.0D);

        LEDGE_PLACE_MAX_ABOVE = builder
                .comment("Коли ставити виступ: щойно ноги моба не вище за стільки блоків над ВЕРХОМ виступу (точкою приземлення). Раніше блок не з'являється.")
                .defineInRange("ledgePlaceMaxAbove", 1.0D, 0.3D, 3.0D);

        LEDGE_PLACE_MIN_ABOVE = builder
                .comment("Нижня межа вікна постановки, блоків над верхом виступу. Моб за тік пролітає ~0.5-0.65 бл, тож якщо наступний тік проскочить нижче цієї висоти,",
                        "блок ставиться одразу, навіть трохи вище верхньої межі. Звичайно постановка потрапляє у вікно ledgePlaceMinAbove..ledgePlaceMaxAbove (0.5-1 бл).")
                .defineInRange("ledgePlaceMinAbove", 0.5D, 0.0D, 2.0D);

        LEDGE_BREAK_FALLBACK = builder
                .comment("КРАЙНІЙ ВИПАДОК: коли збігом убік іти нікуди (шахта 1x1, з усіх боків стіни), моб ламає виступ під собою й падає далі тією ж колонкою.",
                        "false - у такому разі спуску виступами нема.")
                .define("ledgeBreakFallback", true);

        LEDGE_BREAK_COST = builder
                .comment("Додаткова ціна в A* за кожне ламання виступу (крайній випадок дорожчий за збіг убік).")
                .defineInRange("ledgeBreakCost", 8.0D, 0.0D, 100.0D);

        LEDGE_SETTLE_TICKS = builder
                .comment("Скільки тіків моб стоїть на виступі, перш ніж іти далі: гасить інерцію й виглядає природніше.")
                .defineInRange("ledgeSettleTicks", 3, 0, 20);

        builder.pop();

        builder.push("Debug");

        DEBUG_ENABLED = builder
                .comment("Головний вимикач дебаг-логу. Увесь вивід іде у ОКРЕМИЙ файл logs/betterenemiesai-debug.log",
                        "(а не в консоль), тому консоль/latest.log більше не переповнюються. Вимкни, коли налагодження закінчено.")
                .define("debugEnabled", true);

        DEBUG_WATCHDOG = builder
                .comment("Сторож: сам помічає, коли заагрений моб 'завис' на місці або 'смикається' вперед-назад,",
                        "і пише повний знімок стану (цілі, шлях, блоки навколо, чому не проходять переходи).")
                .define("debugWatchdog", true);

        DEBUG_FLOOR_MIXIN = builder
                .comment("Вибірка з міксина getFloorLevel/getPathTypeFromState. ДУЖЕ шумно (виклик на кожну клітинку",
                        "графа кожного моба): навіть увімкнене, друкує лише 'цікаві' клітинки й раз на ~5с на позицію.")
                .define("debugFloorMixin", false);

        DEBUG_VERBOSE_JUMP = builder
                .comment("Покадровий вивід польоту стрибка (щотіку). Для звичайних сесій краще вимкнено.")
                .define("debugVerboseJump", false);

        DEBUG_MAX_FILE_MB = builder
                .comment("Максимальний розмір файлу дебаг-логу (МБ). При перевищенні файл стає .prev.log, пишеться новий.")
                .defineInRange("debugMaxFileMb", 16, 1, 512);

        DEBUG_BUILD = builder
                .comment("Дебаг будівництва/копання/вежі й ПРІОРИТЕТІВ цілей (категорії GOALS, PURSUIT, TOWER, ZONE, DIG, PLACE, TEMP,",
                        "HAZARD, CLUTCH, BUILD). Пише в ТОЙ САМИЙ файл, що й паркур, кожен рядок має gt= (ігровий час світу).",
                        "Працює лише коли ввімкнено і debugEnabled.")
                .define("debugBuild", true);

        DEBUG_BUILD_TICK = builder
                .comment("Покадрові рядки BUILD_TICK («чорна скринька» будівництва): позиція, швидкість, працюючі цілі, таймери, раз на",
                        "секунду - повний зріз (вердикти, трекери, кеш шляху, темп). Лише для мобів у фокусі (див. debugBuildTraceMobs)",
                        "і лише поки моб «цікавий» (цілі працюють або шлях заблокований). Найбільше місця у файлі займає саме це.")
                .define("debugBuildTick", true);

        DEBUG_BUILD_MAPS = builder
                .comment("ASCII-карти зони гравця (площа, буфер, кільце заборони старту, моб, колонка стовпа) у ключові моменти вежі.")
                .define("debugBuildMaps", true);

        DEBUG_BUILD_TRACE_MOBS = builder
                .comment("Скільки мобів одночасно трасуються ПОКАДРОВО (BUILD_TICK). Решта мобів пишуть лише події (перемикання цілей,",
                        "постановка блоків тощо). Для орди залиш мале число, щоб файл не розростався.")
                .defineInRange("debugBuildTraceMobs", 4, 1, 64);

        builder.pop();

        SPEC = builder.build();
    }
}