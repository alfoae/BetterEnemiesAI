package com.example.examplemod.Enemy.EnemyMovement.Swimming;

import com.example.examplemod.debug.DebugLog;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.navigation.GroundPathNavigation;
import net.minecraft.world.entity.monster.Drowned;

/**
 * v29: у воді наземні моби поводяться ВАНІЛЬНО. Плавати «як гравець» (режим плавання: лежача поза, хітбокс 0.6) може лише втопленик
 * ({@link DrownedSwimState}); решта мобів у воді ходить по дну/пливе так, як у ванілі.
 * <p>
 * Звідки бралось «плавання» в зомбі й чому воно підкидало його вгору:
 * <ul>
 *   <li>{@code Run_N_JumpUtils.applyDefaultRun} тримає спринт, поки моб заагрений. А ванільний {@code Entity.updateSwimming} вмикає режим
 *       плавання в БУДЬ-ЯКОЇ істоти, що спринтує з головою під водою, - тож заагрений зомбі міг «поплисти» лежачи, як гравець;</li>
 *   <li>спринтуючий моб у воді не має гравітації ({@code LivingEntity.getFluidFallingAdjustedMovement} її пропускає) і гальмується опором
 *       0.9 замість 0.8, тож він висів у товщі води, а не ходив по дну, як у ванілі (ванільний зомбі ніколи не спринтує);</li>
 *   <li>до v29 ще й сам мод утримував «пробіл» у воді ({@code ZombieSwimMovement}) - цього більше нема.</li>
 * </ul>
 * Правило: поки моб (крім втопленика) у воді, спринт вимкнений, а режим плавання - ніколи не вмикається. Викликається щотіку з
 * {@code PathNavigation#tick} (TAIL) - тобто ПІСЛЯ цілей (які виставляють спринт) і ПЕРЕД {@code travel()} цього тіку.
 */
public final class VanillaSwimRules {

    private VanillaSwimRules() {
    }

    public static void onNavigationTick(Mob mob) {
        if (mob == null || mob.level().isClientSide()) {
            return;
        }
        // Лише наземна навігація: риби, дельфіни, літуни й втопленик у режимі плавання (водна навігація) - не наші.
        if (!(mob.getNavigation() instanceof GroundPathNavigation)) {
            return;
        }
        boolean inWater = mob.isInWater();
        if (!inWater && !mob.isSwimming()) {
            return;
        }
        if (mob.isSwimming() && !(mob instanceof Drowned)) {
            mob.setSwimming(false);
            DebugLog.logThrottled(DebugLog.Cat.NAV, mob, "vswim-pose|" + mob.getId(), 1000L,
                    () -> "ВАНІЛЬНЕ ПЛАВАННЯ: режим плавання (поза/хітбокс 0.6) вимкнено - він лише в втопленика"
                            + " | pos=" + mob.position() + " спринт=" + mob.isSprinting());
        }
        if (inWater && mob.isSprinting()) {
            mob.setSprinting(false);
            DebugLog.logThrottled(DebugLog.Cat.NAV, mob, "vswim-sprint|" + mob.getId(), 1000L,
                    () -> "ВАНІЛЬНЕ ПЛАВАННЯ: спринт у воді вимкнено (ванільний моб у воді не спринтує: інакше нема гравітації й опір 0.9)"
                            + " | pos=" + mob.position() + " vel=" + mob.getDeltaMovement());
        }
    }
}
