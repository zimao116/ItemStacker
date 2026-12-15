package com.zimao.itemstacker.stacking;

import com.zimao.itemstacker.mixin.ItemAccess;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;

// An old save can contain filled containers that vanilla would only spill once.
// Keep the original until each separate drop has actually entered the level.
public final class LegacyContainers {
	private static final int PER_TICK = 8;

	private LegacyContainers() {}

	public static void unpack(ServerLevel level, ItemEntity source) {
		if (!Pile.begin(source)) return;
		try {
			int total = Pile.count(source);
			for (int i = 0; i < PER_TICK && total > 1; i++) {
				ItemEntity copy = new ItemEntity(level, source.getX(), source.getY(), source.getZ(),
						source.getItem().copyWithCount(1), 0, 0, 0);
				copy.setDeltaMovement(source.getDeltaMovement());
				copy.setTarget(((ItemAccess) source).itemstacker$getTarget());
				copy.setPickUpDelay(((ItemAccess) source).itemstacker$getDelay());
				((ItemAccess) copy).itemstacker$setAge(source.getAge());
				if (source.getOwner() != null) copy.setThrower(source.getOwner());
				copy.setCustomName(source.getCustomName());
				copy.setCustomNameVisible(source.isCustomNameVisible());
				copy.setInvisible(source.isInvisible());
				copy.setSilent(source.isSilent());
				copy.setNoGravity(source.isNoGravity());
				copy.setPermanentlyInvulnerable(source.isPermanentlyInvulnerable());
				copy.setGlowingTag(source.hasGlowingTag());
				if (!ContainerDrops.spawn(level, copy)) break;
				Pile.commit(source, --total);
			}
		} finally {
			Pile.end(source);
		}
	}
}
