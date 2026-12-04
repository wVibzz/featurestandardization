package net.vibzz.featurestandardization;

import com.mojang.datafixers.util.Either;
import net.minecraft.server.world.ChunkHolder;
import net.minecraft.server.world.ChunkTicketType;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.server.world.ThreadedAnvilChunkStorage;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkStatus;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.LongFunction;
import java.util.function.Supplier;

public class ChunkWaits {
	private static final ChunkTicketType<ChunkPos> TICKET = ChunkTicketType.create("featurestandardization", Comparator.comparingLong(ChunkPos::toLong));
	private static final int TICKET_RADIUS = -ChunkStatus.getTargetGenerationRadius(ChunkStatus.FEATURES);

	private final ServerWorld world;
	private final ThreadedAnvilChunkStorage storage;
	private final Executor mainThread;
	private final LongFunction<ChunkHolder> holders;
	private final Map<ChunkHolder, CompletableFuture<Either<Chunk, ChunkHolder.Unloaded>>> pendingFeatures = new IdentityHashMap<>();
	private final Map<ChunkHolder, CompletableFuture<Either<Chunk, ChunkHolder.Unloaded>>> pendingLight = new IdentityHashMap<>();
	private final Map<Long, Integer> tickets = new HashMap<>();

	public ChunkWaits(ServerWorld world, ThreadedAnvilChunkStorage storage, Executor mainThread, LongFunction<ChunkHolder> holders) {
		this.world = world;
		this.storage = storage;
		this.mainThread = mainThread;
		this.holders = holders;
	}

	public CompletableFuture<Either<Chunk, ChunkHolder.Unloaded>> generateFeatures(ChunkHolder holder, Supplier<CompletableFuture<Either<Chunk, ChunkHolder.Unloaded>>> generation) {
		CompletableFuture<Either<Chunk, ChunkHolder.Unloaded>> existing = this.pendingFeatures.get(holder);
		if (existing != null) return existing;

		CompletableFuture<Either<Chunk, ChunkHolder.Unloaded>> future = this.findPortals(holder, ChunkStatus.FEATURES, ChunkOrder.PORTAL_DISTANCE)
				.thenComposeAsync(portals -> this.waitForDecorated(holder, ChunkStatus.FEATURES, ChunkOrder.earlierNeighbors(holder.getPos().x, holder.getPos().z, portals::contains)), this.mainThread)
				.thenComposeAsync(ignored -> this.shouldReach(holder, ChunkStatus.FEATURES) ? generation.get() : ChunkHolder.UNLOADED_CHUNK_FUTURE, this.mainThread);
		this.pendingFeatures.put(holder, future);
		future.whenCompleteAsync((ignored, throwable) -> this.pendingFeatures.remove(holder, future), this.mainThread);
		return future;
	}

	public CompletableFuture<Either<Chunk, ChunkHolder.Unloaded>> generateLight(ChunkHolder holder, Supplier<CompletableFuture<Either<Chunk, ChunkHolder.Unloaded>>> generation, Runnable onCancel) {
		CompletableFuture<Either<Chunk, ChunkHolder.Unloaded>> existing = this.pendingLight.get(holder);
		if (existing != null) return existing;

		CompletableFuture<Either<Chunk, ChunkHolder.Unloaded>> future = this.findPortals(holder, ChunkStatus.LIGHT, ChunkOrder.FEATURE_DISTANCE)
				.thenComposeAsync(portals -> this.waitForDecorated(holder, ChunkStatus.LIGHT, ChunkOrder.portalsBeforeLight(holder.getPos().x, holder.getPos().z, portals::contains)), this.mainThread)
				.thenComposeAsync(ignored -> {
					if (this.shouldReach(holder, ChunkStatus.LIGHT)) return generation.get();
					onCancel.run();
					return ChunkHolder.UNLOADED_CHUNK_FUTURE;
				}, this.mainThread);
		this.pendingLight.put(holder, future);
		future.whenCompleteAsync((ignored, throwable) -> this.pendingLight.remove(holder, future), this.mainThread);
		return future;
	}

	private CompletableFuture<Set<Long>> findPortals(ChunkHolder holder, ChunkStatus waitingStatus, int distance) {
		Set<Long> portals = new HashSet<>();
		List<CompletableFuture<?>> waits = new ArrayList<>();
		ChunkPos center = holder.getPos();
		for (int x = center.x - distance; x <= center.x + distance; x++) {
			for (int z = center.z - distance; z <= center.z + distance; z++) {
				ChunkPos pos = new ChunkPos(x, z);
				waits.add(this.waitFor(holder, waitingStatus, pos, ChunkStatus.STRUCTURE_STARTS).thenAcceptAsync(chunk -> {
					if (chunk != null && ChunkOrder.startsPortal(chunk)) portals.add(pos.toLong());
				}, this.mainThread));
			}
		}
		return CompletableFuture.allOf(waits.toArray(new CompletableFuture<?>[0])).thenApply(ignored -> portals);
	}

	private CompletableFuture<Void> waitForDecorated(ChunkHolder holder, ChunkStatus waitingStatus, List<ChunkPos> neighbors) {
		if (!this.shouldReach(holder, waitingStatus)) return CompletableFuture.completedFuture(null);

		neighbors.forEach(this::addTicket);
		CompletableFuture<?>[] waits = new CompletableFuture<?>[neighbors.size()];
		for (int i = 0; i < waits.length; i++) {
			waits[i] = this.waitFor(holder, waitingStatus, neighbors.get(i), ChunkStatus.FEATURES);
		}
		return CompletableFuture.allOf(waits)
				.whenCompleteAsync((ignored, throwable) -> neighbors.forEach(this::removeTicket), this.mainThread);
	}

	private CompletableFuture<Chunk> waitFor(ChunkHolder waiting, ChunkStatus waitingStatus, ChunkPos pos, ChunkStatus status) {
		return CompletableFuture.completedFuture(null).thenComposeAsync(ignored -> {
			if (!this.shouldReach(waiting, waitingStatus)) return CompletableFuture.completedFuture(null);

			ChunkHolder holder = this.holders.apply(pos.toLong());
			CompletableFuture<Either<Chunk, ChunkHolder.Unloaded>> future = holder != null && this.shouldReach(holder, status)
					? holder.createFuture(status, this.storage)
					: ChunkHolder.UNLOADED_CHUNK_FUTURE;
			return future.thenComposeAsync(
					either -> either.map(CompletableFuture::completedFuture, unloaded -> this.waitFor(waiting, waitingStatus, pos, status)),
					this.mainThread
			);
		}, this.mainThread);
	}

	private boolean shouldReach(ChunkHolder holder, ChunkStatus status) {
		return this.world.getServer().isRunning()
				&& this.holders.apply(holder.getPos().toLong()) == holder
				&& ChunkHolder.getTargetGenerationStatus(holder.getLevel()).isAtLeast(status);
	}

	private void addTicket(ChunkPos pos) {
		if (this.tickets.merge(pos.toLong(), 1, Integer::sum) == 1) {
			this.world.getChunkManager().addTicket(TICKET, pos, TICKET_RADIUS, pos);
		}
	}

	private void removeTicket(ChunkPos pos) {
		if (this.tickets.merge(pos.toLong(), -1, (count, change) -> count + change == 0 ? null : count + change) == null) {
			this.world.getChunkManager().removeTicket(TICKET, pos, TICKET_RADIUS, pos);
		}
	}
}
