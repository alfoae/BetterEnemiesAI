package com.example.examplemod.debug;

import com.example.examplemod.BetterEnemiesAI;
import com.example.examplemod.Enemy.EnemyBehavior.EnemyBreak_N_Build.EnemyBreak_N_BuildUtils;
import com.example.examplemod.Enemy.EnemyBehavior.EnemyPursuit_N_Search.PursuitBehavior.PursuitEnemyBehavior;
import com.example.examplemod.debug.DebugLog.Cat;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.WrappedGoal;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

import java.util.*;

/**
 * v30 (ДЕБАГ Break_N_Build): ЩОТІКОВИЙ ТРАСУВАЛЬНИК зомбі - «чорна скринька» будівництва, копання, вежі й, головне,
 * ПРІОРИТЕТІВ цілей. Пише в той самий файл, що й паркур ({@link DebugLog}), тож перемикання «вежа → стрибок →
 * ближній бій» видно в одному часовому ряду.
 * <p>
 * Що саме він робить (усе - лише читання, жодного виклику, що змінює стан гри):
 * <ol>
 *   <li><b>[GOALS] ПЕРЕХІД</b> - щоразу, коли набір працюючих цілей моба змінився: хто зупинився, хто стартував, чи це
 *       «перехоплення» вищим пріоритетом (за пріоритетами й спільними прапорцями), чи ціль завершилась сама
 *       ({@code canContinueToUse()==false} із причиною), + усі передумови ({@code canOperate}, паркур, вердикти
 *       «заблоковано»).</li>
 *   <li><b>[PURSUIT] стан</b> - зміни CHASING / GOING_TO_LAST_SEEN / SEARCHING з позиціями моба й гравця.</li>
 *   <li><b>[TOWER]/[BUILD]/[DIG] ЗМІНА-СТАНУ</b> - КОЖНА зміна «стабільного» поля цілі (стадія, колонка стовпа, цілі,
 *       напрям стіни, проба стрибка...) у вигляді {@code поле: було → стало}.</li>
 *   <li><b>[BUILD_TICK] TICK</b> - покадровий рядок (позиція, швидкість, працюючі цілі, летючі таймери) для обмеженої
 *       кількості «у фокусі» мобів, а раз на секунду ще й повний зріз (цілі шляху, вердикти, трекери, кеш, темп).</li>
 *   <li><b>Детектори збоїв</b>: ФЛАП цілей (старт/стоп щотіку), ГОЛОДУВАННЯ ПРІОРИТЕТОМ (ціль хоче працювати, але
 *       прапорці тримає інша), НЕМАЄ ПРОГРЕСУ (цілі працюють, а ні блока, ні кроку).</li>
 * </ol>
 */
@EventBusSubscriber(modid = BetterEnemiesAI.MODID)
public final class BuildTrace {

    /**
     * Скільки тіків ще трасувати моба після того, як він перестав бути «цікавим».
     */
    private static final int RELEVANT_LINGER_TICKS = 100;
    private static final int SLOW_EVERY_TICKS = 20;
    private static final int FLAP_WINDOW_TICKS = 40;
    private static final int FLAP_MIN_STARTS = 4;
    private static final int FLAP_COOLDOWN_TICKS = 100;
    private static final int NO_PROGRESS_TICKS = 100;
    private static final int NO_PROGRESS_COOLDOWN_TICKS = 200;
    private static final int STARVE_AGE_TICKS = 6;
    private static final int STARVE_COOLDOWN_TICKS = 60;
    private static final int FOCUS_IDLE_TICKS = 100;
    private static final int INTERESTING_LINGER_TICKS = 40;

    private static final Map<Mob, TS> STATES = new WeakHashMap<>();
    /**
     * id мобів «у фокусі» покадрового трасування -> game time останнього тіку.
     */
    private static final Map<Integer, Long> FOCUS = new HashMap<>();

    private BuildTrace() {
    }

