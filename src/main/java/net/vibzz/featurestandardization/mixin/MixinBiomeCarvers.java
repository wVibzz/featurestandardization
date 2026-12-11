package net.vibzz.featurestandardization.mixin;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.gen.GenerationStep;
import net.minecraft.world.gen.carver.ConfiguredCarver;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Biome.class)
public abstract class MixinBiomeCarvers {
    @Shadow @Final protected Map<GenerationStep.Carver, List<ConfiguredCarver<?>>> carvers;

    @Inject(method = "getCarversForStep", at = @At("HEAD"), cancellable = true)
    private void readOnlyCarvers(GenerationStep.Carver step, CallbackInfoReturnable<List<ConfiguredCarver<?>>> cir) {
        cir.setReturnValue(carvers.getOrDefault(step, Collections.emptyList()));
    }
}
