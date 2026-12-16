package com.zimao.itemstacker.stacking;

import com.zimao.itemstacker.ItemStackerCommon;
import com.zimao.itemstacker.mixin.ItemAccess;
import com.zimao.itemstacker.pickup.ItemPickupHandler;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;

public final class MergeManager {
	static final int RADIUS = 8;
	static final Comparator<ItemEntity> NEWEST = Comparator.comparingInt(ItemEntity::getAge)
			.thenComparing(Comparator.comparingInt(ItemEntity::getId).reversed());
	private static final Map<ServerLevel, Set<ItemEntity>> PENDING = new IdentityHashMap<>();

	private MergeManager() {}

	public static void queue(ServerLevel level, ItemEntity item) {
		PENDING.computeIfAbsent(level, ignored -> new ObjectOpenHashSet<>(4)).add(item);
	}

	public static void clear(ServerLevel level) {
		PENDING.remove(level);
	}

	public static void flush(ServerLevel level) {
		Set<ItemEntity> pending = PENDING.remove(level);
		if (pending == null) return;
		if (pending.size() >= DenseMerge.MIN_BATCH) {
			DenseMerge.process(level, pending);
			if (pending.isEmpty()) return;
		}

		ItemEntity[] drops = pending.toArray(ItemEntity[]::new);
		Arrays.sort(drops, NEWEST);
		Set<ItemEntity> anchors = new ObjectOpenHashSet<>(4);
		Search search = new Search(level);
		for (ItemEntity drop : drops) {
			if (drop.level() != level || anchors.contains(drop) || !eligible(drop)) continue;
			List<ItemEntity> nearby = search.find(drop, anchors);
			if (nearby.isEmpty()) continue;

			// A moving older drop can enter range of a stationary, younger one.
			ItemEntity anchor = drop;
			for (ItemEntity other : nearby) {
				if (NEWEST.compare(other, anchor) < 0) anchor = other;
			}
			if (anchor != drop) nearby = search.find(anchor, anchors);
			anchors.add(anchor);
			merge(anchor, nearby);
		}
	}

	// Discard all buckets at the end of this flush. The first search in a section
	// often merges everything, so only build an index if we need to search again.
	private static final class Search {
		private final ServerLevel level;
		// A null value marks a section visited once, before it needs an index.
		private final Long2ObjectOpenHashMap<Int2ObjectOpenHashMap<List<ItemEntity>>> sections =
				new Long2ObjectOpenHashMap<>(2);
		private final ArrayList<ItemEntity> nearby = new ArrayList<>();

		Search(ServerLevel level) {
			this.level = level;
		}

		List<ItemEntity> find(ItemEntity center, Set<ItemEntity> anchors) {
			long section = SectionPos.asLong(center.blockPosition());
			var buckets = sections.get(section);
			if (buckets == null) {
				if (!sections.containsKey(section)) {
					sections.put(section, null);
					return level.getEntitiesOfClass(ItemEntity.class, new AABB(center.blockPosition()).inflate(RADIUS),
							other -> other != center && !anchors.contains(other) && matches(center, other));
				}
				buckets = index(SectionPos.of(center.blockPosition()));
				sections.put(section, buckets);
			}
			var bucket = buckets.get(key(center));
			if (bucket == null || (bucket.size() == 1 && bucket.getFirst() == center)) return List.of();
			// The caller consumes this list before the next search. A nested flush
			// owns a separate Search, including its own scratch list.
			nearby.clear();
			nearby.ensureCapacity(bucket.size());
			for (ItemEntity other : bucket) {
				// Hashes only narrow the search. Recheck live state, range and all components.
				if (other != center && other.isAlive() && other.level() == level && !anchors.contains(other)
						&& matches(center, other)) nearby.add(other);
			}
			return nearby;
		}

		private Int2ObjectOpenHashMap<List<ItemEntity>> index(SectionPos section) {
			// Include stationary neighbors across section and chunk boundaries.
			BlockPos last = new BlockPos(section.maxBlockX(), section.maxBlockY(), section.maxBlockZ());
			AABB area = AABB.encapsulatingFullBlocks(section.origin(), last).inflate(RADIUS);
			var items = level.getEntitiesOfClass(ItemEntity.class, area, ItemEntity::isAlive);
			var buckets = new Int2ObjectOpenHashMap<List<ItemEntity>>(Math.min(items.size(), 128));
			for (ItemEntity item : items) {
				int hash = key(item);
				var bucket = buckets.get(hash);
				if (bucket == null) {
					buckets.put(hash, List.of(item));
				} else {
					// Only a second candidate needs a growable backing array.
					if (bucket.size() == 1) {
						var first = bucket.getFirst();
						bucket = new ArrayList<>(2);
						bucket.add(first);
						buckets.put(hash, bucket);
					}
					bucket.add(item);
				}
			}
			return buckets;
		}
	}

