package com.zimao.itemstacker.stacking;

import static com.zimao.itemstacker.stacking.MergeManager.NEWEST;
import static com.zimao.itemstacker.stacking.MergeManager.RADIUS;

import com.zimao.itemstacker.ItemStackerCommon;
import com.zimao.itemstacker.pickup.ItemPickupHandler;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.phys.AABB;

// Process compact bursts before sorting the remaining queue. All scratch data
// belongs to this flush, including during a nested entity unload callback.
final class DenseMerge {
	static final int MIN_BATCH = 1536;

	private DenseMerge() {}

	static void process(ServerLevel level, Set<ItemEntity> pending) {
		var counts = new Long2IntOpenHashMap(8);
		var seeds = new ArrayList<ItemEntity>();
		// A compact batch spans at most two sections per axis. At least one of
		// those eight sections must contain this many drops.
		for (ItemEntity item : pending) {
			if (item.isAlive() && item.level() == level
					&& counts.addTo(SectionPos.asLong(item.blockPosition()), 1) == MIN_BATCH / 8 - 1) {
				seeds.add(item);
			}
		}
		for (ItemEntity seed : seeds) {
			if (pending.size() < MIN_BATCH) break;
			if (seed.isAlive() && seed.level() == level && pending.contains(seed)) {
				processArea(level, pending, seed.blockPosition());
			}
		}
	}

	private static void processArea(ServerLevel level, Set<ItemEntity> pending, BlockPos center) {
		// Query once, including the neighbors of every possible anchor.
		var region = level.getEntitiesOfClass(ItemEntity.class, new AABB(center).inflate(2 * RADIUS), ItemEntity::isAlive);
		if (region.size() < MIN_BATCH) return;
		int queued = 0;
		int minX = center.getX(), minY = center.getY(), minZ = center.getZ();
		int maxX = center.getX(), maxY = center.getY(), maxZ = center.getZ();
		for (ItemEntity item : region) {
			BlockPos pos = item.blockPosition();
			if (!pending.contains(item) || !MergeManager.inRange(pos, center)) continue;
			minX = Math.min(minX, pos.getX());
			minY = Math.min(minY, pos.getY());
			minZ = Math.min(minZ, pos.getZ());
			maxX = Math.max(maxX, pos.getX());
			maxY = Math.max(maxY, pos.getY());
			maxZ = Math.max(maxZ, pos.getZ());
			if (maxX - minX > RADIUS || maxY - minY > RADIUS || maxZ - minZ > RADIUS) return;
			queued++;
		}
		if (queued < MIN_BATCH) return;

		List<ItemEntity> items = region;
		if (region.size() != queued) {
			BlockPos min = new BlockPos(minX, minY, minZ);
			BlockPos max = new BlockPos(maxX, maxY, maxZ);
			items = selectNeighbors(region, pending, center, min, max);
			queued = 0;
			for (ItemEntity item : items) {
				if (pending.contains(item)) queued++;
			}
			if (queued < MIN_BATCH) return;
		}

		// Sampling only selects a strategy. Both paths verify every member.
		ItemEntity first = items.getFirst();
		boolean uniform = MergeManager.matches(first, items.getLast())
				&& MergeManager.matches(first, items.get(items.size() / 2));
		if (uniform) {
			if (!mergeUniform(level, items, pending)) return;
		} else if (!mergeMixed(level, items, pending)) {
			return;
		}
		if (queued == pending.size()) pending.clear();
		else for (ItemEntity item : items) pending.remove(item);
	}

	private static List<ItemEntity> selectNeighbors(List<ItemEntity> region, Set<ItemEntity> pending,
			BlockPos center, BlockPos min, BlockPos max) {
		var items = new ArrayList<ItemEntity>(region.size());
		var excluded = new IntOpenHashSet();
		for (ItemEntity item : region) {
			BlockPos pos = item.blockPosition();
			boolean queued = pending.contains(item);
			if (queued && MergeManager.inRange(pos, center)) {
				items.add(item);
				continue;
			}
			if (pos.getX() < min.getX() - RADIUS || pos.getX() > max.getX() + RADIUS
					|| pos.getY() < min.getY() - RADIUS || pos.getY() > max.getY() + RADIUS
					|| pos.getZ() < min.getZ() - RADIUS || pos.getZ() > max.getZ() + RADIUS) continue;

			// A stationary pile must be in reach of every possible anchor.
			// Leave competing groups to the regular search, including across chunks.
			if (!queued && MergeManager.inRange(pos, min) && MergeManager.inRange(pos, max)
					&& MergeManager.eligible(item)) {
				items.add(item);
			} else {
				excluded.add(groupKey(item));
			}
		}
		if (!excluded.isEmpty()) items.removeIf(item -> excluded.contains(groupKey(item)));
		return items;
	}

	private static int groupKey(ItemEntity item) {
		var stack = item.getItem();
		var box = stack.get(DataComponents.CONTAINER);
		if (box != null) return 31 * box.hashCode() + stack.getItem().hashCode();
		var bag = stack.get(DataComponents.BUNDLE_CONTENTS);
		if (bag != null) return 31 * bag.hashCode() + stack.getItem().hashCode();
		return MergeManager.key(item);
	}

