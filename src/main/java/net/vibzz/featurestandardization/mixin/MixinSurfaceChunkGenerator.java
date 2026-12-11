package net.vibzz.featurestandardization.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.structure.StructurePiece;
import net.minecraft.structure.StructureStart;
import net.minecraft.world.gen.chunk.SurfaceChunkGenerator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.ArrayList;
import java.util.List;

@Mixin(SurfaceChunkGenerator.class)
public abstract class MixinSurfaceChunkGenerator {
	@WrapOperation(method = "method_26983", at = @At(value = "INVOKE", target = "Lnet/minecraft/structure/StructureStart;getChildren()Ljava/util/List;"))
	private static List<StructurePiece> copyPieces(StructureStart<?> start, Operation<List<StructurePiece>> original) {
		List<StructurePiece> pieces = original.call(start);
		synchronized (pieces) {
			return new ArrayList<>(pieces);
		}
	}
}
