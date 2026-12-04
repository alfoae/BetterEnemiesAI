package com.example.examplemod.Enemy.EnemyMovement.Swimming;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * v28: читання світу для пошуку берега ({@link SwimMath.World}). Береться реальна форма колізії блока (плита - 0.5, повний блок - 1.0), а не «є/нема
 * блока», бо моб виходить з води саме на плиту чи уступ, а не на «клітинку».
 */
final class SwimProbe implements SwimMath.World {

    private final Level level;
    private final double bodyHeight;
    private final double maxRise;
    private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();

    SwimProbe(Level level, double bodyHeight, double maxRise) {
        this.level = level;
        this.bodyHeight = bodyHeight;
        this.maxRise = maxRise;
    }

    /**
     * Висота поверхні води в стовпчику {@code (x, z)} над висотою ніг {@code feetY}: іде вгору, доки клітинки з водою, і бере верх останньої
     * (з урахуванням висоти рідини, ~0.89 для джерела). {@code NaN}, якщо в стовпчику води немає.
     */
    static double surface(Level level, int x, double feetY, int z) {
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        int y = (int) Math.floor(feetY + 0.01);
        double surface = Double.NaN;
        for (int i = 0; i < 24; i++, y++) {
            p.set(x, y, z);
            FluidState fluid = level.getFluidState(p);
            if (!fluid.is(FluidTags.WATER)) {
                break;
            }
            surface = y + fluid.getHeight(level, p);
        }
        return surface;
    }

    @Override
    public double waterTop(int x, int z, double nearY) {
        int base = (int) Math.floor(nearY);
        for (int y = base + 1; y >= base - 2; y--) {
            this.pos.set(x, y, z);
            FluidState fluid = this.level.getFluidState(this.pos);
            if (fluid.is(FluidTags.WATER)) {
                return y + fluid.getHeight(this.level, this.pos);
            }
        }
        return Double.NaN;
    }

    @Override
    public double supportTop(int x, int z, double surfaceY) {
        int low = (int) Math.floor(surfaceY) - 2;
        int high = (int) Math.floor(surfaceY + this.maxRise) + 2;
        double top = Double.NaN;
        boolean previousFull = false;
        for (int y = low; y <= high; y++) {
            this.pos.set(x, y, z);
            VoxelShape shape = this.level.getBlockState(this.pos).getCollisionShape(this.level, this.pos);
            if (shape.isEmpty()) {
                if (!Double.isNaN(top)) {
                    break; // стовп опори закінчився
                }
                previousFull = false;
                continue;
            }
            double height = shape.max(Direction.Axis.Y);
            if (Double.isNaN(top) || previousFull) {
                top = y + height;
                previousFull = height >= 0.999;
            } else {
                break; // ізольований блок вище (звис), не пов'язаний з опорою знизу
            }
        }
        return top;
    }

    @Override
    public boolean bodyFree(int x, int z, double top) {
        int first = (int) Math.floor(top + 1.0E-6);
        int last = (int) Math.floor(top + this.bodyHeight - 1.0E-6);
        for (int y = first; y <= last; y++) {
            this.pos.set(x, y, z);
            VoxelShape shape = this.level.getBlockState(this.pos).getCollisionShape(this.level, this.pos);
            if (shape.isEmpty()) {
                continue;
            }
            if (y == first && y + shape.max(Direction.Axis.Y) <= top + 1.0E-6) {
                continue; // це сама опора (плита): тіло стоїть на ній
            }
            return false;
        }
        return true;
    }
}
