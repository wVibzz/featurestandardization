package net.vibzz.featurestandardization.mixin;

import net.minecraft.util.math.BlockPos;
import net.minecraft.world.ChunkRegion;
import net.minecraft.world.LightType;
import net.minecraft.world.ServerWorldAccess;
import net.minecraft.world.dimension.DimensionType;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(ChunkRegion.class)
public abstract class MixinChunkRegion implements ServerWorldAccess {
    @Shadow @Final private int width;
    @Shadow @Final private DimensionType dimension;

    @Override
    public int getLightLevel(LightType type, BlockPos pos) {
        if (width == 1) return getLightingProvider().get(type).getLightLevel(pos);
        return type == LightType.SKY && dimension.hasSkyLight() ? 15 : 0;
    }

    @Override
    public int getBaseLightLevel(BlockPos pos, int ambientDarkness) {
        if (width == 1) return getLightingProvider().getLight(pos, ambientDarkness);
        return Math.max(0, getLightLevel(LightType.SKY, pos) - ambientDarkness);
    }
}
