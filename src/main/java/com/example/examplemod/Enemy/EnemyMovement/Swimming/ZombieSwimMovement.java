package com.example.examplemod.Enemy.EnemyMovement.Swimming;

import com.example.examplemod.Config;
import com.example.examplemod.Enemy.EnemyBehavior.EnemyPursuit_N_Search.PursuitBehavior.PursuitEnemyBehavior;
import com.example.examplemod.Enemy.EnemyMovement.Run_N_Jump.GapJumpAssistGoal;
import com.example.examplemod.Enemy.EnemyMovement.Run_N_Jump.Run_N_JumpUtils;
import com.example.examplemod.debug.DebugLog;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.navigation.GroundPathNavigation;
import net.minecraft.world.entity.monster.Drowned;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * v28: плавання наземних мобів із переслідуванням (зомбі тощо), що потрапили в глибоку воду. Працює як гравець за клавіатурою, без жодного
 * «ведення»: ВІРТУАЛЬНІ КЛАВІШІ - {@code jump} (пробіл) і ціль {@code MoveControl} (W у бік берега); решту (спливання, опір, стрибок з води на плиту)
 * робить ванільна фізика.
 * <p>
 * Чому моб застрягав: див. {@link SwimMath}. Спринт без гравітації у воді + жодного «пробілу» - моб висить у товщі води, не торкається дна, не
 * може ні сплисти, ні «ступити» на плиту (ступінь вимагає опори), а вузли шляху лежать по дну. Тут, поки моб у воді глибше за {@link SwimMath#SHALLOW}:
 * <ul>
 *   <li>«пробіл» тримається, якщо ціль не у воді (або вище за моба): моб спливає і б'ється біля поверхні, як моб з {@code FloatGoal};</li>
 *   <li>куди пливти - обирає {@link SwimMath#findExit} (віяло променів: найближчий придатний берег у бік цілі; висота берега - реальна форма
 *       колізії, тож плита навколо басейну підходить); поруч із ціллю - просто до неї;</li>
 *   <li>якщо моб не рухається ({@link #STUCK_TICKS} тіків), відмовляється від цього променя й обирає інший.</li>
 * </ul>
 * Щойно моб вибрався на мілину чи на сушу, ця механіка вимикається, і далі веде звичайна навігація.
 * <p>
 * Підключається з {@code PathNavigationMixin} (кінець {@code PathNavigation#tick}, після ванільного слідування шляхом, але до {@code MoveControl}/
 * {@code JumpControl}), тож не конфліктує з Goal-ами: атака та погляд {@code PursuitEnemyMeleeBehavior} лишаються як є.
 */
public final class ZombieSwimMovement {

    /**
     * Скільки тіків між перерахунками берега.
     */
    private static final int PLAN_INTERVAL = 10;
    /**
     * Скільки тіків без просування вважається «застряг» (при обраному березі).
     */
    private static final int STUCK_TICKS = 40;
    /**
     * Менше за стільки блоків за {@link #STUCK_TICKS} - не рухається.
     */
    private static final double STUCK_DISTANCE = 0.3;
    /**
     * Скільки тіків промінь, на якому застряг моб, лишається забороненим.
     */
    private static final int BAN_TICKS = 200;
    /**
     * Скільки тіків після виходу з води (стрибок з води на уступ) моб ще пливе до берега в повітрі: інакше він, відірвавшись від води, втрачав би
     * напрямок на ту єдину мить, коли треба долетіти до плити.
     */
    private static final int AIR_GRACE_TICKS = 12;

    private static final Map<Mob, State> STATES = new WeakHashMap<>();

    private ZombieSwimMovement() {
    }

    /**
     * Викликається щотіку для кожного мобa з кінця {@code PathNavigation#tick} (шлях може бути {@code null}).
     */
    public static void onNavigationTick(Mob mob, Path path) {
        if (mob == null || mob.level().isClientSide()) {
            return;
        }
        boolean inWater = mob.isInWater();
        if (!inWater && STATES.isEmpty()) {
            return; // швидкий вихід: більшість мобів більшість часу не у воді
        }
        if (!Config.SWIM_ESCAPE.get() || !appliesTo(mob)) {
            STATES.remove(mob);
            return;
        }
        try {
            tick(mob, inWater);
        } catch (RuntimeException e) {
            STATES.remove(mob); // допоміжна механіка ніколи не повинна ламати навігацію
        }
    }

    /**
     * Наземні моби (не втоплеників: вони плавають по-своєму, див. {@link DrownedSwimState}).
     */
    private static boolean appliesTo(Mob mob) {
        return !(mob instanceof Drowned) && mob.getNavigation() instanceof GroundPathNavigation;
    }

    /**
     * Старт - лише з глибокої води ({@link SwimMath#SHALLOW}), щоб не чіпати моба, що біжить мілководдям чи стрибає з нього (паркур). Далі керування триває,
     * доки моб не стане на опору: стрибок з води, ступінь на плиту і вихід потребують саме цього, а моб, що спринтує біля поверхні, дна не торкається
     * (гравітації нема), тож «мілкої води» для нього замало, щоб віддати ходу навігації.
     */
    private static void tick(Mob mob, boolean inWater) {
        Vec3 chase = PursuitEnemyBehavior.getChasePosition(mob);
        if (chase == null || GapJumpAssistGoal.isActive(mob)) {
            STATES.remove(mob);
            return;
        }
        double fluid = inWater ? mob.getFluidHeight(FluidTags.WATER) : 0.0;
        State state = STATES.get(mob);
        if (state == null) {
            if (!inWater || fluid <= SwimMath.SHALLOW) {
                return;
            }
            state = new State(mob);
            STATES.put(mob, state);
        } else if (mob.onGround() && (!inWater || fluid <= SwimMath.SHALLOW)) {
            STATES.remove(mob); // став на опору (берег, плита, дно мілини): далі веде звичайна навігація
            return;
        } else if (!inWater && mob.tickCount - state.lastWaterTick > AIR_GRACE_TICKS) {
            STATES.remove(mob);
            return;
        }
        if (inWater) {
            state.lastWaterTick = mob.tickCount;
        }
        Level level = mob.level();

        boolean targetInWater = level.getFluidState(BlockPos.containing(chase.x, chase.y + 0.5, chase.z)).is(FluidTags.WATER);

        // 1. «Пробіл» (лише поки моб у воді; у повітрі після стрибка з води він не потрібен).
        if (inWater && SwimMath.wantsFloat(targetInWater, chase.y, mob.getY())) {
            mob.getJumpControl().jump();
        }

        // 2. Куди пливти.
        if (mob.tickCount - state.anchorTick >= STUCK_TICKS) {
            double moved = Math.hypot(mob.getX() - state.anchorX, mob.getZ() - state.anchorZ);
            if (moved < STUCK_DISTANCE && state.exit != null) {
                state.bannedRays |= 1 << state.exit.ray();
                state.bannedUntil = mob.tickCount + BAN_TICKS;
                state.exit = null;
            }
            state.anchorX = mob.getX();
            state.anchorZ = mob.getZ();
            state.anchorTick = mob.tickCount;
        }
        if (inWater && (state.exit == null || mob.tickCount - state.planTick >= PLAN_INTERVAL)) {
            if (mob.tickCount >= state.bannedUntil) {
                state.bannedRays = 0;
            }
            double surface = SwimProbe.surface(level, (int) Math.floor(mob.getX()), mob.getY(), (int) Math.floor(mob.getZ()));
            if (Double.isNaN(surface)) {
                surface = state.surfaceY > 0 ? state.surfaceY : mob.getY() + fluid;
            }
            state.surfaceY = surface;
            SwimProbe probe = new SwimProbe(level, Math.max(1.8, mob.getBbHeight()), Config.SWIM_EXIT_MAX_RISE.get());
            state.exit = SwimMath.findExit(probe, mob.getX(), mob.getZ(), surface, chase.x, chase.z,
                    Config.SWIM_SEARCH_RADIUS.get(), Config.SWIM_EXIT_MAX_RISE.get(), state.bannedRays);
            state.planTick = mob.tickCount;
            final SwimMath.Exit exit = state.exit;
            final double surfaceY = surface;
            DebugLog.logThrottled(DebugLog.Cat.NAV, mob, "swim-plan|" + mob.getId(), 500L,
                    () -> "[ПЛАВАННЯ] у воді: глибина=" + String.format(java.util.Locale.ROOT, "%.2f", fluid)
                            + " поверхня=" + String.format(java.util.Locale.ROOT, "%.2f", surfaceY)
                            + (exit == null ? " | берега поруч нема - пливу до цілі"
                            : " | берег (" + String.format(java.util.Locale.ROOT, "%.1f, %.1f", exit.x(), exit.z())
                            + ") верх=" + String.format(java.util.Locale.ROOT, "%.2f", exit.top())
                            + " пливти " + String.format(java.util.Locale.ROOT, "%.1f", exit.swimDistance()) + " бл"));
        }

        double toTargetX = chase.x - mob.getX();
        double toTargetZ = chase.z - mob.getZ();
        double targetX = chase.x;
        double targetZ = chase.z;
        if (Math.hypot(toTargetX, toTargetZ) >= SwimMath.NEAR_TARGET && state.exit != null) {
            targetX = state.exit.x();
            targetZ = state.exit.z();
        }
        // Висота цілі - висота самого моба: MoveControl не вирішує стрибати «на висоту», а «пробіл» тиснемо ми.
        mob.getMoveControl().setWantedPosition(targetX, mob.getY(), targetZ, Run_N_JumpUtils.getRunSpeedModifier(mob));
    }

    private static final class State {
        SwimMath.Exit exit;
        int planTick;
        int bannedRays;
        int bannedUntil;
        double anchorX;
        double anchorZ;
        int anchorTick;
        int lastWaterTick;
        double surfaceY;

        State(Mob mob) {
            this.lastWaterTick = mob.tickCount;
            this.planTick = mob.tickCount - PLAN_INTERVAL;
            this.anchorX = mob.getX();
            this.anchorZ = mob.getZ();
            this.anchorTick = mob.tickCount;
        }
    }
}
