package net.vibzz.featurestandardization.mixin;

import net.minecraft.block.BlockState;
import net.minecraft.util.collection.WeightedList;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.gen.stateprovider.WeightedBlockStateProvider;
import net.vibzz.featurestandardization.DecorationRandom;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

@Mixin(WeightedBlockStateProvider.class)
public abstract class MixinWeightedBlockStateProvider {
	@Unique private final List<BlockState> originalStates = new ArrayList<>();
	@Unique private final List<Integer> originalWeights = new ArrayList<>();

	@Inject(method = "<init>(Lnet/minecraft/util/collection/WeightedList;)V", at = @At("RETURN"))
	private void rememberDecodedStates(WeightedList<BlockState> states, CallbackInfo ci) {
		for (WeightedList.Entry<BlockState> entry : states.entries) {
			this.originalStates.add(entry.getElement());
			this.originalWeights.add(entry.weight);
		}
	}

	@Inject(method = "addState", at = @At("RETURN"))
	private void rememberAddedState(BlockState state, int weight, CallbackInfoReturnable<WeightedBlockStateProvider> cir) {
		this.originalStates.add(state);
		this.originalWeights.add(weight);
	}

	@Inject(method = "getBlockState", at = @At("HEAD"), cancellable = true)
	private void pickFromOriginalList(Random random, BlockPos pos, CallbackInfoReturnable<BlockState> cir) {
		if (DecorationRandom.current() == null) return;
		WeightedList<BlockState> list = new WeightedList<>();
		for (int i = 0; i < this.originalStates.size(); i++) {
			list.add(this.originalStates.get(i), this.originalWeights.get(i));
		}
		cir.setReturnValue(list.pickRandom(random));
	}
}
