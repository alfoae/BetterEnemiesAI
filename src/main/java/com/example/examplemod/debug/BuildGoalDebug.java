package com.example.examplemod.debug;

import net.minecraft.core.BlockPos;

import java.util.Map;

/**
 * v30 (ДЕБАГ Break_N_Build): контракт «цю ціль можна розкласти по полицях у дебаг-логу». Його реалізують
 * {@code TowerClimbGoal}, {@code BuildPathGoal} і {@code DigThroughWallsGoal}; {@link BuildTrace} щотіку порівнює
 * {@link #debugStable()} із попереднім значенням і пише КОЖНУ зміну, а {@link #debugVolatile()} кладе в покадровий рядок.
 * <p>
 * Усі методи лише ЧИТАЮТЬ поля цілі - жодного виклику, що міг би змінити стан гри (кеш шляху, трекери, світ).
 */
public interface BuildGoalDebug {

    /**
     * Стабільні поля: змінюються рідко (стадія, колонка стовпа, цілі, напрям стіни...). Кожна зміна = рядок у лозі.
     * Порядок вставки зберігається (використовуй {@code LinkedHashMap}).
     */
    Map<String, String> debugStable();

    /**
     * Летючі поля (таймери, лічильники, «скільки тіків тому»): змінюються щотіку, тому йдуть лише в покадровий рядок.
     */
    String debugVolatile();

    /**
     * Причина останнього {@code canContinueToUse()==false} у вигляді {@code "текст@тік_моба"}, або порожній рядок.
     * За тіком трасувальник відрізняє «ціль завершилась сама» від «її перехопили».
     */
    String debugStopWhy();

    /**
     * Іменовані точки цілі для карти зони: ключі {@code pillar}, {@code sidestep}, {@code flat7}, {@code landing},
     * {@code target}. За замовчуванням порожньо.
     */
    default Map<String, BlockPos> debugPoints() {
        return Map.of();
    }
}
