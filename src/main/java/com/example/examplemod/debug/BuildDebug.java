package com.example.examplemod.debug;

import com.example.examplemod.Config;
import com.example.examplemod.Enemy.EnemyBehavior.EnemyBreak_N_Build.EnemyBreak_N_BuildUtils;
import com.example.examplemod.Enemy.EnemyBehavior.EnemyBreak_N_Build.PlaceReason;
import com.example.examplemod.Enemy.EnemyBehavior.EnemyBreak_N_Build.TowerZoneData;
import com.example.examplemod.Enemy.EnemyBehavior.EnemyPursuit_N_Search.PursuitBehavior.PursuitEnemyBehavior;
import com.example.examplemod.Enemy.EnemyMovement.Run_N_Jump.GapJumpAssistGoal;
import com.example.examplemod.debug.DebugLog.Cat;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.*;
import java.util.function.Supplier;

/**
 * v30 (ДЕБАГ Break_N_Build): центральний API логування будівництва/копання/вежі в ТОЙ САМИЙ файл
 * {@code logs/betterenemiesai-debug.log}, що й паркур ({@link DebugLog}). Один файл - один час: рядки паркуру
 * ({@code [JUMP]}, {@code [FALL]}...) і будівництва ({@code [TOWER]}, {@code [PLACE]}, {@code [GOALS]}...) лежать
 * впереміш у порядку подій, а кожен рядок моба несе {@code t=} (tickCount моба) і {@code gt=} (ігровий час світу) -
 * за {@code gt} їх можна однозначно відсортувати й зіставити.
 * <p>
 * <b>Правила, які тут дотримано:</b>
 * <ul>
 *   <li><b>Лише читання.</b> Жоден метод тут не викликає того, що змінює стан гри (кеш шляху, трекери, світ). Дебаг не
 *       має права змінювати поведінку мобів - інакше баг неможливо відтворити.</li>
 *   <li><b>Не падає.</b> Кожен публічний метод обгорнутий у {@code try/catch (Throwable)}: помилка дебагу = один
 *       рядок {@code [SYSTEM]}, а не вилітання сервера.</li>
 *   <li><b>Дешево, коли вимкнено.</b> Рядки будуються ліниво ({@link Supplier}); перша перевірка - {@link DebugLog#on}.</li>
 *   <li><b>Нічого не губиться, але й не спамить.</b> Повторювані рішення (відмова ставити блок щотіку, canUse щотіку)
 *       логуються за зміною підпису + нагадування раз на N тіків, із лічильником пропущених однакових викликів.</li>
 * </ul>
 */
public final class BuildDebug {

    private static final Map<Mob, Map<String, Memo>> MEMOS = new WeakHashMap<>();

    // ------------------------------------------------------------------------------------------
    // Гейти
    // ------------------------------------------------------------------------------------------
    private static final Map<String, String> GLOBAL_SIGS = new HashMap<>();
    private static final Map<Mob, Boolean> OPERATE = new WeakHashMap<>();

    // ------------------------------------------------------------------------------------------
    // Форматування (спільне для всіх debug-класів Break_N_Build)
    // ------------------------------------------------------------------------------------------
    private static final Map<Mob, Map<String, CanUseRec>> CANUSE = new WeakHashMap<>();
    private static final Map<Mob, Map<String, Integer>> STARTED = new WeakHashMap<>();
    private static final Map<Mob, int[]> PACE = new WeakHashMap<>();
    private static final Map<Mob, Integer> PROGRESS = new WeakHashMap<>();
    /**
     * Номер ротації файла, на якій конфіг уже записано (після ротації запишемо знову, бо початок файла зник).
     */
    private static volatile int configLoggedAtRotation = -1;

    private BuildDebug() {
    }

    /**
     * Чи ввімкнена взагалі група Break_N_Build (головний вимикач + {@code debugBuild}).
     */
    public static boolean on() {
        return DebugLog.on(Cat.BUILD);
    }

    /**
     * Чи ввімкнені ASCII-карти зони.
     */
    public static boolean mapsOn() {
        return DebugLog.on(Cat.ZONE) && DebugLog.buildMapsOn();
    }

    public static String f(double d) {
        return String.format(Locale.ROOT, "%.3f", d);
    }

    public static String f2(double d) {
        return String.format(Locale.ROOT, "%.2f", d);
    }

