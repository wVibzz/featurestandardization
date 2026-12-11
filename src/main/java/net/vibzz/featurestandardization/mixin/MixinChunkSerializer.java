package net.vibzz.featurestandardization.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.block.Blocks;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.LongArrayTag;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.structure.StructureManager;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.ChunkSerializer;
import net.minecraft.world.Heightmap;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.ReadOnlyChunk;
import net.minecraft.world.gen.feature.StructureFeature;
import net.minecraft.world.poi.PointOfInterestStorage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;

@Mixin(ChunkSerializer.class)
public abstract class MixinChunkSerializer {
	@Unique private static final EnumSet<Heightmap.Type> GENERATION_HEIGHTMAPS = EnumSet.of(Heightmap.Type.OCEAN_FLOOR_WG, Heightmap.Type.WORLD_SURFACE_WG);

	@WrapOperation(method = "deserialize", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/chunk/ChunkSection;isEmpty()Z"))
	private static boolean keepCaveAir(ChunkSection section, Operation<Boolean> original) {
		return original.call(section) && !section.hasAny(state -> state.isOf(Blocks.CAVE_AIR));
	}

	@Inject(method = "serialize", at = @At("RETURN"))
	private static void saveGenerationHeightmaps(ServerWorld world, Chunk chunk, CallbackInfoReturnable<CompoundTag> cir) {
		if (!isUnfinished(chunk)) return;
		CompoundTag heightmaps = cir.getReturnValue().getCompound("Level").getCompound("Heightmaps");
		for (Map.Entry<Heightmap.Type, Heightmap> entry : chunk.getHeightmaps()) {
			if (GENERATION_HEIGHTMAPS.contains(entry.getKey())) {
				heightmaps.put(entry.getKey().getName(), new LongArrayTag(entry.getValue().asLongArray()));
			}
		}
	}

	@Inject(method = "deserialize", at = @At("RETURN"))
	private static void loadGenerationHeightmaps(ServerWorld world, StructureManager structureManager, PointOfInterestStorage poiStorage, ChunkPos pos, CompoundTag tag, CallbackInfoReturnable<ProtoChunk> cir) {
		ProtoChunk chunk = cir.getReturnValue();
		if (!isUnfinished(chunk)) return;
		CompoundTag heightmaps = tag.getCompound("Level").getCompound("Heightmaps");
		for (Heightmap.Type type : GENERATION_HEIGHTMAPS) {
			if (heightmaps.contains(type.getName(), 12)) chunk.setHeightmap(type, heightmaps.getLongArray(type.getName()));
		}
	}

	@Inject(method = "deserialize", at = @At("RETURN"))
	private static void restoreReferenceOrder(ServerWorld world, StructureManager structureManager, PointOfInterestStorage poiStorage, ChunkPos pos, CompoundTag tag, CallbackInfoReturnable<ProtoChunk> cir) {
		ProtoChunk chunk = cir.getReturnValue();
		if (!isUnfinished(chunk)) return;
		Map<StructureFeature<?>, LongSet> references = new HashMap<>();
		chunk.getStructureReferences().forEach((structure, starts) -> {
			LongSet ordered = new LongOpenHashSet();
			starts.stream()
					.sorted(Comparator.<Long>comparingInt(ChunkPos::getPackedX).thenComparingInt(ChunkPos::getPackedZ))
					.forEach(start -> ordered.add(start.longValue()));
			references.put(structure, ordered);
		});
		chunk.setStructureReferences(references);
	}

	@Unique
	private static boolean isUnfinished(Chunk chunk) {
		return chunk instanceof ProtoChunk && !(chunk instanceof ReadOnlyChunk);
	}
}
