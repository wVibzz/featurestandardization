package net.vibzz.featurestandardization.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.datafixers.util.Either;
import net.minecraft.server.world.ChunkHolder;
import net.minecraft.server.world.ServerLightingProvider;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.structure.StructureManager;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.gen.chunk.ChunkGenerator;
import net.minecraft.world.gen.chunk.SurfaceChunkGenerator;
import net.vibzz.featurestandardization.TerrainQueue;
import net.vibzz.featurestandardization.TerrainQueueHolder;
import org.spongepowered.asm.mixin.Mixin;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

@Mixin(ChunkStatus.class)
public abstract class MixinChunkStatus {
	@WrapMethod(method = "runGenerationTask")
	private CompletableFuture<Either<Chunk, ChunkHolder.Unloaded>> threadTerrain(ServerWorld world, ChunkGenerator generator, StructureManager structureManager, ServerLightingProvider lightingProvider, Function<Chunk, CompletableFuture<Either<Chunk, ChunkHolder.Unloaded>>> function, List<Chunk> chunks, Operation<CompletableFuture<Either<Chunk, ChunkHolder.Unloaded>>> original) {
		if ((Object) this != ChunkStatus.NOISE || !(generator instanceof SurfaceChunkGenerator) || !TerrainQueue.hasSpareWorkers()) {
			return original.call(world, generator, structureManager, lightingProvider, function, chunks);
		}
		return ((TerrainQueueHolder) world.getChunkManager().threadedAnvilChunkStorage).featureStandardization$getTerrainQueue()
				.submit(() -> original.call(world, generator, structureManager, lightingProvider, function, chunks));
	}
}
