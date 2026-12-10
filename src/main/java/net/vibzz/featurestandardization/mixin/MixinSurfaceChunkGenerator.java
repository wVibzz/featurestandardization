package net.vibzz.featurestandardization.mixin;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.structure.StructurePiece;
import net.minecraft.structure.StructureStart;
import net.minecraft.world.gen.chunk.SurfaceChunkGenerator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(SurfaceChunkGenerator.class)
public abstract class MixinSurfaceChunkGenerator {
    @Redirect(
            method = "method_26983",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/structure/StructureStart;getChildren()Ljava/util/List;")
    )
    private static List<StructurePiece> copyPieces(StructureStart<?> start) {
        List<StructurePiece> pieces = start.getChildren();
        synchronized (pieces) {
            return new ArrayList<>(pieces);
        }
    }
}
