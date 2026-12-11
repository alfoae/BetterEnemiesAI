package com.example.examplemod.event;

import com.example.examplemod.BetterEnemiesAI;
import com.example.examplemod.Config;
import com.example.examplemod.Enemy.EnemyBehavior.EnemyBreak_N_Build.DigBlockResolver;
import com.example.examplemod.Enemy.EnemyBehavior.EnemyBreak_N_Build.MiningTierData;
import com.example.examplemod.Enemy.EnemyBehavior.EnemyBreak_N_Build.TemporaryBlockData;
import com.example.examplemod.Enemy.EnemyInventory.EnemyStorage.IMobBlockStorage;
import com.example.examplemod.debug.BuildDebug;
import com.example.examplemod.debug.DebugLog;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.AdvancementEvent;
import net.neoforged.neoforge.event.level.BlockDropsEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

import java.util.Map;

/**
 * Всі обробники подій для системи копання/будівництва мобів в одному місці:
 * <ul>
 *   <li>{@link #onAdvancementEarn} — просуває глобальний {@link MiningTierData} тір;</li>
 *   <li>{@link #onLevelTick} — раз на секунду знімає прострочені тимчасові блоки
 *       (ставились через {@link TemporaryBlockData});</li>
 *   <li>{@link #onBlockDrops} — якщо гравець ламає ще НЕ прострочений блок мобу і конфіг каже
 *       "без дропу" — прибирає предмети (сам блок все одно ламається нормально);</li>
 *   <li>{@link #onLivingDeath} — висипає "інвентар" викопаних мобом блоків при його смерті.</li>
 * </ul>
 */
@EventBusSubscriber(modid = BetterEnemiesAI.MODID)
public class EnemyBreak_N_BuildEvents {

    @SubscribeEvent
    public static void onAdvancementEarn(AdvancementEvent.AdvancementEarnEvent event) {
        if (event.getEntity().level().isClientSide()) return;

        ResourceLocation id = event.getAdvancement().id();
        MiningTierData data = MiningTierData.get(event.getEntity().level().getServer());
        final int tierBefore = data.getTier(); // v30 DEBUG: для логу, було -> стало
        if (data.tryUpgrade(id)) {
            if (BuildDebug.on()) {
                BuildDebug.log(DebugLog.Cat.DIG, "ТІР-ШВИДКОСТІ-КОПАННЯ ПІДНЯТО", () -> "досягнення=" + id + " гравець=" + event.getEntity().getName().getString()
                        + " | тір " + tierBefore + " -> " + data.getTier() + " | нова швидкість=" + data.getTicksPerBlock()
                        + " тіків на блок (глобально для всіх мобів сервера; тір ніколи не падає)");
            }
            BetterEnemiesAI.LOGGER.info("EnemyBreak_N_Build: mining tier піднято до {} (досягнення {})",
                    data.getTier(), id);
        }
    }

    /**
     * v20: скільки прострочених блоків знімаємо за один прохід (раз на секунду): накопичені за час, поки обробник був
     * "мертвий", записи не мають права підвісити сервер одним тіком - решта зніметься на наступних проходах.
     */
    private static final int MAX_EXPIRED_REMOVALS_PER_PASS = 256;

    @SubscribeEvent
    public static void onLevelTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        if (level.isClientSide()) return;

        // Раз на секунду — не кожен тік, немає сенсу перевіряти частіше.
        if (level.getGameTime() % 20 != 0) return;

        TemporaryBlockData data = TemporaryBlockData.get(level);
        Map<BlockPos, Long> snapshot = data.snapshot();
        if (snapshot.isEmpty()) return;

