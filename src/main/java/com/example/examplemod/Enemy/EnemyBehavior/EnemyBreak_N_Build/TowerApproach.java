package com.example.examplemod.Enemy.EnemyBehavior.EnemyBreak_N_Build;

import com.example.examplemod.Enemy.EnemyBehavior.EnemyPursuit_N_Search.PursuitBehavior.PursuitEnemyBehavior;
import com.example.examplemod.Enemy.EnemyMovement.Run_N_Jump.GapJumpAssistGoal;
import com.example.examplemod.Enemy.EnemyMovement.Run_N_Jump.GapJumpNodeEvaluator;
import com.example.examplemod.Enemy.EnemyMovement.Run_N_Jump.GapJumpPathNavigation;
import com.example.examplemod.Enemy.EnemyMovement.TerrainShape.ShapeAwareNodeEvaluator;
import com.example.examplemod.Enemy.EnemyMovement.TerrainShape.ShapePathFinder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.PathNavigationRegion;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.level.pathfinder.PathFinder;
import net.minecraft.world.phys.Vec3;

import java.util.*;

/**
 * v37: підхід до точки вежі. Щойно без вежі гравця не дістати, тут вибирається ОДНА точка, і туди веде погоня
 * ({@code PursuitEnemyMeleeBehavior}) разом із паркуром ({@code GapJumpAssistGoal}). {@code TowerClimbGoal} стартує, лише коли
 * моб на неї став.
 * <p>
 * Як вибирається точка:
 * <ol>
 *   <li>Ціль пошуку - всі клітинки одразу за кільцем навколо ПОТОЧНОЇ площі гравця (не він сам: від його ходіння точка не
 *   стрибає). Довжина маршруту обмежена "напряму до краю + {@link #EXTRA_WALK}": прірву за тридев'ять земель не обходимо.</li>
 *   <li>На маршруті беремо найближчу до площі клітинку поза кільцем; пряма з гравцем у межах блока від неї має перевагу.</li>
 *   <li>Від неї до {@link #SIDE_STEPS} кроків убік на одну пряму з гравцем (одна стіна замість двох), не далі від площі.</li>
 * </ol>
 * Перевибір - лише коли зона накрила точку, туди не дійти, або гравця вже дістати без вежі. Дорогою до точки нічого не
 * будується й не мостується.
 */
public final class TowerApproach {

    private static final double EXTRA_WALK = 5.0;       // "напряму + 5 блоків"
    private static final double SAME_DISTANCE = 1.0;    // ближче не більш ніж на блок - однаково близько
    private static final int SIDE_STEPS = 6;            // кроків убік заради однієї стіни
    private static final int SPOT_SCAN = 8;             // де шукати землю в колонці кільця: ± від ніг моба
    private static final int SHAFT_CHECK = 24;          // свої тимчасові блоки над точкою - там уже будували
    private static final double ARRIVE_DIST_SQ = 0.5;
    private static final int CHECK_PERIOD_TICKS = 40;   // чи не став гравець досяжним (повний пошук - не частіше за погоню)
    private static final int CHECK_MOVED_TICKS = 10;    // ...але раніше, якщо гравець перемістився
    private static final int STALL_TICKS = 40;
    private static final int TIMEOUT_TICKS = 600;
    private static final int RETRY_TICKS = 40;          // пауза після скасування
    private static final int REPATH_TICKS = 5;
    private static final Map<Mob, State> STATES = new WeakHashMap<>();

    private TowerApproach() {
    }

    /**
     * Куди зараз веде погоня замість гравця, або null.
     */
    public static BlockPos walkingPoint(Mob mob) {
        State s = STATES.get(mob);
        return s != null && s.phase == Phase.WALKING ? s.point : null;
    }