    @SubscribeEvent
    public static void onEntityTick(EntityTickEvent.Post event) {
        if (!(event.getEntity() instanceof Zombie mob)) {
            return;
        }
        if (mob.level().isClientSide()) {
            return;
        }
        if (!DebugLog.on(Cat.GOALS)) {
            return;
        }
        try {
            trace(mob);
        } catch (Throwable t) {
            if (DebugLog.throttle("buildTrace-error", 5000L)) {
                DebugLog.log(Cat.SYSTEM, "!! помилка BuildTrace: " + t);
            }
        }
    }

    /**
     * Форсує покадрове трасування цього моба (команда {@code /bedebug focus}).
     */
    public static void forceFocus(Mob mob) {
        FOCUS.put(mob.getId(), mob.level().getGameTime());
    }

    private static void trace(Zombie mob) {
        boolean chasing = PursuitEnemyBehavior.isMemoryChasing(mob);
        TS ts = STATES.get(mob);
        if (ts == null) {
            if (!chasing) {
                return; // нецікавий моб - майже нульова вартість
            }
            ts = new TS();
            STATES.put(mob, ts);
        }
        if (ts.noGoals) {
            return;
        }
        final int now = mob.tickCount;

        // 1) цілі: працюючі + наші
        List<WrappedGoal> all = new ArrayList<>(mob.goalSelector.getAvailableGoals());
        Map<String, Integer> running = new LinkedHashMap<>();
        List<WrappedGoal> ours = new ArrayList<>();
        Set<String> ourLabels = new HashSet<>();
        boolean ourRunning = false;
        for (WrappedGoal wg : all) {
            boolean isOurs = wg.getGoal() instanceof BuildGoalDebug;
            if (isOurs) {
                ours.add(wg);
                ourLabels.add(label(wg));
            }
            if (wg.isRunning()) {
                running.put(label(wg), wg.getPriority());
                if (isOurs) {
                    ourRunning = true;
                }
            }
        }
        if (ours.isEmpty()) {
            ts.noGoals = true; // Drowned та інші без цілей Break_N_Build
            return;
        }

        boolean relevant = chasing || ourRunning;
        if (relevant) {
            ts.lastRelevantTick = now;
        } else if (now - ts.lastRelevantTick > RELEVANT_LINGER_TICKS) {
            DebugLog.log(Cat.GOALS, mob, "ТРАСУВАННЯ-КІНЕЦЬ: моб не переслідує, наші цілі не працюють уже "
                    + RELEVANT_LINGER_TICKS + " тіків");
            STATES.remove(mob);
            FOCUS.remove(mob.getId());
            return;
        }

        // 2) перший раз: повний початковий стан
        if (ts.firstTrace) {
            ts.firstTrace = false;
            ts.prevFeet = EnemyBreak_N_BuildUtils.feetCell(mob);
            ts.lastFeetChangeTick = now;
            DebugLog.log(Cat.GOALS, mob, "ТРАСУВАННЯ-ПОЧАТОК | " + BuildDebug.mobBrief(mob) + " | цілі (прапорці/пріоритети): "
                    + goalsTable(all) + " | передумови: " + BuildDebug.predicates(mob));
        }

        // 3) зміна стану переслідування
        String pursuit = pursuitState(mob);
        if (!pursuit.equals(ts.prevPursuit)) {
            logPursuit(mob, ts.prevPursuit, pursuit);
            ts.prevPursuit = pursuit;
            ts.forceSlow = true;
        }

        // 4) перемикання цілей і пріоритети
        Set<String> started = new LinkedHashSet<>(running.keySet());
        started.removeAll(ts.prevRunning.keySet());
        Set<String> stopped = new LinkedHashSet<>(ts.prevRunning.keySet());
        stopped.removeAll(running.keySet());
        if (!started.isEmpty() || !stopped.isEmpty()) {
            logTransition(mob, all, running, started, stopped);
            ts.forceSlow = true;
            for (String s : started) {
                if (ourLabels.contains(s)) {
                    ts.startTicks.addLast(now);
                }
            }
            while (!ts.startTicks.isEmpty() && now - ts.startTicks.peekFirst() > FLAP_WINDOW_TICKS) {
                ts.startTicks.pollFirst();
            }
            if (ts.startTicks.size() >= FLAP_MIN_STARTS && now - ts.lastFlapLog >= FLAP_COOLDOWN_TICKS) {
                ts.lastFlapLog = now;
                DebugLog.log(Cat.GOALS, mob, "!! ФЛАП ЦІЛЕЙ: " + ts.startTicks.size() + " стартів наших цілей за "
                        + FLAP_WINDOW_TICKS + " тіків - цілі перемикаються занадто часто (перевір canUse/canContinueToUse та пріоритети) | працює: "
                        + runningText(running) + " | canUse: " + BuildDebug.canUseSummary(mob));
            }
        }
        ts.prevRunning.clear();
        ts.prevRunning.putAll(running);

        // 5) зміни стабільних полів цілей
        for (WrappedGoal wg : ours) {
            diffFields(mob, ts, wg);
        }

        // 6) прогрес клітинки ніг
        BlockPos feet = EnemyBreak_N_BuildUtils.feetCell(mob);
        if (ts.prevFeet == null || !ts.prevFeet.equals(feet)) {
            ts.lastFeetChangeTick = now;
            ts.prevFeet = feet;
        }

        // 7) детектори збоїв
        if (relevant) {
            detectStarvation(mob, ts, all, ours, running, now);
        }
        if (ourRunning) {
            detectNoProgress(mob, ts, running, now);
        }

        // 8) покадровий рядок
        Boolean pv = EnemyBreak_N_BuildUtils.debugPathVerdict(mob);
        Boolean nv = EnemyBreak_N_BuildUtils.debugNavVerdict(mob);
        boolean interesting = ourRunning || EnemyBreak_N_BuildUtils.debugBlockedTicks(mob) > 0
                || Boolean.TRUE.equals(pv) || Boolean.TRUE.equals(nv) || EnemyBreak_N_BuildUtils.isParkourBusy(mob);
        if (interesting) {
            ts.lastInterestingTick = now;
        }
        if (DebugLog.on(Cat.BUILD_TICK) && relevant && now - ts.lastInterestingTick <= INTERESTING_LINGER_TICKS && focus(mob)) {
            StringBuilder line = new StringBuilder(fastLine(mob, running, ours));
            if (ts.forceSlow || now - ts.lastSlowTick >= SLOW_EVERY_TICKS) {
                ts.forceSlow = false;
                ts.lastSlowTick = now;
                line.append(" || ").append(slowLine(mob, ours));
            }
            DebugLog.log(Cat.BUILD_TICK, mob, line.toString());
        }
    }

