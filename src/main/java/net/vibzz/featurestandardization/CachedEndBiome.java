package net.vibzz.featurestandardization;

import net.minecraft.world.biome.Biome;

public class CachedEndBiome {
	public final int chunkX;
	public final int chunkZ;
	public final Biome biome;

	public CachedEndBiome(int chunkX, int chunkZ, Biome biome) {
		this.chunkX = chunkX;
		this.chunkZ = chunkZ;
		this.biome = biome;
	}
}
