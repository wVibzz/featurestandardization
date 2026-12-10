package net.vibzz.featurestandardization.mixin;

import net.minecraft.world.gen.carver.RavineCarver;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(RavineCarver.class)
public abstract class MixinRavineCarver {
    @Unique
    private static final ThreadLocal<float[]> TL_STRETCH = ThreadLocal.withInitial(() -> new float[1024]);

    @Redirect(
            method = {"carveRavine", "isPositionExcluded"},
            at = @At(
                    value = "FIELD",
                    target = "Lnet/minecraft/world/gen/carver/RavineCarver;heightToHorizontalStretchFactor:[F",
                    opcode = Opcodes.GETFIELD
            )
    )
    private float[] threadLocalStretch(RavineCarver self) {
        return TL_STRETCH.get();
    }
}
