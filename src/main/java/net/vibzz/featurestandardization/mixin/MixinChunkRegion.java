package net.vibzz.featurestandardization.mixin;

import net.minecraft.util.math.BlockPos;
import net.minecraft.world.ChunkRegion;
import net.minecraft.world.LightType;
import net.minecraft.world.ServerWorldAccess;
import net.vibzz.featurestandardization.ChunkDecoration;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Random;

@Mixin(ChunkRegion.class)
public abstract class MixinChunkRegion implements ServerWorldAccess {
	@Inject(method = "getRandom", at = @At("HEAD"), cancellable = true)
	private void useChunkRandom(CallbackInfoReturnable<Random> cir) {
		ChunkDecoration decoration = ChunkDecoration.current();
		if (decoration != null) cir.setReturnValue(decoration.random);
	}

	@Override
	public int getLightLevel(LightType type, BlockPos pos) {
		ChunkDecoration decoration = ChunkDecoration.current();
		return decoration != null ? decoration.light.getLightLevel(type, pos) : this.getLightingProvider().get(type).getLightLevel(pos);
	}

	@Override
	public int getBaseLightLevel(BlockPos pos, int ambientDarkness) {
		ChunkDecoration decoration = ChunkDecoration.current();
		if (decoration == null) return this.getLightingProvider().getLight(pos, ambientDarkness);
		return Math.max(decoration.light.getLightLevel(LightType.BLOCK, pos), decoration.light.getLightLevel(LightType.SKY, pos) - ambientDarkness);
	}
}
