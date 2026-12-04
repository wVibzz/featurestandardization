package net.vibzz.featurestandardization.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.block.entity.BeehiveBlockEntity;
import net.minecraft.entity.Entity;
import net.minecraft.world.gen.decorator.BeehiveTreeDecorator;
import net.vibzz.featurestandardization.ChunkDecoration;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(BeehiveTreeDecorator.class)
public abstract class MixinBeehiveTreeDecorator {
	@WrapOperation(method = "generate", at = @At(value = "INVOKE", target = "Lnet/minecraft/block/entity/BeehiveBlockEntity;tryEnterHive(Lnet/minecraft/entity/Entity;ZI)V"))
	private void useChunkRandomYaw(BeehiveBlockEntity hive, Entity bee, boolean hasNectar, int ticksInHive, Operation<Void> original) {
		ChunkDecoration decoration = ChunkDecoration.current();
		if (decoration != null) bee.yaw = (float) (decoration.random.nextDouble() * (float) (Math.PI * 2));
		original.call(hive, bee, hasNectar, ticksInHive);
	}
}
