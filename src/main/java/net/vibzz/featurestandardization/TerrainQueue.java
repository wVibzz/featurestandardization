package net.vibzz.featurestandardization;

import com.mojang.datafixers.util.Either;
import net.minecraft.server.world.ChunkHolder;
import net.minecraft.util.math.MathHelper;
import net.minecraft.world.chunk.Chunk;

import java.util.ArrayDeque;
import java.util.Queue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Supplier;

public class TerrainQueue {
	private static final int WORKERS = MathHelper.clamp(Runtime.getRuntime().availableProcessors() - 1, 1, 7);
	private static final int LIMIT = Math.max(1, WORKERS - 2);

	private final Executor executor;
	private final Queue<Runnable> waiting = new ArrayDeque<>();
	private int running;

	public TerrainQueue(Executor executor) {
		this.executor = executor;
	}

	public static boolean hasSpareWorkers() {
		return WORKERS > 1;
	}

	public CompletableFuture<Either<Chunk, ChunkHolder.Unloaded>> submit(Supplier<CompletableFuture<Either<Chunk, ChunkHolder.Unloaded>>> terrain) {
		CompletableFuture<Either<Chunk, ChunkHolder.Unloaded>> future = new CompletableFuture<>();
		synchronized (this.waiting) {
			this.waiting.add(() -> {
				try {
					future.complete(terrain.get().join());
				} catch (Throwable throwable) {
					future.completeExceptionally(throwable);
				}
			});
			if (this.running >= LIMIT) return future;
			this.running++;
		}
		this.execute();
		return future;
	}

	private void execute() {
		try {
			this.executor.execute(this::runNext);
		} catch (RejectedExecutionException e) {
			this.runNext();
		}
	}

	private void runNext() {
		Runnable next;
		synchronized (this.waiting) {
			next = this.waiting.poll();
			if (next == null) {
				this.running--;
				return;
			}
		}
		next.run();
		this.execute();
	}
}