    // ------------------------------------------------------------------------------------------
    // Основний цикл
    // ------------------------------------------------------------------------------------------

    static String shortName(Goal g) {
        String n = g.getClass().getSimpleName();
        return n.isEmpty() ? g.getClass().getName() : n;
    }

    // ------------------------------------------------------------------------------------------
    // Цілі, назви, таблиці
    // ------------------------------------------------------------------------------------------

    private static String label(WrappedGoal wg) {
        return "[" + wg.getPriority() + "]" + shortName(wg.getGoal());
    }

    private static String runningText(Map<String, Integer> running) {
        if (running.isEmpty()) {
            return "(жодна)";
        }
        return String.join(" ", running.keySet());
    }

    /**
     * Таблиця всіх цілей моба за пріоритетом: {@code *} працює, прапорці, чи можна її перехопити.
     */
    public static String goalsTable(List<WrappedGoal> all) {
        List<WrappedGoal> sorted = new ArrayList<>(all);
        sorted.sort(Comparator.comparingInt(WrappedGoal::getPriority));
        StringBuilder sb = new StringBuilder();
        for (WrappedGoal wg : sorted) {
            sb.append(wg.isRunning() ? "*" : "").append(label(wg)).append(wg.getFlags()).append(wg.getGoal().isInterruptable() ? "" : "(НЕпереривна)").append("; ");
        }
        return sb.toString();
    }

