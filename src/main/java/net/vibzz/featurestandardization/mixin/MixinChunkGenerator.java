package net.vibzz.featurestandardization.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.world.ChunkRegion;
import net.minecraft.world.gen.StructureAccessor;
import net.minecraft.world.gen.chunk.ChunkGenerator;
import net.vibzz.featurestandardization.DecorationRandom;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(ChunkGenerator.class)
public abstract class MixinChunkGenerator {
	@WrapMethod(method = "generateFeatures")
	private void useChunkRandom(ChunkRegion region, StructureAccessor accessor, Operation<Void> original) {
		DecorationRandom.begin(region);
		try {
			original.call(region, accessor);
		} finally {
			DecorationRandom.end();
		}
	}
}
