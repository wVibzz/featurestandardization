package net.vibzz.featurestandardization.mixin;

import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.source.TheEndBiomeSource;
import net.vibzz.featurestandardization.CachedEndBiome;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(TheEndBiomeSource.class)
public abstract class MixinTheEndBiomeSource {
	@Unique private volatile CachedEndBiome lastBiome;

	@Inject(method = "getBiomeForNoiseGen", at = @At("HEAD"), cancellable = true)
	private void useLastBiome(int biomeX, int biomeY, int biomeZ, CallbackInfoReturnable<Biome> cir) {
		CachedEndBiome last = this.lastBiome;
		if (last != null && last.chunkX == biomeX >> 2 && last.chunkZ == biomeZ >> 2) cir.setReturnValue(last.biome);
	}

	@Inject(method = "getBiomeForNoiseGen", at = @At("RETURN"))
	private void rememberBiome(int biomeX, int biomeY, int biomeZ, CallbackInfoReturnable<Biome> cir) {
		CachedEndBiome last = this.lastBiome;
		if (last == null || last.chunkX != biomeX >> 2 || last.chunkZ != biomeZ >> 2) {
			this.lastBiome = new CachedEndBiome(biomeX >> 2, biomeZ >> 2, cir.getReturnValue());
		}
	}
}