    public static String goalsTable(Mob mob) {
        return goalsTable(new ArrayList<>(mob.goalSelector.getAvailableGoals()));
    }

    public static String pursuitState(Mob mob) {
        if (PursuitEnemyBehavior.isLiveChasing(mob)) {
            return "CHASING";
        }
        if (PursuitEnemyBehavior.isSearchModeActive(mob)) {
            return "SEARCHING";
        }
        if (PursuitEnemyBehavior.isMemoryChasing(mob)) {
            return "GOING_TO_LAST_SEEN";
        }
        return "НЕ_ПЕРЕСЛІДУЄ";
    }

    private static Cat catFor(String goalName) {
        if (goalName.startsWith("Tower")) {
            return Cat.TOWER;
        }
        if (goalName.startsWith("Dig")) {
            return Cat.DIG;
        }
        return Cat.BUILD;
    }

    private static void logPursuit(Zombie mob, String from, String to) {
        Vec3 chase = PursuitEnemyBehavior.getChasePosition(mob);
        Player player = PursuitEnemyBehavior.getTrackedPlayer(mob);
        StringBuilder sb = new StringBuilder("СТАН-ПЕРЕСЛІДУВАННЯ ").append(from.isEmpty() ? "(початок)" : from)
                .append(" → ").append(to).append(" | chasePos=").append(BuildDebug.v(chase));
        if (player != null) {
            sb.append(" | гравець=").append(BuildDebug.v(player.position())).append(" на_землі=").append(player.onGround())
                    .append(" відстань=").append(BuildDebug.f2(mob.distanceTo(player)))
                    .append(" Δy(гравець-моб)=").append(BuildDebug.f2(player.getY() - mob.getY()))
                    .append(" пряма_видимість=").append(mob.hasLineOfSight(player));
        } else {
            sb.append(" | гравець=null");
        }
        sb.append(" | followRange=").append(BuildDebug.f2(mob.getAttributeValue(Attributes.FOLLOW_RANGE)))
                .append(" | ").append(BuildDebug.mobBrief(mob));
        DebugLog.log(Cat.PURSUIT, mob, sb.toString());
    }

    // ------------------------------------------------------------------------------------------
    // Рядки логу
    // ------------------------------------------------------------------------------------------

    private static void logTransition(Zombie mob, List<WrappedGoal> all, Map<String, Integer> running,
                                      Set<String> started, Set<String> stopped) {
        Map<String, WrappedGoal> byLabel = new HashMap<>();
        for (WrappedGoal wg : all) {
            byLabel.put(label(wg), wg);
        }
        StringBuilder sb = new StringBuilder("ПЕРЕХІД");
        for (String s : stopped) {
            WrappedGoal ws = byLabel.get(s);
            sb.append(" | STOP ").append(s);
            if (ws != null) {
                sb.append(' ').append(ws.getFlags()).append(" переривна=").append(ws.getGoal().isInterruptable());
            }
            sb.append(" ← ").append(explainStop(mob, ws, started, byLabel));
        }
        for (String s : started) {
            WrappedGoal wt = byLabel.get(s);
            sb.append(" | START ").append(s);
            if (wt != null) {
                sb.append(' ').append(wt.getFlags());
            }
            if (wt != null && wt.getGoal() instanceof BuildGoalDebug) {
                sb.append(" ← наша ціль, canUse: ").append(BuildDebug.canUseSummary(mob));
            }
        }
        sb.append(" | працює_тепер: ").append(runningText(running))
                .append(" | передумови: ").append(BuildDebug.predicates(mob));
        DebugLog.log(Cat.GOALS, mob, sb.toString());
    }

