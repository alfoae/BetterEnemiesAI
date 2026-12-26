package com.example.examplemod.Enemy.EnemyBehavior.EnemyBreak_N_Build;

import com.example.examplemod.Enemy.EnemyBehavior.EnemyPursuit_N_Search.PursuitBehavior.PursuitEnemyBehavior;
import com.example.examplemod.Enemy.EnemyMovement.Run_N_Jump.Run_N_JumpUtils;
import com.example.examplemod.debug.BuildDebug;
import com.example.examplemod.debug.BuildGoalDebug;
import com.example.examplemod.debug.DebugLog;
import com.example.examplemod.event.EnemyBreak_N_BuildEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Копає крізь суцільну стіну на шляху до цілі. Пара до {@link BuildPathGoal}: той бере на себе
 * підйом (ціль помітно вище) і мости (яма попереду), цей — випадок, коли попереду просто стіна.
 * Розмежування природне через {@code canUse()} обох Goal-ів (якщо наступний крок не суцільний —
 * це не сюди), явної координації між ними не потрібно.
 * <p>
 * Активний лише в CHASING/GOING_TO_LAST_SEEN (не в SEARCHING — див.
 * {@link PursuitEnemyBehavior#isSearchModeActive}), і лише поки шлях до живої/застиглої точки
 * переслідування дійсно заблокований. Спільний гейт і перевірка шляху — {@link EnemyBreak_N_BuildUtils}.
 * <p>
 * Ціль копання — не точна позиція гравця, а найближча прохідна колонка біля неї (див.
 * {@link EnemyBreak_N_BuildUtils#findNearestOpenArea}), і на кожному кроці ламається лише один
 * блок у напрямку руху по прямій — це НЕ повноцінний A*, а проста евристика.
 * <p>
 * Швидкість копання — {@link EnemyBreak_N_BuildUtils#miningTicks} (тір {@link MiningTierData}, твердіші за булижник - довше).
 * Викопані блоки складаються в {@code IMobBlockStorage} моба (дроп при смерті — обробляється в
 * {@link EnemyBreak_N_BuildEvents}). Блоки з block entity (скрині, спавнери тощо) не ламаються —
 * див. {@link EnemyBreak_N_BuildUtils#isBreakable}.
 */
public class DigThroughWallsGoal extends Goal implements BuildGoalDebug {

    private static final int RETARGET_INTERVAL_TICKS = 40; // раз на 2с - досить часто, щоб не тупити, і не занадто, щоб не гріти сервер
    private static final int STUCK_CHECK_INTERVAL_TICKS = 20;
    private static final double ARRIVED_DIST_SQ = 4.0; // 2 блоки - вважаємо, що дійшли до цілі

    private final Mob mob;

    private BlockPos digTarget;
    private BlockPos currentlyBreaking;
    private int breakProgressTicks;
    private int retargetTimer;
    private int stuckCheckTimer;

    // v30 DEBUG: поля лише для дебаг-логу, на логіку цілі НЕ впливають.
    private String dbgWhy = "";          // причина останнього результату canUse()
    private String dbgStopWhy = "";      // причина останнього canContinueToUse()==false
    private int dbgStopTick = -1;        // tickCount моба, коли canContinueToUse() востаннє повернув false

    public DigThroughWallsGoal(Mob mob) {
        this.mob = mob;
        this.setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        boolean result = canUseInner();
        if (BuildDebug.on()) {
            BuildDebug.goalCanUse(this.mob, "DigThroughWallsGoal", result, this.dbgWhy);
        }
        return result;
    }

    // v30: колишнє тіло canUse() без змін логіки; додано лише запис причини (dbgWhy) для дебаг-логу.
    private boolean canUseInner() {
        if (!EnemyBreak_N_BuildUtils.canOperate(this.mob)) {
            this.dbgWhy = "canOperate=false";
            return false;
        }

        Vec3 chasePos = PursuitEnemyBehavior.getChasePosition(this.mob);
        if (chasePos == null) {
            this.dbgWhy = "chasePos=null";
            return false;
        }

        boolean blocked = EnemyBreak_N_BuildUtils.isNavigationBlocked(this.mob, chasePos);
        // ТИМЧАСОВИЙ DEBUG: throttle через tickCount - canUse() опитується щотіку, поки Goal
        // не активний.
        if (blocked && this.mob.tickCount % 20 == 0) {
            EnemyBreak_N_BuildUtils.debugMsg(this.mob, "[DEBUG DigThroughWallsGoal] canUse()=true, "
                    + "chasePos=" + BlockPos.containing(chasePos) + " моб=" + this.mob.blockPosition());
        }
        this.dbgWhy = blocked ? "isNavigationBlocked=true (навігація не доходить до цілі навіть після grace) | " + EnemyBreak_N_BuildUtils.debugTrackers(this.mob)
                : "isNavigationBlocked=false (шлях є, grace ще не минув або триває паркур)";
        return blocked;
    }

    @Override
    public boolean canContinueToUse() {
        boolean result = canContinueInner();
        if (!result) {
            this.dbgStopTick = this.mob.tickCount;
        }
        return result;
    }

    // v30: колишнє тіло canContinueToUse() без змін логіки; додано лише запис причини зупинки (dbgStopWhy).
    private boolean canContinueInner() {
        if (!EnemyBreak_N_BuildUtils.canOperate(this.mob)) {
            this.dbgStopWhy = "canOperate=false (терраформінг вимкнено / mobGriefing=false / не переслідує / SEARCHING)";
            return false;
        }
        // Свідомо НЕ перевіряємо isNavigationBlocked тут ще раз (дорога операція) - поки Goal вже
        // активний, за цим стежить stuckCheckTimer у tick(), скидаючи digTarget на "шлях вільний".
        if (this.digTarget == null) {
            this.dbgStopWhy = "digTarget=null (скинуто в tick(): навігація розблокована, моб дійшов або chasePos=null)";
            return false;
        }
        return true;
    }

    @Override
    public void start() {
        this.retargetTimer = 0;
        this.stuckCheckTimer = STUCK_CHECK_INTERVAL_TICKS;
        this.currentlyBreaking = null;
        this.breakProgressTicks = 0;
        // ТИМЧАСОВИЙ DEBUG
        EnemyBreak_N_BuildUtils.debugMsg(this.mob, "[DEBUG DigThroughWallsGoal] START моб=" + this.mob.blockPosition());
        this.dbgStopWhy = "";
        this.dbgStopTick = -1;
        if (BuildDebug.on()) {
            BuildDebug.goalStart(this.mob, "DigThroughWallsGoal", () -> "чому_canUse=" + this.dbgWhy + " | " + BuildDebug.mobBrief(this.mob));
        }
    }

    @Override
    public void stop() {
        // ТИМЧАСОВИЙ DEBUG: лог ДО обнулення digTarget.
        if (BuildDebug.on()) {
            BuildDebug.goalStop(this.mob, "DigThroughWallsGoal", debugStopWhy(), () -> "digTarget=" + BuildDebug.p(this.digTarget) + " ламав=" + BuildDebug.p(this.currentlyBreaking)
                    + " прогрес=" + this.breakProgressTicks + " | " + BuildDebug.mobBrief(this.mob));
        }
        EnemyBreak_N_BuildUtils.debugMsg(this.mob, "[DEBUG DigThroughWallsGoal] STOP. Був target=" + this.digTarget
                + " моб=" + this.mob.blockPosition());
        this.digTarget = null;
        this.currentlyBreaking = null;
        this.breakProgressTicks = 0;
        this.mob.getNavigation().stop();
    }

    @Override
    public void tick() {
        // Цей Goal активний лише поки canOperate()==true (живе переслідування/GOING_TO_LAST_SEEN) —
        // моб має бігти, поки прокопує стіну до гравця.
        Run_N_JumpUtils.applyDefaultRun(this.mob);

        if (!(this.mob.level() instanceof ServerLevel level)) return;

        Vec3 chasePos = PursuitEnemyBehavior.getChasePosition(this.mob);
        if (chasePos == null) {
            if (BuildDebug.on()) {
                BuildDebug.event(DebugLog.Cat.DIG, this.mob, "СКИДАННЯ(chasePos=null)", () -> "digTarget=" + BuildDebug.p(this.digTarget) + " -> null");
            }
            this.digTarget = null;
            return;
        }

        if (--this.retargetTimer <= 0 || this.digTarget == null) {
            BlockPos oldTarget = this.digTarget; // ТИМЧАСОВИЙ DEBUG
            this.digTarget = EnemyBreak_N_BuildUtils.findNearestOpenArea(this.mob, level, chasePos);
            this.retargetTimer = RETARGET_INTERVAL_TICKS;
            if (BuildDebug.on()) {
                final BlockPos dbgOld = oldTarget;
                BuildDebug.change(DebugLog.Cat.DIG, this.mob, "retarget", String.valueOf(this.digTarget.asLong()), RETARGET_INTERVAL_TICKS, () ->
                        "РЕТАРГЕТ digTarget " + BuildDebug.p(dbgOld) + " -> " + BuildDebug.p(this.digTarget) + " (findNearestOpenArea від chasePos="
                                + BuildDebug.v(chasePos) + ", інтервал " + RETARGET_INTERVAL_TICKS + "т) | моб=" + BuildDebug.p(this.mob.blockPosition())
                                + " Δ(ціль-моб)=(" + (this.digTarget.getX() - this.mob.blockPosition().getX()) + "," + (this.digTarget.getY() - this.mob.blockPosition().getY())
                                + "," + (this.digTarget.getZ() - this.mob.blockPosition().getZ()) + ")");
            }
            if (oldTarget != null && !oldTarget.equals(this.digTarget)) {
                EnemyBreak_N_BuildUtils.debugMsg(this.mob, "[DEBUG DigThroughWallsGoal] RETARGET "
                        + oldTarget + " -> " + this.digTarget);
            }
        }

        // Періодично перепровіряємо, чи шлях і досі заблокований (наприклад, гравець сам
        // прокопав стіну) - інакше canContinueToUse() тут не допоможе: він лише дивиться, чи
        // currentlyBreaking==null і pickNextBlockToBreak() і далі повертатиме null, а digTarget
        // сам собою не скинеться - без цього navigation міг би довго йти на застарілу ціль.
        if (--this.stuckCheckTimer <= 0) {
            this.stuckCheckTimer = STUCK_CHECK_INTERVAL_TICKS;
            if (!EnemyBreak_N_BuildUtils.isNavigationBlocked(this.mob, chasePos)) {
                // ТИМЧАСОВИЙ DEBUG
                EnemyBreak_N_BuildUtils.debugMsg(this.mob, "[DEBUG DigThroughWallsGoal] СКИДАННЯ (stuckCheck): "
                        + "шлях більше не заблокований. target=" + this.digTarget);
                if (BuildDebug.on()) {
                    BuildDebug.event(DebugLog.Cat.DIG, this.mob, "СКИДАННЯ(stuckCheck)", () -> "isNavigationBlocked=false: навігація знову доходить (прокопав/обхід/паркур) | digTarget="
                            + BuildDebug.p(this.digTarget) + " | " + EnemyBreak_N_BuildUtils.debugTrackers(this.mob));
                }
                this.digTarget = null;
                return;
            }
        }

        if (this.mob.blockPosition().distSqr(this.digTarget) <= ARRIVED_DIST_SQ
                && !EnemyBreak_N_BuildUtils.isNavigationBlocked(this.mob, chasePos)) {
            // ТИМЧАСОВИЙ DEBUG
            EnemyBreak_N_BuildUtils.debugMsg(this.mob, "[DEBUG DigThroughWallsGoal] СКИДАННЯ (arrived): "
                    + "моб=" + this.mob.blockPosition() + " target=" + this.digTarget);
            if (BuildDebug.on()) {
                BuildDebug.event(DebugLog.Cat.DIG, this.mob, "СКИДАННЯ(arrived)", () -> "моб=" + BuildDebug.p(this.mob.blockPosition()) + " у межах " + ARRIVED_DIST_SQ
                        + " (відстань²) від digTarget=" + BuildDebug.p(this.digTarget) + " і навігація більше не заблокована");
            }
            this.digTarget = null;
            return;
        }

        if (this.currentlyBreaking == null) {
            this.currentlyBreaking = pickNextBlockToBreak(level);
            this.breakProgressTicks = 0;
            // ТИМЧАСОВИЙ DEBUG: якщо currentlyBreaking постійно лишається null, поки Goal
            // активний - моб "стоїть і копає повітря", саме кейс "агриться, але не бʼє".
            if (this.mob.tickCount % 20 == 0) {
                EnemyBreak_N_BuildUtils.debugMsg(this.mob, "[DEBUG DigThroughWallsGoal] pickNextBlockToBreak() -> "
                        + this.currentlyBreaking + " (target=" + this.digTarget + ")");
            }
        }

        if (this.currentlyBreaking != null) {
            this.breakProgressTicks++;
            int ticksNeeded = EnemyBreak_N_BuildUtils.miningTicks(level, this.currentlyBreaking);
            if (this.breakProgressTicks >= ticksNeeded) {
                if (BuildDebug.on()) {
                    final BlockPos dbgBlock = this.currentlyBreaking;
                    final int dbgNeeded = ticksNeeded;
                    BuildDebug.event(DebugLog.Cat.DIG, this.mob, "ЛАМАННЯ-БЛОКА", () -> "блок=" + BuildDebug.cell(level, dbgBlock) + " | прогрес=" + this.breakProgressTicks
                            + "/" + dbgNeeded + " тіків (тір=" + MiningTierData.get(level.getServer()).getTier()
                            + ", твердіші за булижник довше) | digTarget=" + BuildDebug.p(this.digTarget) + " | " + BuildDebug.mobBrief(this.mob));
                }
                EnemyBreak_N_BuildUtils.debugMsg(this.mob, "[DEBUG DigThroughWallsGoal] ламаю блок "
                        + this.currentlyBreaking); // ТИМЧАСОВИЙ DEBUG
                EnemyBreak_N_BuildUtils.breakBlock(level, this.currentlyBreaking, this.mob);
                this.currentlyBreaking = null;
                this.breakProgressTicks = 0;
            }
        }

        // ТИМЧАСОВИЙ DEBUG: heartbeat раз/сек поки Goal активний.
        if (this.mob.tickCount % 20 == 0) {
            EnemyBreak_N_BuildUtils.debugMsg(this.mob, String.format(
                    "[DEBUG DigThroughWallsGoal] активний. моб=%s target=%s currentlyBreaking=%s chasePos=(%.1f,%.1f,%.1f)",
                    this.mob.blockPosition(), this.digTarget, this.currentlyBreaking, chasePos.x, chasePos.y, chasePos.z));
        }

        this.mob.getLookControl().setLookAt(
                this.digTarget.getX() + 0.5, this.digTarget.getY() + 0.5, this.digTarget.getZ() + 0.5, 30.0F, 30.0F);
        this.mob.getNavigation().moveTo(
                this.digTarget.getX() + 0.5, this.digTarget.getY(), this.digTarget.getZ() + 0.5,
                Run_N_JumpUtils.getRunSpeedModifier(this.mob));
    }

    /**
     * Прокладає шлях до digTarget по прямій — ламає лише "наступний" блок у напрямку руху,
     * а не повноцінний A*.
     */
    private BlockPos pickNextBlockToBreak(Level level) {
        BlockPos picked = pickNextBlockToBreakInner(level);
        if (BuildDebug.on()) {
            dbgPick(level, picked);
        }
        return picked;
    }

    // v30: колишнє тіло pickNextBlockToBreak() без змін логіки (дебаг лише описує кандидатів у dbgPick).
    private BlockPos pickNextBlockToBreakInner(Level level) {
        BlockPos mobPos = this.mob.blockPosition();
        Vec3 dir = Vec3.atCenterOf(this.digTarget).subtract(Vec3.atCenterOf(mobPos));
        if (dir.lengthSqr() < 0.01) return null;
        dir = dir.normalize();

        BlockPos step = mobPos.offset((int) Math.round(dir.x), 0, (int) Math.round(dir.z));
        if (EnemyBreak_N_BuildUtils.isBreakable(level, step)) return step;

        BlockPos stepUp = step.above();
        if (EnemyBreak_N_BuildUtils.isBreakable(level, stepUp)) return stepUp;

        // Ціль помітно вище/нижче (яма/тунель вертикально) - пробуємо в вертикальному напрямку.
        if (dir.y > 0.3) {
            BlockPos up = mobPos.above(2);
            if (EnemyBreak_N_BuildUtils.isBreakable(level, up)) return up;
        } else if (dir.y < -0.3) {
            BlockPos down = mobPos.below();
            if (EnemyBreak_N_BuildUtils.isBreakable(level, down)) return down;
        }

        return null;
    }

    // =====================================================================================================
    // v30 DEBUG (Break_N_Build): ЛИШЕ ЧИТАННЯ. Контракт BuildGoalDebug + опис кандидатів блока для ламання.
    // =====================================================================================================

    private void dbgPick(Level level, BlockPos picked) {
        if (this.digTarget == null) {
            return;
        }
        BlockPos mobPos = this.mob.blockPosition();
        Vec3 raw = Vec3.atCenterOf(this.digTarget).subtract(Vec3.atCenterOf(mobPos));
        StringBuilder sb = new StringBuilder("моб=").append(BuildDebug.p(mobPos)).append(" ціль=").append(BuildDebug.p(this.digTarget)).append(" | напрям=");
        if (raw.lengthSqr() < 0.01) {
            sb.append("нуль (ціль у клітинці моба) -> нічого не ламаю");
        } else {
            Vec3 dir = raw.normalize();
            BlockPos step = mobPos.offset((int) Math.round(dir.x), 0, (int) Math.round(dir.z));
            BlockPos stepUp = step.above();
            sb.append(BuildDebug.v(dir)).append(" | кандидати за порядком: 1) крок(на рівні ніг)=").append(BuildDebug.cell(level, step))
                    .append(" ламається=").append(EnemyBreak_N_BuildUtils.isBreakable(level, step))
                    .append(" | 2) крок+1(на рівні голови)=").append(BuildDebug.cell(level, stepUp))
                    .append(" ламається=").append(EnemyBreak_N_BuildUtils.isBreakable(level, stepUp));
            if (dir.y > 0.3) {
                BlockPos up = mobPos.above(2);
                sb.append(" | 3) вгору(моб+2)=").append(BuildDebug.cell(level, up)).append(" ламається=").append(EnemyBreak_N_BuildUtils.isBreakable(level, up));
            } else if (dir.y < -0.3) {
                BlockPos down = mobPos.below();
                sb.append(" | 3) вниз(моб-1)=").append(BuildDebug.cell(level, down)).append(" ламається=").append(EnemyBreak_N_BuildUtils.isBreakable(level, down));
            } else {
                sb.append(" | dir.y=").append(BuildDebug.f2(dir.y)).append(" у (-0.3..0.3): кандидатів вгору/вниз нема");
            }
        }
        sb.append(" => ВИБРАНО ").append(BuildDebug.p(picked)).append(picked == null
                ? " (НІЧОГО ламати: або прохід вільний, або кандидати не ламаються - block entity/незламний/повітря)" : "");
        final String text = sb.toString();
        BuildDebug.change(DebugLog.Cat.DIG, this.mob, "pick", this.digTarget.asLong() + "|" + (picked == null ? "—" : String.valueOf(picked.asLong())), 20,
                () -> "ВИБІР-БЛОКА " + text);
    }

    @Override
    public Map<String, String> debugStable() {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("digTarget", BuildDebug.p(this.digTarget));
        m.put("currentlyBreaking", BuildDebug.p(this.currentlyBreaking));
        return m;
    }

    @Override
    public String debugVolatile() {
        int needed = -1;
        int tier = -1;
        if (this.mob.level() instanceof ServerLevel sl && sl.getServer() != null) {
            MiningTierData data = MiningTierData.get(sl.getServer());
            needed = data.getTicksPerBlock();
            tier = data.getTier();
        }
        return "прогрес_ламання=" + this.breakProgressTicks + "/" + needed + "т (тір=" + tier + ") retarget_через=" + this.retargetTimer
                + " stuckCheck_через=" + this.stuckCheckTimer;
    }

    @Override
    public String debugStopWhy() {
        return this.dbgStopTick < 0 ? "" : this.dbgStopWhy + "@" + this.dbgStopTick;
    }

    @Override
    public Map<String, BlockPos> debugPoints() {
        Map<String, BlockPos> m = new LinkedHashMap<>();
        if (this.digTarget != null) m.put("target", this.digTarget);
        return m;
    }
}