        long now = level.getGameTime();
        int removed = 0;
        // v30 DEBUG: підрахунок для логу (лише читання/лічильники, на логіку не впливають)
        final boolean dbg = BuildDebug.on();
        int dbgRemovedBlocks = 0;
        int dbgKeptForeign = 0;
        int dbgUnloaded = 0;
        long dbgNextExpire = Long.MAX_VALUE;
        StringBuilder dbgList = dbg ? new StringBuilder() : null;
        for (Map.Entry<BlockPos, Long> entry : snapshot.entrySet()) {
            if (entry.getValue() > now) {
                dbgNextExpire = Math.min(dbgNextExpire, entry.getValue());
                continue;
            }
            if (removed >= MAX_EXPIRED_REMOVALS_PER_PASS) break;
            BlockPos pos = entry.getKey();
            // v20: чанк не завантажений - запис ЛИШАЄТЬСЯ: getBlockState на такій позиції форсував би завантаження чанка
            // прямо в тіку сервера. Блок зніметься, щойно чанк завантажиться.
            if (!level.hasChunkAt(pos)) {
                dbgUnloaded++;
                continue;
            }
            // Що саме поставили: новий запис пам'ятає блок, старий (без id) - за поточним конфігом.
            Block expected = data.getPlacedBlock(pos);
            if (expected == null) {
                expected = DigBlockResolver.getDigBlock(level);
            }
            BlockState state = level.getBlockState(pos);
            // Захисна перевірка: видаляємо лише якщо там і досі саме той блок, який поставили ми (гравець міг вже зламати його
            // раніше — тоді onBlockDrops уже прибрав запис — або поставити щось своє поверху). Земля -> трава (поширення
            // трави перетворює поставлений ґрунт на інший блок тієї ж родини) теж наш блок.
            boolean dbgWasRemoved = false;
            if (state.is(expected)
                    || (expected.defaultBlockState().is(BlockTags.DIRT) && state.is(BlockTags.DIRT))) {
                level.removeBlock(pos, false);
                dbgWasRemoved = true;
            }
            data.untrack(pos);
            removed++;
            if (dbg) {
                if (dbgWasRemoved) {
                    dbgRemovedBlocks++;
                } else {
                    dbgKeptForeign++;
                }
                if (dbgList.length() < 1500) {
                    dbgList.append(BuildDebug.p(pos)).append(dbgWasRemoved ? " знято(" : " ЛИШЕНО(там інше: ")
                            .append(BuildDebug.st(state)).append(", очікувався ").append(BuildDebug.blockId(expected.defaultBlockState())).append(") ");
                }
            }
        }
        if (dbg) {
            final int fRemoved = removed;
            final int fBlocks = dbgRemovedBlocks;
            final int fForeign = dbgKeptForeign;
            final int fUnloaded = dbgUnloaded;
            final long fNext = dbgNextExpire;
            final String fList = dbgList.toString();
            final int fTracked = snapshot.size();
            if (fRemoved > 0) {
                BuildDebug.log(DebugLog.Cat.TEMP, "ЗНЯТО-ЗА-ЧАСОМ", () -> level.dimension().location() + " gt=" + now + " | оброблено записів=" + fRemoved
                        + " (з них блоків прибрано=" + fBlocks + ", запис знято, а блок ЛИШЕНО бо там уже інший=" + fForeign + ")"
                        + (fRemoved >= MAX_EXPIRED_REMOVALS_PER_PASS ? " [ДОСЯГНУТО ліміт " + MAX_EXPIRED_REMOVALS_PER_PASS + " за прохід - решта наступного разу]" : "")
                        + " | пропущено, бо чанк не завантажено=" + fUnloaded + " | лишилось відстежуваних=" + (fTracked - fRemoved) + " | " + fList);
            }
            BuildDebug.changeGlobal(DebugLog.Cat.TEMP, "temp-stats|" + level.dimension().location(), fTracked + "|" + fRemoved + "|" + fUnloaded, 10000L, () ->
                    "ТИМЧАСОВІ-БЛОКИ " + level.dimension().location() + " gt=" + now + " | відстежується=" + fTracked + " | найближче_зникнення="
                            + (fNext == Long.MAX_VALUE ? "—" : "через " + BuildDebug.ticksText(fNext - now)) + " | у_незавантажених_чанках(прострочені)=" + fUnloaded);
        }
    }

    @SubscribeEvent
    public static void onBlockDrops(BlockDropsEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;

        TemporaryBlockData data = TemporaryBlockData.get(level);
        if (data.isTracked(event.getPos())) {
            data.untrack(event.getPos());
            if (BuildDebug.on()) {
                BuildDebug.log(DebugLog.Cat.TEMP, "ТИМЧАСОВИЙ-БЛОК ЗЛАМАНО-ЗОВНІ", () -> level.dimension().location() + " pos=" + BuildDebug.p(event.getPos())
                        + " блок=" + BuildDebug.st(event.getState()) + " | хто=" + (event.getBreaker() == null ? "невідомо (вибух/поршень/вода/гравітація)"
                        : event.getBreaker().getName().getString()) + " | випало_предметів=" + event.getDrops().size()
                        + " | placedBlockDropsWhenBroken=" + Config.PLACED_BLOCK_DROPS_WHEN_BROKEN.get() + " -> дроп "
                        + (Config.PLACED_BLOCK_DROPS_WHEN_BROKEN.get() ? "ЗАЛИШЕНО" : "СКАСОВАНО") + "; запис про тимчасовий блок знято");
            }
            if (!Config.PLACED_BLOCK_DROPS_WHEN_BROKEN.get()) {
                event.setCanceled(true);
            }
        }
    }

    @SubscribeEvent
    public static void onLivingDeath(LivingDeathEvent event) {
        if (event.getEntity().level().isClientSide()) return;
        if (!(event.getEntity() instanceof Mob mob)) return;
        if (!(mob instanceof IMobBlockStorage storage)) return;

        if (BuildDebug.on() && !storage.getDugBlocks().isEmpty()) {
            BuildDebug.event(DebugLog.Cat.DIG, mob, "СМЕРТЬ: ВИПАДАЮТЬ-ВИКОПАНІ-БЛОКИ", () -> {
                StringBuilder sb = new StringBuilder();
                int items = 0;
                for (ItemStack s : storage.getDugBlocks()) {
                    items += s.getCount();
                    sb.append(s.getCount()).append('x').append(s.getItem().getDescriptionId()).append(' ');
                }
                return "стеків=" + storage.getDugBlocks().size() + " предметів=" + items + " | " + sb + "| місце=" + BuildDebug.v(mob.position());
            });
        }
        for (ItemStack stack : storage.getDugBlocks()) {
            if (!stack.isEmpty()) {
                ItemEntity itemEntity = new ItemEntity(mob.level(), mob.getX(), mob.getY(), mob.getZ(), stack.copy());
                mob.level().addFreshEntity(itemEntity);
            }
        }
        storage.clearDugBlocks();
    }
}
