package com.example.examplemod.Enemy.EnemyBehavior.EnemyBreak_N_Build;

import com.example.examplemod.Config;
import com.example.examplemod.Enemy.EnemyMovement.Run_N_Jump.GapJumpRays;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;

import java.util.*;

/**
 * Сканує площу, на якій стоїть гравець: НЕ сітка з фіксованим кроком (могла б пропустити стовп,
 * що стоїть не на її клітинках), а BFS від блока під ногами гравця. З кожної знайденої колонки перевіряються ВСІ колонки,
 * куди гравець може дострибнути з розривом до {@code maxGapBlocks} - прямо й по діагоналі (правило дальності те саме, що
 * в графі шляхів моба, див. {@link #jumpOffsets}); знайдена опора вважається з'єднаною, і BFS іде вже звідти. Обмежено {@code scanRadius} блоків ВІД
 * САМОГО ГРАВЦЯ (не від поточної клітинки фронту) — інакше ланцюжок дозволених розривів міг би
 * "виповзти" далеко за задуманий ліміт.
 * <p>
 * Побічний продукт того самого проходу — пошук повністю суцільного (без жодного розриву,
 * абсолютно рівного) квадрата будь-де у відсканованій площі. Історично й далі зветься "7x7" у
 * коді ({@link #find7x7Center}, {@code full7x7Center} тощо), але фактичний розмір з
 * {@link Config#TOWER_ZONE_FLAT_PATCH_RADIUS} за замовчуванням МЕНШИЙ (3x3) — див. коментар тієї
 * константи.
 */
final class PlatformScanner {

    private PlatformScanner() {
    }

    private static final int WALK_RADIUS = 48;
    private static final int WALK_MAX_COLUMNS = 400; // на відкритій рівнині це коло ~11 бл - менше за звичайний скан

    static Result scan(ServerLevel level, BlockPos playerStandingPos, int scanRadius, int maxGapBlocks) {
        Map<Long, Integer> columns = new HashMap<>();
        Set<Long> visited = new HashSet<>();
        Deque<BlockPos> frontier = new ArrayDeque<>();

        long startKey = key(playerStandingPos.getX(), playerStandingPos.getZ());
        columns.put(startKey, playerStandingPos.getY());
        visited.add(startKey);
        frontier.add(playerStandingPos);

        List<int[]> offsets = jumpOffsets(maxGapBlocks);
        // Порожні колонки перевіряються з багатьох сусідів - пам'ятаємо їх (x, висота відліку, z), щоб не читати світ повторно.
        Set<BlockPos> nothingThere = new HashSet<>();

        while (!frontier.isEmpty()) {
            BlockPos current = frontier.poll();

            for (int[] offset : offsets) {
                int cx = current.getX() + offset[0];
                int cz = current.getZ() + offset[1];

                if (outsideRadius(playerStandingPos, cx, cz, scanRadius)) continue;

                long candidateKey = key(cx, cz);
                if (visited.contains(candidateKey)) continue; // вже дісталися сюди іншим шляхом

                BlockPos probe = new BlockPos(cx, current.getY(), cz);
                if (nothingThere.contains(probe)) continue;

                Integer surfaceY = findStandableY(level, cx, cz, current.getY());
                if (surfaceY == null) {
                    nothingThere.add(probe);
                    continue;
                }
                columns.put(candidateKey, surfaceY);
                visited.add(candidateKey);
                frontier.add(new BlockPos(cx, surfaceY, cz));
            }
        }

        BlockPos full7x7 = find7x7Center(columns, playerStandingPos);
        // v35: вся пішохідна площа гравця (довга дорога - теж): туди він дійде, тож вона в зоні й туди ж цілить моб
        Map<Long, Integer> walk = walkArea(level, playerStandingPos);
        walk.forEach(columns::putIfAbsent);
        return new Result(columns, full7x7, walk);
    }

    /**
     * v35: куди від гравця можна дійти ПІШКИ: крок по сторонах із перепадом до 1 блока, не через паркани й мури (їх верх вище
     * за клітинку). Ширина обходу обмежена {@link #WALK_MAX_COLUMNS}.
     */
    private static Map<Long, Integer> walkArea(ServerLevel level, BlockPos start) {
        Map<Long, Integer> walk = new HashMap<>();
        Deque<BlockPos> frontier = new ArrayDeque<>();
        walk.put(key(start.getX(), start.getZ()), start.getY());
        frontier.add(start);
        while (!frontier.isEmpty() && walk.size() < WALK_MAX_COLUMNS) {
            BlockPos current = frontier.poll();
            for (Direction dir : Direction.Plane.HORIZONTAL) {
                int x = current.getX() + dir.getStepX();
                int z = current.getZ() + dir.getStepZ();
                if (walk.containsKey(key(x, z)) || outsideRadius(start, x, z, WALK_RADIUS)) continue;
                Integer y = findStandableY(level, x, z, current.getY());
                if (y == null || Math.abs(y - current.getY()) > 1) continue;
                BlockPos support = new BlockPos(x, y - 1, z);
                if (level.getBlockState(support).getCollisionShape(level, support).max(Direction.Axis.Y) > 1.0D)
                    continue;
                walk.put(key(x, z), y);
                frontier.add(new BlockPos(x, y, z));
            }
        }
        return walk;
    }

