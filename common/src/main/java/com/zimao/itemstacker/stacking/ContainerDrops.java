package com.zimao.itemstacker.stacking;

import com.zimao.itemstacker.ItemStackerCommon;
import com.zimao.itemstacker.mixin.ItemAccess;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.BundleItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackTemplate;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ContainerComponent;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.block.ShulkerBoxBlock;

public final class ContainerDrops {
	private static final Set<ItemEntity> AWAITING_LOAD = Collections.newSetFromMap(new IdentityHashMap<>());

	private ContainerDrops() {}

	public static void onLoaded(ItemEntity drop) {
		AWAITING_LOAD.remove(drop);
	}

	// A listener can fail before registration or after the drop has already
	// entered the level (and may even have been collected synchronously).
	static boolean spawn(ServerLevel level, ItemEntity drop) {
		int offered = Pile.count(drop);
		AWAITING_LOAD.add(drop);
		try {
			return level.addFreshEntity(drop);
		} catch (RuntimeException failure) {
			boolean inWorld = level.getEntity(drop.getUUID()) == drop;
			boolean registered = !AWAITING_LOAD.contains(drop) || inWorld;
			// ENTITY_LOAD runs before ticking starts. Retract an untouched drop
			// instead of leaving a partially registered entity frozen in the world.
			boolean rolledBack = false;
			if (inWorld && Pile.count(drop) == offered) {
				Pile.setCount(drop, 0);
				rolledBack = drop.isRemoved();
			}
			ItemStackerCommon.LOGGER.error("Drop callback failed for {}. Registered: {}, retracted: {}",
					drop.getUUID(), registered, rolledBack, failure);
			return registered && !rolledBack;
		} finally {
			AWAITING_LOAD.remove(drop);
		}
	}

	private static boolean isBox(ItemStack stack) {
		return stack.getItem() instanceof BlockItem block && block.getBlock() instanceof ShulkerBoxBlock;
	}

	public static boolean needsSeparateDrop(ItemStack stack) {
		var bundle = stack.get(DataComponents.BUNDLE_CONTENTS);
		if (bundle != null && !bundle.isEmpty() && !(stack.getItem() instanceof BundleItem)) return true;
		var contents = stack.get(DataComponents.CONTAINER);
		return contents != null && !isBox(stack) && contents.nonEmptyItems().iterator().hasNext();
	}

	private static ItemStack remainingContainer(ItemStack original, List<ItemStack> slots) {
		ItemStack remainder = original.copyWithCount(1);
		if (original.getItem() instanceof BundleItem) {
			// Preserve extraction order. Reinserting through a mutable bundle can reorder entries.
			var entries = slots.stream().filter(slot -> !slot.isEmpty()).map(ItemStackTemplate::fromNonEmptyStack).toList();
			remainder.set(DataComponents.BUNDLE_CONTENTS, new BundleContents(entries));
		} else {
			remainder.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(slots));
		}
		return remainder;
	}

	// Handle the last container too, so a rejected spawn never loses its contents.
	public static boolean spill(ServerLevel level, ItemEntity source) {
		int count = Pile.count(source);
		if (count <= 0) return false;
		ItemStack stack = source.getItem();
		ContainerComponent<?> contents;
		if (stack.getItem() instanceof BundleItem) contents = stack.get(DataComponents.BUNDLE_CONTENTS);
		else if (isBox(stack)) contents = stack.get(DataComponents.CONTAINER);
		else return false;
		if (contents == null || contents.size() == 0) return false;
		if (!Pile.begin(source)) return true;
		try {
			var slots = contents.itemCopies().toList();
			// Each drop represents the same number of items from every container. Split only
			// when the product would exceed the largest representable pile.
			int limit = Integer.MAX_VALUE / count;
			for (ItemStack slot : slots) {
				while (!slot.isEmpty()) {
					int units = Math.min(slot.getCount(), limit);
					var drop = new ItemEntity(level, source.getX(), source.getY(), source.getZ(), slot.copyWithCount(units));
					Pile.setCount(drop, units * count);
					if (!spawn(level, drop)) {
						ItemStackerCommon.storage().setTemplate(source, remainingContainer(stack, slots));
						Pile.commit(source, count);
						((ItemAccess) source).itemstacker$setHealth(1);
						return true;
					}
					slot.shrink(units);
				}
			}
			Pile.commit(source, 0);
			return true;
		} finally {
			Pile.end(source);
		}
	}
}
