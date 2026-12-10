package net.vibzz.featurestandardization.mixin;

import java.util.Random;
import net.minecraft.block.entity.BeehiveBlockEntity;
import net.minecraft.entity.Entity;
import net.minecraft.world.gen.decorator.BeehiveTreeDecorator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(BeehiveTreeDecorator.class)
public abstract class MixinBeehiveTreeDecorator {
    @Redirect(
            method = "generate",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/block/entity/BeehiveBlockEntity;tryEnterHive(Lnet/minecraft/entity/Entity;ZI)V")
    )
    private void deterministicBeeYaw(BeehiveBlockEntity hive, Entity bee, boolean hasNectar, int ticksInHive) {
        bee.yaw = (float) (new Random(hive.getPos().asLong() * 31L + ticksInHive).nextDouble() * (float) (Math.PI * 2));
        hive.tryEnterHive(bee, hasNectar, ticksInHive);
    }
}
