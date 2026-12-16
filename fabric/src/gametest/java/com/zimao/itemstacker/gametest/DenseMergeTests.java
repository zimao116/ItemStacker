package com.zimao.itemstacker.gametest;

import static com.zimao.itemstacker.gametest.TestFixtures.nearby;
import static com.zimao.itemstacker.gametest.TestFixtures.spawn;
import static com.zimao.itemstacker.gametest.TestRunner.expect;

import com.zimao.itemstacker.ItemStackerCommon;
import com.zimao.itemstacker.mixin.ItemAccess;
import com.zimao.itemstacker.stacking.MergeManager;
import com.zimao.itemstacker.stacking.Pile;
import java.util.ArrayList;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.entity.HopperBlockEntity;

final class DenseMergeTests {
	private static final int Y = 210;

	private DenseMergeTests() {}

	static void run(ServerLevel level) {
		stationaryPile(level);
		hopperDuringMerge(level);
		interruptedGroup(level);
	}

	private static void stationaryPile(ServerLevel level) {
		var stack = new ItemStack(Items.OAK_LOG);
		var old = spawn(level, stack, Y);
		Pile.setCount(old, 400);
		MergeManager.flush(level);
		ItemStackerCommon.storage().setLastPickup(old, level.getGameTime());
		for (int i = 0; i < 1535; i++) spawn(level, stack, Y);
		var newest = spawn(level, stack, Y);
		newest.setPickUpDelay(23);
		MergeManager.flush(level);

		expect(nearby(level, Y).size() == 1 && Pile.count(newest) == 1936, "dense burst includes stationary pile");
		expect(((ItemAccess) newest).itemstacker$getDelay() == 23, "dense burst keeps newest pickup delay");
		expect(ItemStackerCommon.storage().lastPickup(newest) == level.getGameTime(), "dense burst carries pickup tick");
		Pile.setCount(newest, 0);
	}

	private static void hopperDuringMerge(ServerLevel level) {
		var holder = new SimpleContainer(5);
		var latest = new ItemEntity[2];
		for (int i = 0; i < 2000; i++) {
			latest[i % 2] = spawn(level, new ItemStack(i % 2 == 0 ? Items.DIAMOND : Items.EMERALD), Y);
		}
		TestEvents.onUnload = (entity, world) -> {
			if (!(entity instanceof ItemEntity source)) return;
			TestEvents.onUnload = null;
			int current = source.getItem().is(Items.DIAMOND) ? 0 : 1;
			HopperBlockEntity.addItem(holder, latest[current]);
			expect(holder.isEmpty(), "hopper cannot collect from an active merge");
			HopperBlockEntity.addItem(holder, latest[1 - current]);
			expect(!latest[1 - current].isAlive(), "hopper can collect the next group's anchor");
		};
		try {
			MergeManager.flush(level);
			expect(!holder.isEmpty(), "hopper ran during mixed burst");
		} finally {
			TestEvents.onUnload = null;
		}
		var survivors = nearby(level, Y);
		expect(survivors.size() == 2, "replacement anchor selected in the same tick");
		for (var type : new net.minecraft.world.item.Item[]{Items.DIAMOND, Items.EMERALD}) {
			int left = survivors.stream().filter(item -> item.getItem().is(type)).mapToInt(Pile::count).sum();
			expect(left + holder.countItem(type) == 1000, "mixed burst conserves " + type);
		}
		for (ItemEntity item : survivors) Pile.setCount(item, 0);
	}

	private static void interruptedGroup(ServerLevel level) {
		var items = new ArrayList<ItemEntity>();
		for (int i = 0; i < 1600; i++) items.add(spawn(level, new ItemStack(Items.STONE), Y));
		var interruption = new IllegalStateException("Simulated unload failure");
		TestEvents.onUnload = (entity, world) -> { throw interruption; };
		try {
			MergeManager.flush(level);
			throw new AssertionError("Expected unload failure");
		} catch (IllegalStateException failure) {
			if (failure != interruption) throw failure;
		} finally {
			TestEvents.onUnload = null;
		}
		expect(items.stream().noneMatch(Pile::busy), "interrupted burst releases every lock");
		expect(items.stream().mapToInt(Pile::count).sum() == 1600, "interrupted burst rolls back unused credit");
		for (ItemEntity item : items) {
			if (item.isAlive()) MergeManager.queue(level, item);
		}
		MergeManager.flush(level);
		expect(Pile.count(items.getLast()) == 1600 && nearby(level, Y).size() == 1, "interrupted burst can retry");
		Pile.setCount(items.getLast(), 0);
	}
}