    /**
     * Чому ціль зупинилась: перехоплена ціллю з вищим пріоритетом (менше число) і спільними прапорцями, чи завершилась
     * сама ({@code canContinueToUse()==false}, а для наших цілей - ще й із текстом причини).
     */
    private static String explainStop(Zombie mob, WrappedGoal ws, Set<String> started, Map<String, WrappedGoal> byLabel) {
        if (ws == null) {
            return "ціль зникла зі списку";
        }
        // v31: власна причина ПЕРШОЮ. Раніше "ПЕРЕХОПЛЕНО" шукалось першим, тож коли вежа завершилась САМА (canContinueToUse()==false цього ж
        // тіку), а в тому ж тіку стартувала ціль з вищим пріоритетом (BetterZombieGoalAi), лог хибно писав, що вежу перехопили.
        if (ws.getGoal() instanceof BuildGoalDebug ownDebug) {
            String own = BuildDebug.stopReason(mob, ownDebug.debugStopWhy());
            if (own.startsWith("canContinueToUse()==false")) {
                return own;
            }
        }
        for (String t : started) {
            WrappedGoal wt = byLabel.get(t);
            if (wt == null || wt.getPriority() >= ws.getPriority()) {
                continue;
            }
            Set<Goal.Flag> common = new HashSet<>(ws.getFlags());
            common.retainAll(wt.getFlags());
            if (!common.isEmpty()) {
                return "ПЕРЕХОПЛЕНО " + t + " (пріоритет " + wt.getPriority() + " < " + ws.getPriority()
                        + ", спільні прапорці " + common + ")";
            }
        }
        if (ws.getGoal() instanceof BuildGoalDebug bd) {
            return BuildDebug.stopReason(mob, bd.debugStopWhy());
        }
        return "завершилась сама (canContinueToUse()==false) або прапорці вимкнено; наша ціль цього тіку не фіксує причину";
    }

    private static void diffFields(Zombie mob, TS ts, WrappedGoal wg) {
        BuildGoalDebug bd = (BuildGoalDebug) wg.getGoal();
        String name = shortName(wg.getGoal());
        Map<String, String> cur = bd.debugStable();
        StringBuilder diff = null;
        for (Map.Entry<String, String> e : cur.entrySet()) {
            String key = name + "." + e.getKey();
            String old = ts.prevFields.put(key, e.getValue());
            if (old != null && !old.equals(e.getValue())) {
                if (diff == null) {
                    diff = new StringBuilder();
                }
                diff.append(e.getKey()).append(": ").append(old).append(" → ").append(e.getValue()).append("; ");
            }
        }
        if (diff != null) {
            ts.forceSlow = true;
            DebugLog.log(catFor(name), mob, "ЗМІНА-СТАНУ " + name + (wg.isRunning() ? "" : " (ціль не працює)") + " | " + diff
                    + "| " + BuildDebug.mobBrief(mob));
        }
    }

    private static String fastLine(Zombie mob, Map<String, Integer> running, List<WrappedGoal> ours) {
        StringBuilder sb = new StringBuilder("TICK ");
        sb.append("поз=").append(BuildDebug.v(mob.position()))
                .append(" ноги=").append(BuildDebug.p(EnemyBreak_N_BuildUtils.feetCell(mob)))
                .append(" земля=").append(mob.onGround())
                .append(" v=").append(BuildDebug.v(mob.getDeltaMovement()))
                .append(" спринт=").append(mob.isSprinting())
                .append(" | цілі=").append(runningText(running))
                .append(" | шлях_seq=").append(EnemyBreak_N_BuildUtils.debugComputeSeq(mob));
        for (WrappedGoal wg : ours) {
            if (wg.isRunning()) {
                sb.append(" | ").append(shortName(wg.getGoal())).append('{')
                        .append(((BuildGoalDebug) wg.getGoal()).debugVolatile()).append('}');
            }
        }
        return sb.toString();
    }