    public static String p(BlockPos pos) {
        return pos == null ? "null" : "(" + pos.getX() + "," + pos.getY() + "," + pos.getZ() + ")";
    }

    public static String v(Vec3 vec) {
        return vec == null ? "null" : "(" + f(vec.x) + "," + f(vec.y) + "," + f(vec.z) + ")";
    }

    public static String st(BlockState state) {
        return state == null ? "null" : MobDebug.stateName(state);
    }

    // ------------------------------------------------------------------------------------------
    // Примітиви: подія, зміна підпису
    // ------------------------------------------------------------------------------------------

    public static String blockId(BlockState state) {
        return state == null ? "null" : BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath();
    }

    public static String cell(Level level, BlockPos pos) {
        return p(pos) + " " + st(level.getBlockState(pos));
    }

    public static String ticksText(long ticks) {
        return ticks + "т(" + f2(ticks / 20.0) + "с)";
    }

    /**
     * Символ клітинки для карт: {@code #} суцільний (як бачить будівельник - {@code isSolid()}), {@code .} повітря,
     * {@code ~} рідина, {@code o} інше (квіти, рейки, плити тощо).
     */
    public static char sym(Level level, BlockPos pos) {
        BlockState s = level.getBlockState(pos);
        if (s.isSolid()) {
            return '#';
        }
        if (s.isAir()) {
            return '.';
        }
        if (!s.getFluidState().isEmpty()) {
            return '~';
        }
        return 'o';
    }

    /**
     * Шість сусідів клітинки так, як їх бачить умова опори {@code hasAdjacentSolid}.
     */
    public static String adj(Level level, BlockPos pos) {
        return "вниз=" + sym(level, pos.below()) + " вгору=" + sym(level, pos.above()) + " N=" + sym(level, pos.north())
                + " S=" + sym(level, pos.south()) + " E=" + sym(level, pos.east()) + " W=" + sym(level, pos.west());
    }

    /**
     * Стан тіла моба одним рядком: де він, у якій клітинці «ноги» (за {@code feetCell}), чи на землі, швидкість.
     */
    public static String mobBrief(Mob mob) {
        return "моб: поз=" + v(mob.position()) + " ноги=" + p(EnemyBreak_N_BuildUtils.feetCell(mob))
                + " blockPos=" + p(mob.blockPosition()) + " земля=" + mob.onGround() + " v=" + v(mob.getDeltaMovement())
                + " спринт=" + mob.isSprinting() + " падіння=" + f2(mob.fallDistance);
    }

    public static String verdictText(Boolean verdict) {
        return verdict == null ? "нема_запису" : String.valueOf(verdict);
    }

    /**
     * Усі «передумови» роботи системи одним рядком (спільне для переходів цілей і знімків). Лише читання.
     */
    public static String predicates(Mob mob) {
        boolean griefing = mob.level() instanceof ServerLevel sl && sl.getGameRules().getBoolean(GameRules.RULE_MOBGRIEFING);
        return "терраформінг=" + Config.ENABLE_MOB_TERRAFORMING.get() + " mobGriefing=" + griefing
                + " memoryChasing=" + PursuitEnemyBehavior.isMemoryChasing(mob)
                + " liveChasing=" + PursuitEnemyBehavior.isLiveChasing(mob)
                + " searching=" + PursuitEnemyBehavior.isSearchModeActive(mob)
                + " паркур(активний/нещодавно/політ_за_планом)=" + GapJumpAssistGoal.isActive(mob) + "/"
                + EnemyBreak_N_BuildUtils.isParkourBusy(mob) + "/" + GapJumpAssistGoal.isFlightOnTrack(mob)
                + " вердикт_заблоковано(шлях/навігація)=" + verdictText(EnemyBreak_N_BuildUtils.debugPathVerdict(mob))
                + "/" + verdictText(EnemyBreak_N_BuildUtils.debugNavVerdict(mob));
    }

    private static void fail(String where, Throwable t) {
        if (DebugLog.throttle("buildDebug-error|" + where, 5000L)) {
            DebugLog.log(Cat.SYSTEM, "!! помилка BuildDebug." + where + ": " + t);
        }
    }

