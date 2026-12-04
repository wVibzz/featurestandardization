package net.vibzz.featurestandardization.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.datafixers.util.Either;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import net.minecraft.server.world.ChunkHolder;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.server.world.ThreadedAnvilChunkStorage;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.thread.ThreadExecutor;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.ReadOnlyChunk;
import net.vibzz.featurestandardization.ChunkWaits;
import net.vibzz.featurestandardization.TerrainQueue;
import net.vibzz.featurestandardization.TerrainQueueHolder;
import org.apache.logging.log4j.Logger;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;

@Mixin(ThreadedAnvilChunkStorage.class)
public abstract class MixinThreadedAnvilChunkStorage implements TerrainQueueHolder {
	@Unique private static final long SAVE_TIMEOUT = TimeUnit.SECONDS.toNanos(10);

	@Shadow @Final private static Logger LOGGER;
	@Shadow @Final private ServerWorld world;
	@Shadow @Final private ThreadExecutor<Runnable> mainThreadExecutor;

	@Shadow private volatile Long2ObjectLinkedOpenHashMap<ChunkHolder> chunkHolders;

	@Unique private ChunkWaits chunkWaits;
	@Unique private TerrainQueue terrainQueue;

	@Shadow protected abstract ChunkHolder getCurrentChunkHolder(long pos);

	@Shadow protected abstract boolean save(Chunk chunk);

	@Shadow protected abstract void releaseLightTicket(ChunkPos pos);

	@Inject(method = "<init>", at = @At("RETURN"))
	private void createTerrainQueue(CallbackInfo ci, @Local(argsOnly = true) Executor workerExecutor) {
		this.terrainQueue = new TerrainQueue(workerExecutor);
	}

	@Override
	public TerrainQueue featurestandardization$getTerrainQueue() {
		return this.terrainQueue;
	}

	@WrapMethod(method = "generateChunk")
	private CompletableFuture<Either<Chunk, ChunkHolder.Unloaded>> waitForNeighbors(ChunkHolder holder, ChunkStatus status, Operation<CompletableFuture<Either<Chunk, ChunkHolder.Unloaded>>> original) {
		if (status != ChunkStatus.FEATURES && status != ChunkStatus.LIGHT) {
			return original.call(holder, status);
		}
		if (this.chunkWaits == null) {
			this.chunkWaits = new ChunkWaits(this.world, (ThreadedAnvilChunkStorage) (Object) this, this.mainThreadExecutor, this::getCurrentChunkHolder);
		}
		if (status == ChunkStatus.FEATURES) {
			return this.chunkWaits.generateFeatures(holder, () -> original.call(holder, status));
		}
		Chunk chunk = holder.getFuture(ChunkStatus.FEATURES).getNow(ChunkHolder.UNLOADED_CHUNK).left().orElse(null);
		if (chunk != null && chunk.getStatus().isAtLeast(ChunkStatus.LIGHT)) {
			return original.call(holder, status);
		}
		return this.chunkWaits.generateLight(holder, () -> original.call(holder, status), () -> this.releaseLightTicket(holder.getPos()));
	}

	@Inject(method = "save(Z)V", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/world/ThreadedAnvilChunkStorage;unloadChunks(Ljava/util/function/BooleanSupplier;)V"))
	private void saveUnfinishedChunks(boolean flush, CallbackInfo ci) {
		List<ChunkHolder> holders = new ArrayList<>(this.chunkHolders.values());
		long[] lastProgress = {System.nanoTime()};
		for (ChunkHolder holder : holders) {
			this.mainThreadExecutor.runTasks(() -> holder.getFuture().isDone() || System.nanoTime() - lastProgress[0] > SAVE_TIMEOUT);
			if (holder.getFuture().isDone()) lastProgress[0] = System.nanoTime();
		}
		int skipped = 0;
		for (ChunkHolder holder : holders) {
			if (!holder.getFuture().isDone() || holder.getFuture().isCompletedExceptionally()) {
				skipped++;
				continue;
			}
			Chunk chunk = holder.getFuture().getNow(null);
			if (chunk != null && !(chunk instanceof ReadOnlyChunk)) this.save(chunk);
		}
		if (skipped > 0) LOGGER.warn("{} chunks could not finish and were not saved", skipped);
	}
}
