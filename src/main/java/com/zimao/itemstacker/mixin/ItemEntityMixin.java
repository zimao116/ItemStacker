package com.zimao.itemstacker.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.zimao.itemstacker.pickup.ItemPickupHandler;
import com.zimao.itemstacker.stacking.ContainerDrops;
import com.zimao.itemstacker.stacking.LegacyContainers;
import com.zimao.itemstacker.stacking.MergeManager;
import com.zimao.itemstacker.stacking.Pile;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.SlotAccess;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.ValueInput;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ItemEntity.class)
public abstract class ItemEntityMixin {
	@Unique private BlockPos itemstacker$lastBlock;
	@Unique private boolean itemstacker$loading;

	@WrapMethod(method = "readAdditionalSaveData")
	private void itemstacker$load(ValueInput data, Operation<Void> original) {
		ItemEntity item = (ItemEntity) (Object) this;
		itemstacker$loading = true;
		try {
			original.call(data);
		} finally {
			itemstacker$loading = false;
		}
		if (item.level() instanceof ServerLevel) Pile.reconcile(item);
	}

	@Inject(method = "getSlot", at = @At("RETURN"), cancellable = true)
	private void itemstacker$guardSlot(int index, CallbackInfoReturnable<SlotAccess> cir) {
		ItemEntity item = (ItemEntity) (Object) this;
		if (index == 0 && item.level() instanceof ServerLevel) {
			cir.setReturnValue(Pile.guardedSlot(item, cir.getReturnValue()));
		}
	}

	@Inject(method = "setItem", at = @At("HEAD"), cancellable = true)
	private void itemstacker$guardReplacement(ItemStack replacement, CallbackInfo ci) {
		ItemEntity item = (ItemEntity) (Object) this;
		if (!itemstacker$loading && item.level() instanceof ServerLevel && Pile.protectedStack(item)) ci.cancel();
	}

	@Inject(method = "tick", at = @At("HEAD"))
	private void itemstacker$checkReserve(CallbackInfo ci) {
		ItemEntity item = (ItemEntity) (Object) this;
		if (item.level() instanceof ServerLevel level && Pile.extra(item) > 0) {
			Pile.reconcile(item);
			if (ContainerDrops.needsSeparateDrop(item.getItem())) LegacyContainers.unpack(level, item);
		}
	}

	// Let Minecraft decide when the entity expires. A discard from tick itself
	// removes the entire pile, unlike an external collector taking one stack.
	@WrapOperation(method = "tick", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/world/entity/item/ItemEntity;discard()V"))
	private void itemstacker$vanillaDiscard(ItemEntity item, Operation<Void> original) {
		if (item.level() instanceof ServerLevel && Pile.extra(item) > 0) {
			Pile.runVanilla(item, () -> original.call(item));
		} else {
			original.call(item);
		}
	}

	@Inject(method = "hurtServer", at = @At("HEAD"), cancellable = true)
	private void itemstacker$protectContents(ServerLevel level, DamageSource damage, float amount,
			CallbackInfoReturnable<Boolean> cir) {
		ItemEntity item = (ItemEntity) (Object) this;
		Pile.reconcile(item);
		if (!item.isAlive() || Pile.busy(item) || (Pile.extra(item) > 0 && ContainerDrops.needsSeparateDrop(item.getItem()))) {
			cir.setReturnValue(false);
		}
	}

	@Inject(method = "hurtServer", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/world/item/ItemStack;onDestroyed(Lnet/minecraft/world/entity/item/ItemEntity;)V"),
			cancellable = true)
	private void itemstacker$spillContainers(ServerLevel level, DamageSource damage, float amount,
			CallbackInfoReturnable<Boolean> cir) {
		ItemEntity item = (ItemEntity) (Object) this;
		if (!item.isAlive() || ContainerDrops.spill(level, item)) cir.setReturnValue(true);
	}

	// Vanilla may prefer the larger, older stack and cannot account for the reserve.
	@Inject(method = "mergeWithNeighbours", at = @At("HEAD"), cancellable = true)
	private void itemstacker$deferMerge(CallbackInfo ci) {
		ci.cancel();
	}

	@Inject(method = "tick", at = @At("TAIL"))
	private void itemstacker$queueMovement(CallbackInfo ci) {
		ItemEntity item = (ItemEntity) (Object) this;
		if (!(item.level() instanceof ServerLevel level) || !item.isAlive()) return;
		if (!item.blockPosition().equals(itemstacker$lastBlock)) {
			itemstacker$lastBlock = item.blockPosition();
			MergeManager.queue(level, item);
		}
	}

	@Inject(method = "playerTouch", at = @At("HEAD"), cancellable = true)
	private void itemstacker$pickup(Player player, CallbackInfo ci) {
		ItemEntity item = (ItemEntity) (Object) this;
		if (item.level() instanceof ServerLevel level) {
			ci.cancel();
			ItemPickupHandler.collect(level, item, player);
		}
	}
}
