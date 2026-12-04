package net.vibzz.featurestandardization;

import net.minecraft.world.ChunkRegion;
import net.minecraft.world.gen.ChunkRandom;

import java.util.Random;

public class ChunkDecoration {
	private static final ThreadLocal<ChunkDecoration> CURRENT = new ThreadLocal<>();

	public final Random random;
	public final FakeLight light;

	private ChunkDecoration(ChunkRegion region) {
		ChunkRandom random = new ChunkRandom();
		random.setPopulationSeed(region.getSeed(), region.getCenterChunkX() * 16, region.getCenterChunkZ() * 16);
		this.random = random;
		this.light = new FakeLight(region);
	}

	public static void begin(ChunkRegion region) {
		CURRENT.set(new ChunkDecoration(region));
	}

	public static void end() {
		CURRENT.remove();
	}

	public static ChunkDecoration current() {
		return CURRENT.get();
	}
}
