package com.bocha.amalgam.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;

import com.bocha.amalgam.placing.AmalgamPlacing;

/**
 * An item's own use on a block, which comes after the clicked block's turn: where AmalgamPlacing puts pieces down, so it
 * places like a vanilla block item (see {@link AmalgamPlacing#onUseItemOnBlock}). Later versions have an event here, which
 * Forge for 1.20.1 doesn't.
 */
@Mixin(ItemStack.class)
public abstract class ItemStackMixin {
	@Inject(method = "useOn", at = @At("HEAD"), cancellable = true)
	private void amalgam_lib$placePiece(UseOnContext context, CallbackInfoReturnable<InteractionResult> callback) {
		InteractionResult result = AmalgamPlacing.onUseItemOnBlock(context);
		if (result != null)
			callback.setReturnValue(result);
	}
}