    /**
     * Усі зсуви (dx, dz), куди гравець дострибне з розривом до {@code maxGapBlocks}: по прямій це 1..maxGapBlocks+1, по
     * діагоналі - менше. Правило те саме, що в графі шляхів моба ({@link GapJumpRays}). Відсортовані від ближчих.
     */
    private static List<int[]> jumpOffsets(int maxGapBlocks) {
        double reach = GapJumpRays.maxFlight(maxGapBlocks);
        int span = maxGapBlocks + 1;
        List<int[]> offsets = new ArrayList<>();
        for (int dx = -span; dx <= span; dx++) {
            for (int dz = -span; dz <= span; dz++) {
                if ((dx != 0 || dz != 0) && GapJumpRays.flightDistance(Math.abs(dx), Math.abs(dz)) <= reach) {
                    offsets.add(new int[]{dx, dz});
                }
            }
        }
        offsets.sort(Comparator.comparingInt(o -> o[0] * o[0] + o[1] * o[1]));
        return offsets;
    }

    private static boolean outsideRadius(BlockPos center, int x, int z, int radius) {
        long dx = x - center.getX();
        long dz = z - center.getZ();
        return dx * dx + dz * dz > (long) radius * radius;
    }

    /**
     * Шукає найближчу (до nearY) висоту стояння в (x,z): суцільний блок під ногами і 2 прохідні
     * блоки над ним (ноги+голова) — той самий критерій, що й isPassableColumn у
     * {@link EnemyBreak_N_BuildUtils}, тільки параметризований по Y, а не прив'язаний до однієї
     * конкретної позиції. Порядок перебору {0,1,-1,2,-2} — спершу шукаємо рівно на тій самій
     * висоті, звідки прийшли, тоді на 1 вище/нижче тощо (легкі сходинки/нерівності платформи).
     */
    private static Integer findStandableY(ServerLevel level, int x, int z, int nearY) {
        int[] offsets = {0, 1, -1, 2, -2};
        for (int dy : offsets) {
            int standY = nearY + dy;
            BlockPos below = new BlockPos(x, standY - 1, z);
            BlockPos feet = new BlockPos(x, standY, z);
            BlockPos head = new BlockPos(x, standY + 1, z);
            if (level.getBlockState(below).isSolid()
                    && !level.getBlockState(feet).isSolid()
                    && !level.getBlockState(head).isSolid()) {
                return standY;
            }
        }
        return null;
    }

    private static BlockPos find7x7Center(Map<Long, Integer> columns, BlockPos preferNearestTo) {
        BlockPos best = null;
        long bestDistSq = Long.MAX_VALUE;

        for (Map.Entry<Long, Integer> entry : columns.entrySet()) {
            int cx = unpackX(entry.getKey());
            int cz = unpackZ(entry.getKey());
            int centerY = entry.getValue();

            if (!isFull7x7(columns, cx, cz, centerY)) continue;

            long dx = cx - preferNearestTo.getX();
            long dz = cz - preferNearestTo.getZ();
            long distSq = dx * dx + dz * dz;
            if (distSq < bestDistSq) {
                bestDistSq = distSq;
                best = new BlockPos(cx, centerY, cz);
            }
        }
        return best;
    }

    /**
     * Повністю суцільний (жодного розриву) і абсолютно РІВНИЙ (та сама висота) квадрат — розмір
     * керується {@link Config#TOWER_ZONE_FLAT_PATCH_RADIUS} (за замовчуванням радіус 1 = 3x3, не
     * 7x7 — див. коментар константи: ЖИВИЙ ТЕСТ показав, що вимога рівно 7x7 без жодного розриву
     * на реальних площадках гравця майже ніколи не справджується, і "короткий" шлях у
     * {@code TowerClimbGoal} (TO_7X7/CROSS_AND_DIG) просто ніколи не отримує керування).
     */
    private static boolean isFull7x7(Map<Long, Integer> columns, int cx, int cz, int y) {
        int radius = Config.TOWER_ZONE_FLAT_PATCH_RADIUS.get();
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                Integer colY = columns.get(key(cx + dx, cz + dz));
                if (colY == null || colY != y) return false;
            }
        }
        return true;
    }

    static long key(int x, int z) {
        return ((long) x << 32) ^ (z & 0xFFFFFFFFL);
    }

    static int unpackX(long key) {
        return (int) (key >> 32);
    }

    static int unpackZ(long key) {
        return (int) key;
    }

    record Result(Map<Long, Integer> columns, BlockPos full7x7Center, Map<Long, Integer> walk) {
    }
}