    /**
     * Проста подія без тротлінгу: {@code [КАТ] моб t= gt= | НАЗВА | деталі}. {@code mob} може бути {@code null}.
     */
    public static void event(Cat cat, Mob mob, String name, Supplier<String> detail) {
        if (!DebugLog.on(cat)) {
            return;
        }
        try {
            configOnce();
            String text = detail == null ? name : name + " | " + detail.get();
            if (mob == null) {
                DebugLog.log(cat, text);
            } else {
                DebugLog.log(cat, mob, text);
            }
        } catch (Throwable t) {
            fail("event", t);
        }
    }

    // ------------------------------------------------------------------------------------------
    // Конфіг на початку сесії
    // ------------------------------------------------------------------------------------------

    /**
     * Подія без моба (зони, тимчасові блоки, хазарди).
     */
    public static void log(Cat cat, String name, Supplier<String> detail) {
        event(cat, null, name, detail);
    }

    /**
     * Лог «за зміною»: рядок пишеться, коли {@code sig} відрізняється від минулого для (моб, ключ), АБО минуло
     * {@code everyTicks} тіків від минулого запису (нагадування; 0 - без нагадувань). Пропущені однакові виклики
     * рахуються й виводяться в наступному рядку - тож видно, СКІЛЬКИ разів рішення повторювалось.
     */
    public static void change(Cat cat, Mob mob, String key, String sig, int everyTicks, Supplier<String> msg) {
        if (mob == null || !DebugLog.on(cat)) {
            return;
        }
        try {
            Map<String, Memo> per = MEMOS.computeIfAbsent(mob, k -> new HashMap<>());
            if (per.size() > 256) {
                per.clear(); // ключі з координатами можуть рости - запобіжник
            }
            Memo m = per.computeIfAbsent(key, k -> new Memo());
            int now = mob.tickCount;
            boolean changed = !sig.equals(m.sig);
            boolean due = everyTicks > 0 && now - m.lastLogTick >= everyTicks;
            if (!changed && !due) {
                m.suppressed++;
                return;
            }
            int skipped = m.suppressed;
            m.sig = sig;
            m.suppressed = 0;
            m.lastLogTick = now;
            configOnce();
            DebugLog.log(cat, mob, msg.get() + (changed ? "" : " (без змін, нагадування)")
                    + (skipped > 0 ? " [+" + skipped + " однакових викликів пропущено]" : ""));
        } catch (Throwable t) {
            fail("change", t);
        }
    }

    // ------------------------------------------------------------------------------------------
    // canOperate і облік canUse цілей (для відповіді на питання «чому ціль не стартувала»)
    // ------------------------------------------------------------------------------------------

    /**
     * Те саме, що {@link #change}, але без моба (зони, тимчасові блоки): за зміною підпису або раз на {@code everyMs} мс.
     */
    public static void changeGlobal(Cat cat, String key, String sig, long everyMs, Supplier<String> msg) {
        if (!DebugLog.on(cat)) {
            return;
        }
        try {
            if (GLOBAL_SIGS.size() > 512) {
                GLOBAL_SIGS.clear();
            }
            String old = GLOBAL_SIGS.put(key, sig);
            boolean changed = !sig.equals(old);
            if (!changed && !DebugLog.throttle("bd-g|" + key, everyMs)) {
                return;
            }
            configOnce();
            DebugLog.log(cat, msg.get() + (changed ? "" : " (без змін, нагадування)"));
        } catch (Throwable t) {
            fail("changeGlobal", t);
        }
    }

    /**
     * Багаторядковий блок (знімок, карта): минає ліміт частоти, пишеться одним шматком.
     */
    public static void block(String text) {
        try {
            DebugLog.forceBlock(text);
        } catch (Throwable t) {
            fail("block", t);
        }
    }

    private static void configOnce() {
        int rotation = DebugLog.rotations();
        if (configLoggedAtRotation == rotation) {
            return;
        }
        try {
            String line = configLine();
            configLoggedAtRotation = rotation;
            DebugLog.log(Cat.SYSTEM, "[CONFIG Break_N_Build] " + line);
        } catch (RuntimeException configNotLoadedYet) {
            // конфіг ще не завантажений - спробуємо при наступній події
        }
    }

