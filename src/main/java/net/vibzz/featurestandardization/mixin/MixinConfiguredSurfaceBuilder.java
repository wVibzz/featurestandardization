package net.vibzz.featurestandardization.mixin;

import net.minecraft.world.gen.surfacebuilder.ConfiguredSurfaceBuilder;
import net.minecraft.world.gen.surfacebuilder.SurfaceBuilder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(ConfiguredSurfaceBuilder.class)
public abstract class MixinConfiguredSurfaceBuilder {
    @Redirect(
            method = "initSeed",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/gen/surfacebuilder/SurfaceBuilder;initSeed(J)V")
    )
    private void syncInitSeed(SurfaceBuilder<?> sb, long seed) {
        synchronized (sb) {
            sb.initSeed(seed);
        }
    }
}
