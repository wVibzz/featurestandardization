package net.vibzz.featurestandardization;

import com.mojang.datafixers.util.Either;
import java.util.concurrent.CompletableFuture;
import net.minecraft.server.world.ChunkHolder;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.chunk.Chunk;

public final class OrderEntry {
    public final int slot;
    public final long posKey;
    public final ChunkPos pos;
    public final int radius;
    public final long ticketId;
    public final CompletableFuture<Either<Chunk, ChunkHolder.Unloaded>> future = new CompletableFuture<>();
    public boolean fgDemand;
    public boolean specRoot;
    public boolean removed;

    public OrderEntry(int slot, long posKey, ChunkPos pos, int radius, long ticketId, boolean fgDemand, boolean specRoot) {
        this.slot = slot;
        this.posKey = posKey;
        this.pos = pos;
        this.radius = radius;
        this.ticketId = ticketId;
        this.fgDemand = fgDemand;
        this.specRoot = specRoot;
    }
}
