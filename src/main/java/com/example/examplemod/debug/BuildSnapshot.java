package com.example.examplemod.debug;

import com.example.examplemod.Enemy.EnemyBehavior.EnemyBreak_N_Build.EnemyBreak_N_BuildUtils;
import com.example.examplemod.Enemy.EnemyBehavior.EnemyBreak_N_Build.TemporaryBlockData;
import com.example.examplemod.Enemy.EnemyBehavior.EnemyBreak_N_Build.TowerZoneData;
import com.example.examplemod.Enemy.EnemyBehavior.EnemyPursuit_N_Search.PursuitBehavior.PursuitEnemyBehavior;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.WrappedGoal;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.Vec3;

import java.util.*;

/**
 * v30 (ДЕБАГ Break_N_Build): розділи знімка стану моба для {@link MobDebug#snapshot} ({@code /bedebug dump}, сторож
 * {@link MobWatchdog}, детектор «НЕМАЄ ПРОГРЕСУ» у {@link BuildTrace}). Усе - лише читання.
 */
public final class BuildSnapshot {

    private BuildSnapshot() {
    }

    private static void section(StringBuilder sb, String title, Body body) {
        sb.append("\n=== BREAK_N_BUILD: ").append(title).append(" ===\n");
        try {
            body.write(sb);
        } catch (Throwable t) {
            sb.append("    (помилка розділу: ").append(t).append(")\n");
        }
    }

    /**
     * Дописує до знімка всі розділи Break_N_Build. Викликається з {@link MobDebug#snapshot}.
     */
    public static void append(StringBuilder sb, Mob mob) {
        section(sb, "КОНФІГ", s -> s.append("    ").append(BuildDebug.configLine()).append('\n'));

        section(sb, "ПЕРЕДУМОВИ І СТАН ПЕРЕСЛІДУВАННЯ", s -> {
            Vec3 chase = PursuitEnemyBehavior.getChasePosition(mob);
            Player player = PursuitEnemyBehavior.getTrackedPlayer(mob);
            s.append("    стан=").append(BuildTrace.pursuitState(mob)).append('\n');
            s.append("    ").append(BuildDebug.predicates(mob)).append('\n');
            s.append("    chasePos=").append(BuildDebug.v(chase));
            if (player != null) {
                s.append(" | гравець=").append(player.getName().getString()).append(' ').append(BuildDebug.v(player.position()))
                        .append(" на_землі=").append(player.onGround()).append(" блок_опори=")
                        .append(BuildDebug.p(player.getOnPos())).append(" Δy(гравець-моб)=")
                        .append(BuildDebug.f2(player.getY() - mob.getY()));
            }
            s.append('\n');
            s.append("    ").append(BuildDebug.mobBrief(mob)).append('\n');
        });

        section(sb, "ЦІЛІ: пріоритети, прапорці, поля, причини зупинки", s -> {
            List<WrappedGoal> all = new ArrayList<>(mob.goalSelector.getAvailableGoals());
            all.sort(Comparator.comparingInt(WrappedGoal::getPriority));
            for (WrappedGoal wg : all) {
                Goal g = wg.getGoal();
                if (!(g instanceof BuildGoalDebug bd)) {
                    continue;
                }
                s.append("    ").append(wg.isRunning() ? "* " : "  ").append('[').append(wg.getPriority()).append("] ")
                        .append(BuildTrace.shortName(g)).append(' ').append(wg.getFlags()).append('\n');
                s.append("        стабільні поля: ").append(bd.debugStable()).append('\n');
                s.append("        летючі: ").append(bd.debugVolatile()).append('\n');
                s.append("        точки: ").append(bd.debugPoints()).append('\n');
                String why = bd.debugStopWhy();
                s.append("        остання причина canContinueToUse()==false: ").append(why.isEmpty() ? "(не було)" : why).append('\n');
            }
            s.append("    усі цілі моба: ").append(BuildTrace.goalsTable(all)).append('\n');
            s.append("    останні canUse(): ").append(BuildDebug.canUseSummary(mob)).append('\n');
        });

        section(sb, "ТРЕКЕРИ «заблоковано», КЕШ ШЛЯХУ, ТЕМП ПОСТАНОВКИ", s -> {
            s.append("    трекери: ").append(EnemyBreak_N_BuildUtils.debugTrackers(mob)).append('\n');
            s.append("    ").append(EnemyBreak_N_BuildUtils.debugCacheInfo(mob)).append('\n');
            s.append("    постановка: ").append(EnemyBreak_N_BuildUtils.debugPlaceState(mob)).append('\n');
            s.append("    остання робота (блок поставлено/зламано): ").append(mob.tickCount - BuildDebug.lastProgressTick(mob))
                    .append(" тіків тому\n");
        });

        section(sb, "ЗОНА ГРАВЦЯ І КАРТА (@ моб, ! гравець, O колонка стовпа, S sidestep, 7 рівний майданчик, L посадка, T ціль)", s -> {
            Player player = PursuitEnemyBehavior.getTrackedPlayer(mob);
            if (player == null) {
                s.append("    відстежуваного гравця нема\n");
                return;
            }
            TowerZoneData zone = TowerZoneData.debugGet(player.getUUID());
            if (zone == null) {
                s.append("    зони для цього гравця ще нема (жоден моб не лізе вгору) або вже забута\n");
                return;
            }
            Map<String, BlockPos> pts = new HashMap<>();
            for (WrappedGoal wg : mob.goalSelector.getAvailableGoals()) {
                if (wg.getGoal() instanceof BuildGoalDebug bd) {
                    for (Map.Entry<String, BlockPos> e : bd.debugPoints().entrySet()) {
                        if (e.getValue() != null) {
                            pts.putIfAbsent(e.getKey(), e.getValue());
                        }
                    }
                }
            }
            s.append("    ").append(zone.debugSummary()).append('\n');
            s.append(BuildDebug.zoneMapText(zone, EnemyBreak_N_BuildUtils.feetCell(mob), player.getOnPos().above(),
                    pts.get("pillar"), pts.get("sidestep"), pts.get("flat7"), pts.get("landing"), pts.get("target"))).append('\n');
        });

        section(sb, "ТИМЧАСОВІ БЛОКИ (мод поставив, зникнуть за часом)", s -> {
            if (!(mob.level() instanceof ServerLevel level)) {
                s.append("    (не серверний світ)\n");
                return;
            }
            TemporaryBlockData data = TemporaryBlockData.get(level);
            Map<BlockPos, Long> snap = data.snapshot();
            long now = level.getGameTime();
            s.append("    відстежується блоків у цьому вимірі: ").append(snap.size()).append(" | gt=").append(now).append('\n');
            BlockPos here = mob.blockPosition();
            List<Map.Entry<BlockPos, Long>> near = new ArrayList<>();
            for (Map.Entry<BlockPos, Long> e : snap.entrySet()) {
                if (e.getKey().distSqr(here) <= 8 * 8) {
                    near.add(e);
                }
            }
            near.sort(Comparator.comparingDouble(e -> e.getKey().distSqr(here)));
            s.append("    у радіусі 8 від моба: ").append(near.size()).append('\n');
            int shown = 0;
            for (Map.Entry<BlockPos, Long> e : near) {
                if (shown++ >= 40) {
                    s.append("    ... (ще ").append(near.size() - 40).append(")\n");
                    break;
                }
                Block placed = data.getPlacedBlock(e.getKey());
                s.append("      ").append(BuildDebug.p(e.getKey())).append(" записаний_блок=")
                        .append(placed == null ? "?" : BuiltInRegistries.BLOCK.getKey(placed).getPath())
                        .append(" зараз=").append(BuildDebug.st(level.getBlockState(e.getKey())))
                        .append(" зникне_через=").append(BuildDebug.ticksText(e.getValue() - now)).append('\n');
            }
        });

        section(sb, "ШАРИ НАВКОЛО НОГАМИ МОБА (@ ноги, h голова, T наш тимчасовий блок, # суцільний, ~ рідина, . повітря, o інше)", s -> {
            Level level = mob.level();
            TemporaryBlockData data = level instanceof ServerLevel sl ? TemporaryBlockData.get(sl) : null;
            BlockPos feet = EnemyBreak_N_BuildUtils.feetCell(mob);
            final int radius = 3;
            for (int dy = 3; dy >= -2; dy--) {
                s.append("    шар Y=").append(feet.getY() + dy).append(" (ноги").append(dy >= 0 ? "+" : "").append(dy).append(")\n");
                for (int dz = -radius; dz <= radius; dz++) {
                    s.append("      ");
                    for (int dx = -radius; dx <= radius; dx++) {
                        BlockPos pos = feet.offset(dx, dy, dz);
                        char c;
                        if (dx == 0 && dz == 0 && dy == 0) {
                            c = '@';
                        } else if (dx == 0 && dz == 0 && dy == 1) {
                            c = 'h';
                        } else if (data != null && data.isTracked(pos) && level.getBlockState(pos).isSolid()) {
                            c = 'T';
                        } else {
                            c = BuildDebug.sym(level, pos);
                        }
                        s.append(c).append(' ');
                    }
                    s.append('\n');
                }
            }
        });
    }

