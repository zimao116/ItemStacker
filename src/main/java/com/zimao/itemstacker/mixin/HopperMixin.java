package com.zimao.itemstacker.mixin;

import com.zimao.itemstacker.stacking.Pile;
import net.minecraft.world.Container;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(HopperBlockEntity.class)
public abstract class HopperMixin {
	@Inject(method = "addItem(Lnet/minecraft/world/Container;Lnet/minecraft/world/entity/item/ItemEntity;)Z",
			at = @At("HEAD"), cancellable = true)
	private static void itemstacker$collect(Container hopper, ItemEntity item, CallbackInfoReturnable<Boolean> cir) {
		if (!item.isAlive() || item.level().isClientSide() || Pile.busy(item)) {
			cir.setReturnValue(false);
			return;
		}
		boolean virtual = Pile.extra(item) > 0;
		int moved = Pile.transferToHopper(item, batch -> Pile.insertChecked(hopper, batch,
				stack -> HopperBlockEntity.addItem(null, hopper, stack, null).getCount()));
		// Vanilla reports success only when the entire ordinary drop was collected.
		cir.setReturnValue(moved > 0 && (virtual || item.isRemoved()));
	}
}
