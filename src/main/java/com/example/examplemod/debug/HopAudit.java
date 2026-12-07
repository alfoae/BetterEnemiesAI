package com.example.examplemod.debug;

import com.example.examplemod.Enemy.EnemyBehavior.EnemyPursuit_N_Search.PursuitBehavior.PursuitEnemyBehavior;
import com.example.examplemod.Enemy.EnemyMovement.Run_N_Jump.GapJumpAssistGoal;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.control.MoveControl;
import net.minecraft.world.entity.ai.goal.WrappedGoal;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * v29 (дебаг, категорія {@code JUMP}): детектор «неправильних» вертикальних рухів моба - щоб знайти, ХТО саме дав мобу підскок, який не є
 * повним стрибком гравця (мікро-підскок перед падінням, підкидання вгору на 2-3 блоки тощо). Вимкнено, поки категорія JUMP вимкнена.
 * <p>
 * Як працює: {@link #onTick} викликається щотіку з {@code PathNavigation#tick} (після цілей, до {@code MoveControl}/{@code travel}), тож
 * бачить моба таким, яким його лишив ПОПЕРЕДНІЙ тік. Порівнюючи з попереднім знімком, класифікує рух:
 * <ul>
 *   <li><b>СТРИБОК (повний)</b> - відрив із землі з підйомом 0.42 за тік (стрибок гравця);</li>
 *   <li><b>ПІДСКОК (неповний)</b> - відрив із землі з іншим підйомом (не 0.42): це і є «мікро-стрибок»;</li>
 *   <li><b>СХОДИНКА</b> - моб піднявся на опору без відриву (step-up до {@code maxUpStep}), це не стрибок;</li>
 *   <li><b>ІМПУЛЬС У ПОВІТРІ</b> - вертикальна швидкість зросла в польоті (рятувальний стрибок, відкидання тощо);</li>
 *   <li><b>НАДМІРНИЙ ІМПУЛЬС</b> - вертикальна швидкість вища за ванільний стрибок (0.42) - так підкидало зомбі у воді.</li>
 * </ul>
 * У кожному рядку: хто з НАШОГО коду натиснув «стрибок» ({@link #noteJumpRequest}) - або що ніхто (тоді це ванільний
 * {@code MoveControl}/інша ціль/фізика), стан води, спринту й поза плавання, умови автостибка {@code MoveControl} і які цілі працюють.
 */
public final class HopAudit {

    /**
     * Ванільний підйом за перший тік стрибка (швидкість відриву, 1.0 * jumpFactor).
     */
    private static final double FULL_JUMP = 0.42;
    /**
     * Допуск при розпізнаванні повного стрибка за підйомом тіку.
     */
    private static final double FULL_JUMP_TOLERANCE = 0.04;
    /**
     * Вертикальна швидкість, вище якої імпульс вважається надмірним (стрибок гравця дає 0.42).
     */
    private static final double EXCESS_VY = 0.5;

    private static final Map<Mob, Snap> SNAPS = new WeakHashMap<>();
    private static final Map<Mob, String> PENDING = new WeakHashMap<>();

    private HopAudit() {
    }

    /**
     * Наш код викликає це ПЕРЕД {@code getJumpControl().jump()}: щоб у рядку підскоку було видно, чия це команда.
     */
    public static void noteJumpRequest(Mob mob, String who) {
        if (mob == null || !DebugLog.on(DebugLog.Cat.JUMP)) {
            return;
        }
        String prev = PENDING.get(mob);
        PENDING.put(mob, prev == null ? who : (prev.contains(who) ? prev : prev + " + " + who));
    }

    /**
     * Щотіку з {@code PathNavigation#tick} (TAIL).
     */
    public static void onTick(Mob mob) {
        if (mob == null || mob.level().isClientSide() || !DebugLog.on(DebugLog.Cat.JUMP)) {
            return;
        }
        Snap s = SNAPS.computeIfAbsent(mob, k -> new Snap());
        int now = mob.tickCount;
        double y = mob.getY();
        Vec3 v = mob.getDeltaMovement();
        boolean onGround = mob.onGround();
        if (s.tick == now - 1) {
            analyse(mob, s, y, v.y, onGround);
        }
        s.tick = now;
        s.y = y;
        s.vy = v.y;
        s.onGround = onGround;
        s.inWater = mob.isInWater();
        s.sprinting = mob.isSprinting();
        s.swimming = mob.isSwimming();
        String asked = PENDING.remove(mob);
        s.asked = asked == null ? "" : asked;
        s.moveControl = (onGround || s.inWater) ? moveControlHint(mob) : "";
    }

    private static void analyse(Mob mob, Snap s, double y, double vy, boolean onGround) {
        double dy = y - s.y;
        String kind = null;
        if (s.onGround && !onGround && dy > 0.02) {
            kind = Math.abs(dy - FULL_JUMP) <= FULL_JUMP_TOLERANCE ? "СТРИБОК (повний, як у гравця)" : "ПІДСКОК НЕПОВНИЙ (не 0.42!)";
        } else if (s.onGround && onGround && dy > 0.02) {
            kind = "СХОДИНКА (step-up без відриву)";
        } else if (!s.onGround && !onGround && !s.inWater && !mob.isInWater() && vy - s.vy > 0.05) {
            kind = "ІМПУЛЬС У ПОВІТРІ (швидкість зросла в польоті)";
        }
        if (!onGround && dy > 0.2) {
            s.rising++;
        } else {
            s.rising = 0;
            s.risingLogged = false;
        }
        if (kind == null && s.rising >= 5 && !s.risingLogged) {
            s.risingLogged = true;
            kind = "ТРИВАЛИЙ ПІДЙОМ (" + s.rising + " тіків поспіль із підйомом > 0.2 бл/тік - це не один стрибок: щось штовхає вгору щотіку)";
        }
        if (vy > EXCESS_VY && (kind == null || !kind.startsWith("НАДМІРНИЙ"))) {
            kind = "НАДМІРНИЙ ВЕРТИКАЛЬНИЙ ІМПУЛЬС (> стрибка гравця)" + (kind == null ? "" : " [" + kind + "]");
        }
        if (kind == null) {
            return;
        }
        String key = "hop|" + mob.getId() + "|" + (kind.length() > 12 ? kind.substring(0, 12) : kind);
        if (!DebugLog.throttle(key, 150L)) {
            return;
        }
        DebugLog.log(DebugLog.Cat.JUMP, mob, "[ПІДСКОК] " + kind
                + " | y " + f(s.y) + " -> " + f(y) + " (dy=" + f(dy) + ") vy " + f(s.vy) + " -> " + f(vy)
                + " | onGround " + s.onGround + " -> " + onGround
                + " | вода " + s.inWater + " -> " + mob.isInWater()
                + " | спринт=" + s.sprinting + " плавання(поза)=" + s.swimming
                + " | горизонт.зіткнення=" + mob.horizontalCollision
                + " | команду стрибка дав: " + (s.asked.isEmpty() ? "НІХТО з нашого коду (ванільний MoveControl / інша ціль / фізика)" : s.asked)
                + (s.moveControl.isEmpty() ? "" : " | " + s.moveControl)
                + " | GapJumpAssist.active=" + GapJumpAssistGoal.isActive(mob)
                + " переслідує=" + (PursuitEnemyBehavior.getChasePosition(mob) != null)
                + " | цілі, що працюють: " + runningGoals(mob)
                + " | pos=" + mob.position());
    }

    /**
     * Те, що {@code MoveControl.tick()} вирішить щодо автостибка в цьому тіку (формули ванілі): ціль вища за {@code maxUpStep} або в клітинці
     * моба є колізійна форма, вища за його ноги (плита, килим, сніг...). Порожній рядок - MoveControl нічого не хоче.
     */
    private static String moveControlHint(Mob mob) {
        MoveControl mc = mob.getMoveControl();
        if (!mc.hasWanted()) {
            return "";
        }
        double dx = mc.getWantedX() - mob.getX();
        double dz = mc.getWantedZ() - mob.getZ();
        double d2 = mc.getWantedY() - mob.getY();
        boolean higher = d2 > (double) mob.maxUpStep() && dx * dx + dz * dz < (double) Math.max(1.0F, mob.getBbWidth());
        BlockPos pos = mob.blockPosition();
        BlockState state = mob.level().getBlockState(pos);
        VoxelShape shape = state.getCollisionShape(mob.level(), pos);
        boolean shapeCond = !shape.isEmpty() && mob.getY() < shape.max(Direction.Axis.Y) + (double) pos.getY()
                && !state.is(BlockTags.DOORS) && !state.is(BlockTags.FENCES);
        return "MoveControl: ціль=(" + f(mc.getWantedX()) + ", " + f(mc.getWantedY()) + ", " + f(mc.getWantedZ()) + ") d2=" + f(d2)
                + " (maxUpStep=" + f(mob.maxUpStep()) + ") ціль_вища=" + higher + " форма_в_клітинці_моба=" + (shape.isEmpty() ? "порожньо" : "висота "
                + f(shape.max(Direction.Axis.Y))) + " -> автостибок_MoveControl=" + (higher || shapeCond);
    }

    private static String runningGoals(Mob mob) {
        StringBuilder sb = new StringBuilder();
        for (WrappedGoal wg : mob.goalSelector.getAvailableGoals()) {
            if (!wg.isRunning()) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append(", ");
            }
            sb.append('[').append(wg.getPriority()).append(']').append(wg.getGoal().getClass().getSimpleName());
        }
        return sb.length() == 0 ? "нема" : sb.toString();
    }

    private static String f(double value) {
        return String.format(Locale.ROOT, "%.3f", value);
    }

    private static final class Snap {
        int tick = -1000;
        double y;
        double vy;
        boolean onGround;
        boolean inWater;
        boolean sprinting;
        boolean swimming;
        /**
         * Хто з нашого коду натиснув «стрибок» у цьому тіку (до знімка).
         */
        String asked = "";
        /**
         * Що ванільний MoveControl вирішить щодо автостибка в цьому тіку (обчислено на тих самих даних, що й у ньому).
         */
        String moveControl = "";
        /**
         * Скільки тіків поспіль моб піднімався швидше за 0.2 бл/тік, не стоячи на землі (звичайний стрибок так іде лише 3 тіки).
         */
        int rising;
        boolean risingLogged;
    }
}
