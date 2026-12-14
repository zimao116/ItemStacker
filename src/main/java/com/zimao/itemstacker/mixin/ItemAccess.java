package com.zimao.itemstacker.mixin;

import java.util.UUID;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(ItemEntity.class)
public interface ItemAccess {
	@Accessor("DATA_ITEM")
	static EntityDataAccessor<ItemStack> itemstacker$data() {
		throw new AssertionError();
	}

	@Accessor("INFINITE_LIFETIME")
	static int itemstacker$infiniteLifetime() {
		throw new AssertionError();
	}

	@Accessor("INFINITE_PICKUP_DELAY")
	static int itemstacker$infinitePickupDelay() {
		throw new AssertionError();
	}

	@Accessor("target") UUID itemstacker$getTarget();
	@Accessor("pickupDelay") int itemstacker$getDelay();
	@Accessor("age") void itemstacker$setAge(int age);
	@Accessor("health") int itemstacker$getHealth();
	@Accessor("health") void itemstacker$setHealth(int health);
}
