package net.vibzz.featurestandardization.mixin;

import net.vibzz.featurestandardization.WorkerPool;
import net.minecraft.structure.Structure;
import net.minecraft.structure.StructureManager;
import net.minecraft.util.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(StructureManager.class)
public abstract class MixinStructureManager {
    @Unique private static final ThreadLocal<Boolean> IN_OR_BLANK = ThreadLocal.withInitial(() -> Boolean.FALSE);
    @Unique private static final ThreadLocal<Boolean> IN_GET = ThreadLocal.withInitial(() -> Boolean.FALSE);

    @Inject(method = "getStructureOrBlank", at = @At("HEAD"), cancellable = true)
    private void lockOrBlank(Identifier id, CallbackInfoReturnable<Structure> cir) {
        if (IN_OR_BLANK.get()) return;
        IN_OR_BLANK.set(Boolean.TRUE);
        WorkerPool.STRUCTURES.lock();
        try {
            cir.setReturnValue(((StructureManager) (Object) this).getStructureOrBlank(id));
        } finally {
            WorkerPool.STRUCTURES.unlock();
            IN_OR_BLANK.set(Boolean.FALSE);
        }
    }

    @Inject(method = "getStructure", at = @At("HEAD"), cancellable = true)
    private void lockGet(Identifier id, CallbackInfoReturnable<Structure> cir) {
        if (IN_GET.get()) return;
        IN_GET.set(Boolean.TRUE);
        WorkerPool.STRUCTURES.lock();
        try {
            cir.setReturnValue(((StructureManager) (Object) this).getStructure(id));
        } finally {
            WorkerPool.STRUCTURES.unlock();
            IN_GET.set(Boolean.FALSE);
        }
    }
}
