package com.example.examplemod.Enemy.EnemyMovement.Run_N_Jump;

import com.example.examplemod.Config;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Mob;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * v31: пам'ять невдалих ребер стрибка.
 * <p>
 * Лог показав: зомбі #5 тричі поспіль (19:25:09, 19:25:20, 19:25:32) планував той самий стрибок із вежі на гравця (діагональ 5x5,
 * 6.7-7.3 бл), і щоразу падав на 10 блоків, бо пам'яті про невдалий стрибок не було - A* знову будував те саме ребро.
 * Тут зберігається, ЗВІДКИ (клітинка відриву) і НА СКІЛЬКИ БЛОКІВ вдалося схибити: від цього краю на 30 с (за замовчуванням) заборонено
 * ребра такої самої або більшої дальності (з тим самим чи вищим приземленням). Ключ не прив'язаний до конкретної клітинки приземлення,
 * бо гравець рухається, і граф щоразу обирає сусідню клітинку того самого стрибка.
 * <p>
 * Заноситься в двох випадках: запобіжник виконавця відхилив стрибок ({@link GapJumpAssistGoal}), або стрибок фактично схибив.
 * Споживає {@link GapJumpNodeEvaluator#tryRay}. Термін - {@code jumpFailureMemoryTicks} (0 = пам'ять вимкнена).
 */
public final class JumpFailureMemory {
    /**
     * Запас на дальність: схибив стрибок на F - забороняємо й усі від цього ж краю на {@code F - FLIGHT_SLACK} і далі.
     */
    private static final double FLIGHT_SLACK = 0.25;
    /**
     * Скільки ребер пам'ятаємо на одного моба (старіші витісняються).
     */
    private static final int MAX_ENTRIES_PER_MOB = 16;
    private static final Map<Mob, List<Entry>> MEMORY = new WeakHashMap<>();

    private JumpFailureMemory() {
    }

    /**
     * Чи ввімкнена пам'ять (термін у конфігу більший за нуль).
     */
    public static boolean enabled() {
        return Config.JUMP_FAILURE_MEMORY_TICKS.get() > 0;
    }

    /**
     * Занести невдале ребро: стрибок з клітинки {@code edge} у клітинку {@code landing}.
     *
     * @return true, якщо запис додано або подовжено
     */
    public static boolean note(Mob mob, BlockPos edge, BlockPos landing) {
        if (mob == null || edge == null || landing == null) {
            return false;
        }
        int ttl = Config.JUMP_FAILURE_MEMORY_TICKS.get();
        if (ttl <= 0) {
            return false;
        }
        long now = mob.level().getGameTime();
        int dx = landing.getX() - edge.getX();
        int dz = landing.getZ() - edge.getZ();
        int dy = landing.getY() - edge.getY();
        double flight = GapJumpRays.flightDistance(dx, dz);
        List<Entry> list = MEMORY.computeIfAbsent(mob, k -> new ArrayList<>());
        list.removeIf(e -> e.until <= now);
        for (Entry e : list) {
            if (e.origin.equals(edge) && e.dy == dy && Math.abs(e.flight - flight) < 1.0E-6) {
                e.until = now + ttl; // той самий стрибок схибив знову - лише подовжуємо
                return true;
            }
        }
        list.add(new Entry(edge.immutable(), dy, flight, now + ttl));
        while (list.size() > MAX_ENTRIES_PER_MOB) {
            list.remove(0);
        }
        return true;
    }

    /**
     * Скільки активних записів у моба (для дебагу й для швидкого пропуску перевірки в графі).
     */
    public static int activeCount(Mob mob) {
        if (mob == null) {
            return 0;
        }
        List<Entry> list = MEMORY.get(mob);
        if (list == null || list.isEmpty()) {
            return 0;
        }
        long now = mob.level().getGameTime();
        int n = 0;
        for (Entry e : list) {
            if (e.until > now) {
                n++;
            }
        }
        return n;
    }

    /**
     * Чи заборонено ребро з клітинки {@code origin} на (dx, dy, dz) клітинок: від цього краю вже схибили стрибком такої самої або
     * більшої дальності з тим самим чи вищим приземленням.
     */
    public static boolean isBanned(Mob mob, BlockPos origin, int dx, int dz, int dy) {
        if (mob == null || origin == null) {
            return false;
        }
        List<Entry> list = MEMORY.get(mob);
        if (list == null || list.isEmpty()) {
            return false;
        }
        long now = mob.level().getGameTime();
        double flight = GapJumpRays.flightDistance(dx, dz);
        for (Entry e : list) {
            if (e.until > now && e.origin.equals(origin) && dy >= e.dy && flight >= e.flight - FLIGHT_SLACK) {
                return true;
            }
        }
        return false;
    }

    private static final class Entry {
        final BlockPos origin;
        final int dy;
        final double flight;
        long until;

        Entry(BlockPos origin, int dy, double flight, long until) {
            this.origin = origin;
            this.dy = dy;
            this.flight = flight;
            this.until = until;
        }
    }
}