	static int key(ItemEntity item) {
		int hash = ItemStack.hashItemAndComponents(item.getItem());
		hash = 31 * hash + Objects.hashCode(item.getCustomName());
		return 31 * hash + Objects.hashCode(((ItemAccess) item).itemstacker$getTarget());
	}

	static boolean eligible(ItemEntity item) {
		return available(item) && !ContainerDrops.needsSeparateDrop(item.getItem());
	}

	private static boolean available(ItemEntity item) {
		return !Pile.busy(item) && validLive(item);
	}

	// Also used to validate participants while a merge already holds their locks.
	static boolean validLive(ItemEntity item) {
		return item.isAlive() && !item.getItem().isEmpty()
				&& !item.isPassenger() && !item.isVehicle()
				&& item.getAge() != ItemAccess.itemstacker$infiniteLifetime()
				&& ((ItemAccess) item).itemstacker$getDelay() != ItemAccess.itemstacker$infinitePickupDelay()
				&& ((ItemAccess) item).itemstacker$getHealth() >= ItemEntity.DEFAULT_HEALTH;
	}

	static boolean matches(ItemEntity center, ItemEntity other) {
		return !Pile.busy(other) && sameLive(center, other);
	}

	// Entity bounding boxes can cross a block boundary. Check the actual block as well.
	static boolean inRange(BlockPos a, BlockPos b) {
		return Math.abs(a.getX() - b.getX()) <= RADIUS && Math.abs(a.getY() - b.getY()) <= RADIUS
				&& Math.abs(a.getZ() - b.getZ()) <= RADIUS;
	}

	static boolean sameLive(ItemEntity center, ItemEntity other) {
		return inRange(center.blockPosition(), other.blockPosition())
				// The center already passed the container check. Equal components imply equal contents.
				&& ItemStack.isSameItemSameComponents(center.getItem(), other.getItem()) && validLive(other)
				&& Objects.equals(center.getCustomName(), other.getCustomName())
				&& Objects.equals(((ItemAccess) center).itemstacker$getTarget(), ((ItemAccess) other).itemstacker$getTarget())
				&& center.isInvisible() == other.isInvisible() && center.isInvulnerable() == other.isInvulnerable();
	}

	static void merge(ItemEntity anchor, List<ItemEntity> candidates) {
		Pile.reconcile(anchor);
		if (!eligible(anchor) || !Pile.begin(anchor)) return;
		List<ItemEntity> reserved = new ArrayList<>(candidates.size());
		try {
			int initial = Pile.count(anchor);
			int total = initial;
			long tick = anchor.level().getGameTime();
			long anchorPickup = ItemPickupHandler.activePickupTick(anchor, tick);
			long lastPickup = anchorPickup;
			for (ItemEntity source : candidates) {
				if (source == anchor || source.level() != anchor.level() || NEWEST.compare(source, anchor) < 0) continue;
				Pile.reconcile(source);
				if (!matches(anchor, source)) continue;
				int amount = Pile.count(source);
				if (amount > Integer.MAX_VALUE - total || !Pile.begin(source)) continue;
				reserved.add(source);
				total += amount;
				lastPickup = Math.max(lastPickup, ItemPickupHandler.activePickupTick(source, tick));
			}
			if (reserved.isEmpty()) return;
			// Keep the newest entity's position, age and pickup delay untouched.
			// Older drops entering range must never restart either timer.

			// Credit once before firing unload events. All participants remain guarded
			// until removal finishes. Roll back the credit for any unconsumed sources.
			try {
				Pile.commit(anchor, total);
				// Carry the original pickup time so merging neither skips nor restarts the interval.
				if (lastPickup > anchorPickup) ItemStackerCommon.storage().setLastPickup(anchor, lastPickup);
				for (ItemEntity source : reserved) {
					if (!anchor.isAlive()) break;
					if (source.isAlive()) Pile.commit(source, 0);
				}
			} finally {
				int retained = total;
				for (ItemEntity source : reserved) {
					if (source.isAlive()) retained -= Pile.count(source);
				}
				if (anchor.isAlive() && retained != Pile.count(anchor)) Pile.commit(anchor, retained);
			}
		} finally {
			for (ItemEntity source : reserved) Pile.end(source);
			Pile.end(anchor);
		}
	}
}
