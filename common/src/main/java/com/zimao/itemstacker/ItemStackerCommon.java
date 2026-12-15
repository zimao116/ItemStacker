package com.zimao.itemstacker;

import com.zimao.itemstacker.platform.PileStorage;
import com.zimao.itemstacker.stacking.ContainerDrops;
import com.zimao.itemstacker.stacking.MergeManager;
import com.zimao.itemstacker.stacking.Pile;
import java.util.Objects;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class ItemStackerCommon {
	public static final Logger LOGGER = LoggerFactory.getLogger("itemstacker");
	private static PileStorage storage;

	private ItemStackerCommon() {}

	public static void initialize(PileStorage backend) {
		if (storage != null) throw new IllegalStateException("Pile storage already installed");
		storage = Objects.requireNonNull(backend);
	}

	public static PileStorage storage() {
		if (storage == null) throw new IllegalStateException("Pile storage not installed");
		return storage;
	}

	public static void onItemLoaded(ServerLevel level, ItemEntity item) {
		ContainerDrops.onLoaded(item);
		storage().migrateOnLoad(item);
		Pile.reconcile(item);
		MergeManager.queue(level, item);
	}
}
