package net.vibzz.featurestandardization.mixin;

import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.Arrays;
import java.util.stream.Stream;
import net.minecraft.world.gen.StructureAccessor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(StructureAccessor.class)
public abstract class MixinStructureAccessor {
    @Redirect(method = "getStructuresWithChildren", at = @At(value = "INVOKE", target = "Lit/unimi/dsi/fastutil/longs/LongSet;stream()Ljava/util/stream/Stream;"))
    private Stream<Long> sortReferences(LongSet refs) {
        if (refs.size() < 2) return refs.stream();
        long[] a = refs.toLongArray();
        Arrays.sort(a);
        return Arrays.stream(a).boxed();
    }
}
