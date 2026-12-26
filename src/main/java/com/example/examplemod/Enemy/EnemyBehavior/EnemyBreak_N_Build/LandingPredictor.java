package com.example.examplemod.Enemy.EnemyBehavior.EnemyBreak_N_Build;

import com.example.examplemod.Enemy.EnemyBehavior.EnemyShootAhead.PlayerVelocityTracker;
import com.example.examplemod.Enemy.EnemyMovement.Run_N_Jump.GapJumpPhysics;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * v34: куди приземлиться гравець, якщо й далі триматиме те саме керування. Натиснутих клавіш сервер не бачить, але вони вже
 * "сидять" у фактичному русі: наскільки горизонтальна швидкість змінилась понад тертя повітря за останній тік - це і є внесок
 * клавіш і камери. Далі - ванільна фізика гравця в повітрі до першої опори знизу. Рахується щотіку, тож відпустив чи повернув -
 * наступні тіки дають нову дугу.
 */
final class LandingPredictor {

    private static final int MAX_TICKS = 100;          // 5 с польоту - далі прогноз не має сенсу
    private static final double HALF_WIDTH = 0.3;      // половина хітбокса гравця
    private static final double PLAYER_HEIGHT = 1.8;
    private static final double TELEPORT_SPEED = 4.0;  // бл/тік: швидше - це телепорт, а не політ
    private static final double[][] FOOTPRINT = {
            {0, 0}, {HALF_WIDTH, HALF_WIDTH}, {HALF_WIDTH, -HALF_WIDTH}, {-HALF_WIDTH, HALF_WIDTH}, {-HALF_WIDTH, -HALF_WIDTH}};

    private LandingPredictor() {
    }

    /**
     * Клітинка ніг у місці приземлення, або null: гравець не падає (земля/політ/елітри/вода/драбина) чи опори не видно.
     */
    static BlockPos predictStanding(Level level, Player player) {
        if (player.onGround() || player.isFallFlying() || player.getAbilities().flying || player.isInWater()
                || player.onClimbable() || player.isPassenger()) {
            return null;
        }
        Vec3 last = PlayerVelocityTracker.getLastMove(player);
        if (last == null || last.lengthSqr() > TELEPORT_SPEED * TELEPORT_SPEED) {
            return null;
        }
        Vec3 previous = PlayerVelocityTracker.getPrevMove(player);

        double ax = 0.0;
        double az = 0.0;
        if (previous != null) {
            ax = last.x - previous.x * GapJumpPhysics.AIR_FRICTION;
            az = last.z - previous.z * GapJumpPhysics.AIR_FRICTION;
            double input = Math.sqrt(ax * ax + az * az);
            if (input > GapJumpPhysics.MAX_AIR_ACCEL) { // сильніше в повітрі гравець не розганяється
                ax *= GapJumpPhysics.MAX_AIR_ACCEL / input;
                az *= GapJumpPhysics.MAX_AIR_ACCEL / input;
            }
        }

        double x = player.getX();
        double y = player.getY();
        double z = player.getZ();
        double vx = last.x;
        double vy = last.y;
        double vz = last.z;
        for (int tick = 0; tick < MAX_TICKS && y > level.getMinBuildHeight(); tick++) {
            vx = vx * GapJumpPhysics.AIR_FRICTION + ax;
            vz = vz * GapJumpPhysics.AIR_FRICTION + az;
            vy = (vy - GapJumpPhysics.GRAVITY_PER_TICK) * GapJumpPhysics.VERTICAL_DRAG_PER_TICK;
            // стіна перед гравцем - по цій осі далі не летить
            if (vx != 0.0 && blocked(level, x + vx + Math.signum(vx) * HALF_WIDTH, y, z)) vx = 0.0;
            if (vz != 0.0 && blocked(level, x, y, z + vz + Math.signum(vz) * HALF_WIDTH)) vz = 0.0;
            if (vy > 0.0 && solid(level, x, y + PLAYER_HEIGHT + vy, z)) vy = 0.0; // головою в стелю
            x += vx;
            z += vz;
            if (vy < 0.0) {
                BlockPos landed = floorBetween(level, x, z, y, y + vy);
                if (landed != null) return landed;
            }
            y += vy;
        }
        return null;
    }

    /**
     * Найвища опора під хітбоксом між висотами {@code fromY} і {@code toY} (падіння) - клітинка ніг на ній, або null.
     */
    private static BlockPos floorBetween(Level level, double x, double z, double fromY, double toY) {
        for (int surface = Mth.floor(fromY); surface >= Mth.ceil(toY); surface--) {
            for (double[] corner : FOOTPRINT) {
                BlockPos feet = BlockPos.containing(x + corner[0], surface, z + corner[1]);
                if (level.getBlockState(feet.below()).isSolid() && !level.getBlockState(feet).isSolid()) {
                    return feet;
                }
            }
        }
        return null;
    }

    private static boolean blocked(Level level, double x, double y, double z) {
        return solid(level, x, y, z) || solid(level, x, y + 1.0, z);
    }

    private static boolean solid(Level level, double x, double y, double z) {
        return level.getBlockState(BlockPos.containing(x, y, z)).isSolid();
    }
}