    /**
     * Замість {@code isPathBlocked} для погоні: true - віддати керування (вежа / міст / копання).
     */
    public static boolean pursuitShouldYield(Mob mob, Vec3 chasePos) {
        State s = state(mob);
        if (s.phase != Phase.BUILDING && !canApproach(mob)) {
            s.phase = Phase.IDLE;
            return EnemyBreak_N_BuildUtils.isPathBlocked(mob, chasePos);
        }
        if (s.phase == Phase.WALKING) {
            advance(mob, s, chasePos);
            return s.phase == Phase.READY;
        }
        boolean blocked = EnemyBreak_N_BuildUtils.isPathBlocked(mob, chasePos);
        if (s.phase == Phase.BUILDING) return blocked;
        if (!blocked) {
            s.phase = Phase.IDLE;
            return false;
        }
        if (!needsTower(mob, chasePos)) { // не вежа (міст / копання) - віддаємо, як і раніше
            s.phase = Phase.IDLE;
            return true;
        }
        if (s.phase == Phase.READY) {
            if (mob.tickCount - s.since <= RETRY_TICKS) return true;
            cancel(mob); // вежа чомусь не стартувала - не стоїмо
            return false;
        }
        if (mob.tickCount >= s.nextSelectTick) select(mob, s);
        return s.phase == Phase.READY;
    }

    // ================= для погоні й паркуру =================

    /**
     * Крок погоні до точки. Паркур дорогою виконує GapJumpAssistGoal - він читає шлях навігатора.
     */
    public static void steer(Mob mob, double speed) {
        State s = STATES.get(mob);
        if (s == null || s.phase != Phase.WALKING) return;
        PathNavigation navigation = mob.getNavigation();
        if (s.path != null && navigation.getPath() == s.path) {
            navigation.moveTo(s.path, speed); // швидкість могла змінитись (крок перед паркуром)
            return;
        }
        if (mob.tickCount < s.nextRepathTick || !mob.onGround() && !mob.isInWaterOrBubble())
            return; // у повітрі createPath() = null
        s.nextRepathTick = mob.tickCount + REPATH_TICKS;
        navigation.stop(); // інакше createPath() віддав би наявний шлях, якщо ціль навігатора та сама
        Path path = navigation.createPath(s.point, 0);
        if (path != null) navigation.moveTo(path, speed);
        s.path = navigation.getPath();
    }

    /**
     * canUse вежі: true - моб на точці (або вибирати нема з чого), можна стартувати.
     */
    static boolean readyForTower(Mob mob) {
        State s = state(mob);
        if (s.phase == Phase.IDLE && mob.tickCount >= s.nextSelectTick) select(mob, s);
        return s.phase == Phase.READY;
    }

    /**
     * Вежа стартувала. Повертає точку, на яку прийшов моб (null - вежа вибирає по-старому).
     */
    static BlockPos towerStarted(Mob mob) {
        State s = state(mob);
        BlockPos point = s.phase == Phase.READY ? s.point : null;
        s.phase = Phase.BUILDING;
        return point;
    }

    // ================= для TowerClimbGoal =================

    static void towerStopped(Mob mob) {
        State s = STATES.get(mob);
        if (s != null) s.phase = Phase.IDLE;
    }

    /**
     * Вежа в цій колонці не вийшла ще з землі - більше її не пропонуємо.
     *
     * @return false - іншого місця все одно нема (останній вибір і так був "під ногами"): пробувати далі тут
     */
    static boolean rejectColumn(Mob mob, BlockPos column) {
        State s = state(mob);
        if (s.onlyHere) return false;
        s.bad.add(PlatformScanner.key(column.getX(), column.getZ()));
        return true;
    }

    /**
     * Вежа зараз не потрібна - на кілька тіків повертаємо звичайну погоню.
     */
    static void cancel(Mob mob) {
        State s = state(mob);
        s.phase = Phase.IDLE;
        s.nextSelectTick = mob.tickCount + RETRY_TICKS;
        s.bad.clear();
    }

    private static State state(Mob mob) {
        return STATES.computeIfAbsent(mob, m -> new State());
    }

    private static boolean canApproach(Mob mob) {
        return mob.level() instanceof ServerLevel && EnemyBreak_N_BuildUtils.canOperate(mob)
                && PursuitEnemyBehavior.isLiveChasing(mob) && PursuitEnemyBehavior.getTrackedPlayer(mob) != null;
    }

    // ================= внутрішнє =================

    // та сама умова, що й у TowerClimbGoal.canUse
    private static boolean needsTower(Mob mob, Vec3 chasePos) {
        return EnemyBreak_N_BuildUtils.needsClimb(mob, EnemyBreak_N_BuildUtils.findNearestOpenArea(mob, mob.level(), chasePos));
    }

