package net.vibzz.featurestandardization.mixin;

import java.util.Map;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.LongArrayTag;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.structure.StructureManager;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.ChunkSerializer;
import net.minecraft.world.Heightmap;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.ReadOnlyChunk;
import net.minecraft.world.poi.PointOfInterestStorage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ChunkSerializer.class)
public abstract class MixinChunkSerializer {
    @Unique private static final Heightmap.Type[] WG_MAPS = {Heightmap.Type.OCEAN_FLOOR_WG, Heightmap.Type.WORLD_SURFACE_WG};

    @Inject(method = "serialize", at = @At("RETURN"))
    private static void saveWgHeightmaps(ServerWorld world, Chunk chunk, CallbackInfoReturnable<CompoundTag> cir) {
        if (!(chunk instanceof ProtoChunk) || chunk instanceof ReadOnlyChunk) return;
        CompoundTag maps = cir.getReturnValue().getCompound("Level").getCompound("Heightmaps");
        for (Map.Entry<Heightmap.Type, Heightmap> e : chunk.getHeightmaps()) {
            maps.put(e.getKey().getName(), new LongArrayTag(e.getValue().asLongArray()));
        }
    }

    @Inject(method = "deserialize", at = @At("RETURN"))
    private static void loadWgHeightmaps(ServerWorld world, StructureManager sm, PointOfInterestStorage poi, ChunkPos pos, CompoundTag tag, CallbackInfoReturnable<ProtoChunk> cir) {
        ProtoChunk chunk = cir.getReturnValue();
        if (chunk instanceof ReadOnlyChunk) return;
        CompoundTag maps = tag.getCompound("Level").getCompound("Heightmaps");
        for (Heightmap.Type type : WG_MAPS) {
            if (maps.contains(type.getName(), 12)) chunk.setHeightmap(type, maps.getLongArray(type.getName()));
        }
    }
}
