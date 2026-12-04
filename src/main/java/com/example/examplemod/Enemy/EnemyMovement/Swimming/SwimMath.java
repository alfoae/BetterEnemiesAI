package com.example.examplemod.Enemy.EnemyMovement.Swimming;

/**
 * v28: чиста математика плавання наземних мобів (без Minecraft-типів - тестується окремо, як {@code FallMath}/{@code DropMath}).
 * <p>
 * Що відбувається у воді у ванілі, і чому моб застрягає. Спринтуючий моб у воді не має гравітації ({@code getFluidFallingAdjustedMovement}
 * пропускає сили тяжіння, коли {@code isSprinting()}), а наш {@code applyDefaultRun} тримає спринт, поки моб заагрений. Тож після падіння у
 * воду він гальмується опором і ВИСИТЬ там, де зупинився: не торкається дна ({@code onGround == false}, а ванільний ступінь через
 * {@code maxUpStep} працює лише з опорою), не спливає (зомбі, на відміну від мобів із {@code FloatGoal}, не тисне «пробіл»), а вузли шляху ведуть
 * по дну, тож «досягнути» їх за висотою він не може. Цей модуль повертає мобу те, що робить гравець у воді: тримає «пробіл» (ванільна логіка
 * {@code jumpInLiquid}/стрибок із води сама підносить ноги до ~0.85 бл над поверхнею) і веде мобa до берега, з якого можна вилізти.
 */
public final class SwimMath {

    /**
     * Глибина води над ногами (блоків), нижче якої моб просто «бреде» дном (ванільний поріг: нижче нього «пробіл» дає справжній стрибок, а не
     * сплиття). У такій воді моб лишається на звичайній навігації.
     */
    public static final double SHALLOW = 0.4;

    /**
     * Опора вважається береговою (мілина, уступ), якщо її верх не нижче поверхні води більше ніж на стільки блоків. Глибше - це дно: пливемо над ним.
     */
    public static final double SHORE_BELOW = 0.35;

    /**
     * Скільки променів у віялі пошуку берега (поворот між сусідніми 360/RAYS градусів). Один із них завжди дивиться на ціль.
     */
    public static final int RAYS = 24;

    /**
     * Крок вздовж променя, блоків.
     */
    public static final double RAY_STEP = 0.5;

    /**
     * Вага відстані від берега до цілі проти довжини запливу: {@code score = плисти + вага * (берег -> ціль)}. 0.8: берег ближче до цілі вигідніший,
     * але не ціною довгого запливу в бік.
     */
    public static final double TARGET_WEIGHT = 0.8;

    /**
     * Ближче за стільки блоків по горизонталі до цілі моб пливе просто до неї (б'є), а не до берега.
     */
    public static final double NEAR_TARGET = 2.5;

    private SwimMath() {
    }

