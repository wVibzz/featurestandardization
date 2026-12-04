package net.vibzz.featurestandardization;

import net.minecraft.structure.StructureStart;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.gen.feature.StructureFeature;

import java.util.ArrayList;
import java.util.List;
import java.util.function.LongPredicate;

public class ChunkOrder {
	public static final int FEATURE_DISTANCE = 2;
	public static final int PORTAL_DISTANCE = 3;

	private static final int SIZE = 3;
	private static final int[][] ORDER = {
			{0, 1, 2},
			{4, 5, 3},
			{7, 6, 8}
	};

	private static int orderOf(int chunkX, int chunkZ) {
		return ORDER[Math.floorMod(chunkX, SIZE)][Math.floorMod(chunkZ, SIZE)];
	}

	private static boolean isEarlier(int x, int z, int otherX, int otherZ) {
		int order = orderOf(x, z);
		int otherOrder = orderOf(otherX, otherZ);
		if (order != otherOrder) return order < otherOrder;
		return x != otherX ? x < otherX : z < otherZ;
	}

	public static boolean startsPortal(Chunk chunk) {
		StructureStart<?> start = chunk.getStructureStart(StructureFeature.RUINED_PORTAL);
		return start != null && start.hasChildren();
	}

	public static List<ChunkPos> portalsBeforeLight(int chunkX, int chunkZ, LongPredicate startsPortal) {
		List<ChunkPos> portals = new ArrayList<>();
		for (int x = chunkX - FEATURE_DISTANCE; x <= chunkX + FEATURE_DISTANCE; x++) {
			for (int z = chunkZ - FEATURE_DISTANCE; z <= chunkZ + FEATURE_DISTANCE; z++) {
				if ((x != chunkX || z != chunkZ) && startsPortal.test(ChunkPos.toLong(x, z))) portals.add(new ChunkPos(x, z));
			}
		}
		return portals;
	}

	public static List<ChunkPos> earlierNeighbors(int chunkX, int chunkZ, LongPredicate startsPortal) {
		boolean portal = startsPortal.test(ChunkPos.toLong(chunkX, chunkZ));
		List<ChunkPos> neighbors = new ArrayList<>();
		for (int x = chunkX - PORTAL_DISTANCE; x <= chunkX + PORTAL_DISTANCE; x++) {
			for (int z = chunkZ - PORTAL_DISTANCE; z <= chunkZ + PORTAL_DISTANCE; z++) {
				// Features reach 1 chunk, so 2 is enough, but ruined portals can reach 2 chunks.
				boolean conflicts = Math.max(Math.abs(x - chunkX), Math.abs(z - chunkZ)) <= FEATURE_DISTANCE || portal || startsPortal.test(ChunkPos.toLong(x, z));
				if (conflicts && isEarlier(x, z, chunkX, chunkZ)) neighbors.add(new ChunkPos(x, z));
			}
		}
		return neighbors;
	}
}
