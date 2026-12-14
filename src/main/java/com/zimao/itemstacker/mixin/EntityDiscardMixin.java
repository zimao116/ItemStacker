package com.zimao.itemstacker.mixin;

import com.zimao.itemstacker.stacking.Pile;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Entity.class)
public abstract class EntityDiscardMixin {
	@Inject(method = "remove", at = @At("HEAD"), cancellable = true)
	private void itemstacker$protectDuringTransfer(Entity.RemovalReason reason, CallbackInfo ci) {
		if (!((Object) this instanceof ItemEntity item) || !(item.level() instanceof ServerLevel level)) return;
		if (reason.shouldDestroy() && Pile.blocksDiscard(item)) {
			ci.cancel();
			return;
		}
		// Collectors that only know vanilla may take the visible stack then discard
		// its entity. Do not interfere with expiry, lethal damage or the void.
		if (reason == Entity.RemovalReason.DISCARDED && !Pile.busy(item) && Pile.extra(item) > 0
				&& ((ItemAccess) item).itemstacker$getHealth() > 0
				&& item.getY() >= level.getMinY() - 64 && level.getEntity(item.getId()) == item
				&& Pile.retainReserve(item)) {
			ci.cancel();
		}
	}
}