    /**
     * Усі налаштування, що впливають на будівництво/копання, одним рядком (для логу й знімків).
     */
    public static String configLine() {
        return "терраформінг=" + Config.ENABLE_MOB_TERRAFORMING.get()
                + " | блок_копання(overworld/nether/end)=" + Config.OVERWORLD_DIG_BLOCK.get() + "/"
                + Config.NETHER_DIG_BLOCK.get() + "/" + Config.END_DIG_BLOCK.get()
                + " | життя_блока=" + Config.PLACED_BLOCK_LIFETIME_SECONDS.get() + "с дроп_при_зломі_гравцем="
                + Config.PLACED_BLOCK_DROPS_WHEN_BROKEN.get()
                + " | затримки_постановки(звичайна/вежа/міст_мін/міст_макс)=" + Config.MOB_PLACE_DELAY_TICKS.get() + "/"
                + Config.TOWER_PLACE_DELAY_TICKS.get() + "/" + Config.BRIDGE_PLACE_DELAY_MIN_TICKS.get() + "/"
                + Config.BRIDGE_PLACE_DELAY_MAX_TICKS.get()
                + " | зона(радіус_скану/злиття_розривів/кеп_reach/рівний_майданчик)=" + Config.TOWER_ZONE_SCAN_RADIUS.get()
                + "/" + Config.TOWER_ZONE_GAP_MERGE_BLOCKS.get() + "/" + Config.TOWER_ZONE_REACH_CAP.get() + "/"
                + Config.TOWER_ZONE_FLAT_PATCH_RADIUS.get()
                + " | towerJumpFirst=" + Config.TOWER_JUMP_FIRST.get()
                + " | інтервал_перерахунку_недосяжного=" + Config.UNREACHABLE_RECOMPUTE_INTERVAL_TICKS.get() + "т"
                + " | клатч(1-ша/2-га/фінал)=" + Config.CLUTCH_FIRST_ATTEMPT_CHANCE.get() + "/"
                + Config.CLUTCH_SECOND_ATTEMPT_CHANCE.get() + "/" + Config.CLUTCH_FINAL_ATTEMPT_CHANCE.get()
                + " | пам'ять_хазардів=" + Config.PLAYER_HAZARD_MEMORY_SECONDS.get() + "с"
                + " | ledgeDescent=" + Config.LEDGE_DESCENT.get()
                + " | shapeAware=" + Config.ENABLE_SHAPE_AWARE_WALKING.get() + " customAI=" + Config.ENABLE_CUSTOM_AI.get()
                + " | debug(файл_МБ/сторож/покадровий_будівництва/карти/мобів_у_трасуванні)=" + Config.DEBUG_MAX_FILE_MB.get()
                + "/" + Config.DEBUG_WATCHDOG.get() + "/" + DebugLog.on(Cat.BUILD_TICK) + "/" + DebugLog.buildMapsOn() + "/"
                + DebugLog.buildTraceMobs();
    }

    /**
     * Викликається з {@code canOperate}: пише лише ЗМІНУ вердикту й причину (кожна ціль питає це щотіку).
     */
    public static void canOperate(Mob mob, boolean result) {
        if (mob == null || !DebugLog.on(Cat.GOALS)) {
            return;
        }
        try {
            Boolean prev = OPERATE.put(mob, result);
            if (prev != null && prev == result) {
                return;
            }
            configOnce();
            DebugLog.log(Cat.GOALS, mob, "canOperate " + (prev == null ? "перший виклик" : prev + " → " + result)
                    + " = " + result + " | " + predicates(mob));
        } catch (Throwable t) {
            fail("canOperate", t);
        }
    }

    /**
     * Фіксує результат {@code canUse()} цілі і причину. У лог іде зміна результату й нагадування раз на 40 тіків.
     */
    public static void goalCanUse(Mob mob, String goal, boolean result, String why) {
        if (mob == null || !DebugLog.on(Cat.GOALS)) {
            return;
        }
        try {
            Map<String, CanUseRec> per = CANUSE.computeIfAbsent(mob, k -> new HashMap<>());
            CanUseRec r = per.computeIfAbsent(goal, k -> new CanUseRec());
            r.result = result;
            r.tick = mob.tickCount;
            r.why = why == null ? "" : why;
            // нагадування раз на 40 тіків лише коли це справді цікаво (ціль може стартувати або шлях уже «заблокований»);
            // у спокійній погоні пишемо тільки ЗМІНУ результату - інакше орда дає десятки марних рядків на секунду
            int every = result || EnemyBreak_N_BuildUtils.debugBlockedTicks(mob) > 0 ? 40 : 0;
            change(Cat.GOALS, mob, "canUse|" + goal, String.valueOf(result), every,
                    () -> "canUse " + goal + " = " + result + " | " + r.why);
        } catch (Throwable t) {
            fail("goalCanUse", t);
        }
    }

