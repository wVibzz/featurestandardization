package net.vibzz.featurestandardization.mixin;

import java.util.List;
import java.util.Random;
import net.minecraft.util.collection.WeightedList;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(WeightedList.class)
public abstract class MixinWeightedList<U> {
    @Shadow @Final protected List<WeightedList.Entry<U>> entries;

    @Inject(method = "pickRandom", at = @At("HEAD"), cancellable = true)
    private void pickPure(Random random, CallbackInfoReturnable<U> cir) {
        if (entries.isEmpty()) throw new RuntimeException();
        double best = Double.POSITIVE_INFINITY;
        U pick = null;
        for (WeightedList.Entry<U> e : entries) {
            double v = -Math.pow(random.nextFloat(), 1.0F / ((WeightedListEntryAccessor) e).getWeight());
            if (v < best) {
                best = v;
                pick = e.getElement();
            }
        }
        cir.setReturnValue(pick);
    }
}
