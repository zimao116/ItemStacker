package com.zimao.itemstacker.platform;

import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;

// Implemented by each loader. Only the extra count needs to reach the client.
public interface PileStorage {
	default void migrateOnLoad(ItemEntity item) {}

	int extra(ItemEntity item);
	void setExtra(ItemEntity item, int count);
	ItemStack template(ItemEntity item); // null until a reserve exists
	void setTemplate(ItemEntity item, ItemStack stack);
	void clearReserve(ItemEntity item);
	long lastPickup(ItemEntity item); // Long.MIN_VALUE if never collected
	void setLastPickup(ItemEntity item, long tick);
}
