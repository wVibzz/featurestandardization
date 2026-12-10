package net.vibzz.featurestandardization.mixin;

import net.vibzz.featurestandardization.WorkerPool;
import java.util.Random;
import net.minecraft.structure.StructureStart;
import net.minecraft.util.math.BlockBox;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.ServerWorldAccess;
import net.minecraft.world.gen.StructureAccessor;
import net.minecraft.world.gen.chunk.ChunkGenerator;
import net.minecraft.world.gen.feature.StructureFeature;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(StructureStart.class)
public abstract class MixinStructureLock {
    @Unique private static final ThreadLocal<Boolean> IN = ThreadLocal.withInitial(() -> Boolean.FALSE);

    @Redirect(
            method = "generateStructure",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/structure/StructureStart;setBoundingBoxFromChildren()V")
    )
    private void keepBoundingBoxImmutable(StructureStart<?> self) {
    }

    @Inject(method = "generateStructure", at = @At("HEAD"), cancellable = true)
    private void lockWrap(
            ServerWorldAccess world, StructureAccessor accessor, ChunkGenerator generator,
            Random random, BlockBox box, ChunkPos pos, CallbackInfo ci
    ) {
        StructureStart<?> self = (StructureStart<?>) (Object) this;
        StructureFeature<?> feat = self.getFeature();
        if (feat != StructureFeature.STRONGHOLD
                && feat != StructureFeature.JUNGLE_PYRAMID
                && feat != StructureFeature.DESERT_PYRAMID
                && feat != StructureFeature.FORTRESS
                && feat != StructureFeature.VILLAGE
                && feat != StructureFeature.BASTION_REMNANT
                && feat != StructureFeature.END_CITY) {
            return;
        }
        if (IN.get()) return;
        IN.set(Boolean.TRUE);
        WorkerPool.STRUCTURES.lock();
        try {
            self.generateStructure(world, accessor, generator, random, box, pos);
        } finally {
            WorkerPool.STRUCTURES.unlock();
            IN.set(Boolean.FALSE);
        }
        ci.cancel();
    }
}
