package net.vibzz.featurestandardization.mixin;

import java.util.Iterator;
import net.minecraft.structure.StructurePiece;
import net.minecraft.structure.StructureStart;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(StructureStart.class)
public abstract class MixinStructureStart {
    @Redirect(method = "generateStructure", at = @At(value = "INVOKE", target = "Ljava/util/Iterator;remove()V"))
    private void keepPiece(Iterator<StructurePiece> pieces) {
    }
}