    private static void advance(Mob mob, State s, Vec3 chasePos) {
        if (GapJumpAssistGoal.isActive(mob)) return;             // стрибком керує паркур
        if (!mob.onGround() && !mob.isInWaterOrBubble()) return; // у повітрі нічого не вирішуємо
        TowerZoneData zone = TowerZoneData.updateForClimbingMob(mob, (ServerLevel) mob.level());
        if (zone == null) return;

        if (zone.isColumnInsideFootprint(s.point.getX(), s.point.getZ()) || !usable((ServerLevel) mob.level(), s.point, s)) {
            // площа накрила, землю під точкою прибрали або там уже будує інший
            EnemyBreak_N_BuildUtils.buildLog(mob, "TowerApproach: точка " + s.point.toShortString() + " більше не годиться - вибираю заново");
            select(mob, s);
            return;
        }
        double dx = s.point.getX() + 0.5 - mob.getX();
        double dz = s.point.getZ() + 0.5 - mob.getZ();
        if (dx * dx + dz * dz <= ARRIVE_DIST_SQ && Math.abs(EnemyBreak_N_BuildUtils.feetCell(mob).getY() - s.point.getY()) <= 1) {
            if (!EnemyBreak_N_BuildUtils.isParkourBusy(mob)) ready(mob, s);
            return;
        }
        BlockPos target = EnemyBreak_N_BuildUtils.pathTargetCell(mob, chasePos);
        int sinceCheck = mob.tickCount - s.lastCheckTick;
        if (sinceCheck >= CHECK_PERIOD_TICKS || sinceCheck >= CHECK_MOVED_TICKS && !target.equals(s.checkedTarget)) {
            s.lastCheckTick = mob.tickCount;
            s.checkedTarget = target;
            if (playerReachable(mob, target)) {
                EnemyBreak_N_BuildUtils.buildLog(mob, "TowerApproach: гравця вже дістати без вежі");
                cancel(mob);
                return;
            }
        }
        boolean pathEnded = s.path != null && mob.getNavigation().getPath() == s.path && s.path.isDone();
        if (pathEnded || mob.tickCount - s.since > TIMEOUT_TICKS
                || s.stall.stalled(mob.tickCount, mob.getX(), mob.getY(), mob.getZ(),
                TerraformRules.STALL_MIN_MOVE, STALL_TICKS, STALL_TICKS)) {
            EnemyBreak_N_BuildUtils.buildLog(mob, "TowerApproach: до " + s.point.toShortString() + " не дійти - беру іншу точку");
            s.bad.add(PlatformScanner.key(s.point.getX(), s.point.getZ()));
            select(mob, s);
        }
    }

    private static void ready(Mob mob, State s) {
        s.phase = Phase.READY;
        s.since = mob.tickCount;
        s.path = null;
        mob.getNavigation().stop();
        EnemyBreak_N_BuildUtils.confirmBlocked(mob); // поки бігли, шлях до гравця не рахувався - без цього grace почався б знову
    }

    private static void select(Mob mob, State s) {
        s.phase = Phase.IDLE;
        ServerLevel level = (ServerLevel) mob.level();
        TowerZoneData zone = TowerZoneData.updateForClimbingMob(mob, level);
        Player player = PursuitEnemyBehavior.getTrackedPlayer(mob);
        if (zone == null || player == null || !zone.hasData() || !mob.onGround() && !mob.isInWaterOrBubble()) return;

        BlockPos feet = EnemyBreak_N_BuildUtils.feetCell(mob);
        BlockPos point = findPoint(level, mob, zone, player, s, feet);
        s.onlyHere = point == null && !zone.isColumnInsideFootprint(feet.getX(), feet.getZ());
        if (s.onlyHere) point = feet; // кращого нема - будуємось тут
        if (point == null) s.bad.clear(); // все доступне всередині зони - вежа вибирає по-старому (див. TODO біля 7x7)
        s.point = point;
        s.path = null;
        s.since = mob.tickCount;
        s.lastCheckTick = mob.tickCount;
        s.checkedTarget = null;
        s.stall.reset();
        EnemyBreak_N_BuildUtils.buildLog(mob, "TowerApproach: точка вежі " + (point == null ? "не знайдена" : point.toShortString()));
        if (point == null || point.equals(feet) && !EnemyBreak_N_BuildUtils.isParkourBusy(mob)) {
            ready(mob, s);
        } else {
            s.phase = Phase.WALKING;
        }
    }