    private static String slowLine(Zombie mob, List<WrappedGoal> ours) {
        Vec3 chase = PursuitEnemyBehavior.getChasePosition(mob);
        Player player = PursuitEnemyBehavior.getTrackedPlayer(mob);
        StringBuilder sb = new StringBuilder("ЗРІЗ стан=").append(pursuitState(mob)).append(" chasePos=").append(BuildDebug.v(chase));
        if (player != null) {
            sb.append(" гравець=").append(BuildDebug.v(player.position())).append(" на_землі=").append(player.onGround())
                    .append(" відстань=").append(BuildDebug.f2(mob.distanceTo(player)))
                    .append(" Δy=").append(BuildDebug.f2(player.getY() - mob.getY()));
        }
        sb.append(" | передумови: ").append(BuildDebug.predicates(mob))
                .append(" | трекери: ").append(EnemyBreak_N_BuildUtils.debugTrackers(mob))
                .append(" | ").append(EnemyBreak_N_BuildUtils.debugCacheInfo(mob))
                .append(" | постановка: ").append(EnemyBreak_N_BuildUtils.debugPlaceState(mob))
                .append(" | canUse: ").append(BuildDebug.canUseSummary(mob));
        for (WrappedGoal wg : ours) {
            sb.append(" | ").append(shortName(wg.getGoal())).append(wg.isRunning() ? "*" : "").append(" поля=")
                    .append(((BuildGoalDebug) wg.getGoal()).debugStable());
        }
        return sb.toString();
    }

    /**
     * Наша ціль «хоче» працювати (вердикт «заблоковано»=true), але її {@code canUse()} не викликається кілька тіків:
     * так буває, лише коли прапорці утримує інша ціль, яку вона не може перехопити (GoalSelector викликає
     * {@code canUse()} ТІЛЬКИ для цілей, що можуть замінити поточних власників прапорців).
     */
    private static void detectStarvation(Zombie mob, TS ts, List<WrappedGoal> all, List<WrappedGoal> ours,
                                         Map<String, Integer> running, int now) {
        if (now - ts.lastStarveLog < STARVE_COOLDOWN_TICKS) {
            return;
        }
        for (WrappedGoal g : ours) {
            if (g.isRunning()) {
                continue;
            }
            String name = shortName(g.getGoal());
            Boolean verdict = name.startsWith("Dig") ? EnemyBreak_N_BuildUtils.debugNavVerdict(mob)
                    : EnemyBreak_N_BuildUtils.debugPathVerdict(mob);
            if (!Boolean.TRUE.equals(verdict)) {
                continue;
            }
            int age = BuildDebug.canUseAge(mob, name);
            if (age <= STARVE_AGE_TICKS) {
                continue;
            }
            StringBuilder blockers = new StringBuilder();
            for (WrappedGoal r : all) {
                if (!r.isRunning() || r == g) {
                    continue;
                }
                if (Collections.disjoint(r.getFlags(), g.getFlags())) {
                    continue;
                }
                boolean replaceable = r.getGoal().isInterruptable() && g.getPriority() < r.getPriority();
                // v31: власник прапорців з ВИЩИМ чи рівним пріоритетом (число менше або те саме) - це штатна робота GoalSelector, а не
                // голодування (22 хибні рядки "BuildPathGoal(4) проти TowerClimbGoal(2)" у логу). Голодування - лише коли прапорці тримає
                // НЕпереривна ціль з НИЖЧИМ пріоритетом, ніж у тієї, що чекає.
                boolean legitimate = r.getPriority() <= g.getPriority();
                if (!replaceable && !legitimate) {
                    blockers.append(label(r)).append(r.getFlags()).append(" переривна=").append(r.getGoal().isInterruptable())
                            .append("; ");
                }
            }
            if (blockers.length() > 0) {
                ts.lastStarveLog = now;
                DebugLog.log(Cat.GOALS, mob, "!! ГОЛОДУВАННЯ-ПРІОРИТЕТОМ: " + label(g) + " " + g.getFlags()
                        + " має вердикт «заблоковано»=true, але canUse() не викликався " + (age >= Integer.MAX_VALUE / 4 ? "жодного разу" : age + " тіків")
                        + ": прапорці тримає й не віддає " + blockers + "| працює: " + runningText(running)
                        + " | canUse: " + BuildDebug.canUseSummary(mob));
                return;
            }
        }
    }

