package com.zimao.itemstacker;

import com.mojang.serialization.Codec;
import com.zimao.itemstacker.stacking.ContainerDrops;
import com.zimao.itemstacker.stacking.MergeManager;
import com.zimao.itemstacker.stacking.Pile;
import java.util.List;
import java.util.Map;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLevelEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class ItemStacker implements ModInitializer {
	public static final Logger LOGGER = LoggerFactory.getLogger("itemstacker");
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
	public void onInitialize() {
		ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
			if (entity instanceof ItemEntity item) {
				ContainerDrops.onLoaded(item);
				if (item.hasAttached(LEGACY_DELAYS)) item.removeAttached(LEGACY_DELAYS);
				Pile.reconcile(item);
				MergeManager.queue(level, item);
			}
		});
		ServerTickEvents.END_LEVEL_TICK.register(MergeManager::flush);
		ServerLevelEvents.UNLOAD.register((server, level) -> MergeManager.clear(level));
	}
}