    private static BlockPos findPoint(ServerLevel level, Mob mob, TowerZoneData zone, Player player, State s, BlockPos feet) {
        Set<Long> edge = zone.currentPlatformEdge(player);
        double nearest = Double.MAX_VALUE;
        for (long key : edge) {
            nearest = Math.min(nearest, Math.hypot(PlatformScanner.unpackX(key) - feet.getX(), PlatformScanner.unpackZ(key) - feet.getZ()));
        }
        if (nearest == Double.MAX_VALUE) return null;

        Set<BlockPos> targets = new HashSet<>();
        for (long key : edge) {
            int x = PlatformScanner.unpackX(key);
            int z = PlatformScanner.unpackZ(key);
            if (Math.hypot(x - feet.getX(), z - feet.getZ()) > nearest + EXTRA_WALK) continue; // туди все одно задовго
            BlockPos spot = standingSpot(level, x, z, feet.getY());
            targets.add(spot != null ? spot : new BlockPos(x, feet.getY(), z)); // порожнеча лише "тягне" маршрут до краю
        }
        float range = (float) Math.min(nearest + EXTRA_WALK, mob.getAttributeValue(Attributes.FOLLOW_RANGE));
        Path route = searchAside(mob, targets, range);
        if (route == null) return null;

        List<BlockPos> cells = new ArrayList<>();
        boolean inside = zone.isColumnInsideFootprint(feet.getX(), feet.getZ());
        if (!inside) cells.add(feet);
        for (int i = 0; i < route.getNodeCount(); i++) {
            Node node = route.getNode(i);
            if (zone.isColumnInsideFootprint(node.x, node.z)) {
                if (!inside) break; // далі кільце заборони - туди не йдемо
                continue;           // моб уже всередині - спершу вийти
            }
            inside = false;
            cells.add(new BlockPos(node.x, node.y, node.z));
        }
        cells.removeIf(cell -> !usable(level, cell, s));

        // 1) найближча до площі; 2) у межах блока від неї перевагу має пряма (одна стіна)
        BlockPos closest = null;
        BlockPos straight = null;
        double closestDistance = Double.MAX_VALUE;
        double straightDistance = Double.MAX_VALUE;
        for (BlockPos cell : cells) {
            double distance = zone.distanceToCurrentPlatform(player, cell.getX(), cell.getZ());
            if (distance < closestDistance) {
                closest = cell;
                closestDistance = distance;
            }
            if (distance < straightDistance && TowerClimbGoal.needsOneWall(cell.getX(), cell.getZ(), player.blockPosition())) {
                straight = cell;
                straightDistance = distance;
            }
        }
        if (closest == null) return null;
        if (straight != null && straightDistance <= closestDistance + SAME_DISTANCE) return straight;
        return straighten(level, zone, player, closest, s);
    }

    // кілька кроків убік на одну пряму з гравцем (тоді стіна одна): ногами, поза кільцем і не далі від площі, ніж на блок
    private static BlockPos straighten(ServerLevel level, TowerZoneData zone, Player player, BlockPos from, State s) {
        BlockPos at = player.blockPosition();
        if (TowerClimbGoal.needsOneWall(from.getX(), from.getZ(), at)) return from;
        double limit = zone.distanceToCurrentPlatform(player, from.getX(), from.getZ()) + SAME_DISTANCE;
        List<BlockPos> frontier = List.of(from);
        Set<BlockPos> seen = new HashSet<>(frontier);
        for (int depth = 0; depth < SIDE_STEPS && !frontier.isEmpty(); depth++) {
            List<BlockPos> next = new ArrayList<>();
            for (BlockPos cell : frontier) {
                for (Direction dir : Direction.Plane.HORIZONTAL) {
                    BlockPos step = walkStep(level, cell, dir);
                    if (step == null || !seen.add(step) || zone.isColumnInsideFootprint(step.getX(), step.getZ())
                            || zone.distanceToCurrentPlatform(player, step.getX(), step.getZ()) > limit) {
                        continue;
                    }
                    if (TowerClimbGoal.needsOneWall(step.getX(), step.getZ(), at) && usable(level, step, s))
                        return step;
                    next.add(step);
                }
            }
            frontier = next;
        }
        return from;
    }

