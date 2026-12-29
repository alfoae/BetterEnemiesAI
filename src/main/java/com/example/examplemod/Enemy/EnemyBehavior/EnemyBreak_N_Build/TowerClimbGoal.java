package com.example.examplemod.Enemy.EnemyBehavior.EnemyBreak_N_Build;

import com.example.examplemod.Config;
import com.example.examplemod.Enemy.EnemyBehavior.EnemyPursuit_N_Search.PursuitBehavior.PursuitEnemyBehavior;
import com.example.examplemod.Enemy.EnemyBehavior.EnemyShootAhead.PlayerVelocityTracker;
import com.example.examplemod.Enemy.EnemyMovement.Run_N_Jump.GapJumpUtils;
import com.example.examplemod.Enemy.EnemyMovement.Run_N_Jump.Run_N_JumpUtils;
import com.example.examplemod.Enemy.EnemyMovement.SafeFall.SoftLandings;
import com.example.examplemod.debug.BuildDebug;
import com.example.examplemod.debug.BuildGoalDebug;
import com.example.examplemod.debug.DebugLog;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;

import java.util.*;

/**
 * ФАЗА 2+3. Замінює {@link BuildPathGoal}'s наївний "піларь-впритул" саме для підйому до ЖИВОЇ
 * позиції гравця (GOING_TO_LAST_SEEN/SEARCHING і далі лишаються за {@link BuildPathGoal} —
 * навмисно, "як можна швидше, ігноруючи логіку зони").
 * <p>
 * Покроково (узгоджено з користувачем):
 * <ol>
 *   <li>{@link Stage#DECIDE} (і, опортуністично, кожен тік {@link Stage#CLIMBING} теж) — є
 *       суцільний 7×7 І моб уже НЕ нижче за його поверхню (інакше чиста навігація не дійде туди
 *       без готових сходинок — саме тут був баг "моб просто стоїть")? → {@link Stage#TO_7X7}.
 *       Інакше — шукає найближчий вихід за межу проекції ВІДНОСНО ГРАВЦЯ (не моба - інший
 *       знайдений живим тестом баг: інакше стовп міг початись за 12+ блоків, там де моб просто
 *       випадково зупинився), комітиться туди.</li>
 *   <li>v36: {@link Stage#APPROACH} — обрана колонка далеко: моб спринтом біжить прямо до неї, нічого не будуючи; прибув (або
 *       пішки не дійти) — {@link Stage#CLIMBING}. Щоб це почалось ще здалеку, "очевидна вежа" минає grace у
 *       {@code EnemyBreak_N_BuildUtils.isPathBlocked}.</li>
 *   <li>{@link Stage#TO_7X7} → {@link Stage#CROSS_AND_DIG} — доходить до центру 7×7 (може
 *       перетнути зону — короткий захід, стіна тут НЕ будується), ставить хрест-підпору й
 *       ламає стелю (з тими самими лава-перевірками, що й нижче). Захищено таймаутом
 *       ({@link #TO_7X7_STUCK_TIMEOUT_TICKS}) — якщо навігація все ж не може дійти (не лише
 *       через висоту), не стоїмо вічно, повертаємось до звичайного підйому.</li>
 *   <li>{@link Stage#CLIMBING} — комітнута (x,z)-колонка: піларить вгору, на кожному НОВОМУ
 *       шарі заморожує напрямок до гравця й будує стіну (1 стовпчик кардинально / 2 по
 *       діагоналі, без кутового). Перед КОЖНИМ проломом стелі:
 *       лава над головою? → {@link Stage#SIDESTEP} в обхід (сусідня колонка без лави); стеля
 *       рівно 1 блок і далі повітря? → хрест-підпора (як в CROSS_AND_DIG) ПЕРЕД ломом. Якщо
 *       зона за час підйому виросла настільки, що поглинула колонку — теж {@link Stage#SIDESTEP}
 *       (інша причина, той самий механізм). Якщо піднялись вище даху зони —
 *       {@link Stage#BRIDGE_TO_PLAYER}.</li>
 *   <li>{@link Stage#BRIDGE_TO_PLAYER} — <b>СПРОЩЕННЯ:</b> звичайний міст до гравця (як
 *       {@code BuildPathGoal.handleBridge}). Повноцінний "обліт даху зони й посадка з
 *       пріоритетами" (12-блоків-правило, "не над прірвою" тощо) — ще НЕ реалізовано, це
 *       наступний прохід (Фаза 4).</li>
 * </ol>
 * <p>
 * v21, ОДИН ШАР піларингу (стадія CLIMBING): стоїть → ставить стіну з боку гравця ПО ОДНОМУ блоку (темп — {@code towerPlaceDelayTicks},
 * а не кілька за тік) → стрибає → у польоті добудовує стіну на блок угору й ставить блок під ногами (див.
 * {@link #tickPillarGround}, {@link #tickPillarAir}). Горизонтальний міст ставить блоки із затримкою
 * {@code bridgePlaceDelayMin/MaxTicks} (4-5 тіків).
 * <p>
 * v33: колонка обирається з пріоритетом "одна стіна" ({@link #choosePillarColumn}), моб стає точно в неї ({@link #settleInColumn});
 * блок під ноги - лише коли стіна вже 3 блоки ({@link #mayPlacePillarFloor}), не виходить - інша колонка ({@link #relocateColumn}).
 * Коли з верхівки стіни вже долетить стрибок ({@link Config#TOWER_JUMP_FIRST}, {@link #wallTopsInReach}), стіну припиняємо,
 * піларимось і сходимо на неї - нічого не ламаючи. Стелю й власні блоки копаємо з часом, а не миттєво.
 * <p>
 * Коли шлях перестає бути заблокованим (мобу вже недалеко) — {@link #canContinueToUse} сам
 * поверне false, і керування чисто (stop/start, не через прапорці) переходить до
 * {@code PursuitEnemyMeleeBehavior}, як і в {@link BuildPathGoal}.
 * <p>
 * НЕ реалізовано в цьому проході (свідомо відкладено, Фаза 4): "обліт+посадка з пріоритетами"
 * вище даху зони, нейтралізація гравецьких лави/вогню/води НА ШЛЯХУ до гравця (тут — лише лава,
 * яка сама заважає ЗВЕРХУ під час підйому), клатч-механіка при падінні.
 * <p>
 * v32: міст став справжнім мостом (лише з землі, лише по вже поставлених блоках, свіжа проба A* після кожного блока), зрив з конструкції
 * повертає у DECIDE, колонка обирається з урахуванням власних залишків, а власну стелю моб копає без хреста-підпори (див. {@link #tickBridgeToPlayer},
 * {@link #recoverIfFellOff}, {@link #findNearestPointOutsideFootprint}, {@link #tickPillarGround}).
 */
public class TowerClimbGoal extends Goal implements BuildGoalDebug {

    // v21: ця ціль тепер тікає КОЖЕН ігровий тік (requiresUpdateEveryTick). Раніше ваніль викликала tick() раз на 2 тіки (див.
    // Mob#serverAiStep), тож колишні "10" насправді означали 20 тіків (1 с) між діями - звідси була дуже повільна стіна.
    // Темп ПОСТАНОВКИ блоків задає placeBlock (towerPlaceDelayTicks для вежі/стіни, bridgePlaceDelayMin/MaxTicks для мосту),
    // темп ламання - EnemyBreak_N_BuildUtils.mineBlock; тут лише пауза між стрибками крізь проламану стелю (CROSS_AND_DIG).
    private static final int CROSS_JUMP_COOLDOWN_TICKS = 20;
    private static final double NAV_ARRIVE_DIST_SQ = 4.0;
    private static final int WALL_HEIGHT = 2; // "стінку, яка буде мобу по голову"
    // v31: оцінка розбігу на верхівці вежі для ПОПЕРЕДНЬОЇ перевірки дальності стрибка (jumpReachPlausible): 1 клітинка + 0.3 бази, як у
    // графі (SOFT_RUNUP_BASE). Це щедро: у логу швидкості перед відривом (0.011/0.054/0.259) відповідають розбігу лише 0.35-0.9 клітинки.
    // Перевірка на 15 шарах з логу: з 0.3 проба йшла б на 0 шарах, з 1.3 - на 3 (моб на 5-7 бл ВИЩЕ за ціль), з 2.3 - на 5.
    // Вердикт все одно дає A* зі справжнім розбігом.
    private static final double JUMP_REACH_RUNUP_BLOCKS = 1.3;
    // Наскільки менша складова (dx чи dz) має бути відносно більшої, щоб вважати напрямок
    // ДІАГОНАЛЬНИМ (два бічні стовпчики стіни, без кутового), а не чисто кардинальним (1 стовпчик). 0.5 = менша
    // складова хоча б половина більшої.
    private static final double DIAGONAL_RATIO_THRESHOLD = 0.5;
    // v35: колонку вважаємо "одностінною" з запасом від порогу вище
    private static final double ONE_WALL_RATIO = 0.4D;
    // v35: клітинки площі в такому радіусі - цілі стрибка з вежі
    private static final int JUMP_TARGET_RADIUS = 9;
    private static final Direction[] CARDINALS =
            {Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST};
    private static final int TO_7X7_STUCK_TIMEOUT_TICKS = 100; // 5с без прогресу - здаємось, лізем звичайним шляхом
    private static final double FALL_ZONE_DIST_SQ = 1.0; // ~2 блоки - тут вже просто падає, не будує
    // v21: не частіше за ванільний noJumpDelay (10 тіків) між командами стрибка піларингу - якщо стрибок не вдався
    // (стеля тощо), моб не "качається" щотіку.
    private static final int JUMP_REISSUE_TICKS = 10;
    // v21: скільки тіків чекаємо вердикт проби стрибка (tickJumpCheck), перш ніж будувати далі (бюджет проб на сервері міг вичерпатись).
    private static final int JUMP_CHECK_MAX_WAIT_TICKS = 8;
    // v21: скільки тіків без жодного поставленого блока стіни (на землі) терпимо, перш ніж стрибнути без неї (заважає хітбокс/видимість).
    private static final int WALL_GIVE_UP_BASE_TICKS = 30;
    // v21: повітряна добудова стіни має сенс лише поки триває СВІЙ стрибок (повітряний час ~10 тіків; запас на нокбек).
    private static final int AIR_EXTEND_WINDOW_TICKS = 30;
    // v32: на скільки блоків нижче за найвищу точку підйому (на землі) моб вважається таким, що ЗІРВАВСЯ з власної конструкції -> новий DECIDE.
    private static final int FELL_OFF_DROP_BLOCKS = 3;
    // v32: швидкість ходьби по мосту (множник до атрибута швидкості): ПІШКИ, не спринт - щоб моб не обганяв постановку блоків (4-5 тіків/блок).
    private static final double BRIDGE_WALK_SPEED = 1.0D;
    // v32: скільки тіків поспіль хрест-підпора "ще не готова", а жодного блока не ставиться, перш ніж ламати стелю без неї (див. tickPillarGround).
    private static final int CROSS_STUCK_LIMIT_TICKS = 16;
    // v32: після бекфолу: скільки тіків чекаємо на землі, поки свіжий шлях побачить маршрут до гравця, перш ніж почати все заново.
    private static final int BRIDGE_LANDING_GRACE_TICKS = 40;
    // v32: якщо зійти з мосту (бекфол) не вдається довше за стільки тіків - здаємось на цей раз і мостимо далі.
    private static final int BRIDGE_DROP_GIVE_UP_TICKS = 60;
    // v32: на яку висоту вгору від ніг моба скануємо власні (тимчасові) блоки в шахті кандидата-колонки.
    private static final int COLUMN_SHAFT_SCAN_HEIGHT = 48;
    // v32: скільки кілець Чебишова ПІСЛЯ першого кільця з вільними колонками ще розглядаємо при виборі колонки стовпа.
    private static final int COLUMN_RING_SPAN = 3;
    // v33: скільки тіків моб може добиратись і "ставати в колонку", перш ніж обрати іншу.
    private static final int COLUMN_REACH_TIMEOUT_TICKS = 200;
    // v33: стільки стрибків поспіль без блока під ногами й без жодного нового блока стіни -> інша колонка.
    private static final int FAILED_JUMPS_LIMIT = 3;
    // v33: раніше за це після команди стрибка моб не міг повернутись на ту саму висоту - ще не оцінюємо стрибок.
    private static final int LANDED_BACK_MIN_TICKS = 8;
    // v33: придатна колонка - є де стати не далі за стільки блоків по висоті від ніг моба.
    private static final int COLUMN_STAND_SCAN = 3;
    // v33: після невдалої спроби стрибнути зі стіни - нова, лише коли гравець перейшов в іншу клітинку або моб вище на стільки.
    private static final int REACH_RETRY_RISE = 3;
    // v34: зійти з власної конструкції без урону - не далі ніж на стільки блоків (ванільна безпечна висота падіння)
    private static final int SAFE_STEP_DOWN_BLOCKS = 3;
    private static final int STEP_DOWN_TIMEOUT_TICKS = 40;
    // v36 (APPROACH): стільки тіків без руху - пішки не дійти, далі CLIMBING (вона й домостить).
    private static final int APPROACH_STALL_TICKS = 40;
    // v36 (APPROACH): страховка від ходіння колами.
    private static final int APPROACH_TIMEOUT_TICKS = 400;
    private final Mob mob;
    private Stage stage = Stage.DECIDE;
    private BlockPos pillarColumn;   // закомітчена (x,z) колонка підйому (Y не використовується)
    private BlockPos sidestepTarget;
    private final TerraformRules.StallDetector approachStall = new TerraformRules.StallDetector();
    private final Set<Long> badColumns = new HashSet<>(); // колонки, де стіна не вийшла
    private Path approachPath;           // v36: шлях підходу, яким зараз веде навігатор
    private TowerZoneData zoneData;       // v35: зона гравця з останнього тіку (площа, куди стрибаємо/мостимо)
    private int approachStartTick;       // v36: tickCount на старті підходу
    private BlockPos stepDownTarget;     // v34: свідомий спуск з власної конструкції: куди ступаємо (null - не спускаємось)
    private double stepDownFromY;
    private int roofY = Integer.MIN_VALUE; // v35: дах над колонкою: на його рівні й вище стіну не ставимо
    private BlockPos target7x7;
    private int to7x7StuckTicks;
    private int layerY = Integer.MIN_VALUE; // Y, для якого вже заморожений напрямок стіни нижче
    private Direction wallDirA;
    private Direction wallDirB;      // != null лише для діагонального (кутового) випадку
    private int stepDownStartTick;
    // v21: стан ОДНОГО шару піларингу (див. tickPillarGround / tickPillarAir).
    private BlockPos takeoffFeet;        // клітинка ніг у момент останньої команди стрибка (від неї росте стіна у польоті)
    private double layerStandY;          // v33: точна висота ніг, на якій почався шар (нижче - моб падає, а не стрибає)
    // v33: != null - стіну більше НЕ будуємо: з її верхівки (це клітинки ніг на ній) уже долетить стрибок; сходимо туди.
    private List<BlockPos> reachWallTops;
    private int reachStartY;             // Y ніг шару, на якому припинили стіну
    private BlockPos reachFailedTarget;  // ціль, до якої стрибок зі стіни не вийшов (щоб не пробувати одразу знову)
    private int reachFailedY;
    private boolean wallPlacedThisJump;  // чи поставили хоч блок стіни під час поточного стрибка
    private int failedJumps;             // стрибки поспіль без жодного просування
    private int columnTicks;             // тіків, поки добираємось і стаємо в колонку
    private boolean relocating;          // переходимо в іншу колонку: власні залишки стіни на шляху можна копати
    private long nextCrossJumpTick;      // game time, раніше якого не стрибаємо крізь проламану стелю (CROSS_AND_DIG)
    private long jumpIssuedTick = Long.MIN_VALUE / 2; // game time останньої команди стрибка
    private long lastWallProgressTick;   // game time останнього поставленого блока стіни (для "здаюсь і стрибаю без неї")
    private JumpCheck jumpCheck = JumpCheck.DONE;
    private int jumpCheckSeq;            // computeSeq на момент запиту проби стрибка
    private int jumpCheckWaitTicks;

    // v20 (Config.TOWER_JUMP_FIRST): проба "чи вже можна допригнути до гравця" - не частіше за цей інтервал (тіків).
    private static final int JUMP_PROBE_MIN_INTERVAL_TICKS = 8;
    private int lastJumpProbeTick = -1_000_000;

    // v32: відновлення після зриву й контрольований міст.
    private int groundBaseY = Integer.MIN_VALUE;    // Y ніг при першому комітi колонки (рівень, з якого ліземо)
    private int climbPeakFeetY = Integer.MIN_VALUE; // найвищі ноги НА ЗЕМЛІ за цей підйом (для виявлення зриву)
    private int crossStuckTicks;                    // тіків поспіль: хрест не готовий, а нічого не ставиться
    private boolean crossPlacedThisCall;            // чи поставив останній buildCrossSupportStep хоч один блок
    private int bridgeTopY = Integer.MIN_VALUE;     // Y ніг на верхівці вежі в момент старту мосту
    private int bridgeBlocksPlaced;                 // скільки блоків мосту поставлено в цій стадії
    private boolean bridgeProbeDue;                 // потрібна негайна свіжа проба A* (старт мосту / щойно поставлений блок)
    private boolean bridgeDropping;                 // моб іде до краю, щоб зійти на гравця (бекфол): підлогу не підкладаємо
    private boolean bridgeDropCommitted;            // моб уже зійшов (у польоті або приземлився) після бекфолу
    private int bridgeDropTicks;                    // тіків у фазі "іду до краю"
    private int bridgeSettleTicks;                  // тіків на землі після бекфолу

    // v30 DEBUG: поля лише для дебаг-логу, на логіку цілі НЕ впливають.
    private String dbgWhy = "";          // причина останнього результату canUse()
    private String dbgStopWhy = "";      // причина останнього canContinueToUse()==false
    private int dbgStopTick = -1;        // tickCount моба, коли canContinueToUse() востаннє повернув false
    private BlockPos dbgLanding;         // остання обрана ціль посадки (BRIDGE_TO_PLAYER)

