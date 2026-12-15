package com.zimao.itemstacker;

import com.zimao.itemstacker.platform.FabricPileStorage;
import com.zimao.itemstacker.stacking.MergeManager;
import java.util.List;
import java.util.Map;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLevelEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import org.slf4j.Logger;

public final class ItemStacker implements ModInitializer {
	// Keep the existing public fields for integrations built against alpha.4.
	public static final Logger LOGGER = ItemStackerCommon.LOGGER;
	public static final AttachmentType<Integer> EXTRA = FabricPileStorage.EXTRA;
	public static final AttachmentType<ItemStack> TEMPLATE = FabricPileStorage.TEMPLATE;
	public static final AttachmentType<Long> LAST_PICKUP = FabricPileStorage.LAST_PICKUP;
	public static final AttachmentType<List<Map<String, Integer>>> LEGACY_DELAYS = FabricPileStorage.LEGACY_DELAYS;

	@Override
	public void onInitialize() {
		ItemStackerCommon.initialize(new FabricPileStorage());
		ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
			if (entity instanceof ItemEntity item) ItemStackerCommon.onItemLoaded(level, item);
		});
		ServerTickEvents.END_LEVEL_TICK.register(MergeManager::flush);
		ServerLevelEvents.UNLOAD.register((server, level) -> MergeManager.clear(level));
	}
}
