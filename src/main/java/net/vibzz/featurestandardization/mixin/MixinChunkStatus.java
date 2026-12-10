package net.vibzz.featurestandardization.mixin;

import com.mojang.datafixers.util.Either;
import net.vibzz.featurestandardization.WorkerPool;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import net.minecraft.server.world.ChunkHolder;
import net.minecraft.server.world.ServerLightingProvider;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.structure.StructureManager;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.gen.chunk.ChunkGenerator;
import net.minecraft.world.gen.chunk.SurfaceChunkGenerator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ChunkStatus.class)
public abstract class MixinChunkStatus {
    @Inject(method = "runGenerationTask", at = @At("HEAD"), cancellable = true)
    private void offloadPipeline(
            ServerWorld world,
            ChunkGenerator generator,
            StructureManager structureManager,
            ServerLightingProvider lightingProvider,
            Function<Chunk, CompletableFuture<Either<Chunk, ChunkHolder.Unloaded>>> function,
            List<Chunk> chunks,
            CallbackInfoReturnable<CompletableFuture<Either<Chunk, ChunkHolder.Unloaded>>> cir
    ) {
        ChunkStatus self = (ChunkStatus) (Object) this;
        if (WorkerPool.IN_POOL.get() || !(generator instanceof SurfaceChunkGenerator)) return;
        if (self != ChunkStatus.BIOMES && self != ChunkStatus.NOISE && self != ChunkStatus.SURFACE
                && self != ChunkStatus.CARVERS && self != ChunkStatus.LIQUID_CARVERS && self != ChunkStatus.FEATURES) {
            return;
        }
        WorkerPool.Holder holder = (WorkerPool.Holder) world.getChunkManager().threadedAnvilChunkStorage;
        long posKey = chunks.get(chunks.size() / 2).getPos().toLong();
        int specStep = holder.featurestandardization$speculativeStep(posKey, self == ChunkStatus.FEATURES);
        CompletableFuture<Either<Chunk, ChunkHolder.Unloaded>> out = holder.featurestandardization$workerPool().submit(
                System.identityHashCode(world), posKey, specStep,
                () -> self.runGenerationTask(world, generator, structureManager, lightingProvider, function, chunks)
        );
        if (self == ChunkStatus.LIQUID_CARVERS && specStep > 0) {
            out.whenComplete((r, e) -> holder.featurestandardization$onLiquidDone(posKey));
        }
        cir.setReturnValue(out);
    }
}
