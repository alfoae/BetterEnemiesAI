package com.example.examplemod.Enemy.EnemyMovement.Swimming;

import com.example.examplemod.Config;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Drowned;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;

/**
 * v29: коли втопленик має режим плавання (поза, хітбокс 0.6). Ванільний {@code Drowned.updateSwimming} вмикає його вже від ДОТИКУ до води
 * ({@code isInWater}), тож на мілководді втопленик «плив» лежачи. Тут правило ({@link SwimMath#drownedSwims}): режим плавання є ЛИШЕ коли
 * хітбокс повністю у воді - і для входу, і для утримання. Ним користуються {@code DrownedAmphibiousMovement}, {@code BetterDrownedGoalAi}
 * і (для самого ванільного оновлення) {@code DrownedMixin}.
 */
public final class DrownedSwimState {

    /**
     * Допуск при порівнянні висоти води з верхом хітбокса (похибка float у висоті рідини).
     */
    private static final double EPS = 1.0E-4;

    private DrownedSwimState() {
    }

    /**
     * Чи має втопленик плавати зараз.
     *
     * @param wantsToSwim чи хоче він плавати зараз за логікою бою (у воді і не заряджає тризуб тощо)
     */
    public static boolean decide(Drowned mob, boolean wantsToSwim) {
        if (!Config.DROWNED_SWIM_NEEDS_SUBMERSION.get()) {
            return wantsToSwim && mob.isInWater();
        }
        return SwimMath.drownedSwims(wantsToSwim && !mob.isPassenger(), hitboxFullyInWater(mob));
    }

    /**
     * Чи весь ПОТОЧНИЙ хітбокс моба (стоячий - 1.95, плавальний - 0.6) лежить у воді: кожна клітинка, яку він перетинає, - вода, і рівень води
     * в ній сягає верху тієї частини хітбокса, що в цій клітинці (для джерела поверхня на 8/9 висоти блока, для течії - нижча).
     */
    public static boolean hitboxFullyInWater(Mob mob) {
        AABB box = mob.getBoundingBox();
        Level level = mob.level();
        int x0 = Mth.floor(box.minX);
        int x1 = Mth.ceil(box.maxX);
        int y0 = Mth.floor(box.minY);
        int y1 = Mth.ceil(box.maxY);
        int z0 = Mth.floor(box.minZ);
        int z1 = Mth.ceil(box.maxZ);
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int x = x0; x < x1; x++) {
            for (int z = z0; z < z1; z++) {
                for (int y = y0; y < y1; y++) {
                    pos.set(x, y, z);
                    FluidState fluid = level.getFluidState(pos);
                    if (!fluid.is(FluidTags.WATER)) {
                        return false;
                    }
                    double waterTop = y + fluid.getHeight(level, pos);
                    double boxTopInCell = Math.min(box.maxY, y + 1.0);
                    if (waterTop < boxTopInCell - EPS) {
                        return false;
                    }
                }
            }
        }
        return true;
    }
}
