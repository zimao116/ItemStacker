package com.zimao.itemstacker.pickup;

import com.zimao.itemstacker.ItemStacker;
import com.zimao.itemstacker.mixin.ItemAccess;
import com.zimao.itemstacker.stacking.Pile;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.stats.Stats;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

public final class ItemPickupHandler {
	private static final int PICKUP_INTERVAL_TICKS = 1;

	private ItemPickupHandler() {}

	// Use world time so all players share the same interval regardless of entity tick order.
	public static long activePickupTick(ItemEntity item, long tick) {
		long last = item.getAttachedOrElse(ItemStacker.LAST_PICKUP, Long.MIN_VALUE);
		return last <= tick && last > tick - PICKUP_INTERVAL_TICKS ? last : Long.MIN_VALUE;
	}

	public static void collect(ServerLevel level, ItemEntity item, Player player) {
		if (!item.isAlive() || item.hasPickUpDelay() || player.isSpectator() || !player.isAlive()) return;
		long tick = level.getGameTime();
		if (activePickupTick(item, tick) != Long.MIN_VALUE) return;
		UUID target = ((ItemAccess) item).itemstacker$getTarget();
		if (target != null && !target.equals(player.getUUID())) return;

		int moved = Pile.transferOneStack(item, batch -> {
			Inventory inventory = player.getInventory();
			return Pile.insertChecked(inventory, batch, stack -> insert(inventory, stack));
		});
		if (moved == 0) return;

		// ItemEntity.tick may run between two player touches in the same world tick.
		if (item.isAlive()) item.setAttached(ItemStacker.LAST_PICKUP, tick);

		// Player.take also sends the flying-item particle and shrinks the client stack.
		// Send only the vanilla pickup sound. Regular menu and entity sync carry the counts.
		if (!item.isSilent()) {
			var random = level.getRandom();
			float pitch = (random.nextFloat() - random.nextFloat()) * 1.4F + 2.0F;
			level.playSound(null, item.getX(), item.getY(), item.getZ(),
					SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 0.2F, pitch);
		}
		player.awardStat(Stats.ITEM_PICKED_UP.get(item.getItem().getItem()), moved);
		player.onItemPickup(item);
	}

	private static int insert(Inventory inventory, ItemStack batch) {
		if (!inventory.player.hasInfiniteMaterials() || inventory.getFreeSlot() >= 0) {
			inventory.add(batch);
			return batch.getCount();
		}

		// Creative Inventory.add deletes overflow. Offer only the space left in each slot.
		while (!batch.isEmpty()) {
			int slot = inventory.getSlotWithRemainingSpace(batch);
			if (slot < 0) break;
			int room = inventory.getMaxStackSize(batch) - inventory.getItem(slot).getCount();
			int offered = Math.min(room, batch.getCount());
			if (offered <= 0) break;
			ItemStack part = batch.copyWithCount(offered);
			inventory.add(slot, part);
			int inserted = offered - part.getCount();
			if (inserted <= 0) break;
			batch.shrink(inserted);
		}
		return batch.getCount();
	}
}
