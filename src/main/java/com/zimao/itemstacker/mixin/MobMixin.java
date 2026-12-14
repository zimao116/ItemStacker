package com.zimao.itemstacker.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.zimao.itemstacker.stacking.Pile;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Mob.class)
public abstract class MobMixin {
	@WrapOperation(method = "aiStep", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/world/entity/Mob;pickUpItem(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/item/ItemEntity;)V"))
	private void itemstacker$protectReserve(Mob mob, ServerLevel level, ItemEntity item, Operation<Void> original) {
		if (!item.isAlive() || Pile.busy(item)) return;
		if (Pile.extra(item) == 0) {
			Pile.runVanilla(item, () -> original.call(mob, level, item));
			return;
		}

		// Give vanilla a detached offer. It may consume or discard this entity, but the
		// real pile stays in the world even if a spawn filter rejects new entities.
		Pile.transferOneStack(item, stack -> {
			ItemEntity offer = new ItemEntity(level, item.getX(), item.getY(), item.getZ(), stack, 0, 0, 0);
			offer.setTarget(((ItemAccess) item).itemstacker$getTarget());
			offer.setCustomName(item.getCustomName());
			if (item.getOwner() != null) offer.setThrower(item.getOwner());
			original.call(mob, level, offer);
			return offer.isRemoved() ? 0 : offer.getItem().getCount();
		});
	}
}