    /**
     * Скільки тіків тому для цієї цілі востаннє викликали {@code canUse()} (великє число, якщо ще ні).
     */
    public static int canUseAge(Mob mob, String goal) {
        Map<String, CanUseRec> per = CANUSE.get(mob);
        CanUseRec r = per == null ? null : per.get(goal);
        return r == null ? Integer.MAX_VALUE / 2 : mob.tickCount - r.tick;
    }

    public static boolean lastCanUse(Mob mob, String goal) {
        Map<String, CanUseRec> per = CANUSE.get(mob);
        CanUseRec r = per == null ? null : per.get(goal);
        return r != null && r.result;
    }

    // ------------------------------------------------------------------------------------------
    // START / STOP цілей
    // ------------------------------------------------------------------------------------------

    /**
     * Усі останні результати {@code canUse()} наших цілей: {@code Ціль=true@2т тому(причина); ...}.
     */
    public static String canUseSummary(Mob mob) {
        Map<String, CanUseRec> per = CANUSE.get(mob);
        if (per == null || per.isEmpty()) {
            return "(canUse ще не викликався)";
        }
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, CanUseRec> e : per.entrySet()) {
            CanUseRec r = e.getValue();
            sb.append(e.getKey()).append('=').append(r.result).append('@').append(mob.tickCount - r.tick).append("т_тому");
            if (!r.why.isEmpty()) {
                sb.append('(').append(r.why).append(')');
            }
            sb.append("; ");
        }
        return sb.toString();
    }

    public static void goalStart(Mob mob, String goal, Supplier<String> detail) {
        if (mob == null || !DebugLog.on(Cat.GOALS)) {
            return;
        }
        try {
            STARTED.computeIfAbsent(mob, k -> new HashMap<>()).put(goal, mob.tickCount);
        } catch (Throwable t) {
            fail("goalStart", t);
        }
        event(Cat.GOALS, mob, "START " + goal, () -> "canUse: " + canUseSummary(mob)
                + (detail == null ? "" : " | " + detail.get()));
    }

    /**
     * @param stopWhy значення {@link BuildGoalDebug#debugStopWhy()} цілі ({@code "текст@тік"} або порожній рядок)
     */
    public static void goalStop(Mob mob, String goal, String stopWhy, Supplier<String> detail) {
        if (mob == null || !DebugLog.on(Cat.GOALS)) {
            return;
        }
        String lived = "?";
        try {
            Map<String, Integer> per = STARTED.get(mob);
            Integer started = per == null ? null : per.remove(goal);
            if (started != null) {
                lived = (mob.tickCount - started) + "т";
            }
        } catch (Throwable t) {
            fail("goalStop", t);
        }
        String livedText = lived;
        event(Cat.GOALS, mob, "STOP " + goal + " прожила=" + livedText, () -> "причина: " + stopReason(mob, stopWhy)
                + (detail == null ? "" : " | " + detail.get()));
    }

    /**
     * Розшифровка {@link BuildGoalDebug#debugStopWhy()}: якщо {@code canContinueToUse()==false} було САМЕ цього тіку -
     * ціль завершилась сама; інакше її перервали ззовні (ГоалSelector: вищий пріоритет або вимкнені прапорці).
     */
    public static String stopReason(Mob mob, String stopWhy) {
        if (stopWhy == null || stopWhy.isEmpty()) {
            return "невідома: canContinueToUse()==false не фіксувався (ймовірно перехоплено вищим пріоритетом - див. [GOALS] ПЕРЕХІД цього ж тіку)";
        }
        int at = stopWhy.lastIndexOf('@');
        String text = at >= 0 ? stopWhy.substring(0, at) : stopWhy;
        int tick = -1;
        if (at >= 0) {
            try {
                tick = Integer.parseInt(stopWhy.substring(at + 1));
            } catch (NumberFormatException e) {
                tick = -1;
            }
        }
        if (tick == mob.tickCount) {
            return "canContinueToUse()==false: " + text;
        }
        return "ПЕРЕРВАНО ЗЗОВНІ: цього тіку canContinueToUse() не повертало false (останнє було t=" + tick + ": " + text
                + "). Імовірно GoalSelector віддав прапорці цілі з вищим пріоритетом (див. [GOALS] ПЕРЕХІД цього ж тіку); "
                + "інші причини: вимкнено ШІ (noAI), смерть/вивантаження моба, зміна виміру";
    }

    // ------------------------------------------------------------------------------------------
    // Постановка і ламання блоків
    // ------------------------------------------------------------------------------------------

    /**
     * Фіксує, що моб зробив реальну роботу (поставив/зламав блок). Для детектора «цілі працюють, а прогресу нема».
     */
    public static void noteProgress(Mob mob) {
        if (mob != null) {
            PROGRESS.put(mob, mob.tickCount);
        }
    }

    public static int lastProgressTick(Mob mob) {
        Integer t = PROGRESS.get(mob);
        return t == null ? Integer.MIN_VALUE / 2 : t;
    }

    /**
     * Відмова за темпом (занадто рано після попереднього блока) - не пишеться окремим рядком (це норма щотіку),
     * а лише додається лічильником до наступного рядка {@code ПОСТАВЛЕНО}/{@code ВІДМОВА}.
     */
    public static void placePace(Mob mob, long now, long last, int need) {
        if (mob == null || !DebugLog.on(Cat.PLACE)) {
            return;
        }
        int[] c = PACE.computeIfAbsent(mob, k -> new int[3]);
        c[0]++;
        c[1] = (int) Math.min(Integer.MAX_VALUE, Math.max(0L, now - last));
        c[2] = need;
    }

    /**
     * Відмова поставити блок з КОДОМ причини (повтори стискаються: перший одразу, далі раз на 20 тіків із лічильником).
     */
    public static void placeRefused(Mob mob, PlaceReason reason, BlockPos pos, String code, Supplier<String> detail) {
        if (mob == null || !DebugLog.on(Cat.PLACE)) {
            return;
        }
        change(Cat.PLACE, mob, "refuse|" + reason + "|" + code, pos.asLong() + "|" + code, 20,
                () -> "ВІДМОВА[" + reason + "] " + code + " pos=" + p(pos) + pacePart(mob)
                        + (detail == null ? "" : " | " + detail.get()));
    }

    private static String pacePart(Mob mob) {
        int[] c = PACE.get(mob);
        return c == null ? "" : " (відхилено_за_темпом=" + c[0] + ")";
    }

    public static void placeDone(Mob mob, PlaceReason reason, BlockPos pos, BlockState before, BlockState placed,
                                 long now, long expireAt, int nextBridgeGap, Level level) {
        if (mob == null || !DebugLog.on(Cat.PLACE)) {
            return;
        }
        try {
            int[] c = PACE.remove(mob);
            String pace = c == null ? "перший_блок_цього_моба_або_без_відмов"
                    : "минуло=" + c[1] + "т потрібно=" + c[2] + "т відхилено_за_темпом=" + c[0];
            noteProgress(mob);
            configOnce();
            DebugLog.log(Cat.PLACE, mob, "ПОСТАВЛЕНО[" + reason + "] " + blockId(placed) + " pos=" + p(pos)
                    + " було=" + st(before) + " | " + mobBrief(mob) + " | темп: " + pace + " | опора: " + adj(level, pos)
                    + " | тимчасовий до gt=" + expireAt + " (через " + ticksText(expireAt - now) + ")"
                    + " | наступний_розрив_мосту=" + nextBridgeGap + "т"
                    + " | паркур: активний=" + GapJumpAssistGoal.isActive(mob) + " нещодавно="
                    + EnemyBreak_N_BuildUtils.isParkourBusy(mob));
        } catch (Throwable t) {
            fail("placeDone", t);
        }
    }

    public static void blockBroken(Mob mob, BlockPos pos, BlockState state, boolean ownTemporary, boolean stored,
                                   int storedStacks, int storedItems, Level level) {
        if (mob == null || !DebugLog.on(Cat.PLACE)) {
            return;
        }
        try {
            noteProgress(mob);
            configOnce();
            DebugLog.log(Cat.PLACE, mob, "ЗЛАМАНО pos=" + p(pos) + " блок=" + st(state) + " | власний_тимчасовий=" + ownTemporary
                    + " -> в_інвентар_моба=" + stored + (stored ? " (стеків=" + storedStacks + " предметів=" + storedItems + ")"
                    : ownTemporary ? " (власні блоки в інвентар не йдуть)" : "")
                    + " | " + mobBrief(mob) + " | сусіди: " + adj(level, pos));
        } catch (Throwable t) {
            fail("blockBroken", t);
        }
    }

    public static void towerStage(Mob mob, String from, String to, String why, Supplier<String> brief) {
        event(Cat.TOWER, mob, "СТАДІЯ " + from + " → " + to, () -> "причина: " + why
                + (brief == null ? "" : " | " + brief.get()));
    }

    /**
     * Яку клітинку {@code PursuitTargetResolver} віддав як ціль шляху і чому (за зміною гілки/цілі).
     */
    public static void target(Mob mob, String branch, BlockPos target, Supplier<String> detail) {
        if (mob == null || !DebugLog.on(Cat.PURSUIT)) {
            return;
        }
        // підпис - ЛИШЕ гілка вибору (не координата): інакше щокроку гравця по землі був би новий рядок на кожного моба орди
        change(Cat.PURSUIT, mob, "pathTarget", branch, 100,
                () -> "ЦІЛЬ-ШЛЯХУ гілка=" + branch + " -> " + p(target) + (detail == null ? "" : " | " + detail.get()));
    }

    // ------------------------------------------------------------------------------------------
    // Вежа / ціль шляху
    // ------------------------------------------------------------------------------------------

    /**
     * Погляд на реальну зону для {@link ZoneDebug}. Лише читання (через {@code debug*}-методи {@link TowerZoneData}).
     */
    public static ZoneDebug.View zoneView(TowerZoneData zone) {
        return new ZoneDebug.View() {
            @Override
            public boolean platform(int x, int z) {
                return zone.debugPlatformY(x, z) != null;
            }

            @Override
            public boolean buffer(int x, int z) {
                return zone.debugRoofAt(x, z) != null;
            }

            @Override
            public boolean exclusion(int x, int z) {
                return zone.isColumnInsideFootprint(x, z);
            }

            @Override
            public int[] bounds() {
                return zone.debugBounds();
            }
        };
    }

    private static void addMarker(List<ZoneDebug.Marker> list, BlockPos pos, char symbol, String label) {
        if (pos != null) {
            list.add(new ZoneDebug.Marker(pos.getX(), pos.getZ(), symbol, label));
        }
    }

    // ------------------------------------------------------------------------------------------
    // Зона гравця: карта
    // ------------------------------------------------------------------------------------------

    /**
     * Текст карти зони з накладками. Порядок маркерів = пріоритет на спільній клітинці; ПЕРШИЙ маркер - центр обрізання
     * для дуже великих зон.
     */
    public static String zoneMapText(TowerZoneData zone, BlockPos mobFeet, BlockPos playerFeet, BlockPos pillar,
                                     BlockPos sidestep, BlockPos flat7, BlockPos landing, BlockPos target) {
        List<ZoneDebug.Marker> markers = new ArrayList<>();
        addMarker(markers, playerFeet, '!', "гравець");
        addMarker(markers, mobFeet, '@', "моб");
        addMarker(markers, pillar, 'O', "колонка_стовпа");
        addMarker(markers, sidestep, 'S', "ціль_sidestep");
        addMarker(markers, landing, 'L', "посадка_моста");
        addMarker(markers, flat7, '7', "центр_рівного_майданчика");
        addMarker(markers, target, 'T', "ціль_будівельника/копача");
        return ZoneDebug.render(zone == null ? null : zoneView(zone), markers);
    }

    /**
     * Пише в лог зону (підсумок + карту) для моба: у ключові моменти рішень вежі.
     */
    public static void zoneMap(Mob mob, String why, TowerZoneData zone, BlockPos mobFeet, BlockPos playerFeet,
                               BlockPos pillar, BlockPos sidestep, BlockPos flat7, BlockPos landing, BlockPos target) {
        if (mob == null || zone == null || !mapsOn()) {
            return;
        }
        try {
            String header = "[ZONE] " + DebugLog.tag(mob) + " t=" + mob.tickCount + " gt=" + mob.level().getGameTime()
                    + " | КАРТА ЗОНИ (" + why + ") | " + zone.debugSummary() + "\n";
            block(header + zoneMapText(zone, mobFeet, playerFeet, pillar, sidestep, flat7, landing, target));
        } catch (Throwable t) {
            fail("zoneMap", t);
        }
    }

    private static final class Memo {
        String sig;
        int suppressed;
        int lastLogTick = Integer.MIN_VALUE / 2;
    }

    private static final class CanUseRec {
        boolean result;
        int tick = Integer.MIN_VALUE / 2;
        String why = "";
    }
}