    // сусідня клітинка, куди можна ступити: рівно, на 1 вгору (є місце для стрибка) або на 1 вниз
    private static BlockPos walkStep(ServerLevel level, BlockPos from, Direction dir) {
        BlockPos side = from.relative(dir);
        if (isStandable(level, side)) return side;
        if (isStandable(level, side.above()) && !level.getBlockState(from.above(2)).isSolid()) return side.above();
        if (isStandable(level, side.below()) && !level.getBlockState(side.above()).isSolid()) return side.below();
        return null;
    }

    private static boolean usable(ServerLevel level, BlockPos cell, State s) {
        if (s.bad.contains(PlatformScanner.key(cell.getX(), cell.getZ())) || !isStandable(level, cell)) return false;
        TemporaryBlockData own = TemporaryBlockData.get(level);
        for (int dy = 0; dy < SHAFT_CHECK; dy++) {
            if (own.isTracked(cell.above(dy))) return false;
        }
        return true;
    }

    // клітинка ніг у колонці (x,z), найближча за висотою до refY, або null (порожнеча)
    private static BlockPos standingSpot(ServerLevel level, int x, int z, int refY) {
        for (int d = 0; d <= SPOT_SCAN; d++) {
            BlockPos low = new BlockPos(x, refY - d, z);
            if (isStandable(level, low)) return low;
            BlockPos high = new BlockPos(x, refY + d, z);
            if (isStandable(level, high)) return high;
        }
        return null;
    }

    private static boolean isStandable(ServerLevel level, BlockPos feet) {
        return level.getBlockState(feet.below()).isSolid() && !level.getBlockState(feet).isSolid()
                && !level.getBlockState(feet.above()).isSolid() && level.getFluidState(feet).isEmpty();
    }

    // чи гравець уже дістається пішки або паркуром без вежі
    private static boolean playerReachable(Mob mob, BlockPos target) {
        Path path = searchAside(mob, Set.of(target), (float) mob.getAttributeValue(Attributes.FOLLOW_RANGE));
        return path != null && path.canReach()
                && (target.getY() - mob.getY() < EnemyBreak_N_BuildUtils.CLIMB_HEIGHT_THRESHOLD
                || TerraformRules.isReasonableWalk(path.getNodeCount(),
                Math.hypot(target.getX() + 0.5 - mob.getX(), target.getZ() + 0.5 - mob.getZ())));
    }

    /**
     * Пошук власним PathFinder-ом (той самий пасфайндинг із паркуром). Навігатор моба не чіпаємо: ваніль віддає його наявний
     * шлях замість нового, поки ціль та сама, і запам'ятовує останню пораховану ціль.
     */
    static Path searchAside(Mob mob, Set<BlockPos> targets, float range) {
        State s = state(mob);
        if (s.finder == null) {
            ShapeAwareNodeEvaluator evaluator = mob.getNavigation() instanceof GapJumpPathNavigation
                    ? new GapJumpNodeEvaluator() : new ShapeAwareNodeEvaluator();
            evaluator.setCanPassDoors(true);
            s.finder = new ShapePathFinder(evaluator, Mth.floor(mob.getAttributeValue(Attributes.FOLLOW_RANGE) * 16.0));
        }
        BlockPos at = mob.blockPosition();
        int r = (int) range + 8;
        PathNavigationRegion region = new PathNavigationRegion(mob.level(), at.offset(-r, -r, -r), at.offset(r, r, r));
        return s.finder.findPath(region, mob, targets, range, 0, 1.0F);
    }

    private enum Phase {IDLE, WALKING, READY, BUILDING}

    private static final class State {
        final Set<Long> bad = new HashSet<>(); // колонки, куди не дійшли або де вежа не вийшла
        final TerraformRules.StallDetector stall = new TerraformRules.StallDetector();
        Phase phase = Phase.IDLE;
        BlockPos point;          // null у READY - точки нема, вежа вибирає по-старому
        Path path;               // шлях до точки, яким зараз веде навігатор
        int since;
        int nextSelectTick;
        int lastCheckTick;
        BlockPos checkedTarget;  // клітинка гравця на останній перевірці досяжності
        int nextRepathTick;
        boolean onlyHere;        // останній вибір: кращого за місце під ногами нема
        PathFinder finder;
    }
}
