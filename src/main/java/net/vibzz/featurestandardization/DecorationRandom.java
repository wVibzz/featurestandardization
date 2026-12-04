package net.vibzz.featurestandardization;

import net.minecraft.world.ChunkRegion;
import net.minecraft.world.gen.ChunkRandom;

import java.util.Random;

public class DecorationRandom {
	private static final ThreadLocal<DecorationRandom> CURRENT = new ThreadLocal<>();

	public final Random random;

	private DecorationRandom(ChunkRegion region) {
		ChunkRandom random = new ChunkRandom();
		random.setPopulationSeed(region.getSeed(), region.getCenterChunkX() * 16, region.getCenterChunkZ() * 16);
		this.random = random;
	}

	public static void begin(ChunkRegion region) {
		CURRENT.set(new DecorationRandom(region));
	}

	public static void end() {
		CURRENT.remove();
	}

	public static DecorationRandom current() {
		return CURRENT.get();
	}
}