    /**
     * Карта зони гравця для команди {@code /bedebug zone}: підсумок + карта з усіма зомбі в радіусі 40 блоків.
     */
    public static String zoneForPlayer(ServerPlayer player) {
        StringBuilder sb = new StringBuilder("[ZONE] /bedebug zone для ").append(player.getName().getString())
                .append(" gt=").append(player.level().getGameTime()).append('\n');
        try {
            TowerZoneData zone = TowerZoneData.debugGet(player.getUUID());
            if (zone == null) {
                sb.append("    зони для цього гравця нема (жоден моб ще не ліз до нього вгору) або вона вже забута");
                return sb.toString();
            }
            sb.append("    ").append(zone.debugSummary()).append('\n');
            List<ZoneDebug.Marker> markers = new ArrayList<>();
            BlockPos playerFeet = player.getOnPos().above();
            markers.add(new ZoneDebug.Marker(playerFeet.getX(), playerFeet.getZ(), '!', "гравець"));
            List<Zombie> zombies = player.level().getEntitiesOfClass(Zombie.class, player.getBoundingBox().inflate(40.0));
            int index = 0;
            for (Zombie z : zombies) {
                BlockPos feet = EnemyBreak_N_BuildUtils.feetCell(z);
                markers.add(new ZoneDebug.Marker(feet.getX(), feet.getZ(), index == 0 ? '@' : 'z', "зомбі#" + z.getId()));
                index++;
            }
            sb.append(ZoneDebug.render(BuildDebug.zoneView(zone), markers));
        } catch (Throwable t) {
            sb.append("    (помилка: ").append(t).append(')');
        }
        return sb.toString();
    }

    private interface Body {
        void write(StringBuilder s);
    }
}