    // ------------------------------------------------------------------------------------------
    // Детектори збоїв
    // ------------------------------------------------------------------------------------------

    /**
     * Наші цілі працюють давно, а ні блока не поставлено/зламано, ні клітинка ніг не змінилась: можливий «збій»
     * (цілі «активні», але нічого не відбувається). Пише причину-підказки й (до 3 разів на моба) повний знімок.
     */
    private static void detectNoProgress(Zombie mob, TS ts, Map<String, Integer> running, int now) {
        int lastProgress = Math.max(BuildDebug.lastProgressTick(mob), ts.lastFeetChangeTick);
        if (now - lastProgress < NO_PROGRESS_TICKS || now - ts.lastNoProgressLog < NO_PROGRESS_COOLDOWN_TICKS) {
            return;
        }
        ts.lastNoProgressLog = now;
        DebugLog.log(Cat.GOALS, mob, "!! НЕМАЄ ПРОГРЕСУ: наші цілі працюють, але вже " + (now - lastProgress)
                + " тіків ні блока не поставлено/зламано, ні клітинка ніг не змінилась | працює: " + runningText(running)
                + " | передумови: " + BuildDebug.predicates(mob) + " | постановка: " + EnemyBreak_N_BuildUtils.debugPlaceState(mob)
                + " | canUse: " + BuildDebug.canUseSummary(mob) + " | " + BuildDebug.mobBrief(mob));
        if (ts.noProgressDumps < 3) {
            ts.noProgressDumps++;
            try {
                MobWatchdog.dumpNow(mob, "Break_N_Build: НЕМАЄ ПРОГРЕСУ " + (now - lastProgress) + " тіків (знімок №" + ts.noProgressDumps + ")");
            } catch (Throwable t) {
                DebugLog.log(Cat.SYSTEM, "!! BuildTrace: не вдалось зробити знімок: " + t);
            }
        }
    }

    private static boolean focus(Mob mob) {
        final long gt = mob.level().getGameTime();
        int id = mob.getId();
        if (FOCUS.containsKey(id)) {
            FOCUS.put(id, gt);
            return true;
        }
        int max = DebugLog.buildTraceMobs();
        if (FOCUS.size() >= max) {
            FOCUS.values().removeIf(t -> gt - t > FOCUS_IDLE_TICKS);
            if (FOCUS.size() >= max) {
                return false; // уже стільки мобів у фокусі - цей лише з подіями, без покадрового рядка
            }
        }
        FOCUS.put(id, gt);
        DebugLog.log(Cat.BUILD_TICK, mob, "ФОКУС: починаю покадрове трасування (мобів у фокусі " + FOCUS.size() + "/" + max + ")");
        return true;
    }

    // ------------------------------------------------------------------------------------------
    // Фокус покадрового трасування
    // ------------------------------------------------------------------------------------------

    private static final class TS {
        final Map<String, Integer> prevRunning = new LinkedHashMap<>();
        final Map<String, String> prevFields = new HashMap<>();
        final ArrayDeque<Integer> startTicks = new ArrayDeque<>();
        boolean noGoals;
        boolean firstTrace = true;
        String prevPursuit = "";
        int lastRelevantTick = Integer.MIN_VALUE / 2;
        int lastInterestingTick = Integer.MIN_VALUE / 2;
        int lastSlowTick = Integer.MIN_VALUE / 2;
        boolean forceSlow;
        int lastFlapLog = Integer.MIN_VALUE / 2;
        int lastNoProgressLog = Integer.MIN_VALUE / 2;
        int lastStarveLog = Integer.MIN_VALUE / 2;
        BlockPos prevFeet;
        int lastFeetChangeTick;
        int noProgressDumps;
    }
}
