package com.example.examplemod.mobAi.Mixin;

import com.example.examplemod.BetterEnemiesAI;
import com.example.examplemod.Config;
import com.example.examplemod.Enemy.EnemyBehavior.EnemyPursuit_N_Search.PursuitBehavior.PursuitEnemyBehavior;
import com.example.examplemod.Enemy.EnemyBehavior.EnemyPursuit_N_Search.PursuitBehavior.PursuitEnemyMeleeBehavior;
import com.example.examplemod.mobAi.Goal.BetterDrownedGoalAi;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.ai.navigation.GroundPathNavigation;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.entity.monster.Drowned;
import net.minecraft.world.item.TridentItem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Drowned.class)
public class DrownedMixin {

    /**
     * v28: чи плавав втопленик до цього виклику {@code updateSwimming} (ванільне оновлення вмикає плавання вже від дотику до води).
     */
    @Unique
    private boolean examplemod$wasSwimming;
    /**
     * v28: його наземна навігація (ванільний {@code groundNavigation}) - щоб повернути її, коли не даємо увімкнути плавання.
     */
    @Unique
    private PathNavigation examplemod$groundNavigation;

    @Inject(method = "updateSwimming", at = @At("HEAD"), require = 0)
    private void examplemod$swimBefore(CallbackInfo ci) {
        Drowned drowned = (Drowned) (Object) this;
        this.examplemod$wasSwimming = drowned.isSwimming();
        if (drowned.getNavigation() instanceof GroundPathNavigation ground) {
            this.examplemod$groundNavigation = ground;
        }
    }

    /**
     * v28: плавання втопленика вмикається, лише коли він занурився з головою ({@code isUnderWater}); утримується, поки хітбокс хоч торкається
     * води (це вже робить ванільний {@code updateSwimming}). Ванілі достатньо було доторкнутись до води (мілководдя), і втопленик «плив» лежачи.
     * Правило - {@link com.example.examplemod.Enemy.EnemyMovement.Swimming.DrownedSwimState}. {@code require = 0}: якщо метод у цій версії
     * називається інакше, міксин просто не діє (ванільна поведінка), а не валить завантаження.
     */
    @Inject(method = "updateSwimming", at = @At("TAIL"), require = 0)
    private void examplemod$swimAfter(CallbackInfo ci) {
        Drowned drowned = (Drowned) (Object) this;
        if (drowned.level().isClientSide() || !Config.DROWNED_SWIM_NEEDS_SUBMERSION.get()) {
            return;
        }
        boolean enteredNow = drowned.isSwimming() && !this.examplemod$wasSwimming;
        if (enteredNow && !(drowned.isUnderWater() && drowned.level().getFluidState(drowned.blockPosition()).is(FluidTags.WATER))) {
            drowned.setSwimming(false);
            if (this.examplemod$groundNavigation != null) {
                ((MobAccessor) drowned).setNavigation(this.examplemod$groundNavigation);
            }
        }
    }

    @Inject(method = "populateDefaultEquipmentSlots", at = @At("TAIL"))
    private void examplemod$replaceDrownedTridentGoal(RandomSource random, DifficultyInstance difficulty, CallbackInfo ci) {
        Drowned drowned = (Drowned) (Object) this;

        // ГАРД: populateDefaultEquipmentSlots — той самий тип методу, що й <init> у Piglin, що
        // виявився здатним спрацювати більше одного разу на ту саму сутність. Якщо це трапляється
        // тут теж — без гарда другий прохід не знайде що видаляти (Trident/MeleeAttackGoal уже
        // прибрані першим проходом), зате додасть ДРУГУ незалежну копію PursuitEnemyBehavior і
        // BetterDrownedGoalAi з власними, розсинхронізованими attackTime/seeTime/strafingTime.
        // ВАЖЛИВО: щоб цей гард не з'їдав ЛЕГІТИМНЕ перше спрацювання — ZombieMixin ОБОВ'ЯЗКОВО
        // повинен ігнорувати Drowned (Drowned extends Zombie!), інакше його PursuitEnemyBehavior
        // (доданий раніше, через registerGoals()) буде тут сприйнятий як "вже є" і весь цей блок
        // пропуститься — саме це й було справжньою причиною "дровнед стріляє без випередження".
        boolean alreadyAdded = drowned.goalSelector.getAvailableGoals().stream()
                .anyMatch(g -> g.getGoal() instanceof PursuitEnemyBehavior);
        if (alreadyAdded) {
            BetterEnemiesAI.LOGGER.warn("DrownedMixin: replaceDrownedTridentGoal fired more than once "
                    + "for {} -- populateDefaultEquipmentSlots called >1 time, skipping duplicate", drowned);
            return;
        }

        drowned.goalSelector.getAvailableGoals().removeIf(goal ->
                goal.getGoal().getClass().getName().contains("Trident")
                        || goal.getGoal() instanceof MeleeAttackGoal
        );

        drowned.goalSelector.addGoal(0, new PursuitEnemyBehavior(drowned, true));
        drowned.goalSelector.addGoal(1, new BetterDrownedGoalAi(drowned, 1.0D, 40));

        // Melee-фолбек — ЛИШЕ коли дровнед НЕ тримає тризуб (BetterDrownedGoalAi.canUse() і так
        // вимагає тризуб, тож ці два Goal-и за конструкцією ніколи не претендують на керування
        // одночасно — номер пріоритету тут не про конфлікт між ними, а суто для чистоти списку).
        // Без цього тризубний дровнед завжди мав хоч щось (ванільний Trident-Goal, поки не
        // видалений), а без тризуба — не мав НІЧОГО: PursuitEnemyBehavior коректно вів стан
        // CHASING/GOING_TO_LAST_SEEN/SEARCHING, але жоден Goal рух і атаку не забирав.
        drowned.goalSelector.addGoal(2, new PursuitEnemyMeleeBehavior(drowned, 1.0D,
                m -> !m.isHolding(is -> is.getItem() instanceof TridentItem)));

        drowned.setCanPickUpLoot(true);
    }
}