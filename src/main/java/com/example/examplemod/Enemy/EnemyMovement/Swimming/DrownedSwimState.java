package com.example.examplemod.Enemy.EnemyMovement.Swimming;

import com.example.examplemod.Config;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.monster.Drowned;

/**
 * v28: коли втопленик вмикає режим плавання (поза, хітбокс 0.6). Ванільний {@code Drowned.updateSwimming} вмикає його вже від ДОТИКУ до води
 * ({@code isInWater}), тож на мілководді втопленик «плив» лежачи. Тут правило гравця ({@link SwimMath#drownedSwims}): вхід - лише з головою під
 * водою, утримання - поки хітбокс хоч торкається води. Ним користуються {@code DrownedAmphibiousMovement}, {@code BetterDrownedGoalAi} і
 * (для самого ванільного оновлення) {@code DrownedMixin}.
 */
public final class DrownedSwimState {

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
        boolean fluidAtBlock = mob.level().getFluidState(mob.blockPosition()).is(FluidTags.WATER);
        return SwimMath.drownedSwims(mob.isSwimming(), mob.isInWater(), mob.isUnderWater(), fluidAtBlock,
                wantsToSwim && !mob.isPassenger());
    }
}
