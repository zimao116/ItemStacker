package com.zimao.itemstacker.gametest;

import static com.zimao.itemstacker.gametest.TestFixtures.filled;
import static com.zimao.itemstacker.gametest.TestFixtures.spawnPile;
import static com.zimao.itemstacker.gametest.TestFixtures.total;
import static com.zimao.itemstacker.gametest.TestRunner.expect;

import com.zimao.itemstacker.stacking.MergeManager;
import com.zimao.itemstacker.stacking.Pile;
import java.util.List;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.HopperBlockEntity;

final class TransferFailureTests {
	private final ServerLevel level;
	private enum Failure { NONE, BEFORE_LOAD, AFTER_LOAD, AFTER_COLLECTION, VETO }
	private Failure failure = Failure.NONE;

	TransferFailureTests(ServerLevel level) {
		this.level = level;
	}

	void run() {
		checkHazards();
		checkExternalCollectors();
		checkHopper();
		checkSpills();
	}

	private void checkHazards() {
		var box = filled(Items.SHULKER_BOX);
		var older = spawnPile(level, box, 130, 19);
		var damaged = spawnPile(level, box, 130, 1);
		damaged.hurtServer(level, level.damageSources().generic(), 4);
		MergeManager.flush(level);
		damaged.hurtServer(level, level.damageSources().generic(), 1);
		expect(Pile.count(older) == 19 && damaged.isRemoved() && total(level, Items.DIAMOND, 130) == 7,
				"damaged newest box cannot destroy the healthy pile");
		var logs = new ItemStack(Items.OAK_LOG);
		for (var block : List.of(Blocks.FIRE, Blocks.LAVA, Blocks.CACTUS)) {
			var source = spawnPile(level, logs, 142, 128);
			var newest = spawnPile(level, logs, 142, 1);
			newest.setPos(24.5, 142, 22.5);
			var pos = newest.blockPosition();
			var support = level.getBlockState(pos.below());
			var original = level.getBlockState(pos);
			level.setBlockAndUpdate(pos.below(), Blocks.SAND.defaultBlockState());
			level.setBlockAndUpdate(pos, block.defaultBlockState());
			if (!level.getBlockState(pos).is(block)) throw new AssertionError("missing test block " + block);
			if (block == Blocks.FIRE) newest.setRemainingFireTicks(20);
			MergeManager.flush(level);
			expect(source.isRemoved() && newest.isAlive() && Pile.count(newest) == 129,
					"merges at newest drop before damage in " + block);
			level.setBlockAndUpdate(pos, original);
			level.setBlockAndUpdate(pos.below(), support);
			newest.hurtServer(level, level.damageSources().generic(), 10);
			expect(newest.isRemoved(), "lethal damage still removes the whole pile after merging in " + block);
		}
	}

	private void checkExternalCollectors() {
		var boxes = spawnPile(level, filled(Items.BUNDLE), 154, 10);
		var received = boxes.getItem();
		boxes.discard();
		received.shrink(1);
		expect(Pile.count(boxes) == 9 && ItemStack.isSameItemSameComponents(boxes.getItem(), filled(Items.BUNDLE)),
				"external vanilla discard consumes only the detached visible bundle");
		var logs = spawnPile(level, new ItemStack(Items.OAK_LOG), 166, 192);
		var stack = logs.getItem();
		logs.discard();
		stack.shrink(64);
		expect(Pile.count(logs) == 128 && logs.getItem().getCount() == 64, "external collector cannot mutate next batch");
		logs.getItem().split(64);
		logs.discard();
		expect(Pile.count(logs) == 64 && Pile.extra(logs) == 0, "already split stack is not charged twice");
		logs.discard();
		expect(logs.isRemoved(), "last visible batch can be discarded");

		var source = spawnPile(level, new ItemStack(Items.STONE), 178, 22);
		var anchor = spawnPile(level, new ItemStack(Items.STONE), 178, 10);
		TestEvents.onUnload = (entity, world) -> {
			if (entity == source) anchor.remove(Entity.RemovalReason.KILLED);
		};
		MergeManager.flush(level);
		expect(source.isRemoved() && Pile.count(anchor) == 32, "nested removal cannot kill locked merge anchor");
		anchor.remove(Entity.RemovalReason.KILLED);
		expect(anchor.isRemoved(), "intentional kill works after unlock");
	}

