package net.vibzz.featurestandardization;

import net.minecraft.util.math.BlockPos;
import net.minecraft.world.ChunkRegion;
import net.minecraft.world.LightType;
import net.minecraft.world.gen.ChunkRandom;

public class FakeLight {
	private static final float LIT_CHANCE = 0.1F;
	private static final int SALT = 40761823;

	private final ChunkRegion region;
	private final Boolean[] dark = new Boolean[9];

	public FakeLight(ChunkRegion region) {
		this.region = region;
	}

	public int getLightLevel(LightType type, BlockPos pos) {
		if (type == LightType.BLOCK || !this.region.getDimension().hasSkyLight()) return 0;
		return this.isDark(pos) ? 0 : 15;
	}

	private boolean isDark(BlockPos pos) {
		int chunkX = pos.getX() >> 4;
		int chunkZ = pos.getZ() >> 4;
		int offsetX = chunkX - this.region.getCenterChunkX();
		int offsetZ = chunkZ - this.region.getCenterChunkZ();
		if (Math.max(Math.abs(offsetX), Math.abs(offsetZ)) != 1) return false;

		int index = (offsetX + 1) * 3 + offsetZ + 1;
		if (this.dark[index] == null) this.dark[index] = this.touchesLitChunk(chunkX, chunkZ);
		return this.dark[index] && pos.getY() < this.region.getChunk(chunkX, chunkZ).getHighestNonEmptySectionYOffset() + 32;
	}

	private boolean touchesLitChunk(int chunkX, int chunkZ) {
		for (int x = chunkX - 1; x <= chunkX + 1; x++) {
			for (int z = chunkZ - 1; z <= chunkZ + 1; z++) {
				int distance = Math.max(Math.abs(x - this.region.getCenterChunkX()), Math.abs(z - this.region.getCenterChunkZ()));
				if (distance == 2 && this.isLit(x, z)) return true;
			}
		}
		return false;
	}

	private boolean isLit(int chunkX, int chunkZ) {
		ChunkRandom random = new ChunkRandom();
		random.setRegionSeed(this.region.getSeed(), chunkX, chunkZ, SALT);
		return random.nextFloat() < LIT_CHANCE;
	}
}