    public TowerClimbGoal(Mob mob) {
        this.mob = mob;
        this.setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK, Goal.Flag.JUMP));
    }

    // v21: щотіку. Без цього ваніль викликає tick() цілі лише раз на 2 тіки (Mob#serverAiStep -> GoalSelector#tickRunningGoals) -
    // і затримка між блоками 4-5 тіків була б неможлива (виходять лише парні), а блок під ногами у польоті міг пропустити
    // вікно. (canContinueToUse/canUse і далі рахуються лише на "повних" тіках - це нормально.)
    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public boolean canUse() {
        boolean result = canUseInner();
        if (BuildDebug.on()) {
            BuildDebug.goalCanUse(this.mob, "TowerClimbGoal", result, this.dbgWhy);
        }
        return result;
    }

    // клітинка ніг у колонці (x,z), де можна стати: біля першого рівня, а нема - біля другого (±COLUMN_STAND_SCAN)
    private static BlockPos standingSpot(ServerLevel level, int x, int z, int firstY, int secondY) {
        for (int baseY : new int[]{firstY, secondY}) {
            for (int d = 0; d <= COLUMN_STAND_SCAN; d++) {
                BlockPos lower = new BlockPos(x, baseY - d, z);
                if (isStandable(level, lower)) return lower;
                BlockPos upper = new BlockPos(x, baseY + d, z);
                if (isStandable(level, upper)) return upper;
            }
        }
        return null;
    }

    private static boolean isStandable(ServerLevel level, BlockPos feet) {
        return level.getBlockState(feet.below()).isSolid() && !level.getBlockState(feet).isSolid()
                && !level.getBlockState(feet.above()).isSolid();
    }

    // v30: колишнє тіло canContinueToUse() без змін логіки; додано лише запис причини зупинки (dbgStopWhy).
    private boolean canContinueInner() {
        if (!EnemyBreak_N_BuildUtils.canOperate(this.mob)) {
            this.dbgStopWhy = "canOperate=false (терраформінг вимкнено / mobGriefing=false / моб більше не переслідує / SEARCHING)";
            return false;
        }
        if (!PursuitEnemyBehavior.isLiveChasing(this.mob)) {
            this.dbgStopWhy = "більше не liveChasing (гравця втрачено з виду: GTLS/SEARCHING)";
            return false;
        }
        if (PursuitEnemyBehavior.getTrackedPlayer(this.mob) == null) {
            this.dbgStopWhy = "нема відстежуваного гравця";
            return false;
        }
        Vec3 chasePos = PursuitEnemyBehavior.getChasePosition(this.mob);
        if (chasePos == null) {
            this.dbgStopWhy = "chasePos=null";
            return false;
        }
        boolean blocked = EnemyBreak_N_BuildUtils.isPathBlocked(this.mob, chasePos);
        boolean done = routeReachesPlatform(chasePos, blocked);
        if (done) {
            this.dbgStopWhy = "маршрут виходить на площу гравця (або дістає ударом); isPathBlocked=" + blocked;
        }
        return !done;
    }

    private static double horizontalDistSq(BlockPos a, BlockPos b) {
        double dx = a.getX() - b.getX();
        double dz = a.getZ() - b.getZ();
        return dx * dx + dz * dz;
    }

    // гравець майже по прямій від колонки - стіна з одного боку; запас до порогу діагоналі, щоб його крок не зробив дві
    private static boolean needsOneWall(int x, int z, BlockPos player) {
        int dx = Math.abs(player.getX() - x);
        int dz = Math.abs(player.getZ() - z);
        return Math.min(dx, dz) <= Math.max(dx, dz) * ONE_WALL_RATIO;
    }

    @Override
    public void start() {
        this.stage = Stage.DECIDE;
        this.pillarColumn = null;
        this.sidestepTarget = null;
        this.target7x7 = null;
        this.to7x7StuckTicks = 0;
        this.layerY = Integer.MIN_VALUE;
        this.wallDirA = null;
        this.wallDirB = null;
        this.nextCrossJumpTick = 0;
        this.takeoffFeet = null;
        this.jumpIssuedTick = Long.MIN_VALUE / 2;
        this.lastWallProgressTick = 0;
        this.jumpCheck = JumpCheck.DONE;
        this.jumpCheckSeq = 0;
        this.jumpCheckWaitTicks = 0;
        this.dbgStopWhy = "";
        this.dbgStopTick = -1;
        this.dbgLanding = null;
        resetV32State();
        resetWallState();
        EnemyBreak_N_BuildUtils.debugMsg(this.mob, "[DEBUG TowerClimbGoal] START моб=" + EnemyBreak_N_BuildUtils.feetCell(this.mob));
        if (BuildDebug.on()) {
            BuildDebug.goalStart(this.mob, "TowerClimbGoal", () -> "чому_canUse=" + this.dbgWhy + " | " + BuildDebug.mobBrief(this.mob));
        }
    }

    // ================= DECIDE =================

    @Override
    public void stop() {
        if (BuildDebug.on()) {
            BuildDebug.goalStop(this.mob, "TowerClimbGoal", debugStopWhy(), () -> "stage=" + this.stage + " | " + dbgBrief()
                    + " | " + BuildDebug.mobBrief(this.mob));
        }
        EnemyBreak_N_BuildUtils.debugMsg(this.mob, "[DEBUG TowerClimbGoal] STOP stage=" + this.stage
                + " моб=" + EnemyBreak_N_BuildUtils.feetCell(this.mob));
        this.mob.getNavigation().stop();
        if (this.mob.level() instanceof ServerLevel level) {
            EnemyBreak_N_BuildUtils.cancelMining(level, this.mob);
        }
    }

    /**
     * v34: на скільки блоків моб упаде, ступивши в клітинку {@code step} (1..{@link #SAFE_STEP_DOWN_BLOCKS}), або 0 - не варто:
     * опори в цих межах нема, внизу рідина чи небезпечний блок. Тоді, як і раніше, міст.
     */
    private static int safeStepDownDepth(ServerLevel level, BlockPos step) {
        for (int depth = 1; depth <= SAFE_STEP_DOWN_BLOCKS; depth++) {
            BlockState landing = level.getBlockState(step.below(depth));
            if (landing.isSolid() || !landing.getFluidState().isEmpty() || SoftLandings.isHazardBlock(landing))
                return 0;
            BlockState floor = level.getBlockState(step.below(depth + 1));
            if (floor.isSolid()) return SoftLandings.isHazardBlock(floor) ? 0 : depth;
        }
        return 0;
    }

    // v30: колишнє тіло canUse() без змін логіки; додано лише запис причини (dbgWhy) для дебаг-логу.
    private boolean canUseInner() {
        if (!EnemyBreak_N_BuildUtils.canOperate(this.mob)) {
            this.dbgWhy = "canOperate=false";
            return false;
        }
        if (!PursuitEnemyBehavior.isLiveChasing(this.mob)) {
            this.dbgWhy = "не liveChasing (GTLS/SEARCHING - не сюди)";
            return false;
        } // GTLS/SEARCHING - не сюди
        if (!(this.mob.level() instanceof ServerLevel level)) {
            this.dbgWhy = "світ не серверний";
            return false;
        }
        if (PursuitEnemyBehavior.getTrackedPlayer(this.mob) == null) {
            this.dbgWhy = "нема відстежуваного гравця";
            return false;
        }

        Vec3 chasePos = PursuitEnemyBehavior.getChasePosition(this.mob);
        if (chasePos == null) {
            this.dbgWhy = "chasePos=null";
            return false;
        }
        if (!EnemyBreak_N_BuildUtils.isPathBlocked(this.mob, chasePos)) {
            this.dbgWhy = "isPathBlocked=false (вердикт «заблоковано» ще не минув grace, або шлях є, або триває паркур)";
            return false;
        }
        // v35: шлях уже виходить на площу гравця (там вежа щойно зупинилась) - не перезапускаємось
        BlockPos goal = EnemyBreak_N_BuildUtils.pathTargetCell(this.mob, chasePos);
        if (this.zoneData != null && this.zoneData.isOnWalkPlatform(goal.getX(), goal.getY(), goal.getZ())) {
            Path path = EnemyBreak_N_BuildUtils.getOrComputePath(this.mob, chasePos);
            if (path != null && !path.canReach() && routeEntersPlatform(path, EnemyBreak_N_BuildUtils.feetCell(this.mob).getY() + 2)) {
                this.dbgWhy = "шлях уже виходить на площу гравця";
                return false;
            }
        }

        BlockPos target = EnemyBreak_N_BuildUtils.findNearestOpenArea(this.mob, level, chasePos);
        boolean climb = EnemyBreak_N_BuildUtils.needsClimb(this.mob, target);
        if (this.mob.tickCount % 20 == 0) {
            EnemyBreak_N_BuildUtils.debugMsg(this.mob, "[DEBUG TowerClimbGoal] canUse(): needsClimb=" + climb);
        }
        if (BuildDebug.on()) {
            this.dbgWhy = "isPathBlocked=true needsClimb=" + climb + " ціль_відкритої_площі=" + BuildDebug.p(target) + " Δy(ціль-ноги)="
                    + (target.getY() - EnemyBreak_N_BuildUtils.feetCell(this.mob).getY()) + " (підйом якщо ≥" + EnemyBreak_N_BuildUtils.CLIMB_HEIGHT_THRESHOLD + ")";
        }
        return climb;
    }

    /**
     * ВИПРАВЛЕНО (живий тест, "моб просто стоїть"): раніше перемикались на TO_7X7 БЕЗУМОВНО,
     * щойно 7x7 взагалі існує — навіть якщо моб ще внизу, далеко під площею. tickTo7x7() це
     * ЧИСТА навігація (nav.moveTo), без стрибків і без блоків — а звичайна навігація не вміє
     * прокласти шлях вгору без готових сходинок, тож моб просто стояв, намагаючись дійти туди,
     * куди фізично не може піднятись. Тепер: (а) перевіряємо реальну досяжність (моб уже НЕ
     * нижче за поверхню площі) перед перемиканням; (б) цей метод викликається не тільки з
     * DECIDE, а й з КОЖНОГО тіку {@link #tickClimbing} — тож щойно моб підніметься досить
     * високо посеред звичайного підйому, він одразу скористається шорткатом, а не долізе аж
     * до даху зони.
     */
    private boolean tryEnter7x7IfReachable(TowerZoneData zone) {
        BlockPos found7x7 = zone.getFull7x7Center();
        if (found7x7 == null) return false;
        if (EnemyBreak_N_BuildUtils.feetCell(this.mob).getY() < found7x7.getY()) {
            if (BuildDebug.on()) {
                BuildDebug.change(DebugLog.Cat.TOWER, this.mob, "7x7-too-low", String.valueOf(found7x7.asLong()), 40, () ->
                        "РІВНИЙ-МАЙДАНЧИК " + BuildDebug.p(found7x7) + " знайдено, але НЕ входжу: ноги моба.y=" + EnemyBreak_N_BuildUtils.feetCell(this.mob).getY()
                                + " < майданчик.y=" + found7x7.getY() + " (ще занадто низько - лізу стовпом)");
            }
            return false; // ще занадто низько
        }

        this.target7x7 = found7x7;
        enterStage(Stage.TO_7X7, "рівний майданчик " + found7x7 + " знайдено, моб на його висоті або вище");
        this.to7x7StuckTicks = 0;
        EnemyBreak_N_BuildUtils.debugMsg(this.mob, "[DEBUG TowerClimbGoal] -> TO_7X7 " + found7x7);
        return true;
    }

    // ================= APPROACH (v36) =================

    @Override
    public boolean canContinueToUse() {
        boolean result = canContinueInner();
        if (!result) {
            this.dbgStopTick = this.mob.tickCount;
        }
        return result;
    }

    // v35: вихід із вежі - маршрут, що виходить на пішохідну площу гравця (далі по ній піде Pursuit) або доходить до нього.
    // Частковий паркур деінде (напр. на старий стовп) - не вихід.
    private boolean routeReachesPlatform(Vec3 chasePos, boolean blocked) {
        Player player = PursuitEnemyBehavior.getTrackedPlayer(this.mob);
        if (player != null) { // уже дістає ударом (та сама дальність, що в PursuitEnemyMeleeBehavior)
            double reach = this.mob.getBbWidth() * 2.0D + player.getBbWidth();
            if (this.mob.distanceToSqr(player) <= reach * reach) return true;
        }
        Path path = EnemyBreak_N_BuildUtils.getOrComputePath(this.mob, chasePos);
        if (path == null) return false;
        // повний шлях, але "заблоковано" = пішки невиправдано далеко: будуємось, як і раніше
        if (path.canReach()) return !blocked;
        int base = this.groundBaseY == Integer.MIN_VALUE ? EnemyBreak_N_BuildUtils.feetCell(this.mob).getY() : this.groundBaseY;
        return routeEntersPlatform(path, base + 2);
    }

    // чи маршрут ступає на площу гравця не нижче за {@code minY} (землю під вежею, з'єднану з площею сходами, не рахуємо)
    private boolean routeEntersPlatform(Path path, int minY) {
        if (this.zoneData == null) return false;
        for (int i = 0; i < path.getNodeCount(); i++) {
            Node node = path.getNode(i);
            if (node.y >= minY && this.zoneData.isOnWalkPlatform(node.x, node.y, node.z)) return true;
        }
        return false;
    }

    @Override
    public void tick() {
        // Дефолт бігу — АЛЕ НЕ в CLIMBING/CROSS_AND_DIG: там mob.getJumpControl().jump()
        // використовується ЛИШЕ для вертикального підйому по одній колонці (пілар/вихід крізь
        // пробиту стелю), а ванільний LivingEntity#jumpFromGround() додає горизонтальний поштовх
        // УПЕРЕД (за поточним yRot) щоразу, коли isSprinting()==true в момент стрибка — саме
        // звідси видимий "стрибає трохи вперед", хоча по X/Z моб мав лишитись на місці. У решті
        // стадій (TO_7X7, SIDESTEP) рух дійсно горизонтальний, тож дефолт біжить. v32: BRIDGE_TO_PLAYER теж пішки (див. нижче).
        if (this.stage == Stage.CLIMBING || this.stage == Stage.CROSS_AND_DIG || this.stage == Stage.BRIDGE_TO_PLAYER) {
            this.mob.setSprinting(false); // v32: у BRIDGE_TO_PLAYER теж пішки - міст ходить лише по готових блоках (controlledBridgeStep)
        } else {
            Run_N_JumpUtils.applyDefaultRun(this.mob);
        }

        if (!(this.mob.level() instanceof ServerLevel level)) return;
        // v34: посеред свідомого спуску іншої логіки нема: нічого не підкладаємо й не вважаємо це зривом
        if (tickStepDown()) return;
        // v19: блок, відкладений через власний хітбокс моба, повторюємо щотіку, поки моб підстрибнув (див. placeBlock).
        EnemyBreak_N_BuildUtils.retryPendingPlacement(level, this.mob);
        Player player = PursuitEnemyBehavior.getTrackedPlayer(this.mob);
        if (player == null) return;

        TowerZoneData zone = TowerZoneData.updateForClimbingMob(this.mob, level);
        if (zone == null) return; // теоретично неможливо тут (player != null вище), про всяк випадок
        this.zoneData = zone;

        if (this.mob.tickCount % 20 == 0) {
            BlockPos herePos = EnemyBreak_N_BuildUtils.feetCell(this.mob);
            EnemyBreak_N_BuildUtils.debugMsg(this.mob, "[DEBUG TowerClimbGoal] tick stage=" + this.stage
                    + " моб=" + herePos + " roofY(тут)=" + zone.getLocalRoofY(herePos.getX(), herePos.getZ()));
        }

        // v32: зірвався з власної конструкції (CLIMBING/SIDESTEP/BRIDGE) -> скидаємо в DECIDE; сам DECIDE нижче вже у цьому ж тіку.
        recoverIfFellOff();

        if (this.stage == Stage.DECIDE) {
            decide(level, zone, player);
        }
        if (this.stage == Stage.APPROACH) {
            tickApproach(level, zone);
        }
        if (this.stage == Stage.TO_7X7) {
            tickTo7x7();
        }
        if (this.stage == Stage.CROSS_AND_DIG) {
            tickCrossAndDig(level);
        }
        if (this.stage == Stage.CLIMBING) {
            tickClimbing(level, player, zone);
        }
        if (this.stage == Stage.SIDESTEP) {
            tickSidestep(level, zone);
        }
        if (this.stage == Stage.BRIDGE_TO_PLAYER) {
            tickBridgeToPlayer(level, player, zone);
        }
    }

    private void decide(ServerLevel level, TowerZoneData zone, Player player) {
        if (!zone.hasData()) return; // v34: без жодного скану "поза кільцем" виглядає вся карта - чекаємо тік-два
        if (tryEnter7x7IfReachable(zone)) return;

        // v35: колонка - на краю кільця з боку моба (не під гравцем і не там, де моб зупинився); туди веде stepToward().
        BlockPos playerPos = playerStanding(level, player);
        BlockPos here = EnemyBreak_N_BuildUtils.feetCell(this.mob);
        // v33: уже на своїй вежі за кільцем - лишаємось (посеред підйому не переїжджаємо); інакше - край зони, "одна стіна".
        BlockPos exit = isOnOwnStructure(level) && !zone.isColumnInsideFootprint(here.getX(), here.getZ())
                ? here : choosePillarColumn(level, zone, playerPos);
        // Узгоджений фолбек: валідної точки старту нема (заблоковано з усіх боків) - будуємось
        // де стоїмо, а не софтлочимось без дій.
        BlockPos column = exit != null ? exit : EnemyBreak_N_BuildUtils.feetCell(this.mob);
        // v36: колонка далеко - спершу лише добігти; рівень ніг і базу вежі фіксуємо по прибутті (finishApproach)
        BlockPos approachTo = farColumnSpot(level, column);
        if (approachTo != null) {
            beginApproach(approachTo);
        } else {
            commitPillar(column);
        }
        EnemyBreak_N_BuildUtils.debugMsg(this.mob, "[DEBUG TowerClimbGoal] DECIDE -> "
                + (approachTo != null ? "APPROACH, колонка " : "CLIMBING, комітнуто ") + this.pillarColumn);
        if (BuildDebug.on()) {
            final BlockPos mobFeet = EnemyBreak_N_BuildUtils.feetCell(this.mob);
            BuildDebug.event(DebugLog.Cat.TOWER, this.mob, "DECIDE", () -> "гравець_стоїть(getOnPos+1)=" + BuildDebug.p(playerPos)
                    + " | ПОШУК старту стовпа (пріоритет: рівно навпроти гравця, за кільцем заборони), радіус пошуку до "
                    + (Config.TOWER_ZONE_SCAN_RADIUS.get() + Config.TOWER_ZONE_REACH_CAP.get() + 4) + ": "
                    + (exit == null ? "НЕ ЗНАЙДЕНО -> комічу колонку під ногами моба"
                    : "знайдено " + BuildDebug.p(exit) + " на кільці Чебишова r=" + Math.max(Math.abs(exit.getX() - playerPos.getX()),
                    Math.abs(exit.getZ() - playerPos.getZ())) + " від гравця")
                    + " | моб_ноги=" + BuildDebug.p(mobFeet) + " моб_уже_всередині_кільця_заборони=" + zone.isColumnInsideFootprint(mobFeet.getX(), mobFeet.getZ())
                    + " | КОМІТ колонка=" + BuildDebug.p(this.pillarColumn) + " | рівний_майданчик(7x7)=" + BuildDebug.p(zone.getFull7x7Center())
                    + " | " + zone.debugSummary());
            BuildDebug.zoneMap(this.mob, "DECIDE: комічу колонку стовпа", zone, mobFeet, playerPos, this.pillarColumn, null,
                    zone.getFull7x7Center(), null, null);
        }
        if (approachTo != null) {
            enterStage(Stage.APPROACH, "DECIDE завершено: колонка далеко - спершу добігти");
        } else {
            enterStage(Stage.CLIMBING, "DECIDE завершено: колонку стовпа закомічено");
        }
    }

    // клітинка, куди бігти до колонки здалеку; null - комітити одразу (вже поруч, моб на власній конструкції, або в колонці
    // нема де стати й туди можна лише мостом)
    private BlockPos farColumnSpot(ServerLevel level, BlockPos column) {
        BlockPos feet = EnemyBreak_N_BuildUtils.feetCell(this.mob);
        if (horizontalDistSq(feet, column) <= NAV_ARRIVE_DIST_SQ || isOnOwnStructure(level)) return null;
        return standingSpot(level, column.getX(), column.getZ(), groundRefY(), feet.getY());
    }

    private void beginApproach(BlockPos spot) {
        this.pillarColumn = spot;
        this.approachPath = null;
        this.approachStartTick = this.mob.tickCount;
        this.approachStall.reset();
    }

    /**
     * Добігти до колонки здалеку звичайною навігацією (спринтом). Тут нічого не будується: {@link #stepToward} і підлога під
     * стрибком здалеку ліпили б блоки в ямках. Виняток - перекриття гравецьких лави/вогню на наступному кроці. Прибув, або пішки
     * туди не дійти - комітимо колонку, далі звичайна CLIMBING (вона й домостить).
     */
    private void tickApproach(ServerLevel level, TowerZoneData zone) {
        if (zone.isColumnInsideFootprint(this.pillarColumn.getX(), this.pillarColumn.getZ())) {
            enterStage(Stage.DECIDE, "поки біг, колонка потрапила в кільце заборони - обираю заново");
            return;
        }
        // у повітрі createPath() віддає null, і moveTo стер би шлях - чекаємо приземлення
        if (!this.mob.onGround() && !this.mob.isInWaterOrBubble() && !this.mob.isInLava()) return;

        if (horizontalDistSq(EnemyBreak_N_BuildUtils.feetCell(this.mob), this.pillarColumn) <= NAV_ARRIVE_DIST_SQ) {
            finishApproach("добіг до колонки");
            return;
        }
        Path current = this.mob.getNavigation().getPath();
        if (current != null && current == this.approachPath && current.isDone()) {
            finishApproach("шлях скінчився, а колонка ще далеко: пішки не дійти");
            return;
        }
        if (this.mob.tickCount - this.approachStartTick > APPROACH_TIMEOUT_TICKS
                || this.approachStall.stalled(this.mob.tickCount, this.mob.getX(), this.mob.getY(), this.mob.getZ(),
                TerraformRules.STALL_MIN_MOVE, APPROACH_STALL_TICKS, APPROACH_STALL_TICKS)) {
            finishApproach("завис або біжить занадто довго");
            return;
        }
        // moveTo щотіку: isPathBlocked рахує шлях до гравця ТИМ САМИМ навігатором, а ваніль віддає наявний шлях, поки ціль
        // навігатора не змінилась - без цього "шляхом до гравця" міг би стати наш шлях до колонки
        if (!this.mob.getNavigation().moveTo(this.pillarColumn.getX() + 0.5, this.pillarColumn.getY(),
                this.pillarColumn.getZ() + 0.5, Run_N_JumpUtils.getRunSpeedModifier(this.mob))) {
            finishApproach("нема шляху до колонки");
            return;
        }
        this.approachPath = this.mob.getNavigation().getPath();
        if (GapJumpUtils.hasJumpAhead(this.approachPath, this.mob)) {
            // стрибки виконує лише GapJumpAssistGoal, а під час вежі він не стартує - далі як раніше, з мостом
            finishApproach("на шляху стрибок");
            return;
        }
        if (this.approachPath != null && !this.approachPath.isDone()) {
            Node next = this.approachPath.getNode(this.approachPath.getNextNodeIndex());
            BlockPos step = new BlockPos(next.x, next.y, next.z);
            neutralizeHazardIfPlayerPlaced(level, step);
            neutralizeHazardIfPlayerPlaced(level, step.above());
        }
    }

    // ================= TO_7X7 / CROSS_AND_DIG =================

    private void commitPillar(BlockPos column) {
        this.pillarColumn = new BlockPos(column.getX(), EnemyBreak_N_BuildUtils.feetCell(this.mob).getY(), column.getZ());
        if (this.groundBaseY == Integer.MIN_VALUE) {
            this.groundBaseY = this.pillarColumn.getY(); // v32: рівень, з якого ліземо (для виявлення зриву)
        }
        this.layerY = Integer.MIN_VALUE; // форсує заморозку напрямку стіни на найпершому шарі
        // v33: "стрибок зі стіни" й лічильники належали старій колонці
        this.reachWallTops = null;
        this.takeoffFeet = null;
        this.failedJumps = 0;
        this.columnTicks = 0;
        if (BuildDebug.on()) {
            BuildDebug.event(DebugLog.Cat.TOWER, this.mob, "КОМІТ-КОЛОНКИ", () -> "запитана_колонка(x,z)=(" + column.getX() + "," + column.getZ()
                    + ") -> pillarColumn=" + BuildDebug.p(this.pillarColumn) + " (Y = ноги моба зараз) | layerY скинуто: напрямок стіни заморожу на найближчому шарі | "
                    + BuildDebug.mobBrief(this.mob));
        }
    }

    /**
     * Ring-пошук (по Чебишеву) (x,z)-колонки, якої НЕМАЄ в буферній зоні — "проекція" з опису: моб має стати ЗА її межами, перш ніж
     * почати ставити перший блок.
     * <p>
     * v32: раніше поверталась ПЕРША клітинка в порядку обходу кільця - при зоні-крузі це завжди північно-західний кут (лог2: колонка
     * (23,14) при гравці (29,20)), хоч би де стояв моб і що там уже стояло. Тепер розглядаємо всі вільні колонки першого кільця й ще
     * {@link #COLUMN_RING_SPAN} наступних і беремо найкращу за оцінкою "відстань² до {@code from} + 0.25 x відстань² до моба" (найближча
     * до зони за Евклідом, зі зсувом у бік моба). Колонки, в шахті яких стоять ВЛАСНІ тимчасові блоки (лог2: "висячий" EDGE_CATCH від
     * першого падіння став стелею над новою колонкою), пропускаються, а якщо інших нема - беремо найкращу з них (стелю тоді зламаємо).
     * <p>
     * v33: старт вежі тепер обирає {@link #choosePillarColumn}; цей пошук - для SIDESTEP (найближча точка) і як запасний.
     */
    private BlockPos findNearestPointOutsideFootprint(ServerLevel level, TowerZoneData zone, BlockPos from) {
        int maxRadius = Config.TOWER_ZONE_SCAN_RADIUS.get() + Config.TOWER_ZONE_REACH_CAP.get() + 4;
        BlockPos mobFeet = EnemyBreak_N_BuildUtils.feetCell(this.mob);
        Set<Long> ownColumns = ownTrackedColumns(level, mobFeet.getY() - 1, mobFeet.getY() + COLUMN_SHAFT_SCAN_HEIGHT);
        int firstRing = -1;
        BlockPos best = null;
        double bestScore = Double.MAX_VALUE;
        BlockPos bestDirty = null;
        double bestDirtyScore = Double.MAX_VALUE;
        for (int r = 1; r <= maxRadius; r++) {
            if (best != null && firstRing != -1 && r > firstRing + COLUMN_RING_SPAN)
                break; // чисту знайшли, і вікно кілець минуло
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != r) continue; // лише периметр кільця r
                    int x = from.getX() + dx;
                    int z = from.getZ() + dz;
                    if (zone.isColumnInsideFootprint(x, z)) continue;
                    if (firstRing == -1) firstRing = r;
                    double mdx = (x + 0.5D) - this.mob.getX();
                    double mdz = (z + 0.5D) - this.mob.getZ();
                    double score = (double) (dx * dx + dz * dz) + 0.25D * (mdx * mdx + mdz * mdz);
                    if (ownColumns.contains(PlatformScanner.key(x, z))) {
                        if (score < bestDirtyScore) {
                            bestDirtyScore = score;
                            bestDirty = new BlockPos(x, from.getY(), z);
                        }
                    } else if (score < bestScore) {
                        bestScore = score;
                        best = new BlockPos(x, from.getY(), z);
                    }
                }
            }
        }
        if (BuildDebug.on() && bestDirty != null) {
            final BlockPos dbgDirty = bestDirty;
            final BlockPos dbgBest = best;
            BuildDebug.change(DebugLog.Cat.TOWER, this.mob, "column-own-blocks", dbgDirty.asLong() + "|" + (dbgBest == null ? "—" : String.valueOf(dbgBest.asLong())), 40, () ->
                    "КОЛОНКА-З-ВЛАСНИМИ-БЛОКАМИ: найкраща за оцінкою колонка " + BuildDebug.p(dbgDirty) + " має у шахті власні тимчасові блоки (залишки попередньої вежі/EDGE_CATCH) -> "
                            + (dbgBest == null ? "чистої колонки в радіусі пошуку нема, беру цю (стелю зламаю)" : "пропускаю, беру чисту " + BuildDebug.p(dbgBest)));
        }
        return best != null ? best : bestDirty;
    }

    // кінець підходу: саме тут commitPillar фіксує рівень ніг і базу вежі
    private void finishApproach(String why) {
        this.approachPath = null;
        this.mob.getNavigation().stop();
        commitPillar(this.pillarColumn);
        EnemyBreak_N_BuildUtils.debugMsg(this.mob, "[DEBUG TowerClimbGoal] APPROACH -> CLIMBING: " + why);
        enterStage(Stage.CLIMBING, "підхід завершено: " + why);
    }

    // рівень землі під вежею - кінець часткового шляху до гравця (туди можна дійти пішки); нема такого - ноги моба
    private int groundRefY() {
        Vec3 chasePos = PursuitEnemyBehavior.getChasePosition(this.mob);
        Path path = chasePos == null ? null : EnemyBreak_N_BuildUtils.getOrComputePath(this.mob, chasePos);
        Node end = path == null || path.canReach() ? null : path.getEndNode();
        return end != null ? end.y : EnemyBreak_N_BuildUtils.feetCell(this.mob).getY();
    }

    /**
     * v35: колонка для вежі - впритул ЗОВНІ кільця заборони (найближче до площі): спершу ті, звідки до гравця потрібна ОДНА
     * стіна, і з них найближча до МОБА (туди він іде одразу, а не спершу під гравця). Одностінної нема - найближча будь-яка.
     * Колонки з {@link #badColumns} і з власними блоками пропускаються.
     */
    private BlockPos choosePillarColumn(ServerLevel level, TowerZoneData zone, BlockPos from) {
        BlockPos mobFeet = EnemyBreak_N_BuildUtils.feetCell(this.mob);
        // на власній вежі/мосту "де стати" не перевіряємо: туди дійдемо мостом на цій самій висоті
        boolean needGround = !isOnOwnStructure(level);
        // v36: "де стати" міряємо і від землі під вежею, а не лише від моба: здалеку (з горба) колонки відсіювались
        int groundY = needGround ? groundRefY() : mobFeet.getY();
        Set<Long> ownColumns = ownTrackedColumns(level, Math.min(mobFeet.getY(), groundY) - 1,
                Math.max(mobFeet.getY(), groundY) + COLUMN_SHAFT_SCAN_HEIGHT);

        BlockPos oneWall = null;
        BlockPos twoWalls = null;
        double oneWallDist = Double.MAX_VALUE;
        double twoWallsDist = Double.MAX_VALUE;
        for (long key : zone.footprintEdge()) {
            int x = PlatformScanner.unpackX(key);
            int z = PlatformScanner.unpackZ(key);
            double dx = (x + 0.5D) - this.mob.getX();
            double dz = (z + 0.5D) - this.mob.getZ();
            double dist = dx * dx + dz * dz;
            boolean straight = needsOneWall(x, z, from);
            if (dist >= (straight ? oneWallDist : twoWallsDist)) continue;
            if (!isUsableColumn(level, zone, x, z, needGround, ownColumns, groundY, mobFeet.getY())) continue;
            if (straight) {
                oneWallDist = dist;
                oneWall = new BlockPos(x, from.getY(), z);
            } else {
                twoWallsDist = dist;
                twoWalls = new BlockPos(x, from.getY(), z);
            }
        }
        if (oneWall != null) return oneWall;
        return twoWalls != null ? twoWalls : findNearestPointOutsideFootprint(level, zone, from);
    }

    /**
     * v32: ключі (x,z) колонок, у яких є хоч один власний тимчасовий блок із висотою в [yMin, yMax] (див. {@link TemporaryBlockData}).
     */
    private Set<Long> ownTrackedColumns(ServerLevel level, int yMin, int yMax) {
        Set<Long> columns = new HashSet<>();
        for (BlockPos p : TemporaryBlockData.get(level).snapshot().keySet()) {
            if (p.getY() >= yMin && p.getY() <= yMax) {
                columns.add(PlatformScanner.key(p.getX(), p.getZ()));
            }
        }
        return columns;
    }

    /**
     * Захист від того самого класу багів, що й вище: якщо ЧОМУСЬ (не лише через висоту -
     * наприклад перепону, яку не вміє обійти vanilla-навігація) tickTo7x7 не може дійти,
     * не стоїмо тут вічно - за {@link #TO_7X7_STUCK_TIMEOUT_TICKS} відмовляємось від 7x7 для
     * цього заходу й повертаємось до звичайного підйому.
     */
    private void tickTo7x7() {
        BlockPos mobPos = EnemyBreak_N_BuildUtils.feetCell(this.mob);
        if (mobPos.distSqr(this.target7x7) <= NAV_ARRIVE_DIST_SQ) {
            enterStage(Stage.CROSS_AND_DIG, "дійшов до рівного майданчика (відстань² " + BuildDebug.f2(mobPos.distSqr(this.target7x7)) + " ≤ " + NAV_ARRIVE_DIST_SQ + ")");
            EnemyBreak_N_BuildUtils.debugMsg(this.mob, "[DEBUG TowerClimbGoal] TO_7X7 -> CROSS_AND_DIG "
                    + this.target7x7);
            return;
        }

        if (++this.to7x7StuckTicks > TO_7X7_STUCK_TIMEOUT_TICKS) {
            EnemyBreak_N_BuildUtils.debugMsg(this.mob, "[DEBUG TowerClimbGoal] TO_7X7 застряг - відмовляюсь, "
                    + "комітюсь на місці й лізу звичайним шляхом");
            commitPillar(EnemyBreak_N_BuildUtils.feetCell(this.mob));
            enterStage(Stage.CLIMBING, "TO_7X7 застряг: " + this.to7x7StuckTicks + " тіків > " + TO_7X7_STUCK_TIMEOUT_TICKS + " - здаюсь, комічусь на місці");
            return;
        }

        this.mob.getNavigation().moveTo(
                this.target7x7.getX() + 0.5, this.target7x7.getY(), this.target7x7.getZ() + 0.5,
                Run_N_JumpUtils.getRunSpeedModifier(this.mob));
    }

    /**
     * Хрест + "паркан" по краях (по 1 блоку в кожен бік на рівні ніг, і ще по 1 зверху кожного з
     * них) — щоб коли моб проб'є стелю над центром, нокбек не міг зіштовхнути його вбік у
     * повітря: з усіх 4 боків на висоті голови вже стоїть блок.
     */
    private void tickCrossAndDig(ServerLevel level) {
        BlockPos center = EnemyBreak_N_BuildUtils.feetCell(this.mob);
        // v21: хрест добудовується по одному блоку, а темп задає placeBlock (towerPlaceDelayTicks) - окремий кулдаун не потрібен.
        if (buildCrossSupportStep(level, center)) return; // ще не все готово

        BlockPos overhead = center.above(2);
        if (EnemyBreak_N_BuildUtils.isBreakable(level, overhead)) {
            breakCeilingWithLavaCover(level, overhead); // копає щотіку, поки не зламає
            return;
        }

        long now = level.getGameTime();
        if (now < this.nextCrossJumpTick) return;
        this.nextCrossJumpTick = now + CROSS_JUMP_COOLDOWN_TICKS;

        if (this.mob.onGround()) {
            if (BuildDebug.on()) {
                BuildDebug.event(DebugLog.Cat.TOWER, this.mob, "CROSS-СТРИБОК", () -> "стеля над головою пробита або відсутня, крест готовий -> стрибок | "
                        + BuildDebug.mobBrief(this.mob));
            }
            com.example.examplemod.debug.HopAudit.noteJumpRequest(this.mob, "TowerClimbGoal.jump");
            this.mob.getJumpControl().jump();
        }
        // Досягли гравця - canContinueToUse() сам поверне false (isPathBlocked стане false).
    }

    /**
     * Хрест + "паркан" по краях (по 1 блоку в кожен бік НА РІВНІ ПІДЛОГИ під мобом, і ще по 1
     * зверху кожного з них, уже на рівні ніг моба) — щоб коли моб проб'є стелю над центром,
     * нокбек не міг зіштовхнути його вбік у повітря: з усіх 4 боків на висоті тіла вже стоїть
     * блок. Ставить РІВНО ОДИН відсутній блок за виклик і повертає true (ще не готово) — false,
     * коли хрест уже повністю зібраний.
     * <p>
     * ВИПРАВЛЕНО (живий тест, "блоки в повітрі"): руки раніше ставились на висоті НІГ моба, не
     * підлоги — тобто рівно поряд із власним "повітряним" простором моба, без жодної реальної
     * грані-сусіда, до якої можна приліпитись (мобове тіло не solid). "блок на якому стоїть" з
     * опису буквально означає підлогу ({@code center.below()}), не самого моба.
     */
    private boolean buildCrossSupportStep(ServerLevel level, BlockPos center) {
        this.crossPlacedThisCall = false; // v32: чи поставлено блок саме в цьому виклику (для виявлення "хрест не добудовується")
        BlockPos floor = center.below(); // блок, на якому моб СТОЇТЬ
        for (Direction dir : CARDINALS) {
            BlockPos armFloor = floor.relative(dir);
            if (!level.getBlockState(armFloor).isSolid()) {
                boolean placedFloor = EnemyBreak_N_BuildUtils.placeBlock(level, armFloor, this.mob, PlaceReason.TOWER_STRUCTURE);
                this.crossPlacedThisCall |= placedFloor;
                if (BuildDebug.on()) {
                    BuildDebug.change(DebugLog.Cat.TOWER, this.mob, "cross|" + dir + "|floor", placedFloor + "|" + armFloor.asLong(), 20, () ->
                            "ХРЕСТ-ПІДПОРА плече=" + dir + " ПІДЛОГА " + BuildDebug.cell(level, armFloor) + " (isSolid()=false) -> спроба поставити: " + placedFloor);
                }
                return true;
            }
            BlockPos armParapet = armFloor.above(); // тепер на висоті ніг моба - правильна висота "паркану"
            if (!level.getBlockState(armParapet).isSolid()) {
                boolean placedParapet = EnemyBreak_N_BuildUtils.placeBlock(level, armParapet, this.mob, PlaceReason.TOWER_STRUCTURE);
                this.crossPlacedThisCall |= placedParapet;
                if (BuildDebug.on()) {
                    BuildDebug.change(DebugLog.Cat.TOWER, this.mob, "cross|" + dir + "|parapet", placedParapet + "|" + armParapet.asLong(), 20, () ->
                            "ХРЕСТ-ПІДПОРА плече=" + dir + " ПАРКАН " + BuildDebug.cell(level, armParapet) + " (isSolid()=false) -> спроба поставити: " + placedParapet);
                }
                return true;
            }
        }
        return false;
    }

    /**
     * Ламає стелю, а якщо над нею сиділа лава — одразу перекриває (перевірено ДО лому, поки
     * ще відомо, що там було). Той самий фолбек з опису: "не зважаючи на те що має обходити,
     * все ж натикається" — коли обійти вже нема з чого (використовується і для 7×7, і як
     * останній fallback у звичайному підйомі, коли обхід не знайшов вільної сусідньої колонки).
     * <p>
     * v33: копає поступово - кличте щотіку, поки стеля на місці.
     */
    private void breakCeilingWithLavaCover(ServerLevel level, BlockPos overhead) {
        boolean lavaAbove = isLavaAbove(level, overhead);
        if (!EnemyBreak_N_BuildUtils.mineBlock(level, overhead, this.mob)) {
            return; // ще копаємо
        }
        if (BuildDebug.on()) {
            BuildDebug.event(DebugLog.Cat.TOWER, this.mob, "СТЕЛЮ-ЗЛАМАНО", () -> "overhead=" + BuildDebug.p(overhead) + " | над_ним="
                    + BuildDebug.cell(level, overhead.above()) + " лава_над_проломом=" + lavaAbove + " | stage=" + this.stage
                    + " | " + BuildDebug.mobBrief(this.mob));
        }
        if (lavaAbove) {
            EnemyBreak_N_BuildUtils.debugMsg(this.mob, "[DEBUG TowerClimbGoal] лава над проломом - перекриваю");
            boolean covered = EnemyBreak_N_BuildUtils.placeBlock(level, overhead.above(), this.mob, PlaceReason.HAZARD_COVER);
            if (BuildDebug.on()) {
                BuildDebug.event(DebugLog.Cat.TOWER, this.mob, "ЛАВУ-НАД-ПРОЛОМОМ-ПЕРЕКРИВАЮ", () -> "клітинка_перекриття=" + BuildDebug.p(overhead.above())
                        + " результат_постановки=" + covered + (covered ? "" : " (темп/гейт/опора/видимість - див. [PLACE] ВІДМОВА вище)"));
            }
        }
    }

    /**
     * "якщо товщина потолка 1 блок і далі повітря" — саме цей випадок (не товща стеля) означає,
     * що пролом одразу виставить моба у відкрите повітря, де нокбек може скинути його вбік.
     */
    private boolean ceilingIsThinWithAirBeyond(ServerLevel level, BlockPos overhead) {
        return !level.getBlockState(overhead.above()).isSolid();
    }

    private boolean isLavaAbove(ServerLevel level, BlockPos overhead) {
        return level.getFluidState(overhead.above()).is(FluidTags.LAVA);
    }

    /**
     * "нехай він перевіряє чи є над ним лава якщо так то нехай обходить її" — для звичайного
     * підйому (на відміну від CROSS_AND_DIG, де обходити нема з чого — це вже єдиний знайдений
     * 7x7) обхід МОЖЛИВИЙ: колонка не закомітчена намертво до конкретної точки простору, тож
     * шукаємо серед 4 сусідніх (та сама висота), у якої над відповідною стелею лави немає.
     */
    private BlockPos findLavaFreeAdjacentColumn(ServerLevel level, BlockPos center, int overheadY) {
        for (Direction dir : CARDINALS) {
            BlockPos candidate = center.relative(dir);
            BlockPos candidateOverhead = new BlockPos(candidate.getX(), overheadY, candidate.getZ());
            if (!level.getFluidState(candidateOverhead.above()).is(FluidTags.LAVA)) {
                return candidate;
            }
        }
        return null; // з усіх боків лава - нема куди обійти, викликач сам впаде на фолбек-перекриття
    }

    // ================= CLIMBING / SIDESTEP =================

    /**
     * true — вдалось знайти й почати обхід (стан уже CLIMBING -> SIDESTEP), викликач просто
     * виходить із тіку. false — обходити нема куди, викликач сам ламає й перекриває (фолбек).
     */
    private boolean tryAvoidLavaBySidestep(ServerLevel level, BlockPos overhead) {
        BlockPos altColumn = findLavaFreeAdjacentColumn(level, EnemyBreak_N_BuildUtils.feetCell(this.mob), overhead.getY());
        if (altColumn == null) {
            if (BuildDebug.on()) {
                BuildDebug.change(DebugLog.Cat.TOWER, this.mob, "lava-no-alt", String.valueOf(overhead.asLong()), 40, () ->
                        "ЛАВА-НАД-СТЕЛЕЮ overhead=" + BuildDebug.p(overhead) + ": обхід НЕМОЖЛИВИЙ (жодна з 4 сусідніх колонок не підходить) -> зламаю й перекрию лаву");
            }
            return false;
        }
        this.sidestepTarget = altColumn;
        enterStage(Stage.SIDESTEP, "лава над стелею " + BuildDebug.p(overhead) + " - обхід через колонку " + BuildDebug.p(altColumn));
        EnemyBreak_N_BuildUtils.debugMsg(this.mob, "[DEBUG TowerClimbGoal] лава над стелею - обхожу через " + altColumn);
        return true;
    }

    private void tickClimbing(ServerLevel level, Player player, TowerZoneData zone) {
        ensureFloorUnderneathWhileAirborne(level);

        if (tryEnter7x7IfReachable(zone)) return; // піднялись досить високо - скористаємось шорткатом

        if (zone.isColumnInsideFootprint(this.pillarColumn.getX(), this.pillarColumn.getZ())) {
            if (BuildDebug.on()) {
                BuildDebug.change(DebugLog.Cat.TOWER, this.mob, "col-in-footprint", String.valueOf(this.pillarColumn.asLong()), 20, () ->
                        "КОЛОНКА-У-КІЛЬЦІ-ЗАБОРОНИ pillarColumn=" + BuildDebug.p(this.pillarColumn)
                                + " потрапила в footprint зони (зона виросла або колонку закомічено надто близько) -> спроба SIDESTEP | " + zone.debugSummary());
            }
            beginSidestep(level, zone, this.pillarColumn);
            if (this.stage != Stage.CLIMBING) return; // дійсно перейшли в SIDESTEP
            // інакше (фолбек - нема куди виходити) - просто ігноруємо цей ріст і йдемо далі нижче
        }

        // ФІКС ("дах до неба по сходах"): дах тепер локальний для КОЛОНКИ, з якої моб реально
        // піляриться (pillarColumn), а не одне глобальне число на всю накопичену зону - див.
        // TowerZoneData#getLocalRoofY.
        int localRoof = zone.getLocalRoofY(this.pillarColumn.getX(), this.pillarColumn.getZ());
        this.roofY = localRoof;
        boolean roofKnown = localRoof != Integer.MIN_VALUE; // захист від того самого сентинел-багу
        boolean aboveRoof = roofKnown && EnemyBreak_N_BuildUtils.feetCell(this.mob).getY() >= localRoof;
        // "якщо моб на границі висоти то він просто йде прямо до ближайшої площі без того щоб
        // простроїтися више" - лишаємо запас в WALL_HEIGHT+1, бо на цьому ж кроці ще треба буде
        // місце під стіну поверх підлоги.
        boolean atWorldHeightLimit = EnemyBreak_N_BuildUtils.feetCell(this.mob).getY() >= level.getMaxBuildHeight() - (WALL_HEIGHT + 1);
        if (BuildDebug.on()) {
            final int dbgFeetY = EnemyBreak_N_BuildUtils.feetCell(this.mob).getY();
            final boolean dbgGrounded = this.mob.onGround();
            BuildDebug.change(DebugLog.Cat.TOWER, this.mob, "roof", dbgFeetY + "|" + localRoof + "|" + aboveRoof + "|" + atWorldHeightLimit + "|" + dbgGrounded, 40, () ->
                    "ВИСОТА-vs-ДАХ ноги.y=" + dbgFeetY + " | дах_зони_у_колонці_стовпа(" + this.pillarColumn.getX() + "," + this.pillarColumn.getZ() + ")="
                            + (roofKnown ? String.valueOf(localRoof) : "НЕВІДОМИЙ") + " -> вище_даху=" + aboveRoof + " | межа_висоти_світу(maxBuildHeight-"
                            + (WALL_HEIGHT + 1) + ")=" + (level.getMaxBuildHeight() - (WALL_HEIGHT + 1)) + " -> на_межі=" + atWorldHeightLimit
                            + " => " + (aboveRoof || atWorldHeightLimit
                            ? (dbgGrounded ? "ПЕРЕХІД у BRIDGE_TO_PLAYER" : "вище даху, але моб У ПОВІТРІ (стрибок піларингу) - чекаю приземлення на готову верхівку: міст лише з землі")
                            : "продовжую піларинг"));
        }
        // v32: у міст - ЛИШЕ з землі (лог1/2/3: усі 4 переходи були посеред стрибка піларингу: земля=false, блок під ногами ще не поставлений,
        // а міст одразу вмикав біг). У польоті добудовуємо шар як звичайно; приземлився на верхівку - наступного тіку перехід.
        if ((aboveRoof || atWorldHeightLimit) && this.mob.onGround()) {
            beginBridge(atWorldHeightLimit ? "межа висоти світу" : "моб вище даху зони і стоїть на готовій верхівці (ноги.y >= дах " + localRoof + ", земля=true)");
            EnemyBreak_N_BuildUtils.debugMsg(this.mob, "[DEBUG TowerClimbGoal] CLIMBING -> BRIDGE_TO_PLAYER "
                    + (atWorldHeightLimit ? "(межа висоти світу) " : "(вище даху зони) ")
                    + "Y=" + EnemyBreak_N_BuildUtils.feetCell(this.mob).getY() + " roofY(тут)=" + localRoof);
            return;
        }

        boolean near = stepToward(level, this.pillarColumn);

        // v21: ОДИН ШАР піларингу = НАЗЕМНА фаза (стеля -> проба стрибка -> стіна по одному блоку) -> стрибок -> ПОВІТРЯНА фаза
        // (добудова стіни вгору + блок під ногами). Раніше все це було одним "пакетом дій" раз на 10 викликів tick() (= 20
        // ігрових тіків, бо ваніль тікає ціль раз на 2 тіки), а кілька блоків стіни в одному тіку розбивались об затримку між
        // блоками - тож за шар добудовувався рівно один блок стіни.
        if (near && !this.mob.onGround()) {
            tickPillarAir(level);
            return;
        }
        // v33: спершу точно в клітинку колонки й по центру - інакше хітбокс заважає стіні, а вежа росте не там, де обрана
        if (!near || !settleInColumn(level)) {
            if (++this.columnTicks > COLUMN_REACH_TIMEOUT_TICKS) {
                relocateColumn(level, zone, player, "не вдається стати в колонку за " + COLUMN_REACH_TIMEOUT_TICKS + " тіків");
            }
            return;
        }
        this.columnTicks = 0;
        tickPillarGround(level, player, zone);
    }

    private boolean isUsableColumn(ServerLevel level, TowerZoneData zone, int x, int z, boolean needGround,
                                   Set<Long> ownColumns, int groundY, int mobY) {
        long key = PlatformScanner.key(x, z);
        if (this.badColumns.contains(key) || ownColumns.contains(key) || zone.isColumnInsideFootprint(x, z))
            return false;
        return !needGround || standingSpot(level, x, z, groundY, mobY) != null;
    }

    /**
     * v33: стати точно в клітинку {@link #pillarColumn} і по центру: пішки по клітинці, а на власній конструкції - тим самим
     * надійним мостом. Раніше "прибув" означало "ближче 2 блоків": вежа росла не в обраній колонці, а хітбокс зсунутого моба
     * заважав стіні.
     *
     * @return true - моб уже стоїть по центру колонки
     */
    private boolean settleInColumn(ServerLevel level) {
        BlockPos feet = EnemyBreak_N_BuildUtils.feetCell(this.mob);
        if (feet.getX() == this.pillarColumn.getX() && feet.getZ() == this.pillarColumn.getZ()) {
            // хітбокс не лізе в сусідню клітинку: дорослий (0.6) - до 0.2 від центра, дитинча (0.3) - до 0.35
            double tolerance = Math.max(0.1D, 0.5D - this.mob.getBbWidth() / 2.0D);
            if (Math.abs(this.mob.getX() - (feet.getX() + 0.5D)) <= tolerance
                    && Math.abs(this.mob.getZ() - (feet.getZ() + 0.5D)) <= tolerance) {
                this.relocating = false;
                holdStill();
                return true;
            }
            walkOnto(feet);
            return false;
        }
        if (isOnOwnStructure(level)) {
            controlledBridgeStep(level, this.pillarColumn, "СТАЮ-В-КОЛОНКУ");
            return false;
        }
        BlockPos step = EnemyBreak_N_BuildUtils.nextHorizontalStep(this.mob, this.pillarColumn);
        neutralizeHazardIfPlayerPlaced(level, step);
        neutralizeHazardIfPlayerPlaced(level, step.above());
        BlockPos under = step.below();
        if (!level.getBlockState(under).isSolid()
                && (!level.getFluidState(under).isEmpty() || !level.getBlockState(under.below()).isSolid())) {
            holdStill(); // яма чи рідина: спершу блок, потім крок (на один блок униз можна просто зійти)
            EnemyBreak_N_BuildUtils.placeBlock(level, under, this.mob, PlaceReason.BRIDGE_STEP);
            return false;
        }
        walkOnto(level.getBlockState(step).isSolid() ? step.above() : step); // сходинку вгору MoveControl перестрибне
        return false;
    }

    // ================= CLIMBING: ОДИН ШАР піларингу =================

    /**
     * v21: ПОВІТРЯ під час стрибка піларингу. Моб добудовує стіну на блок угору (третій блок), по одному з розривом
     * {@code towerPlaceDelayTicks}. v33: блок ПІД ногами ({@link #ensureFloorUnderneathWhileAirborne}) чекає, поки стіна не буде
     * 3 блоки ({@link #mayPlacePillarFloor}); не встигли - моб приземлиться назад і стрибне ще раз.
     * <p>
     * Не робиться, коли з верхівки вже готової стіни можна дострибнути до гравця ({@link #reachWallTops}).
     */
    private void tickPillarAir(ServerLevel level) {
        if (this.takeoffFeet == null || this.reachWallTops != null) {
            if (BuildDebug.on()) {
                BuildDebug.change(DebugLog.Cat.TOWER, this.mob, "air-skip", (this.takeoffFeet == null) + "|" + (this.reachWallTops != null), 20, () ->
                        "ПОВІТРЯ: стіну не добудовую: takeoffFeet=" + BuildDebug.p(this.takeoffFeet)
                                + (this.reachWallTops != null ? " (з верхівки стіни вже можна дострибнути: " + this.reachWallTops + ")"
                                : " (цей підйом не з піларингу: нокбек/падіння/стрибок не наш)"));
            }
            return;
        }
        long now = level.getGameTime();
        if (now - this.jumpIssuedTick > AIR_EXTEND_WINDOW_TICKS) {
            if (BuildDebug.on()) {
                BuildDebug.change(DebugLog.Cat.TOWER, this.mob, "air-window", "минуло", 20, () ->
                        "ПОВІТРЯ: вікно добудови стіни минуло: " + (now - this.jumpIssuedTick) + "т від команди стрибка > " + AIR_EXTEND_WINDOW_TICKS
                                + " (стрибок не наш або політ задовгий)");
            }
            return; // не наш стрибок (нокбек тощо)
        }
        if (!EnemyBreak_N_BuildUtils.canPlaceNow(this.mob, PlaceReason.TOWER_STRUCTURE, now)) return;
        List<BlockPos> airMissing = missingWallCells(level, this.takeoffFeet.above());
        for (BlockPos cell : airMissing) {
            if (EnemyBreak_N_BuildUtils.placeBlock(level, cell, this.mob, PlaceReason.TOWER_STRUCTURE)) {
                this.lastWallProgressTick = now;
                this.wallPlacedThisJump = true;
                if (BuildDebug.on()) {
                    BuildDebug.event(DebugLog.Cat.TOWER, this.mob, "ПОВІТРЯ-СТІНА-ПОСТАВЛЕНО", () -> "клітинка=" + BuildDebug.p(cell)
                            + " (стіна шару, на який приземлиться: ноги=" + BuildDebug.p(this.takeoffFeet.above()) + ") бракувало=" + airMissing
                            + " | з_команди_стрибка=" + (now - this.jumpIssuedTick) + "т | " + BuildDebug.mobBrief(this.mob));
                }
                return;
            }
        }
        if (BuildDebug.on() && !airMissing.isEmpty()) {
            BuildDebug.change(DebugLog.Cat.TOWER, this.mob, "air-miss", airMissing.toString(), 10, () ->
                    "ПОВІТРЯ: бракує клітинок стіни " + airMissing + " (ноги наступного шару=" + BuildDebug.p(this.takeoffFeet.above())
                            + "), жодну не вдалось поставити цього тіку - причини див. [PLACE] ВІДМОВА");
        }
    }

    /**
     * v21/v33: НАЗЕМНА фаза шару піларингу: стоїть по центру колонки -> стеля (копає) -> [проба "чи вже можна допригнути"] ->
     * стіна з боку гравця ПО ОДНОМУ блоку (темп - placeBlock) -> стрибок. Третій блок стіни й блок під ногами - у польоті
     * ({@link #tickPillarAir}, {@link #ensureFloorUnderneathWhileAirborne}). Коли з верхівки стіни вже долетить стрибок
     * ({@link #wallTopsInReach}), стіну не будуємо - піларимось і сходимо на неї.
     */
    private void tickPillarGround(ServerLevel level, Player player, TowerZoneData zone) {
        BlockPos feet = EnemyBreak_N_BuildUtils.feetCell(this.mob);
        long now = level.getGameTime();

        if (feet.getY() != this.layerY) {
            lockWallDirectionForNewLayer(player);
            beginLayer(feet, now);
        } else if (this.takeoffFeet != null && now - this.jumpIssuedTick >= LANDED_BACK_MIN_TICKS) {
            // приземлились назад: блок під ногами не поставився (стіна ще не 3 блоки) - добудовуємо й стрибаємо ще раз
            this.takeoffFeet = null;
            this.failedJumps = this.wallPlacedThisJump ? 0 : this.failedJumps + 1;
            if (this.failedJumps >= FAILED_JUMPS_LIMIT) {
                relocateColumn(level, zone, player, this.failedJumps + " стрибки поспіль без жодного просування");
                return;
            }
        }

        // 1) стеля над головою: лава -> обхід; тонка стеля -> хрест-підпора; інакше копаємо.
        BlockPos overhead = feet.above(2);
        if (EnemyBreak_N_BuildUtils.isBreakable(level, overhead)) {
            if (isLavaAbove(level, overhead) && tryAvoidLavaBySidestep(level, overhead)) {
                return; // пішли в обхід - до лому цього конкретного блоку тут не дійшло
            }
            // v32 (лог2: 17.7 с стояв під власним "висячим" EDGE_CATCH над новою колонкою): стелю, яку поставив САМ моб, хрест-підпорою не
            // захищаємо - вона й так стоїть у повітрі над його власним стовпом. Для чужої стелі хрест лишається, але якщо він не
            // добудовується ({@link #CROSS_STUCK_LIMIT_TICKS} тіків жодного блока: власний хітбокс заважає плечу, а підскок, який його
            // звільняє, впирається в саму стелю - глухий кут) - ескалація: копаємо стелю без нього, а не чекаємо паузу "здаюсь" по 40 тіків.
            final boolean ownCeiling = TemporaryBlockData.get(level).isTracked(overhead);
            if (!ownCeiling && ceilingIsThinWithAirBeyond(level, overhead)) {
                if (buildCrossSupportStep(level, feet)) {
                    this.crossStuckTicks = this.crossPlacedThisCall ? 0 : this.crossStuckTicks + 1;
                    if (this.crossStuckTicks <= CROSS_STUCK_LIMIT_TICKS) {
                        return; // хрест ще добудовується - по одному блоку (темп - placeBlock)
                    }
                    if (BuildDebug.on()) {
                        BuildDebug.change(DebugLog.Cat.TOWER, this.mob, "cross-escalate", String.valueOf(overhead.asLong()), 40, () ->
                                "ХРЕСТ-ЗАСТРЯГ: " + this.crossStuckTicks + " тіків без жодного поставленого блока (> " + CROSS_STUCK_LIMIT_TICKS
                                        + ") - хітбокс/стеля не дають добудувати плече -> КОПАЮ СТЕЛЮ БЕЗ ХРЕСТА overhead=" + BuildDebug.cell(level, overhead));
                    }
                } else {
                    this.crossStuckTicks = 0;
                }
            }
            if (ownCeiling && BuildDebug.on()) {
                BuildDebug.change(DebugLog.Cat.TOWER, this.mob, "own-ceiling", String.valueOf(overhead.asLong()), 40, () ->
                        "СТЕЛЯ-ВЛАСНА overhead=" + BuildDebug.cell(level, overhead) + " поставлена самим мобом (TemporaryBlockData) - хрест не потрібен");
            }
            this.lastWallProgressTick = now; // копання - це не "стіна не виходить"
            breakCeilingWithLavaCover(level, overhead); // копає щотіку, поки не зламає
            return;
        }
        this.crossStuckTicks = 0;

        // 2) чи вже можна допригнути до гравця
        if (!tickJumpCheck(level, feet)) {
            if (BuildDebug.on()) {
                BuildDebug.change(DebugLog.Cat.TOWER, this.mob, "jumpcheck-wait", String.valueOf(this.jumpCheck), 20, () ->
                        "ПРОБА-СТРИБКА: стіну не будую, чекаю результат проби: jumpCheck=" + this.jumpCheck + " очікування=" + this.jumpCheckWaitTicks + "/"
                                + JUMP_CHECK_MAX_WAIT_TICKS + " seq_до_проби=" + this.jumpCheckSeq + " seq_зараз=" + EnemyBreak_N_BuildUtils.getComputeSeq(this.mob));
            }
            return;
        }

        // 3) v33: стіну припиняли заради стрибка з неї, але проби нічого не дали (піднялись уже на 2) - повертаємось до стіни
        if (this.reachWallTops != null && (feet.getY() >= this.reachStartY + 2
                || this.reachWallTops.stream().noneMatch(top -> canJumpFromWallTop(level, top)))) {
            leaveReachMode(feet);
        }

        // 4) стіна: ПО ОДНОМУ блоку (спершу підлога-розширення, потім ноги, потім голова - для кожного стовпчика).
        if (this.reachWallTops == null) {
            List<BlockPos> missing = missingWallCells(level, feet);
            if (!missing.isEmpty()) {
                boolean paceOk = EnemyBreak_N_BuildUtils.canPlaceNow(this.mob, PlaceReason.TOWER_STRUCTURE, now);
                if (paceOk) {
                    for (BlockPos cell : missing) {
                        if (EnemyBreak_N_BuildUtils.placeBlock(level, cell, this.mob, PlaceReason.TOWER_STRUCTURE)) {
                            this.lastWallProgressTick = now;
                            if (BuildDebug.on()) {
                                BuildDebug.event(DebugLog.Cat.TOWER, this.mob, "СТІНА-ПОСТАВЛЕНО", () -> "клітинка=" + BuildDebug.p(cell) + " бракувало=" + missing
                                        + " | ноги=" + BuildDebug.p(feet) + " стіна A=" + this.wallDirA + " B=" + this.wallDirB + " | " + BuildDebug.mobBrief(this.mob));
                            }
                            return;
                        }
                    }
                }
                if (now - this.lastWallProgressTick <= wallGiveUpTicks()) {
                    if (BuildDebug.on()) {
                        BuildDebug.change(DebugLog.Cat.TOWER, this.mob, "wall-wait", missing + "|" + paceOk, 20, () ->
                                "СТІНА-ЧЕКАЮ бракує=" + missing + " | темп_дозволяє_постановку=" + paceOk
                                        + (paceOk ? " (спроба була, але жодну клітинку не поставлено - див. [PLACE] ВІДМОВА: хітбокс/видимість/опора)" : " (чекаю розрив між блоками)")
                                        + " | без_прогресу=" + (now - this.lastWallProgressTick) + "т з " + wallGiveUpTicks() + " | ноги=" + BuildDebug.p(feet));
                    }
                    return; // чекаємо темпу / умов постановки - без стіни не стрибаємо
                }
                relocateColumn(level, zone, player, "стіна шару Y=" + feet.getY() + " не добудовується, бракує " + missing);
                return;
            }
        }

        // 5) стрибок піларингу
        if (now - this.jumpIssuedTick < JUMP_REISSUE_TICKS) {
            if (BuildDebug.on()) {
                BuildDebug.change(DebugLog.Cat.TOWER, this.mob, "jump-reissue", "чекаю", 20, () ->
                        "СТРИБОК-ПАУЗА: минуло лише " + (now - this.jumpIssuedTick) + "т від попередньої команди стрибка (мін " + JUMP_REISSUE_TICKS + ")");
            }
            return;
        }
        // v33: з верхівки вже готової стіни долетить стрибок -> далі її не будуємо: піларимось і сходимо на неї
        if (this.reachWallTops == null && Config.TOWER_JUMP_FIRST.get() && mayTryWallJump(feet)) {
            List<BlockPos> tops = wallTopsInReach(level, feet);
            if (!tops.isEmpty()) {
                this.reachWallTops = tops;
                this.reachStartY = feet.getY();
                EnemyBreak_N_BuildUtils.buildLog(this.mob, "TowerClimbGoal: зі стіни вже долетить стрибок - стіну припиняю, піларюсь (Y="
                        + feet.getY() + ")");
            }
        }
        this.takeoffFeet = feet;
        this.wallPlacedThisJump = false;
        this.jumpIssuedTick = now;
        if (BuildDebug.on()) {
            BuildDebug.event(DebugLog.Cat.TOWER, this.mob, "СТРИБОК-ПІЛАРИНГУ", () -> "ноги(takeoffFeet)=" + BuildDebug.p(feet)
                    + " | стрибок_зі_стіни=" + (this.reachWallTops == null ? "ні" : this.reachWallTops) + " | " + BuildDebug.mobBrief(this.mob));
        }
        com.example.examplemod.debug.HopAudit.noteJumpRequest(this.mob, "TowerClimbGoal.towerJump");
        this.mob.getJumpControl().jump();
    }

    /**
     * v21: початок нового шару піларингу (моб на землі на новій висоті).
     */
    private void beginLayer(BlockPos feet, long now) {
        this.lastWallProgressTick = now;
        this.jumpCheckWaitTicks = 0;
        this.takeoffFeet = null;
        this.failedJumps = 0;
        this.layerStandY = this.mob.getY();
        // v33: стіну припинили заради стрибка з неї - проба на кожному шарі обов'язкова
        boolean check = this.reachWallTops != null || (Config.TOWER_JUMP_FIRST.get() && jumpPlausibleFrom(feet.getY()));
        this.jumpCheck = check ? JumpCheck.PENDING : JumpCheck.DONE;
        EnemyBreak_N_BuildUtils.buildLog(this.mob, "TowerClimbGoal: новий шар Y=" + feet.getY() + " | проба стрибка: " + this.jumpCheck);
        if (BuildDebug.on()) {
            BuildDebug.event(DebugLog.Cat.TOWER, this.mob, "НОВИЙ-ШАР", () -> {
                Player tracked = PursuitEnemyBehavior.getTrackedPlayer(this.mob);
                String dxz = tracked == null ? "гравця нема" : "dx(гравець-моб)=" + BuildDebug.f2(tracked.getX() - this.mob.getX())
                        + " dz=" + BuildDebug.f2(tracked.getZ() - this.mob.getZ());
                return "ноги=" + BuildDebug.p(feet) + " layerY=" + this.layerY + " | замороження напрямку стіни: " + dxz + " -> A=" + this.wallDirA + " B=" + this.wallDirB
                        + (this.wallDirB != null ? " (діагональ: 2 бічні стовпчики стіни, без кутового)" : " (пряма: 1 стовпчик стіни)")
                        + " | TOWER_JUMP_FIRST=" + Config.TOWER_JUMP_FIRST.get() + " -> проба_стрибка=" + this.jumpCheck
                        + " (PENDING: перед стіною спитаю свіжий шлях, чи вже можна допригнути; DONE: пробу пропускаю)"
                        + " | колонка=" + BuildDebug.p(this.pillarColumn) + " | " + BuildDebug.mobBrief(this.mob);
            });
        }
    }

    private int wallGiveUpTicks() {
        return WALL_GIVE_UP_BASE_TICKS + Config.TOWER_PLACE_DELAY_TICKS.get();
    }

    /**
     * v21: чи може стрибок до гравця бути можливим із висоти ніг {@code feetY} (лише ПОПЕРЕДНЯ перевірка, чи варто пробувати;
     * вердикт дає свіжий A*). Ціль - та сама клітинка, до якої рахується шлях ({@link EnemyBreak_N_BuildUtils#pathTargetCell}).
     */
    private boolean jumpPlausibleFrom(int feetY) {
        Vec3 chasePos = PursuitEnemyBehavior.getChasePosition(this.mob);
        if (chasePos == null) return false;
        if (jumpPlausibleTo(EnemyBreak_N_BuildUtils.pathTargetCell(this.mob, chasePos), feetY)) return true;
        // v35: площа - теж ціль: з неї до гравця вже пішки
        if (this.zoneData == null) return false;
        for (BlockPos tile : this.zoneData.walkTilesWithin(this.mob.blockPosition(), JUMP_TARGET_RADIUS)) {
            if (jumpPlausibleTo(tile, feetY)) return true;
        }
        return false;
    }

    /**
     * v33: у цій колонці стіна не виходить (або в неї не стати) - беремо іншу за тим самим пріоритетом. Іншої нема - пробуємо тут.
     */
    private void relocateColumn(ServerLevel level, TowerZoneData zone, Player player, String why) {
        this.badColumns.add(PlatformScanner.key(this.pillarColumn.getX(), this.pillarColumn.getZ()));
        BlockPos next = choosePillarColumn(level, zone, playerStanding(level, player));
        if (next == null) {
            this.badColumns.clear();
            next = this.pillarColumn;
        }
        final BlockPos chosen = next;
        EnemyBreak_N_BuildUtils.buildLog(this.mob, "TowerClimbGoal: " + why + " -> інша колонка " + chosen.toShortString());
        if (BuildDebug.on()) {
            BuildDebug.event(DebugLog.Cat.TOWER, this.mob, "ІНША-КОЛОНКА", () -> why + " | стара=" + BuildDebug.p(this.pillarColumn)
                    + " нова=" + BuildDebug.p(chosen) + " | " + BuildDebug.mobBrief(this.mob));
        }
        this.jumpCheck = JumpCheck.DONE;
        this.lastWallProgressTick = level.getGameTime();
        this.relocating = true;
        commitPillar(chosen);
    }

    /**
     * v31: чи ВЗАГАЛІ долітає стрибок із верхівки вежі до {@code target} по ГОРИЗОНТАЛІ. Раніше {@link #jumpPlausibleFrom} дивився лише
     * на висоту, тож проба "чи вже можна допригнути" запускалась на КОЖНОМУ шарі, навіть коли гравець за 7-8.6 бл (у логу - усі 15 шарів
     * із пробою, 12 відповідей "допригнути ще не можна"), і щоразу без потреби ламались власні блоки стіни.
     * <p>
     * Оцінка ОПТИМІСТИЧНА (щоб не відсікти реальний стрибок): розбіг із запасом ({@link #JUMP_REACH_RUNUP_BLOCKS}) і два варіанти відриву:
     * з верхівки стовпа (ноги на {@code feetY}) або зі сходинки стіни - власного блока на рівні ніг, на який моб зійде: вона на
     * клітинку ближче до гравця вздовж однієї з осей і на 1 блок вище, тож стрибок від неї на 1 блок нижчий (так само A* будує
     * маршрут: крок на сходинку, а далі стрибок). Правило дальності те саме, що в графі шляхів ({@link GapJumpUtils#jumpFlightFits});
     * остаточний вердикт усе одно дає свіжий A* зі справжнім розбігом.
     */
    private boolean jumpReachPlausible(BlockPos target, int feetY) {
        BlockPos here = this.mob.blockPosition();
        int ax = Math.abs(target.getX() - here.getX());
        int az = Math.abs(target.getZ() - here.getZ());
        double dy = target.getY() - feetY;
        if (GapJumpUtils.jumpFlightFits(this.mob, ax, az, dy, JUMP_REACH_RUNUP_BLOCKS)) return true;
        if (ax > 0 && GapJumpUtils.jumpFlightFits(this.mob, ax - 1, az, dy - 1.0, JUMP_REACH_RUNUP_BLOCKS)) return true;
        return az > 0 && GapJumpUtils.jumpFlightFits(this.mob, ax, az - 1, dy - 1.0, JUMP_REACH_RUNUP_BLOCKS);
    }

    /**
     * v33: верхівки ГОТОВОЇ стіни шару з ногами в {@code feet} (клітинки ніг моба, що стоїть на стіні), з яких уже долетить
     * стрибок до гравця. Якщо такі є - далі стіну не будуємо. Оцінка попередня: вердикт дає свіжий A* на наступних шарах.
     */
    private List<BlockPos> wallTopsInReach(ServerLevel level, BlockPos feet) {
        List<BlockPos> tops = new ArrayList<>(2);
        for (BlockPos base : wallBases(feet)) {
            BlockPos top = base.above(WALL_HEIGHT);
            if (level.getBlockState(base).isSolid() && level.getBlockState(base.above()).isSolid() && canJumpFromWallTop(level, top)) {
                tops.add(top);
            }
        }
        return tops;
    }

    // у клітинці top (ноги на стіні) є де стати, і стрибок звідти з розбігом від стовпа долітає до гравця
    private boolean canJumpFromWallTop(ServerLevel level, BlockPos top) {
        if (level.getBlockState(top).isSolid() || level.getBlockState(top.above()).isSolid()) return false;
        BlockPos target = chaseCell();
        if (target != null && fitsFromTop(level, top, target)) return true;
        // v35: досить долетіти до площі - далі по ній пішки
        if (this.zoneData == null) return false;
        for (BlockPos tile : this.zoneData.walkTilesWithin(top, JUMP_TARGET_RADIUS)) {
            if (fitsFromTop(level, top, tile)) return true;
        }
        return false;
    }

    private boolean jumpPlausibleTo(BlockPos target, int feetY) {
        if (!TerraformRules.jumpMayBePossible(target.getY(), feetY)) return false;
        return !Config.TOWER_JUMP_REACH_CHECK.get() || jumpReachPlausible(target, feetY);
    }

    // опора для розбігу позаду верхівки: стовп моба (буде на цій висоті, коли моб підніметься) або те, що вже стоїть
    private boolean isRunUpCell(ServerLevel level, BlockPos cell) {
        if (this.pillarColumn != null && cell.getX() == this.pillarColumn.getX() && cell.getZ() == this.pillarColumn.getZ()) {
            return true;
        }
        return level.getBlockState(cell.below()).isSolid() && !level.getBlockState(cell).isSolid()
                && !level.getBlockState(cell.above()).isSolid();
    }

    // v34: розбіг - як його бачить граф шляхів (по прямій від стовпа 1 клітинка, навскоси 0)
    private boolean fitsFromTop(ServerLevel level, BlockPos top, BlockPos target) {
        int dx = target.getX() - top.getX();
        int dz = target.getZ() - top.getZ();
        return (dx != 0 || dz != 0) && GapJumpUtils.jumpFitsLikeGraph(this.mob, top, dx, dz, target.getY() - top.getY(),
                cell -> isRunUpCell(level, cell));
    }

    // та сама клітинка гравця, до якої рахується шлях
    private BlockPos chaseCell() {
        Vec3 chasePos = PursuitEnemyBehavior.getChasePosition(this.mob);
        return chasePos == null ? null : EnemyBreak_N_BuildUtils.pathTargetCell(this.mob, chasePos);
    }

    private boolean mayTryWallJump(BlockPos feet) {
        return this.reachFailedTarget == null || !this.reachFailedTarget.equals(chaseCell())
                || feet.getY() >= this.reachFailedY + REACH_RETRY_RISE;
    }

    // проби зі стіни нічого не дали - будуємо стіну далі й поки не пробуємо знову
    private void leaveReachMode(BlockPos feet) {
        this.reachFailedTarget = chaseCell();
        this.reachFailedY = feet.getY();
        this.reachWallTops = null;
        EnemyBreak_N_BuildUtils.buildLog(this.mob, "TowerClimbGoal: зі стіни допригнути не вийшло - будую стіну далі (Y=" + feet.getY() + ")");
    }

    /**
     * v33: чи в кожному стовпчику стіни шару з ногами в {@code feet} вже 3 блоки: ноги, голова і ще один над головою.
     */
    private boolean wallComplete(ServerLevel level, BlockPos feet) {
        for (BlockPos base : wallBases(feet)) {
            for (int k = 0; k <= WALL_HEIGHT; k++) {
                if (atOrAboveRoof(base.above(k))) break; // v35: на рівні даху стіну не ставимо
                if (!level.getBlockState(base.above(k)).isSolid()) return false;
            }
        }
        return true;
    }

    // де гравець стоятиме: на землі - тут; у повітрі - прогноз приземлення, а нема його - останнє місце на землі
    private BlockPos playerStanding(ServerLevel level, Player player) {
        if (!player.onGround()) {
            BlockPos landing = LandingPredictor.predictStanding(level, player);
            if (landing == null) landing = PlayerVelocityTracker.getLastGroundFeet(player);
            if (landing != null) return landing;
        }
        return player.getOnPos().above();
    }

    /**
     * v20: просить свіжий шлях до гравця (див. {@link EnemyBreak_N_BuildUtils#requestFreshPath}). Якщо з поточної висоти вже
     * є маршрут зі стрибком, {@link EnemyBreak_N_BuildUtils#isPathBlocked} стане false, {@link #canContinueToUse} зупинить
     * вежу, а Pursuit + GapJumpAssistGoal стрибнуть. Без цього тротлінг недосяжної цілі (до 40 тіків) змушував моба
     * добудовувати ще кілька зайвих шарів, хоча допригнути вже було можна.
     */
    private boolean probeJumpRoute(String where, boolean force) {
        if (!Config.TOWER_JUMP_FIRST.get()) {
            return false;
        }
        // v32: force=true (старт мосту, щойно поставлений блок) - без 8-тікового інтервалу: інакше з нового блока проба запізнювалась на 5-8 тіків
        if (!force && this.mob.tickCount - this.lastJumpProbeTick < JUMP_PROBE_MIN_INTERVAL_TICKS) {
            return false;
        }
        if (!EnemyBreak_N_BuildUtils.requestFreshPath(this.mob)) {
            return false; // загальний бюджет запитів цього тіку вичерпано (багато башт одразу) - спробуємо наступного разу
        }
        this.lastJumpProbeTick = this.mob.tickCount;
        if (BuildDebug.on()) {
            BuildDebug.event(DebugLog.Cat.TOWER, this.mob, "ПРОБА-МАРШРУТУ[" + where + "]", () -> "запросив свіжий A*" + (force ? " (негайно: нова опора)" : "") + ": чи вже можна допригнути | ноги="
                    + BuildDebug.p(EnemyBreak_N_BuildUtils.feetCell(this.mob)) + " | " + EnemyBreak_N_BuildUtils.debugTrackers(this.mob));
        }
        EnemyBreak_N_BuildUtils.logJumpProbe(this.mob, "TowerClimbGoal[" + where + "]: свіжий шлях - чи вже можна допригнути до гравця (Y="
                + EnemyBreak_N_BuildUtils.feetCell(this.mob).getY() + ")");
        return true;
    }

    private void beginSidestep(ServerLevel level, TowerZoneData zone, BlockPos from) {
        BlockPos exit = findNearestPointOutsideFootprint(level, zone, from);
        if (exit == null) {
            EnemyBreak_N_BuildUtils.debugMsg(this.mob, "[DEBUG TowerClimbGoal] зона поглинула колонку, "
                    + "вийти нема куди - ігнорую й продовжую підйом як є (фолбек)");
            if (BuildDebug.on()) {
                BuildDebug.change(DebugLog.Cat.TOWER, this.mob, "sidestep-none", String.valueOf(this.pillarColumn.asLong()), 40, () ->
                        "SIDESTEP-НЕМОЖЛИВИЙ: колонка " + BuildDebug.p(this.pillarColumn) + " у кільці заборони, а точки за кільцем не знайдено в радіусі пошуку"
                                + " -> лишаюсь у CLIMBING (фолбек) | " + zone.debugSummary());
            }
            return; // лишаємось у CLIMBING без реакції на цей конкретний ріст
        }
        this.sidestepTarget = exit;
        if (BuildDebug.on()) {
            BuildDebug.zoneMap(this.mob, "SIDESTEP: колонка стовпа потрапила в зону", zone, EnemyBreak_N_BuildUtils.feetCell(this.mob), null,
                    this.pillarColumn, exit, zone.getFull7x7Center(), null, null);
        }
        enterStage(Stage.SIDESTEP, "колонка " + this.pillarColumn + " потрапила в кільце заборони зони -> виходжу до " + exit);
        EnemyBreak_N_BuildUtils.debugMsg(this.mob, "[DEBUG TowerClimbGoal] CLIMBING -> SIDESTEP до " + exit);
    }

    private void tickSidestep(ServerLevel level, TowerZoneData zone) {
        ensureFloorUnderneathWhileAirborne(level);

        BlockPos mobPos = EnemyBreak_N_BuildUtils.feetCell(this.mob);
        // ВИПРАВЛЕНО (живий тест): раніше завершували сайдстеп щойно мобу опинявся в межах
        // generic-порогу відстані від sidestepTarget - а сусідня клітинка ЗАВЖДИ в цих межах від
        // старту, тож перевірка проходила МИТТЄВО, без жодного реального кроку. Моб комітився
        // туди ж, звідки щойно "вийшов", наступний тік знову бачив себе в зоні - нескінченний
        // цикл (звідси й "ставить блок собі і стрибає на наступний": насправді ніколи не рухався
        // вгору, тільки туди-сюди по одній і тій самій клітинці). Тепер перевіряємо РЕАЛЬНИЙ
        // геометричний факт - чи колонка, де моб ЗАРАЗ стоїть, дійсно поза footprint-ом.
        if (!zone.isColumnInsideFootprint(mobPos.getX(), mobPos.getZ())) {
            commitPillar(mobPos);
            EnemyBreak_N_BuildUtils.debugMsg(this.mob, "[DEBUG TowerClimbGoal] SIDESTEP -> CLIMBING, вийшли з "
                    + "проекції, нова колонка " + this.pillarColumn);
            enterStage(Stage.CLIMBING, "вийшов за кільце заборони: нова колонка " + this.pillarColumn);
            return;
        }
        if (isOnOwnStructure(level)) {
            // v32: на вежі - той самий надійний міст (блок наперед, ходьба лише по готовому), а не навігація, що відставала від будівництва.
            controlledBridgeStep(level, this.sidestepTarget, "SIDESTEP");
        } else {
            stepToward(level, this.sidestepTarget); // рух далі - результат тут не вирішальний, див. вище
        }
    }

    /**
     * Фіксує напрямок(и) стіни РІВНО РАЗ на новий шар (Y змінився відносно {@link #layerY}) —
     * навмисно НЕ перечитує позицію гравця щотіку всередині того самого шару, щоб зигзаг-стовп
     * гравця не смикав моба між кутовим і кардинальним варіантом посеред одного й того ж рівня.
     */
    private void lockWallDirectionForNewLayer(Player player) {
        this.layerY = EnemyBreak_N_BuildUtils.feetCell(this.mob).getY();

        double dx = player.getX() - this.mob.getX();
        double dz = player.getZ() - this.mob.getZ();
        double absDx = Math.abs(dx);
        double absDz = Math.abs(dz);
        Direction ew = dx >= 0 ? Direction.EAST : Direction.WEST;
        Direction ns = dz >= 0 ? Direction.SOUTH : Direction.NORTH;

        if (absDx < 1.0e-6 && absDz < 1.0e-6) {
            this.wallDirA = ew; // гравець майже точно над мобом - довільний вибір, аби не ділити на 0
            this.wallDirB = null;
            return;
        }

        double bigger = Math.max(absDx, absDz);
        double smaller = Math.min(absDx, absDz);
        if (smaller >= bigger * DIAGONAL_RATIO_THRESHOLD) {
            this.wallDirA = ns;
            this.wallDirB = ew; // діагональ - два бічні стовпчики, без кутового
        } else if (absDx >= absDz) {
            this.wallDirA = ew;
            this.wallDirB = null;
        } else {
            this.wallDirA = ns;
            this.wallDirB = null;
        }
    }

    /**
     * Опорні клітинки стовпчиків стіни для шару з ногами в {@code feet}: 1 клітинка з боку гравця (кардинальний випадок) або 2
     * (обидва кардинальні) для діагоналі. Кутового стовпчика нема (v33: прибраний і з конфігу) - між двома бічними лишається
     * діагональна щілина, тому колонку й обираємо по можливості навпроти гравця ({@link #choosePillarColumn}).
     */
    private List<BlockPos> wallBases(BlockPos feet) {
        List<BlockPos> bases = new ArrayList<>(2);
        if (this.wallDirA == null) return bases;
        bases.add(feet.relative(this.wallDirA));
        if (this.wallDirB != null) {
            bases.add(feet.relative(this.wallDirB));
        }
        return bases;
    }

    /**
     * v21: клітинки стіни шару з ногами в {@code feet}, яких ще БРАКУЄ й які можна поставити вже зараз, у порядку будівництва:
     * по кожному стовпчику знизу вгору - підлога-розширення, ноги, голова. Викликач ставить з них по ОДНОМУ (темп - placeBlock).
     * <p>
     * ВИПРАВЛЕНО (живий тест, "блоки в повітрі"; перенесено зі старого placeWallColumn): стіна стирчить убік від вузького
     * 1-блочного стовпа - сама по собі, без розширення підлоги під собою, вона НЕ дотикається гранню жодного вже існуючого
     * блока (сусід "до моба" - власний повітряний простір моба, не solid). Так само, як довелось би гравцю: спершу
     * продовжуємо підлогу вбік ({@code base.below()}), і лише ПОТІМ будуємо стіну на ній.
     * <p>
     * Пропускаються клітинки: де вже є solid-блок; зайняті чимось не-замінюваним (факел тощо); без суміжної опори (вони
     * з'являться в наступних викликах, щойно нижня клітинка стовпчика буде поставлена).
     */
    private List<BlockPos> missingWallCells(ServerLevel level, BlockPos feet) {
        List<BlockPos> out = new ArrayList<>(4);
        for (BlockPos base : wallBases(feet)) {
            for (int k = 0; k <= WALL_HEIGHT; k++) { // k=0 - підлога-розширення, 1..WALL_HEIGHT - ноги ... голова
                BlockPos cell = k == 0 ? base.below() : base.above(k - 1);
                if (atOrAboveRoof(cell))
                    continue; // v35: на даху стіна врівень з ногами - по ній починається міст, а не ламається
                BlockState state = level.getBlockState(cell);
                if (state.isSolid()) continue;
                if (!state.canBeReplaced()) continue;
                if (!EnemyBreak_N_BuildUtils.hasAdjacentSolid(level, cell)) continue;
                out.add(cell);
            }
        }
        return out;
    }

    private boolean atOrAboveRoof(BlockPos cell) {
        return this.roofY != Integer.MIN_VALUE && cell.getY() >= this.roofY;
    }

    // ================= BRIDGE_TO_PLAYER =================

    /**
     * v35: куди мостити/падати: найближча до МОБА клітинка пішохідної площі гравця - спершу "безпечна" (не з краю), далі будь-яка;
     * сам гравець - лише коли площі нема. З площі до нього веде Pursuit.
     */
    private BlockPos chooseLandingTarget(Player player, TowerZoneData zone) {
        BlockPos mobFeet = EnemyBreak_N_BuildUtils.feetCell(this.mob);
        BlockPos safe = zone.findSafeLandingTile(mobFeet);
        if (safe != null) return safe;
        BlockPos any = zone.findAnyLandingTile(mobFeet);
        return any != null ? any : player.getOnPos().above();
    }

    /**
     * v21/v33: ПЕРЕВІРКА "чи вже можна допригнути до гравця" на поточному шарі ({@link Config#TOWER_JUMP_FIRST}). Просимо свіжий
     * шлях ({@link EnemyBreak_N_BuildUtils#requestFreshPath}) і чекаємо вердикт не довше за {@link #JUMP_CHECK_MAX_WAIT_TICKS}.
     * Стіну не чіпаємо: коли з неї вже долетить, її припинено будувати раніше ({@link #wallTopsInReach}), тож вона на рівні ніг -
     * для A* це сходинка, на яку моб зійде й стрибне. Маршрут є ({@code isPathBlocked == false}) - {@link #canContinueToUse}
     * зупинить вежу, а Pursuit + GapJumpAssistGoal стрибнуть.
     *
     * @return true - можна будувати й стрибати далі; false - чекаємо вердикт (або маршрут уже знайдено)
     */
    private boolean tickJumpCheck(ServerLevel level, BlockPos feet) {
        if (this.jumpCheck == JumpCheck.DONE) return true;

        Vec3 chasePos = PursuitEnemyBehavior.getChasePosition(this.mob);
        if (chasePos == null) {
            this.jumpCheck = JumpCheck.DONE;
            return true;
        }

        if (this.jumpCheck == JumpCheck.PENDING) {
            int seqBefore = EnemyBreak_N_BuildUtils.getComputeSeq(this.mob);
            if (EnemyBreak_N_BuildUtils.requestFreshPath(this.mob)) {
                this.jumpCheckSeq = seqBefore;
                this.jumpCheckWaitTicks = 0;
                this.jumpCheck = JumpCheck.WAITING;
                this.lastJumpProbeTick = this.mob.tickCount;
                if (BuildDebug.on()) {
                    BuildDebug.event(DebugLog.Cat.TOWER, this.mob, "ПРОБА-СТРИБКА: PENDING → WAITING", () -> "свіжий A* дозволено; seq_до_проби=" + this.jumpCheckSeq
                            + " | ноги=" + BuildDebug.p(feet) + " | чекаю нового справжнього обчислення шляху і дивлюсь, чи isPathBlocked стане false");
                }
                EnemyBreak_N_BuildUtils.logJumpProbe(this.mob, "TowerClimbGoal[climb]: проба стрибка (Y=" + feet.getY() + ")");
            } else if (++this.jumpCheckWaitTicks > JUMP_CHECK_MAX_WAIT_TICKS) {
                this.jumpCheck = JumpCheck.DONE; // бюджет проб вичерпано надовго - не стоїмо, будуємо як звичайно
                if (BuildDebug.on()) {
                    BuildDebug.event(DebugLog.Cat.TOWER, this.mob, "ПРОБА-СТРИБКА: DONE (бюджет вичерпано)", () -> "чекав " + this.jumpCheckWaitTicks + " тіків > "
                            + JUMP_CHECK_MAX_WAIT_TICKS + ": requestFreshPath не дозволили (багато веж одночасно) -> будую стіну як звичайно");
                }
                return true;
            }
            return false;
        }

        // WAITING: чекаємо СПРАВЖНЄ обчислення шляху (computeSeq росте лише на новому createPath)
        if (EnemyBreak_N_BuildUtils.getComputeSeq(this.mob) == this.jumpCheckSeq) {
            if (++this.jumpCheckWaitTicks > JUMP_CHECK_MAX_WAIT_TICKS) {
                this.jumpCheck = JumpCheck.DONE;
                if (BuildDebug.on()) {
                    BuildDebug.event(DebugLog.Cat.TOWER, this.mob, "ПРОБА-СТРИБКА: DONE (шлях так і не перерахувався)", () -> "чекав " + this.jumpCheckWaitTicks
                            + " тіків > " + JUMP_CHECK_MAX_WAIT_TICKS + ": seq=" + EnemyBreak_N_BuildUtils.getComputeSeq(this.mob) + " не змінився з " + this.jumpCheckSeq);
                }
                return true;
            }
            return false;
        }
        if (routeReachesPlatform(chasePos, EnemyBreak_N_BuildUtils.isPathBlocked(this.mob, chasePos))) { // v35: на площу
            if (BuildDebug.on()) {
                BuildDebug.change(DebugLog.Cat.TOWER, this.mob, "jumpcheck-route", "є", 20, () ->
                        "ПРОБА-СТРИБКА: свіжий шлях ЗНАЙШОВ маршрут (isPathBlocked=false) - допригнути МОЖНА: більше не будую, вежа зупиниться в canContinueToUse | ноги="
                                + BuildDebug.p(feet) + " | " + EnemyBreak_N_BuildUtils.debugTrackers(this.mob));
            }
            return false; // є маршрут (стрибком) - вежа зупиниться в canContinueToUse(); далі не будуємо
        }
        this.jumpCheck = JumpCheck.DONE;
        if (BuildDebug.on()) {
            BuildDebug.event(DebugLog.Cat.TOWER, this.mob, "ПРОБА-СТРИБКА: DONE (допригнути ще не можна)", () -> "повного маршруту до гравця нема на висоті ноги.y="
                    + feet.getY() + " -> будую стіну далі | " + EnemyBreak_N_BuildUtils.debugTrackers(this.mob));
        }
        EnemyBreak_N_BuildUtils.logJumpProbe(this.mob, "TowerClimbGoal[climb]: з цієї висоти допригнути ще не можна - будую стіну далі (Y="
                + feet.getY() + ")");
        return true;
    }

    /**
     * v32: КОНТРОЛЬОВАНИЙ крок мосту (спільний для {@link Stage#BRIDGE_TO_PLAYER} і {@link Stage#SIDESTEP} на вежі). Моб ходить лише
     * по ВЖЕ поставлених блоках, на постійній висоті (не піднімається й не спускається), без навігації:
     * <ol>
     *   <li>немає опори під самим мобом (стоїть краєм хітбокса) - спершу вона ({@link PlaceReason#BRIDGE_UNDER_MOB});</li>
     *   <li>на рівні тіла в клітинці кроку є перепона - це власні залишки стіни вежі: копаємо; інша вісь - якщо не ламається;</li>
     *   <li>під кроком порожньо - моб СТОЇТЬ і ставить блок ({@link PlaceReason#BRIDGE_STEP}, темп 4-5 тіків); ступити, поки блок не стоїть, не можна;</li>
     *   <li>блок стоїть - моб іде пішки на ЦЕНТР клітинки кроку ({@link #walkOnto}).</li>
     * </ol>
     *
     * @return true, якщо моб уже в клітинці {@code goalColumn} (по X/Z)
     */
    private boolean controlledBridgeStep(ServerLevel level, BlockPos goalColumn, String tag) {
        final BlockPos mobPos = EnemyBreak_N_BuildUtils.feetCell(this.mob);
        if (mobPos.getX() == goalColumn.getX() && mobPos.getZ() == goalColumn.getZ()) {
            holdStill();
            return true;
        }
        final TemporaryBlockData temporary = TemporaryBlockData.get(level);
        final boolean onBridgeStage = this.stage == Stage.BRIDGE_TO_PLAYER;
        // Власні блоки на шляху копаємо лише в мосту/сайдстепі й при переході в іншу колонку (там це залишки стіни вежі). Інакше в
        // CLIMBING (повернення після нокбеку) клітинка на шляху може бути самим стовпом - його не руйнуємо: обхід або стоїмо.
        final boolean allowBreakOwn = onBridgeStage || this.stage == Stage.SIDESTEP || this.relocating;

        // 0) опора під самим мобом
        final BlockPos under = mobPos.below();
        if (!level.getBlockState(under).isSolid()) {
            holdStill();
            boolean fixed = EnemyBreak_N_BuildUtils.placeBlock(level, under, this.mob, PlaceReason.BRIDGE_UNDER_MOB);
            if (fixed && onBridgeStage) {
                this.bridgeBlocksPlaced++;
                this.bridgeProbeDue = true;
            }
            if (BuildDebug.on()) {
                final boolean dbgFixed = fixed;
                BuildDebug.change(DebugLog.Cat.TOWER, this.mob, "bridge-under", under.asLong() + "|" + dbgFixed, 10, () ->
                        tag + "-ОПОРА-ПІД-МОБОМ немає: " + BuildDebug.cell(level, under) + " -> спроба BRIDGE_UNDER_MOB=" + dbgFixed + " | " + BuildDebug.mobBrief(this.mob));
            }
            return false;
        }

        final BlockPos goal = new BlockPos(goalColumn.getX(), mobPos.getY(), goalColumn.getZ());
        BlockPos step = EnemyBreak_N_BuildUtils.nextHorizontalStep(this.mob, goal);
        neutralizeHazardIfPlayerPlaced(level, step);
        neutralizeHazardIfPlayerPlaced(level, step.above());

        // 1) перепона на рівні тіла (власні залишки стіни вежі тощо)
        BlockPos blocker = bodyBlocker(level, step);
        if (blocker != null) {
            final BlockPos dbgBlocker = blocker;
            if (allowBreakOwn && temporary.isTracked(blocker) && EnemyBreak_N_BuildUtils.isBreakable(level, blocker)) {
                holdStill();
                if (EnemyBreak_N_BuildUtils.mineBlock(level, blocker, this.mob) && BuildDebug.on()) {
                    BuildDebug.event(DebugLog.Cat.TOWER, this.mob, tag + "-ЗЛАМАВ-ВЛАСНУ-ПЕРЕПОНУ", () -> "на шляху кроку " + BuildDebug.p(goal)
                            + ": " + BuildDebug.p(dbgBlocker) + " (власний тимчасовий блок - залишок стіни вежі) | " + BuildDebug.mobBrief(this.mob));
                }
                return false;
            }
            BlockPos alt = alternateHorizontalStep(mobPos, goal, step);
            if (alt != null && bodyBlocker(level, alt) == null) {
                step = alt; // чужа/нездоланна перепона - обхід по іншій осі
            } else {
                holdStill();
                if (BuildDebug.on()) {
                    BuildDebug.change(DebugLog.Cat.TOWER, this.mob, "bridge-blocked", dbgBlocker.asLong() + "", 40, () ->
                            tag + "-ПЕРЕПОНА на шляху: " + BuildDebug.cell(level, dbgBlocker) + " (не власна/не ламається, обходу по іншій осі нема) - стою, чекаю проби A*");
                }
                return false;
            }
        }
        final BlockPos stepF = step;

        // 2) під кроком порожньо - СТОЇМО й ставимо блок
        final BlockPos stepBelow = stepF.below();
        if (!level.getBlockState(stepBelow).isSolid()) {
            // v34: невисоко - просто сходимо вниз без урону, а не мостимо на тій самій висоті (міст до гравця не чіпаємо).
            // Якщо в колонці-цілі опора на цій самій висоті (своя вежа) - тримаємо висоту: знизу на неї вже не вилізти.
            boolean goalAtThisHeight = level.getBlockState(new BlockPos(goalColumn.getX(), mobPos.getY() - 1, goalColumn.getZ())).isSolid();
            if (!onBridgeStage && !goalAtThisHeight && safeStepDownDepth(level, stepF) > 0) {
                this.stepDownTarget = stepF;
                this.stepDownFromY = this.mob.getY();
                this.stepDownStartTick = this.mob.tickCount;
                EnemyBreak_N_BuildUtils.buildLog(this.mob, "TowerClimbGoal: " + tag + " - схожу вниз у " + stepF.toShortString() + " замість моста");
                walkOnto(stepF);
                return false;
            }
            holdStill();
            boolean placed = EnemyBreak_N_BuildUtils.placeBlock(level, stepBelow, this.mob, PlaceReason.BRIDGE_STEP);
            if (placed && onBridgeStage) {
                this.bridgeBlocksPlaced++;
                this.bridgeProbeDue = true;
            }
            if (BuildDebug.on()) {
                final boolean dbgPlaced = placed;
                BuildDebug.change(DebugLog.Cat.TOWER, this.mob, "bridge-step", stepF.asLong() + "|false|" + dbgPlaced, 10, () ->
                        tag + "-КРОК(стою, ставлю блок) наступний_крок=" + BuildDebug.p(stepF) + " блок_під_ним=" + BuildDebug.cell(level, stepBelow)
                                + " -> спроба BRIDGE_STEP=" + dbgPlaced + " | ціль=" + BuildDebug.p(goalColumn) + " | поставлено_блоків_мосту=" + this.bridgeBlocksPlaced
                                + " | " + BuildDebug.mobBrief(this.mob));
            }
            return false;
        }

        // 3) блок готовий - іду на його центр
        walkOnto(stepF);
        if (BuildDebug.on()) {
            BuildDebug.change(DebugLog.Cat.TOWER, this.mob, "bridge-step", stepF.asLong() + "|true", 10, () ->
                    tag + "-КРОК(іду по готовому) наступний_крок=" + BuildDebug.p(stepF) + " блок_під_ним=" + BuildDebug.cell(level, stepBelow)
                            + " | ціль=" + BuildDebug.p(goalColumn) + " | " + BuildDebug.mobBrief(this.mob));
        }
        return false;
    }

    /**
     * v32: перша клітинка на рівні тіла (ноги або голова) з непорожньою колізією, або null, якщо крок вільний.
     */
    private BlockPos bodyBlocker(ServerLevel level, BlockPos step) {
        if (!level.getBlockState(step).getCollisionShape(level, step).isEmpty()) {
            return step;
        }
        BlockPos head = step.above();
        if (!level.getBlockState(head).getCollisionShape(level, head).isEmpty()) {
            return head;
        }
        return null;
    }

    /**
     * v32: крок по ДРУГІЙ осі (інша, ніж у primary), якщо там ще є що проходити; інакше null.
     */
    private BlockPos alternateHorizontalStep(BlockPos mobPos, BlockPos goal, BlockPos primary) {
        int dx = goal.getX() - mobPos.getX();
        int dz = goal.getZ() - mobPos.getZ();
        boolean primaryIsX = primary.getX() != mobPos.getX();
        if (primaryIsX) {
            return dz != 0 ? mobPos.offset(0, 0, Integer.signum(dz)) : null;
        }
        return dx != 0 ? mobPos.offset(Integer.signum(dx), 0, 0) : null;
    }

    /**
     * v32 (ПЕРЕПИСАНО). Було: {@code navigation.moveTo} у точку в ПОВІТРІ (Y=дах зони) зі спринтом x1.4 + блоки з відставанням 4-5 тіків;
     * A* повертав частковий шлях "спуском виступами" на 18 бл, моб біг уперед швидше за будівництво й падав (лог1/лог3: 15.9 бл).
     * Тепер це справжній міст ({@link #controlledBridgeStep}): наступний блок ставиться РАНІШЕ, ніж моб на нього ступає; не готовий - моб стоїть.
     * <ol>
     *   <li>вхід лише з землі, на готовій верхівці ({@link #beginBridge});</li>
     *   <li>на старті й після КОЖНОГО блока - СВІЖА проба A* ({@link #probeJumpRoute} з force; навігацію скинуто, див. getOrComputePath):
     *       знайшовся маршрут (стрибок) - {@link #canContinueToUse} зупиняє вежу, стрибок виконують Pursuit + GapJumpAssistGoal;</li>
     *   <li>ріст зони над верхівкою - {@link #reactToZoneGrowthOnBridge};</li>
     *   <li>фолбек (бекфол) - майже над гравцем: моб ступає з краю в бік цілі й падає на неї ({@link #tickBridgeDrop}), нічого не підкладаючи.</li>
     * </ol>
     */
    private void tickBridgeToPlayer(ServerLevel level, Player player, TowerZoneData zone) {
        BlockPos landingTarget = chooseLandingTarget(player, zone);
        BlockPos mobPos = EnemyBreak_N_BuildUtils.feetCell(this.mob);
        if (BuildDebug.on()) {
            this.dbgLanding = landingTarget;
            BuildDebug.change(DebugLog.Cat.TOWER, this.mob, "landing", String.valueOf(landingTarget.asLong()), 40, () -> {
                BlockPos pp = player.getOnPos().above();
                String rule = zone.findSafeLandingTile(mobPos) != null ? "1) найближча до моба БЕЗПЕЧНА клітинка площі (findSafeLandingTile)"
                        : zone.findAnyLandingTile(mobPos) != null ? "2) найближча ДОВІЛЬНА клітинка площі (findAnyLandingTile): безпечних нема"
                        : "3) площа порожня - фолбек на клітинку гравця";
                double ddx = landingTarget.getX() - mobPos.getX();
                double ddz = landingTarget.getZ() - mobPos.getZ();
                return "ПОСАДКА-ЦІЛЬ=" + BuildDebug.p(landingTarget) + " | правило вибору: " + rule + " | гравець(getOnPos+1)=" + BuildDebug.p(pp)
                        + " | моб_ноги=" + BuildDebug.p(mobPos) + " | відстань_по_XZ=" + BuildDebug.f2(Math.sqrt(ddx * ddx + ddz * ddz)) + " | "
                        + zone.debugSummary();
            });
        }
        double dx = landingTarget.getX() - mobPos.getX();
        double dz = landingTarget.getZ() - mobPos.getZ();
        double horizontalDistSq = dx * dx + dz * dz;

        // Після свідомого сходу з мосту (бекфол): лише чекаємо приземлення й дивимось, чи вдалось (див. tickBridgeAfterDrop).
        if (this.bridgeDropCommitted) {
            tickBridgeAfterDrop(level, landingTarget, mobPos, horizontalDistSq);
            return;
        }

        if (!this.mob.onGround()) {
            if (this.bridgeDropping) {
                // Моб щойно зійшов з краю: падіння - це план. НІЧОГО не підкладаємо (ні EDGE_CATCH, ні блока мосту), лише тримаємо курс на ціль.
                this.bridgeDropCommitted = true;
                this.bridgeSettleTicks = 0;
                steerTowardLanding(landingTarget);
                if (BuildDebug.on()) {
                    BuildDebug.event(DebugLog.Cat.TOWER, this.mob, "МІСТ-БЕКФОЛ-СХІД", () -> "моб зійшов з краю мосту в бік цілі посадки " + BuildDebug.p(landingTarget)
                            + " (горизонтальна_відстань²=" + BuildDebug.f2(horizontalDistSq) + ") - падаю на неї, підлогу не підкладаю | " + BuildDebug.mobBrief(this.mob));
                }
                return;
            }
            ensureFloorUnderneathWhileAirborne(level); // нокбек / зрив з краю: рятівний блок лише одразу після сходу з краю
            return;
        }

        if (reactToZoneGrowthOnBridge(level, zone, mobPos)) {
            return;
        }

        // Свіжа проба A*: одразу (старт мосту, щойно поставлений блок) або періодично, поки моб чекає/йде.
        if (this.bridgeProbeDue) {
            if (probeJumpRoute("bridge", true)) {
                this.bridgeProbeDue = false;
            }
        } else {
            probeJumpRoute("bridge", false);
        }

        // Гравець відійшов, поки моб ішов до краю - скасовуємо сход і мостимо далі.
        if (this.bridgeDropping && horizontalDistSq > FALL_ZONE_DIST_SQ + 2.0D) {
            this.bridgeDropping = false;
            this.bridgeDropTicks = 0;
        }
        if (this.bridgeDropping || horizontalDistSq <= FALL_ZONE_DIST_SQ) {
            if (!this.bridgeDropping) {
                EnemyBreak_N_BuildUtils.logJumpProbe(this.mob, "ФОЛБЕК: стрибком до гравця не вийшло - сходжу з мосту на ціль посадки (бекфол)");
            }
            tickBridgeDrop(level, landingTarget, mobPos, horizontalDistSq);
            return;
        }

        controlledBridgeStep(level, landingTarget, "МІСТ");
    }

    /**
     * v34: свідомий спуск: ідемо за край у клітинку {@link #stepDownTarget}, нічого не підкладаючи. Закінчується, щойно моб
     * стоїть нижче (або за {@link #STEP_DOWN_TIMEOUT_TICKS} - тоді далі вирішує звичайна логіка).
     *
     * @return true - спуск ще триває
     */
    private boolean tickStepDown() {
        if (this.stepDownTarget == null) return false;
        boolean landed = this.mob.onGround() && this.mob.getY() < this.stepDownFromY - 0.5D;
        if (landed || this.mob.tickCount - this.stepDownStartTick > STEP_DOWN_TIMEOUT_TICKS) {
            this.stepDownTarget = null;
            this.climbPeakFeetY = EnemyBreak_N_BuildUtils.feetCell(this.mob).getY(); // це не зрив
            return false;
        }
        // цільова висота = поточна: MoveControl не пробуватиме застрибнути назад
        walkOnto(BlockPos.containing(this.stepDownTarget.getX() + 0.5D, this.mob.getY(), this.stepDownTarget.getZ() + 0.5D));
        return true;
    }

    /**
     * v32/v33: стоїмо на місці: без навігації й спринту, MoveControl більше не тягне вперед (як відпустити W). Інерцію гасить
     * звичайне тертя: швидкість не чіпаємо - раніше разом з нею гасився й нокбек.
     */
    private void holdStill() {
        this.mob.getNavigation().stop();
        this.mob.setSprinting(false);
        this.mob.getMoveControl().setWantedPosition(this.mob.getX(), this.mob.getY(), this.mob.getZ(), BRIDGE_WALK_SPEED);
    }

    /**
     * v32: іти ПІШКИ на центр клітинки кроку (MoveControl, без навігації й без A*; Y = Y ніг, тож MoveControl не підстрибує).
     */
    private void walkOnto(BlockPos step) {
        this.mob.getNavigation().stop();
        this.mob.setSprinting(false);
        this.mob.getMoveControl().setWantedPosition(step.getX() + 0.5D, step.getY(), step.getZ() + 0.5D, BRIDGE_WALK_SPEED);
        this.mob.getLookControl().setLookAt(step.getX() + 0.5D, step.getY() + this.mob.getEyeHeight(), step.getZ() + 0.5D, 30.0F, 30.0F);
    }

    /**
     * v32: у польоті/на краю бекфолу тримаємо курс на ціль посадки (без підлоги під ногами).
     */
    private void steerTowardLanding(BlockPos landingTarget) {
        this.mob.getNavigation().stop();
        this.mob.setSprinting(false);
        this.mob.getMoveControl().setWantedPosition(landingTarget.getX() + 0.5D, landingTarget.getY(), landingTarget.getZ() + 0.5D, BRIDGE_WALK_SPEED);
    }

    /**
     * v32: ФОЛБЕК-бекфол ("простройка над зоною й шлях, щоб зрівнятись по X/Z із гравцем, після чого падає на нього"). Міст уже довів моба
     * в клітинку, суміжну з ціллю посадки (або рівно над нею). Моб ступає з краю в бік цілі НА ТІЙ САМІЙ ВИСОТІ й нічого не підкладає -
     * далі гравітація. Замість старого "поштовху" (setDeltaMovement зі швидкістю ~1.08 бл/тік, який на землі 10 бл нижче перетворювався
     * на 250 однакових ривків).
     */
    private void tickBridgeDrop(ServerLevel level, BlockPos landingTarget, BlockPos mobPos, double horizontalDistSq) {
        this.bridgeDropping = true;
        if (++this.bridgeDropTicks > BRIDGE_DROP_GIVE_UP_TICKS) {
            this.bridgeDropping = false;
            this.bridgeDropTicks = 0;
            holdStill();
            if (BuildDebug.on()) {
                BuildDebug.event(DebugLog.Cat.TOWER, this.mob, "МІСТ-БЕКФОЛ-ЗДАЮСЬ", () -> "зійти з мосту не вдалось " + BRIDGE_DROP_GIVE_UP_TICKS
                        + " тіків (перепона/край) - стою, чекаю свіжу пробу A* | " + BuildDebug.mobBrief(this.mob));
            }
            return;
        }
        if (horizontalDistSq < 0.25D) {
            // Моб рівно над ціллю посадки (гравець зсунувся, поки мостили): під ним власний блок мосту - прибираємо опору, і він провалиться.
            if (TemporaryBlockData.get(level).isTracked(mobPos.below())) {
                holdStill();
                EnemyBreak_N_BuildUtils.mineBlock(level, mobPos.below(), this.mob); // копає; зламає - провалиться
                return;
            }
            BlockPos open = adjacentColumnWithoutFloor(level, mobPos);
            if (open != null) {
                walkOnto(open);
            } else {
                holdStill();
            }
            return;
        }
        steerTowardLanding(landingTarget);
        if (BuildDebug.on()) {
            BuildDebug.change(DebugLog.Cat.TOWER, this.mob, "bridge-drop", "іду-до-краю", 10, () ->
                    "МІСТ-БЕКФОЛ іду до краю в бік цілі посадки " + BuildDebug.p(landingTarget) + " горизонтальна_відстань²=" + BuildDebug.f2(horizontalDistSq)
                            + " ≤ FALL_ZONE_DIST_SQ=" + FALL_ZONE_DIST_SQ + " | підлогу не підкладаю | " + BuildDebug.mobBrief(this.mob));
        }
    }

    private BlockPos adjacentColumnWithoutFloor(ServerLevel level, BlockPos mobPos) {
        for (Direction dir : CARDINALS) {
            BlockPos c = mobPos.relative(dir);
            if (level.getBlockState(c.below()).isSolid()) continue;
            if (!level.getBlockState(c).getCollisionShape(level, c).isEmpty()) continue;
            if (!level.getBlockState(c.above()).getCollisionShape(level, c.above()).isEmpty()) continue;
            return c;
        }
        return null;
    }

    /**
     * v32: завершення бекфолу. Моб у польоті - нічого не робимо (падіння - план). Приземлився поблизу цілі посадки - скидаємо кеш шляху й
     * просимо свіжий A*: якщо до гравця вже є прохід, {@link #canContinueToUse} зупинить вежу. Приземлився далеко/нижче або шлях так і не
     * з'явився за {@link #BRIDGE_LANDING_GRACE_TICKS} - новий DECIDE (раніше стадія лишалась назавжди: лог1/лог3).
     */
    private void tickBridgeAfterDrop(ServerLevel level, BlockPos landingTarget, BlockPos mobPos, double horizontalDistSq) {
        if (!this.mob.onGround()) {
            return;
        }
        this.bridgeSettleTicks++;
        if (this.bridgeSettleTicks == 1) {
            EnemyBreak_N_BuildUtils.invalidatePathCache(this.mob);
        }
        if (this.bridgeSettleTicks % 6 == 1) {
            probeJumpRoute("landing", true);
        }
        final int dy = mobPos.getY() - landingTarget.getY();
        final boolean nearLanding = Math.abs(dy) <= 2 && horizontalDistSq <= 16.0D;
        if (!nearLanding && this.bridgeSettleTicks >= 5) {
            resetToDecide("після бекфолу моб приземлився не біля цілі посадки: Δy=" + dy + " відстань²=" + BuildDebug.f2(horizontalDistSq));
            return;
        }
        if (this.bridgeSettleTicks > BRIDGE_LANDING_GRACE_TICKS) {
            resetToDecide("після бекфолу шлях до гравця так і не з'явився за " + BRIDGE_LANDING_GRACE_TICKS + " тіків");
        }
    }

    /**
     * v32: ріст зони під час мосту. Якщо дах над ВЕЖЕЮ виріс вище за рівень мосту, або колонку вежі вже поглинуло кільце заборони:
     * <ul>
     *   <li>моб ще ЗА кільцем і дах виріс - добудовуємо вежу вгору з поточної клітинки (CLIMBING);</li>
     *   <li>моб уже в кільці, але ще біля вежі (не далі 3 бл, не більше 3 блоків мосту) - виходимо з кільця тим самим надійним мостом
     *       (SIDESTEP) і продовжуємо підйом;</li>
     *   <li>моб уже далеко над зоною - не чіпаємо: міст триває (повертатись було б довше).</li>
     * </ul>
     *
     * @return true, якщо стадію змінено
     */
    private boolean reactToZoneGrowthOnBridge(ServerLevel level, TowerZoneData zone, BlockPos mobPos) {
        if (this.pillarColumn == null || this.bridgeTopY == Integer.MIN_VALUE) {
            return false;
        }
        if (this.bridgeTopY >= level.getMaxBuildHeight() - (WALL_HEIGHT + 1)) {
            return false; // міст почався через межу висоти світу, а не через дах: вище будувати нікуди (інакше цикл CLIMBING <-> BRIDGE)
        }
        int roofAtTower = zone.getLocalRoofY(this.pillarColumn.getX(), this.pillarColumn.getZ());
        boolean roofGrew = roofAtTower != Integer.MIN_VALUE && this.bridgeTopY < roofAtTower;
        boolean columnSwallowed = zone.isColumnInsideFootprint(this.pillarColumn.getX(), this.pillarColumn.getZ());
        if (!roofGrew && !columnSwallowed) {
            return false;
        }
        boolean mobInside = zone.isColumnInsideFootprint(mobPos.getX(), mobPos.getZ());
        if (!mobInside) {
            if (!roofGrew) {
                return false;
            }
            final int topY = this.bridgeTopY;
            commitPillar(mobPos);
            resetBridgeState();
            this.crossStuckTicks = 0;
            enterStage(Stage.CLIMBING, "зона виросла під час мосту: дах над вежею " + roofAtTower + " > рівня мосту " + topY + " - добудовую вежу вгору");
            return true;
        }
        double dxp = mobPos.getX() - this.pillarColumn.getX();
        double dzp = mobPos.getZ() - this.pillarColumn.getZ();
        if (this.bridgeBlocksPlaced <= 3 && dxp * dxp + dzp * dzp <= 9.0D && this.mob.tickCount % 10 == 0) { // пошук виходу не щотіку
            beginSidestep(level, zone, mobPos);
            if (this.stage == Stage.SIDESTEP) {
                resetBridgeState();
                return true;
            }
        }
        return false;
    }

    // ================= v32: відновлення після зриву з власної конструкції =================

    /**
     * Нове в v32 (лог1/лог3: моб упав з вежі на 15.9 бл і ще ~64-86 с "штовхав себе до цілі" у стадії мосту; лог2: після скидання
     * гравцем вежа добудовувалась "з нуля" в тій самій шахті). Стадії CLIMBING/SIDESTEP/BRIDGE_TO_PLAYER не перевіряли, чи моб ще на
     * СВОЇЙ конструкції. Тепер: моб на землі й суттєво нижче за найвищу точку, на якій стояв ({@link #FELL_OFF_DROP_BLOCKS}) -> зірвався ->
     * новий DECIDE ({@link #resetToDecide}: нова колонка, чисті ціль посадки / проби / сайдстеп / відкладені блоки).
     * Виняток - свідомий бекфол з мосту: там падіння є планом, його завершення веде {@link #tickBridgeAfterDrop}.
     *
     * @return true, якщо стадію скинуто в DECIDE
     */
    private boolean recoverIfFellOff() {
        if (this.stage != Stage.CLIMBING && this.stage != Stage.SIDESTEP && this.stage != Stage.BRIDGE_TO_PLAYER) {
            return false;
        }
        if (!this.mob.onGround()) {
            return false; // у польоті ще нічого не вирішено - чекаємо приземлення
        }
        final int feetY = EnemyBreak_N_BuildUtils.feetCell(this.mob).getY();
        if (this.stage == Stage.BRIDGE_TO_PLAYER) {
            if (this.bridgeDropping || this.bridgeDropCommitted) {
                return false;
            }
            if (this.bridgeTopY != Integer.MIN_VALUE && feetY <= this.bridgeTopY - FELL_OFF_DROP_BLOCKS) {
                final int topY = this.bridgeTopY;
                resetToDecide("моб зірвався з мосту: ноги.y=" + feetY + " <= верхівка_вежі.y(" + topY + ") - " + FELL_OFF_DROP_BLOCKS);
                return true;
            }
            return false;
        }
        // CLIMBING / SIDESTEP
        if (feetY > this.climbPeakFeetY) {
            this.climbPeakFeetY = feetY;
        }
        if (this.groundBaseY != Integer.MIN_VALUE && this.climbPeakFeetY >= this.groundBaseY + 2
                && feetY <= this.climbPeakFeetY - FELL_OFF_DROP_BLOCKS) {
            final int peakY = this.climbPeakFeetY;
            resetToDecide("моб зірвався зі стовпа: ноги.y=" + feetY + " <= найвища_точка.y(" + peakY + ") - " + FELL_OFF_DROP_BLOCKS);
            return true;
        }
        return false;
    }

    /**
     * v32: повне скидання заходу вежі в DECIDE (після зриву). Те саме, що робить {@link #start()}, але БЕЗ перезапуску цілі: чистимо
     * колонку, стіну, пробу стрибка, сайдстеп, міст і стан постановки блоків моба (відкладений блок / пауза "здаюсь").
     */
    private void resetToDecide(String why) {
        this.pillarColumn = null;
        this.sidestepTarget = null;
        this.target7x7 = null;
        this.to7x7StuckTicks = 0;
        this.layerY = Integer.MIN_VALUE;
        this.wallDirA = null;
        this.wallDirB = null;
        this.nextCrossJumpTick = 0;
        this.takeoffFeet = null;
        this.jumpIssuedTick = Long.MIN_VALUE / 2;
        this.lastWallProgressTick = 0;
        this.jumpCheck = JumpCheck.DONE;
        this.jumpCheckSeq = 0;
        this.jumpCheckWaitTicks = 0;
        this.dbgLanding = null;
        resetV32State();
        resetWallState();
        this.mob.getNavigation().stop();
        EnemyBreak_N_BuildUtils.clearPlacementState(this.mob);
        EnemyBreak_N_BuildUtils.invalidatePathCache(this.mob);
        enterStage(Stage.DECIDE, why);
    }

    // v33: стан стіни й колонок - для нового заходу вежі (start і скидання після зриву).
    private void resetWallState() {
        this.reachWallTops = null;
        this.reachFailedTarget = null;
        this.wallPlacedThisJump = false;
        this.failedJumps = 0;
        this.columnTicks = 0;
        this.relocating = false;
        this.stepDownTarget = null;
        this.roofY = Integer.MIN_VALUE;
        this.badColumns.clear();
        if (this.mob.level() instanceof ServerLevel level) {
            EnemyBreak_N_BuildUtils.cancelMining(level, this.mob);
        }
    }

    private void resetV32State() {
        this.groundBaseY = Integer.MIN_VALUE;
        this.climbPeakFeetY = Integer.MIN_VALUE;
        this.crossStuckTicks = 0;
        this.crossPlacedThisCall = false;
        resetBridgeState();
    }

    private void resetBridgeState() {
        this.bridgeTopY = Integer.MIN_VALUE;
        this.bridgeBlocksPlaced = 0;
        this.bridgeProbeDue = false;
        this.bridgeDropping = false;
        this.bridgeDropCommitted = false;
        this.bridgeDropTicks = 0;
        this.bridgeSettleTicks = 0;
    }

    /**
     * v32: вхід у міст. ТІЛЬКИ з землі, коли моб стоїть на готовій верхівці вежі (викликається лише при {@code onGround()}): раніше перехід
     * спрацьовував посеред стрибка піларингу ({@code земля=false}, ноги.y≈верхівка+0.83), блок під ногами ще не стояв, а міст одразу
     * вмикав біг - моб злітав за край верхівки.
     */
    private void beginBridge(String why) {
        final BlockPos feet = EnemyBreak_N_BuildUtils.feetCell(this.mob);
        resetBridgeState();
        this.bridgeTopY = feet.getY();
        this.bridgeProbeDue = true; // з верхівки (а не лише "після блока") теж варто одразу спитати свіжий A*
        this.mob.getNavigation().stop();
        enterStage(Stage.BRIDGE_TO_PLAYER, why);
    }

    /**
     * v32: чи моб стоїть на ВЛАСНІЙ тимчасовій опорі (верхівка вежі / блок мосту). На природному рельєфі - false: там міст-ходок не
     * потрібен, діє звичайна навігація.
     */
    private boolean isOnOwnStructure(ServerLevel level) {
        if (!this.mob.onGround()) {
            return false;
        }
        return TemporaryBlockData.get(level).isTracked(EnemyBreak_N_BuildUtils.feetCell(this.mob).below());
    }

    /**
     * ФІКС, той самий що й у BuildPathGoal: підкладає підлогу під ноги КОЖЕН тік, поки моб у
     * повітрі - коротке вікно, 10-тіковий кулдаун легко його пропускає повністю.
     * <p>
     * v18: лише коли це справді потрібно - піларинг (стадії CROSS_AND_DIG/CLIMBING: моб сам підстрибує на місці) або моб
     * щойно зійшов з краю й падає; під час паркур-стрибка - ніколи ({@link EnemyBreak_N_BuildUtils#allowAirborneFloor}).
     */
    private void ensureFloorUnderneathWhileAirborne(ServerLevel level) {
        boolean pillaring = this.stage == Stage.CLIMBING || this.stage == Stage.CROSS_AND_DIG;
        boolean allowFloor = EnemyBreak_N_BuildUtils.allowAirborneFloor(this.mob, pillaring);
        if (allowFloor && this.stage == Stage.CLIMBING && !mayPlacePillarFloor(level)) {
            if (BuildDebug.on()) {
                BuildDebug.change(DebugLog.Cat.TOWER, this.mob, "air-floor", "чекаю-стіну", 10, () ->
                        "ПІДЛОГА-У-ПОВІТРІ: чекаю - стіна ще не 3 блоки (або це підскок, а не стрибок піларингу) | " + BuildDebug.mobBrief(this.mob));
            }
            return;
        }
        if (allowFloor) {
            BlockPos below = EnemyBreak_N_BuildUtils.floorCellToFill(level, this.mob); // v19: null - опора вже є
            boolean placedFloor = false;
            if (below != null) {
                placedFloor = EnemyBreak_N_BuildUtils.placeBlock(level, below, this.mob,
                        pillaring ? PlaceReason.PILLAR_FLOOR : PlaceReason.EDGE_CATCH);
            }
            if (BuildDebug.on() && !this.mob.onGround()) {
                final BlockPos dbgBelow = below;
                final boolean dbgPlaced = placedFloor;
                BuildDebug.change(DebugLog.Cat.TOWER, this.mob, "air-floor", "дозволено|" + (dbgBelow == null ? "—" : String.valueOf(dbgBelow.asLong())) + "|" + dbgPlaced, 10, () ->
                        "ПІДЛОГА-У-ПОВІТРІ дозволено (pillaring=" + pillaring + ") клітинка_під_ногами_для_заповнення="
                                + (dbgBelow == null ? "нема - опора вже є" : BuildDebug.cell(level, dbgBelow)
                                + " -> спроба " + (pillaring ? "PILLAR_FLOOR" : "EDGE_CATCH") + "=" + dbgPlaced) + " | " + BuildDebug.mobBrief(this.mob));
            }
        } else if (BuildDebug.on() && !this.mob.onGround()) {
            BuildDebug.change(DebugLog.Cat.TOWER, this.mob, "air-floor", "заборонено", 20, () ->
                    "ПІДЛОГА-У-ПОВІТРІ ЗАБОРОНЕНО allowAirborneFloor=false (pillaring=" + pillaring + ", stage=" + this.stage + ") | паркур: активний="
                            + com.example.examplemod.Enemy.EnemyMovement.Run_N_Jump.GapJumpAssistGoal.isActive(this.mob) + " | " + BuildDebug.mobBrief(this.mob));
        }
    }

    /**
     * v33: блок під ноги у своїй колонці - лише в НАШОМУ стрибку піларингу і лише коли стіна вже 3 блоки (або її свідомо
     * припинили, див. {@link #reachWallTops}). Інакше моб приземлиться назад, добудує й стрибне ще раз. Вибитий із колонки чи
     * провалений нижче шару моб отримує аварійну підлогу, як і раніше.
     */
    private boolean mayPlacePillarFloor(ServerLevel level) {
        if (this.pillarColumn == null || this.layerY == Integer.MIN_VALUE)
            return true; // вежа в цій колонці ще не почалась
        BlockPos feet = EnemyBreak_N_BuildUtils.feetCell(this.mob);
        if (feet.getX() != this.pillarColumn.getX() || feet.getZ() != this.pillarColumn.getZ()
                || this.mob.getY() < this.layerStandY - 0.1D) {
            return true;
        }
        if (this.takeoffFeet == null || level.getGameTime() - this.jumpIssuedTick > AIR_EXTEND_WINDOW_TICKS) {
            return false; // підскок не наш (напр. щоб звільнити клітинку з-під хітбокса)
        }
        return this.reachWallTops != null || wallComplete(level, this.takeoffFeet);
    }

    // ================= спільні дрібні хелпери =================

    /**
     * Один крок вбік до цільової (x,z)-колонки (Y цілі ігнорується — йдемо на поточній висоті
     * моба): якщо під наступним кроком порожньо, підкладає опору (як
     * {@code BuildPathGoal.handleBridge}), інакше просто веде туди навігацією. true, коли вже
     * практично на місці по X/Z.
     */
    private boolean stepToward(ServerLevel level, BlockPos targetColumn) {
        BlockPos mobPos = EnemyBreak_N_BuildUtils.feetCell(this.mob);
        double dx = targetColumn.getX() - mobPos.getX();
        double dz = targetColumn.getZ() - mobPos.getZ();
        if (dx * dx + dz * dz <= NAV_ARRIVE_DIST_SQ) return true;

        if (isOnOwnStructure(level)) {
            // v32: моб на власній опорі (верхівка вежі / міст): ходимо лише по готових блоках, а не навігацією, що біжить швидше за будівництво
            controlledBridgeStep(level, targetColumn, "КРОК-ДО-КОЛОНКИ");
            return false;
        }

        this.mob.getNavigation().moveTo(targetColumn.getX() + 0.5, mobPos.getY(), targetColumn.getZ() + 0.5,
                Run_N_JumpUtils.getRunSpeedModifier(this.mob));

        BlockPos step = EnemyBreak_N_BuildUtils.nextHorizontalStep(this.mob, targetColumn);
        neutralizeHazardIfPlayerPlaced(level, step);
        neutralizeHazardIfPlayerPlaced(level, step.above());
        BlockPos stepBelow = step.below();
        boolean stepSolid = level.getBlockState(stepBelow).isSolid();
        boolean stepPlaced = false;
        if (!stepSolid) {
            stepPlaced = EnemyBreak_N_BuildUtils.placeBlock(level, stepBelow, this.mob, PlaceReason.BRIDGE_STEP);
        }
        if (BuildDebug.on()) {
            final boolean dbgSolid = stepSolid;
            final boolean dbgPlaced = stepPlaced;
            BuildDebug.change(DebugLog.Cat.TOWER, this.mob, "step-toward", step.asLong() + "|" + dbgSolid + "|" + dbgPlaced, 10, () ->
                    "КРОК-ДО-КОЛОНКИ stage=" + this.stage + " ціль_колонка=" + BuildDebug.p(targetColumn) + " відстань²=" + BuildDebug.f2(dx * dx + dz * dz)
                            + " > " + NAV_ARRIVE_DIST_SQ + " | наступний_крок=" + BuildDebug.p(step) + " блок_під_ним=" + BuildDebug.cell(level, stepBelow)
                            + " вже_isSolid=" + dbgSolid + (dbgSolid ? "" : " -> спроба поставити BRIDGE_STEP=" + dbgPlaced) + " | " + BuildDebug.mobBrief(this.mob));
        }
        return false;
    }

    /**
     * "!!ТІЛЬКИ КОЛИ ВОНА НА ПУТИ ЗОМБИ!!" — перевіряє й за потреби нейтралізує (перекриває
     * блоком) гравецький хазард САМЕ на позиції наступного кроку, не будь-де поруч.
     * <p>
     * СПРОЩЕНО відносно опису: правило "3+ джерел підряд — обійти замість перекривати" в цьому
     * проході не реалізовано (порахувати "скільки джерел підряд на шляху" і "чи є обхід" —
     * окрема, доволі велика підзадача) — зараз завжди перекриває, незалежно від кількості.
     */
    private void neutralizeHazardIfPlayerPlaced(ServerLevel level, BlockPos pos) {
        long now = level.getGameTime();
        if (!PlacedHazardRegistry.isPlayerPlaced(level, pos, now)) return;

        boolean isFire = level.getBlockState(pos).is(Blocks.FIRE);
        boolean isHazardFluidSource = level.getFluidState(pos).isSource()
                && (level.getFluidState(pos).is(FluidTags.LAVA) || level.getFluidState(pos).is(FluidTags.WATER));

        if (isFire || isHazardFluidSource) {
            EnemyBreak_N_BuildUtils.debugMsg(this.mob, "[DEBUG TowerClimbGoal] гравецький хазард на шляху - "
                    + "перекриваю " + pos);
            boolean covered = EnemyBreak_N_BuildUtils.placeBlock(level, pos, this.mob, PlaceReason.HAZARD_COVER);
            if (BuildDebug.on()) {
                BuildDebug.event(DebugLog.Cat.HAZARD, this.mob, "ХАЗАРД-ГРАВЦЯ ПЕРЕКРИВАЮ", () -> "клітинка=" + BuildDebug.cell(level, pos) + " вогонь=" + isFire
                        + " джерело_лави/води=" + isHazardFluidSource + " (позначено гравцем у реєстрі) -> HAZARD_COVER поставлено=" + covered
                        + (covered ? "" : " (темп/гейт/опора/видимість - див. [PLACE] ВІДМОВА)") + " | " + BuildDebug.mobBrief(this.mob));
            }
        } else if (BuildDebug.on()) {
            BuildDebug.change(DebugLog.Cat.HAZARD, this.mob, "hazard-nothazard", String.valueOf(pos.asLong()), 40, () ->
                    "ХАЗАРД-ГРАВЦЯ ПРОПУСКАЮ: клітинка " + BuildDebug.cell(level, pos) + " позначена гравцем, але зараз це не вогонь і не джерело лави/води"
                            + " (потік, уже перекрито або зникло) - нічого не роблю");
        }
    }

    // =====================================================================================================
    // v30 DEBUG (Break_N_Build): ЛИШЕ ЧИТАННЯ полів цілі для дебаг-логу. Логіку вежі не чіпають.
    // =====================================================================================================

    /**
     * Єдина точка зміни стадії: ТА САМА дія, що й раніше ({@code this.stage = next}), плюс рядок у логу з причиною переходу.
     */
    private void enterStage(Stage next, String why) {
        Stage prev = this.stage;
        this.stage = next;
        if (BuildDebug.on()) {
            BuildDebug.towerStage(this.mob, String.valueOf(prev), String.valueOf(next), why, this::dbgBrief);
        }
    }

    private String dbgBrief() {
        return "колонка=" + BuildDebug.p(this.pillarColumn) + " layerY=" + (this.layerY == Integer.MIN_VALUE ? "—" : String.valueOf(this.layerY))
                + " стіна=" + (this.wallDirA == null ? "—" : this.wallDirA + (this.wallDirB != null ? "+" + this.wallDirB : ""))
                + " jumpCheck=" + this.jumpCheck + " стрибокЗіСтіни=" + (this.reachWallTops != null) + " ноги=" + BuildDebug.p(EnemyBreak_N_BuildUtils.feetCell(this.mob))
                + " takeoffFeet=" + BuildDebug.p(this.takeoffFeet);
    }

    @Override
    public Map<String, String> debugStable() {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("stage", String.valueOf(this.stage));
        m.put("pillarColumn", BuildDebug.p(this.pillarColumn));
        m.put("sidestepTarget", BuildDebug.p(this.sidestepTarget));
        m.put("target7x7", BuildDebug.p(this.target7x7));
        m.put("layerY", this.layerY == Integer.MIN_VALUE ? "—" : String.valueOf(this.layerY));
        m.put("wallDir", this.wallDirA == null ? "—" : this.wallDirA + (this.wallDirB != null ? "+" + this.wallDirB : ""));
        m.put("takeoffFeet", BuildDebug.p(this.takeoffFeet));
        m.put("стрибокЗіСтіни", this.reachWallTops == null ? "ні" : this.reachWallTops.toString());
        m.put("невдалихСтрибків", String.valueOf(this.failedJumps));
        m.put("jumpCheck", String.valueOf(this.jumpCheck));
        m.put("landing", BuildDebug.p(this.dbgLanding));
        m.put("bridgeTopY", this.bridgeTopY == Integer.MIN_VALUE ? "—" : String.valueOf(this.bridgeTopY));
        m.put("bridgeБлоків", String.valueOf(this.bridgeBlocksPlaced));
        m.put("bridgeБекфол", this.bridgeDropCommitted ? "зійшов" : this.bridgeDropping ? "іду до краю" : "ні");
        return m;
    }

    @Override
    public String debugVolatile() {
        long now = this.mob.level().getGameTime();
        return "stage=" + this.stage + " to7x7Застряг=" + this.to7x7StuckTicks + "т"
                + " стрибок_крізь_стелю_через=" + Math.max(0L, this.nextCrossJumpTick - now) + "т"
                + " стрибок_тому=" + (this.jumpIssuedTick < 0 ? "ніколи" : (now - this.jumpIssuedTick) + "т")
                + " без_прогресу_стіни=" + (now - this.lastWallProgressTick) + "т/" + wallGiveUpTicks()
                + " jumpCheck_очікування=" + this.jumpCheckWaitTicks + "/" + JUMP_CHECK_MAX_WAIT_TICKS + " seq=" + this.jumpCheckSeq
                + " проба_тому=" + (this.mob.tickCount - this.lastJumpProbeTick) + "т";
    }

    @Override
    public String debugStopWhy() {
        return this.dbgStopTick < 0 ? "" : this.dbgStopWhy + "@" + this.dbgStopTick;
    }

    @Override
    public Map<String, BlockPos> debugPoints() {
        Map<String, BlockPos> m = new LinkedHashMap<>();
        if (this.pillarColumn != null) m.put("pillar", this.pillarColumn);
        if (this.sidestepTarget != null) m.put("sidestep", this.sidestepTarget);
        if (this.target7x7 != null) m.put("flat7", this.target7x7);
        if (this.dbgLanding != null) m.put("landing", this.dbgLanding);
        return m;
    }

    private enum Stage {DECIDE, APPROACH, TO_7X7, CROSS_AND_DIG, CLIMBING, SIDESTEP, BRIDGE_TO_PLAYER}

    /**
     * v21: перевірка "чи вже можна допригнути до гравця" на поточному шарі піларингу, див. {@link #tickJumpCheck}.
     */
    private enum JumpCheck {PENDING, WAITING, DONE}
}