	private static final class Group {
		ItemEntity anchor;
		int members;
		int total;

		boolean add(ItemEntity item) {
			if (!MergeManager.eligible(item)) return false;
			if (Pile.extra(item) > 0) {
				Pile.reconcile(item);
				if (!MergeManager.eligible(item)) return false;
			}
			if (anchor != null && !MergeManager.matches(anchor, item)) return false;
			if (anchor == null || NEWEST.compare(item, anchor) < 0) anchor = item;
			int amount = Pile.count(item);
			if (amount > Integer.MAX_VALUE - total) return false;
			total += amount;
			members++;
			return true;
		}
	}

	private static boolean mergeUniform(ServerLevel level, List<ItemEntity> items, Set<ItemEntity> pending) {
		var group = new Group();
		long tick = level.getGameTime();
		long last = Long.MIN_VALUE;
		for (ItemEntity item : items) {
			if (!group.add(item)) return false;
			last = Math.max(last, ItemPickupHandler.activePickupTick(item, tick));
		}
		if (!pending.contains(group.anchor)) return false;

		int locked = 0;
		try {
			for (; locked < items.size(); locked++) {
				if (!Pile.begin(items.get(locked))) return false;
			}
			consumeGroup(level, items, group, last, tick);
			return true;
		} finally {
			for (int i = 0; i < locked; i++) Pile.end(items.get(i));
		}
	}

	private static void consumeGroup(ServerLevel level, List<ItemEntity> items, Group group, long last, long tick) {
		ItemEntity anchor = group.anchor;
		int kept = Pile.count(anchor);
		boolean credited = false;
		try {
			for (ItemEntity source : items) {
				if (source == anchor || !source.isAlive()) continue;
				int amount = Pile.count(source);
				if (anchor.level() != level || source.level() != level || !MergeManager.validLive(anchor)
						|| !MergeManager.sameLive(anchor, source) || NEWEST.compare(source, anchor) < 0
						|| ContainerDrops.needsSeparateDrop(anchor.getItem()) || amount > Integer.MAX_VALUE - kept) {
					if (source.level() == level) MergeManager.queue(level, source);
					continue;
				}
				if (!credited) {
					credited = true;
					credit(anchor, group.total, last, tick);
				}
				try {
					Pile.commit(source, 0);
				} finally {
					// An unload listener may throw after the source was removed.
					if (!source.isAlive()) kept += amount;
				}
			}
		} finally {
			if (credited && kept != group.total && anchor.isAlive()) Pile.commit(anchor, kept);
		}
	}

	private static boolean mergeMixed(ServerLevel level, List<ItemEntity> items, Set<ItemEntity> pending) {
		var groups = new Int2ObjectOpenHashMap<Group>(128);
		var owners = new Group[items.size()];
		for (int i = 0; i < items.size(); i++) {
			ItemEntity item = items.get(i);
			int key = groupKey(item);
			Group group = groups.get(key);
			if (group == null) {
				group = new Group();
				groups.put(key, group);
			}
			// A hash collision or incompatible component requires the regular search.
			if (!group.add(item)) return false;
			owners[i] = group;
		}
		if (groups.size() == items.size()) return true;
		for (Group group : groups.values()) {
			if (group.members > 1 && !pending.contains(group.anchor)) return false;
		}

		long tick = level.getGameTime();
		boolean complete = true;
		for (int i = 0; i < items.size(); i++) {
			ItemEntity source = items.get(i);
			ItemEntity anchor = owners[i].anchor;
			if (source == anchor || !source.isAlive()) continue;
			if (!transferPair(level, anchor, source, tick)) complete = false;
		}
		// If a callback collected a future anchor, search the survivors this tick.
		return complete;
	}

	// Keep unrelated groups available to hoppers and players during unload events.
	private static boolean transferPair(ServerLevel level, ItemEntity anchor, ItemEntity source, long tick) {
		if (anchor.level() != level || source.level() != level
				|| !MergeManager.eligible(anchor) || !MergeManager.eligible(source)) return false;
		Pile.reconcile(anchor);
		Pile.reconcile(source);
		if (!MergeManager.matches(anchor, source) || NEWEST.compare(source, anchor) < 0) return false;
		int initial = Pile.count(anchor);
		int amount = Pile.count(source);
		if (amount <= 0 || amount > Integer.MAX_VALUE - initial || !Pile.begin(anchor)) return false;
		try {
			if (!Pile.begin(source)) return false;
			try {
				credit(anchor, initial + amount, ItemPickupHandler.activePickupTick(source, tick), tick);
				Pile.commit(source, 0);
				return !source.isAlive();
			} finally {
				try {
					if (source.isAlive() && anchor.isAlive() && Pile.count(anchor) != initial) {
						Pile.commit(anchor, initial);
					}
				} finally {
					Pile.end(source);
				}
			}
		} finally {
			Pile.end(anchor);
		}
	}

	private static void credit(ItemEntity anchor, int total, long last, long tick) {
		Pile.commit(anchor, total);
		if (last > ItemPickupHandler.activePickupTick(anchor, tick)) {
			ItemStackerCommon.storage().setLastPickup(anchor, last);
		}
	}
}
