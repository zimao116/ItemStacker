package com.zimao.itemstacker.platform;

import com.mojang.serialization.Codec;
import java.util.List;
import java.util.Map;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;

public final class FabricPileStorage implements PileStorage {
	public static final AttachmentType<Integer> EXTRA = AttachmentRegistry.create(
			Identifier.fromNamespaceAndPath("itemstacker", "extra"),
			builder -> builder.persistent(Codec.intRange(1, Integer.MAX_VALUE))
					.syncWith(ByteBufCodecs.VAR_INT, AttachmentSyncPredicate.all()));
	// Stored server-side only. Keep the old integer attachment for save and wire compatibility.
	public static final AttachmentType<ItemStack> TEMPLATE = AttachmentRegistry.createPersistent(
			Identifier.fromNamespaceAndPath("itemstacker", "template"), ItemStack.CODEC);
	public static final AttachmentType<Long> LAST_PICKUP = AttachmentRegistry.createPersistent(
			Identifier.fromNamespaceAndPath("itemstacker", "last_pickup"), Codec.LONG);
	// Read alpha.2.1 saves once. The vanilla entity already stores a countdown
	// and the total lives in the visible stack plus EXTRA, independent of batches.
	public static final AttachmentType<List<Map<String, Integer>>> LEGACY_DELAYS = AttachmentRegistry.createPersistent(
			Identifier.fromNamespaceAndPath("itemstacker", "pickup_delays"), Codec.unboundedMap(Codec.STRING, Codec.INT).listOf());

	@Override
	public void migrateOnLoad(ItemEntity item) {
		if (item.hasAttached(LEGACY_DELAYS)) item.removeAttached(LEGACY_DELAYS);
	}

	@Override
	public int extra(ItemEntity item) {
		return item.getAttachedOrElse(EXTRA, 0);
	}

	@Override
	public void setExtra(ItemEntity item, int count) {
		item.setAttached(EXTRA, count);
	}

	@Override
	public ItemStack template(ItemEntity item) {
		return item.getAttached(TEMPLATE);
	}

	@Override
	public void setTemplate(ItemEntity item, ItemStack stack) {
		item.setAttached(TEMPLATE, stack);
	}

	@Override
	public void clearReserve(ItemEntity item) {
		if (item.hasAttached(EXTRA)) item.removeAttached(EXTRA);
		if (item.hasAttached(TEMPLATE)) item.removeAttached(TEMPLATE);
	}

	@Override
	public long lastPickup(ItemEntity item) {
		Long value = item.getAttached(LAST_PICKUP);
		return value == null ? Long.MIN_VALUE : value;
	}

	@Override
	public void setLastPickup(ItemEntity item, long tick) {
		item.setAttached(LAST_PICKUP, tick);
	}
}
