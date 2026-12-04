package net.vibzz.featurestandardization.mixin;

import net.minecraft.world.ChunkRegion;
import net.vibzz.featurestandardization.DecorationRandom;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Random;

@Mixin(ChunkRegion.class)
public abstract class MixinChunkRegion {
	@Inject(method = "getRandom", at = @At("HEAD"), cancellable = true)
	private void useChunkRandom(CallbackInfoReturnable<Random> cir) {
		DecorationRandom decoration = DecorationRandom.current();
		if (decoration != null) cir.setReturnValue(decoration.random);
	}
}
