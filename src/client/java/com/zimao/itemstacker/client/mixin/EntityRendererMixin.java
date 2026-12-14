package com.zimao.itemstacker.client.mixin;

import com.zimao.itemstacker.stacking.Pile;
import net.minecraft.ChatFormatting;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(EntityRenderer.class)
public abstract class EntityRendererMixin {
	// Vanilla checks the distance before this call and positions the tag afterwards.
	@Inject(method = "shouldShowName", at = @At("HEAD"), cancellable = true)
	private void itemstacker$showItemName(Entity entity, double distanceToCameraSq, CallbackInfoReturnable<Boolean> cir) {
		if (entity instanceof ItemEntity item) {
			cir.setReturnValue(!item.isInvisible() && !item.getItem().isEmpty());
		}
	}

	@Inject(method = "getNameTag", at = @At("HEAD"), cancellable = true)
	private void itemstacker$formatItemName(Entity entity, CallbackInfoReturnable<Component> cir) {
		if (!(entity instanceof ItemEntity item)) {
			return;
		}

		ItemStack stack = item.getItem();
		cir.setReturnValue(Component.empty()
				.append(Component.literal("▶ ").withStyle(ChatFormatting.YELLOW))
				.append(Component.literal("x" + Pile.count(item)).withStyle(ChatFormatting.RED, ChatFormatting.BOLD))
				.append(Component.literal(" " + stack.getHoverName().getString()).withStyle(ChatFormatting.GRAY)));
	}
}
