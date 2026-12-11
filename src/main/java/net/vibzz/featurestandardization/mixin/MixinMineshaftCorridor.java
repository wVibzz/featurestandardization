package net.vibzz.featurestandardization.mixin;

import java.util.Random;
import net.minecraft.structure.MineshaftGenerator;
import net.minecraft.structure.StructurePiece;
import net.minecraft.util.math.BlockBox;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.ServerWorldAccess;
import net.minecraft.world.gen.StructureAccessor;
import net.minecraft.world.gen.chunk.ChunkGenerator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(MineshaftGenerator.MineshaftCorridor.class)
public abstract class MixinMineshaftCorridor {
    @Shadow private boolean hasSpawner;

    @Inject(method = "generate", at = @At("HEAD"))
    private void lockSpawnerChunk(ServerWorldAccess world, StructureAccessor acc, ChunkGenerator gen, Random rand, BlockBox box, ChunkPos chunkPos, BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
        hasSpawner = !box.contains(((StructurePiece) (Object) this).getBoundingBox().getCenter());
    }
}
