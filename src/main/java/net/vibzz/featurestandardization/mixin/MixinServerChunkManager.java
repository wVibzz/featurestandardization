package net.vibzz.featurestandardization.mixin;

import net.vibzz.featurestandardization.WorkerPool;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.entity.Entity;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerChunkManager;
import net.minecraft.server.world.ThreadedAnvilChunkStorage;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.world.GameRules;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ServerChunkManager.class)
public abstract class MixinServerChunkManager {
    @Unique private static final boolean PREFETCH = !Boolean.getBoolean("featurestandardization.noPrefetch");
    @Shadow @Final public ThreadedAnvilChunkStorage threadedAnvilChunkStorage;
    @Unique private final Map<UUID, ChunkPos> lastCenters = new HashMap<>();

    @Inject(method = "updateCameraPosition", at = @At("TAIL"))
    private void onPlayerMove(ServerPlayerEntity player, CallbackInfo ci) {
        if (!PREFETCH) return;
        UUID key = player.getUuid();
        if (player.isSpectator() && !player.getServerWorld().getGameRules().getBoolean(GameRules.SPECTATORS_GENERATE_CHUNKS)) {
            forget(key);
            return;
        }
        ChunkPos cur = new ChunkPos(player.chunkX, player.chunkZ);
        ChunkPos prev = lastCenters.put(key, cur);
        if (prev != null && !prev.equals(cur)) {
            int radius = MathHelper.clamp(player.getServerWorld().getServer().getPlayerManager().getViewDistance() + 1, 3, 33);
            ((WorkerPool.Holder) threadedAnvilChunkStorage).featurestandardization$planMove(key, prev.x, prev.z, cur.x, cur.z, radius);
        }
    }

    @Inject(method = "unloadEntity", at = @At("HEAD"))
    private void onUnloadEntity(Entity entity, CallbackInfo ci) {
        if (entity instanceof ServerPlayerEntity) forget(entity.getUuid());
    }

    @Unique
    private void forget(UUID key) {
        if (lastCenters.remove(key) != null) {
            ((WorkerPool.Holder) threadedAnvilChunkStorage).featurestandardization$clearPlan(key);
        }
    }

    @Inject(method = "executeQueuedTasks", at = @At("RETURN"))
    private void onPump(CallbackInfoReturnable<Boolean> cir) {
        if (!PREFETCH) return;
        ((WorkerPool.Holder) threadedAnvilChunkStorage).featurestandardization$pumpSpeculative(!cir.getReturnValueZ());
    }
}