    /**
     * Шукає найкращий берег віялом променів від моба: кожен промінь іде по воді, доки не натрапить на стовпчик з опорою. Якщо верх опори не вище
     * {@code maxRise} над поверхнею води і над нею вільно для тіла - це берег-кандидат (промінь на цьому закінчується); занадто висока стіна, вузький
     * простір чи порожнеча промінь просто обривають.
     *
     * @param surfaceY   висота поверхні води в стовпчику моба
     * @param radius     на яку відстань шукати берег
     * @param maxRise    найбільша висота верху берега над поверхнею води, з якої ще можна вилізти
     * @param bannedRays бітова маска променів, від яких відмовились (моб на них застряг)
     * @return найкращий берег або {@code null}
     */
    public static Exit findExit(World world, double fromX, double fromZ, double surfaceY, double targetX, double targetZ,
                                double radius, double maxRise, int bannedRays) {
        double base = Math.atan2(targetZ - fromZ, targetX - fromX);
        Exit best = null;
        for (int ray = 0; ray < RAYS; ray++) {
            if ((bannedRays & (1 << ray)) != 0) {
                continue;
            }
            double angle = base + ray * (2.0 * Math.PI / RAYS);
            double dirX = Math.cos(angle);
            double dirZ = Math.sin(angle);
            int lastX = (int) Math.floor(fromX);
            int lastZ = (int) Math.floor(fromZ);
            for (double d = RAY_STEP; d <= radius; d += RAY_STEP) {
                int cx = (int) Math.floor(fromX + dirX * d);
                int cz = (int) Math.floor(fromZ + dirZ * d);
                if (cx == lastX && cz == lastZ) {
                    continue;
                }
                lastX = cx;
                lastZ = cz;
                double support = world.supportTop(cx, cz, surfaceY);
                if (!Double.isNaN(support)) {
                    double rise = support - surfaceY;
                    if (rise >= -SHORE_BELOW) {
                        if (rise <= maxRise && world.bodyFree(cx, cz, support)) {
                            double ex = cx + 0.5;
                            double ez = cz + 0.5;
                            double score = d + TARGET_WEIGHT * Math.hypot(ex - targetX, ez - targetZ);
                            if (best == null || score < best.score()) {
                                best = new Exit(ex, ez, support, d, score, ray);
                            }
                        }
                        break; // берег (придатний чи ні) закінчує промінь
                    }
                    if (Double.isNaN(world.waterTop(cx, cz, surfaceY))) {
                        break; // глибока опора без води над нею - яма чи край, не вода
                    }
                    continue; // дно глибоко під поверхнею: пливемо над ним
                }
                if (Double.isNaN(world.waterTop(cx, cz, surfaceY))) {
                    break; // ні води, ні опори: порожнеча
                }
            }
        }
        return best;
    }

    /**
     * Чи тиснути «пробіл» (спливати). Якщо ціль на суші чи поза водою - так завжди: треба вибратися. Якщо ціль у воді - лише коли вона вище за моба
     * (на одній глибині моб і так не тоне, бо спринтує).
     */
    public static boolean wantsFloat(boolean targetInWater, double targetY, double mobY) {
        return !targetInWater || targetY > mobY + 0.3;
    }

    /**
     * Правило режиму плавання втопленика - те саме, що у гравця: ВХІД лише коли занурився з головою ({@code underWater}) і блок, у якому він, - вода;
     * УТРИМАННЯ - поки хітбокс хоч торкається води ({@code inWater}). Раніше режим вмикався вже від самого дотику (мілководдя).
     *
     * @param wasSwimming чи плавав він минулого разу
     * @param wants       чи хоче плавати зараз (ціль у воді, не сидить на транспорті тощо)
     */
    public static boolean drownedSwims(boolean wasSwimming, boolean inWater, boolean underWater, boolean fluidAtBlock, boolean wants) {
        if (!wants) {
            return false;
        }
        if (wasSwimming) {
            return inWater;
        }
        return underWater && fluidAtBlock;
    }

    /**
     * Те, що модулю треба знати про стовпчики світу. Реалізація - {@code SwimProbe}; у тестах - прості сітки.
     */
    public interface World {
        /**
         * Верх води в стовпчику {@code (x, z)} біля висоти {@code nearY}, або {@code NaN}, якщо там води нема.
         */
        double waterTop(int x, int z, double nearY);

        /**
         * Верх безперервної опори (блок, плита), що починається біля поверхні води {@code surfaceY}, або {@code NaN}, якщо опори в цьому стовпчику нема.
         * Звис над водою, не пов'язаний з опорою знизу, опорою не є.
         */
        double supportTop(int x, int z, double surfaceY);

        /**
         * Чи вільне місце для тіла моба над верхом опори {@code top}.
         */
        boolean bodyFree(int x, int z, double top);
    }

    /**
     * Обраний берег.
     *
     * @param x,z          центр клітинки берега
     * @param top          верх опори (куди ставати)
     * @param swimDistance скільки пливти до нього, блоків
     * @param score        оцінка (менше - краще)
     * @param ray          номер променя (для відмови від нього, якщо моб на ньому застряг)
     */
    public record Exit(double x, double z, double top, double swimDistance, double score, int ray) {
    }
}
