package com.zimao.itemstacker.stacking;

import com.zimao.itemstacker.ItemStacker;
import com.zimao.itemstacker.mixin.ItemAccess;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.function.ToIntFunction;
import net.minecraft.world.Container;
import net.minecraft.world.entity.SlotAccess;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;

public final class Pile {
	// Server callbacks can re-enter inventory code synchronously, even on a single thread.
	private enum Action { LOCKED, REMOVING, VANILLA }
	private static final Map<ItemEntity, Action> ACTIVE = new IdentityHashMap<>();

	private Pile() {}

	public static boolean busy(ItemEntity item) {
		return ACTIVE.containsKey(item);
	}

	public static boolean blocksDiscard(ItemEntity item) {
		return ACTIVE.get(item) == Action.LOCKED;
	}

	static boolean begin(ItemEntity item) {
		return item.isAlive() && ACTIVE.putIfAbsent(item, Action.LOCKED) == null;
	}

	static void end(ItemEntity item) {
		ACTIVE.remove(item);
	}

	// Vanilla expiry and ordinary mob pickup may discard the entity directly.
	// Only block nested transfers while those operations run.
	public static void runVanilla(ItemEntity item, Runnable operation) {
		if (!item.isAlive() || ACTIVE.putIfAbsent(item, Action.VANILLA) != null) return;
		try {
			operation.run();
		} finally {
			end(item);
		}
	}

	public static int extra(ItemEntity item) {
		return item.getAttachedOrElse(ItemStacker.EXTRA, 0);
	}

	public static int count(ItemEntity item) {
		if (!item.isAlive()) return 0;
		return Math.addExact(item.getItem().getCount(), extra(item));
	}

	// Old saves have only EXTRA. Bind them to the saved stack once, before any transfer.
	// A component edit made through a mutable stack must never change the reserve's type.
	public static void reconcile(ItemEntity item) {
		if (!item.isAlive() || busy(item) || extra(item) == 0) return;
		ItemStack visible = item.getItem();
		ItemStack template = item.getAttached(ItemStacker.TEMPLATE);
		if (template != null && ItemStack.isSameItemSameComponents(visible, template)) return;
		if (!begin(item)) return;
		try {
			if (template == null) {
				if (!visible.isEmpty()) item.setAttached(ItemStacker.TEMPLATE, visible.copyWithCount(1));
			} else {
				commit(item, count(item));
			}
		} finally {
			end(item);
		}
	}

	public static boolean protectedStack(ItemEntity item) {
		return !item.isAlive() || blocksDiscard(item) || extra(item) > 0;
	}

	public static SlotAccess guardedSlot(ItemEntity item, SlotAccess original) {
		return new SlotAccess() {
			@Override
			public ItemStack get() {
				return protectedStack(item) ? original.get().copy() : original.get();
			}

			@Override
			public boolean set(ItemStack stack) {
				return !protectedStack(item) && original.set(stack);
			}
		};
	}

	public static void setCount(ItemEntity item, int total) {
		if (!begin(item)) return;
		try {
			commit(item, total);
		} finally {
			end(item);
		}
	}

	// A vanilla collector may retain the exact object returned by getItem().
	// Detach it even when the next batch has identical components and count.
	public static boolean retainReserve(ItemEntity item) {
		int reserve = extra(item);
		ItemStack template = item.getAttachedOrElse(ItemStacker.TEMPLATE, item.getItem());
		if (reserve <= 0 || template.isEmpty() || !begin(item)) return false;
		try {
			ItemStack next = template.copyWithCount(Math.min(reserve, template.getMaxStackSize()));
			item.getEntityData().set(ItemAccess.itemstacker$data(), next, true);
			commit(item, reserve);
			return true;
		} finally {
			end(item);
		}
	}

	// All writes use the same path. Never serialize an oversized vanilla stack.
	static void commit(ItemEntity item, int total) {
		if (!busy(item) || !item.isAlive() || total < 0) throw new IllegalStateException("Invalid pile update");
		if (total == 0) {
			ACTIVE.put(item, Action.REMOVING);
			item.discard();
			return;
		}
		ItemStack current = item.getItem();
		ItemStack stack = item.getAttachedOrElse(ItemStacker.TEMPLATE, current);
		if (stack.isEmpty()) throw new IllegalStateException("Missing pile item");
		int visible = Math.min(stack.getMaxStackSize(), total);
		if (visible != current.getCount() || !ItemStack.isSameItemSameComponents(current, stack)) {
			item.getEntityData().set(ItemAccess.itemstacker$data(), stack.copyWithCount(visible));
		}
		if (total > visible) {
			if (!item.hasAttached(ItemStacker.TEMPLATE)) {
				item.setAttached(ItemStacker.TEMPLATE, stack.copyWithCount(1));
			}
			item.setAttached(ItemStacker.EXTRA, total - visible);
		} else {
			if (item.hasAttached(ItemStacker.EXTRA)) item.removeAttached(ItemStacker.EXTRA);
			if (item.hasAttached(ItemStacker.TEMPLATE)) item.removeAttached(ItemStacker.TEMPLATE);
		}
		if (count(item) != total) throw new IllegalStateException("Pile count changed during update");
	}

	// The receiver may keep the supplied copy. Debit only the accepted amount.
	public static int transferOneStack(ItemEntity item, ToIntFunction<ItemStack> remainder) {
		return transfer(item, remainder, false);
	}

	// Vanilla hoppers ignore player pickup delays.
	public static int transferToHopper(ItemEntity item, ToIntFunction<ItemStack> remainder) {
		return transfer(item, remainder, true);
	}

	// A mod can throw after writing to one or more slots but before returning
	// the remainder. Only recover an amount explained by this single offer.
	public static int insertChecked(Container receiver, ItemStack batch, ToIntFunction<ItemStack> insert) {
		int offered = batch.getCount();
		ItemStack key = batch.copyWithCount(1);
		long before = matchingCount(receiver, key);
		try {
			return insert.applyAsInt(batch);
		} catch (RuntimeException failure) {
			long inserted = matchingCount(receiver, key) - before;
			if (inserted < 0 || inserted > offered) throw failure;
			ItemStacker.LOGGER.error("Inventory callback failed. Confirmed {} of {} items inserted in {}",
					inserted, offered, receiver.getClass().getName(), failure);
			return offered - (int) inserted;
		}
	}

	private static long matchingCount(Container receiver, ItemStack key) {
		long count = 0;
		for (int i = 0, size = receiver.getContainerSize(); i < size; i++) {
			ItemStack slot = receiver.getItem(i);
			if (ItemStack.isSameItemSameComponents(slot, key)) count += slot.getCount();
		}
		return count;
	}

	private static int transfer(ItemEntity item, ToIntFunction<ItemStack> remainder, boolean hopper) {
		reconcile(item);
		if (item.getItem().isEmpty() || !begin(item)) return 0;
		try {
			int total = count(item);
			ItemStack stack = item.getItem();
			if (!hopper && item.hasPickUpDelay()) return 0;
			int offered = Math.min(total, stack.getMaxStackSize());
			int left = remainder.applyAsInt(stack.copyWithCount(offered));
			if (left < 0 || left > offered) throw new IllegalStateException("Invalid transfer remainder");
			int moved = offered - left;
			if (moved > 0) commit(item, total - moved);
			return moved;
		} finally {
			end(item);
		}
	}
}
