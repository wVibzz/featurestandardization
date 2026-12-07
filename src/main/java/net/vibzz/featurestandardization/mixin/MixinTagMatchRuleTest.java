package net.vibzz.featurestandardization.mixin;

import net.minecraft.block.Block;
import net.minecraft.structure.rule.TagMatchRuleTest;
import net.minecraft.tag.TagContainer;
import net.minecraft.tag.TagContainers;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

import java.util.function.Supplier;

@Mixin(TagMatchRuleTest.class)
public abstract class MixinTagMatchRuleTest {
	@ModifyArg(method = "<clinit>", at = @At(value = "INVOKE", target = "Lnet/minecraft/tag/Tag;method_28134(Ljava/util/function/Supplier;)Lcom/mojang/serialization/Codec;"))
	private static Supplier<TagContainer<Block>> useCurrentTags(Supplier<TagContainer<Block>> startupTags) {
		return () -> TagContainers.instance().blocks();
	}
}