	private void checkHopper() {
		var pile = spawnPile(level, filled(Items.BUNDLE), 190, 10);
		var rejected = new SimpleContainer(1) {
			@Override public void setItem(int slot, ItemStack stack) {
				throw new IllegalStateException("test before write");
			}
		};
		expect(!HopperBlockEntity.addItem(rejected, pile) && rejected.isEmpty() && Pile.count(pile) == 10,
				"hopper exception before write keeps all bundles");
		var hopper = new SimpleContainer(2) {
			boolean fail = true;
			@Override public void setChanged() {
				super.setChanged();
				if (!isEmpty() && fail) {
					fail = false;
					throw new IllegalStateException("test after write");
				}
			}
		};
		expect(HopperBlockEntity.addItem(hopper, pile) && hopper.countItem(Items.BUNDLE) == 1
				&& Pile.count(pile) == 9 && !Pile.busy(pile), "hopper exception after write debits once");
		expect(HopperBlockEntity.addItem(hopper, pile) && hopper.countItem(Items.BUNDLE) == 2
				&& Pile.count(pile) == 8, "hopper resumes without duplication");
		var logs = spawnPile(level, new ItemStack(Items.OAK_LOG), 190, 128);
		hopper.clearContent();
		hopper.setItem(0, new ItemStack(Items.OAK_LOG, 60));
		hopper.fail = true;
		HopperBlockEntity.addItem(hopper, logs);
		expect(Pile.count(logs) == 124 && hopper.countItem(Items.OAK_LOG) == 64,
				"partial hopper write debits exactly four on failure");
	}

	private void checkSpills() {
		var collector = new SimpleContainer(1);
		TestEvents.allowLoad = (entity, world, reason, fromDisk) -> {
			if (!(entity instanceof ItemEntity item) || !item.getItem().is(Items.EMERALD)) return true;
			if (failure == Failure.BEFORE_LOAD) throw new IllegalStateException("test before registration");
			return failure != Failure.VETO;
		};
		TestEvents.onLoad = (entity, world) -> {
			if (!(entity instanceof ItemEntity item) || !item.getItem().is(Items.EMERALD)) return;
			if (failure == Failure.AFTER_COLLECTION) {
				HopperBlockEntity.addItem(collector, item);
				throw new IllegalStateException("test after immediate collection");
			}
			if (failure == Failure.AFTER_LOAD) throw new IllegalStateException("test after registration");
		};
		int y = 205;
		for (var type : List.of(Items.SHULKER_BOX, Items.BUNDLE)) {
			for (var scenario : List.of(Failure.BEFORE_LOAD, Failure.AFTER_LOAD, Failure.AFTER_COLLECTION, Failure.VETO)) {
				collector.clearContent();
				int count = scenario == Failure.VETO ? 1 : 10;
				var pile = spawnPile(level, filled(type), y, count);
				failure = scenario;
				try {
					pile.hurtServer(level, level.damageSources().generic(), 10);
				} finally {
					failure = Failure.NONE;
				}
				boolean collected = scenario == Failure.AFTER_COLLECTION;
				expect(total(level, Items.DIAMOND, y) == 7 * count && total(level, Items.EMERALD, y) == 0
						&& collector.countItem(Items.EMERALD) == (collected ? 2 * count : 0)
						&& Pile.count(pile) == (collected ? 0 : count) && !Pile.busy(pile),
						"correct outstanding contents " + type + " " + scenario);
				pile.hurtServer(level, level.damageSources().generic(), 10);
				expect(pile.isRemoved() && total(level, Items.DIAMOND, y) == 7 * count
						&& total(level, Items.EMERALD, y) + collector.countItem(Items.EMERALD) == 2 * count,
						"retry conserves all items " + type + " " + scenario);
				y += 12;
			}
		}
	}
}
