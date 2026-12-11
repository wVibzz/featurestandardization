package net.vibzz.featurestandardization.mixin;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.block.Block;
import net.minecraft.structure.Structure;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Structure.PalettedBlockInfoList.class)
public abstract class MixinPalettedBlockInfoList {
    @Shadow @Final @Mutable
    private Map<Block, java.util.List<Structure.StructureBlockInfo>> blockToInfos;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void makeConcurrent(CallbackInfo ci) {
        this.blockToInfos = new ConcurrentHashMap<>();
    }
}
