package com.zimao.itemstacker.gametest;

import static com.zimao.itemstacker.gametest.TestFixtures.advanceTime;
import static com.zimao.itemstacker.gametest.TestFixtures.filled;
import static com.zimao.itemstacker.gametest.TestFixtures.nearbyPiles;
import static com.zimao.itemstacker.gametest.TestFixtures.newPlayer;
import static com.zimao.itemstacker.gametest.TestFixtures.reload;
import static com.zimao.itemstacker.gametest.TestFixtures.spawnPile;
import static com.zimao.itemstacker.gametest.TestRunner.expect;

import com.zimao.itemstacker.ItemStacker;
import com.zimao.itemstacker.mixin.ItemAccess;
import com.zimao.itemstacker.stacking.MergeManager;
import com.zimao.itemstacker.stacking.Pile;
import java.util.List;
import java.util.Map;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.entity.HopperBlockEntity;

final class ItemTimerTests {
	private final ServerLevel level;
	private final ServerPlayer first;
	private final ServerPlayer second;

	ItemTimerTests(ServerLevel level) {
		this.level = level;
		first = newPlayer(level, "First");
		second = newPlayer(level, "Second");
	}

	void run() {
		checkClockAndExpiry();
		checkDelay();
		checkLatestDrop();
		checkStaggeredDrops();
		checkVanillaTimers();
		checkDelayedAutomation();
	}

	private void checkClockAndExpiry() {
		var stack = filled(Items.BUNDLE);
		var pile = spawnPile(level, stack, 80, 10);
		((ItemAccess) pile).itemstacker$setAge(5998);
		pile.playerTouch(first);
		pile.tick();
		pile.playerTouch(second);
		expect(Pile.count(pile) == 9 && pile.getAge() == 5999 && second.getInventory().isEmpty(),
				"player-item-player ordering allows only one pickup without refreshing age");
		var anchor = spawnPile(level, stack, 80, 1);
		MergeManager.flush(level);
		anchor.playerTouch(second);
		expect(pile.isRemoved() && Pile.count(anchor) == 10 && second.getInventory().isEmpty(),
				"same-tick pickup limit follows the new anchor");
		var replacement = spawnPile(level, stack, 80, 1);
		MergeManager.flush(level);
		replacement.playerTouch(second);
		expect(anchor.isRemoved() && Pile.count(replacement) == 11 && second.getInventory().isEmpty(),
				"merging again during cooldown cannot bypass it");
		anchor = replacement;
		advanceTime(level);
		anchor.playerTouch(second);
		expect(Pile.count(anchor) == 10 && second.getInventory().countItem(Items.BUNDLE) == 1 && anchor.getAge() == 0,
				"second player can collect on the next tick after merging without changing age");

		var boxes = spawnPile(level, filled(Items.SHULKER_BOX), 92, 10);
		((ItemAccess) boxes).itemstacker$setAge(5999);
		boxes.playerTouch(first);
		expect(Pile.count(boxes) == 9 && boxes.getAge() == 5999
				&& first.getInventory().countItem(Items.SHULKER_BOX) == 1, "partial pickup never extends expiry");
		boxes.tick();
		expect(boxes.isRemoved(), "the remaining boxes expire at age 6000");
		var inv = first.getInventory();
		for (int i = 0; i < 36; i++) inv.setItem(i, new ItemStack(Items.STONE, 64));
		advanceTime(level);
		((ItemAccess) anchor).itemstacker$setAge(5999);
		anchor.playerTouch(first);
		anchor.tick();
		expect(anchor.isRemoved(), "failed pickup does not change expiry");
		inv.clearContent();
		second.getInventory().clearContent();
	}

	private void advance(ItemEntity item, int ticks) {
		for (int i = 0; i < ticks; i++) {
			advanceTime(level);
			item.tick();
			MergeManager.flush(level);
		}
	}

	private void checkDelay() {
		var stack = filled(Items.BUNDLE);
		var ready = spawnPile(level, stack, 106, 10);
		var delayed = spawnPile(level, stack, 106, 1);
		delayed.setPickUpDelay(2);
		MergeManager.flush(level);
		expect(ready.isRemoved() && Pile.count(delayed) == 11 && delayed.hasPickUpDelay(),
				"newest bundle delays the entire pile immediately");
		delayed.playerTouch(first);
		advance(delayed, 1);
		delayed.playerTouch(second);
		expect(Pile.count(delayed) == 11 && first.getInventory().isEmpty() && second.getInventory().isEmpty(),
				"neither player can take the old stock early");
		advance(delayed, 1);
		delayed.playerTouch(first);
		expect(Pile.count(delayed) == 10 && first.getInventory().countItem(Items.BUNDLE) == 1,
				"all bundles unlock together, one per pickup");
		first.getInventory().clearContent();
		for (int i = 0; i < 100; i++) {
			advanceTime(level);
			if (i % 5 == 0) spawnPile(level, stack, 118, 1).setPickUpDelay(10);
			for (var item : nearbyPiles(level, 118)) item.tick();
			MergeManager.flush(level);
			if (nearbyPiles(level, 118).size() != 1) throw new AssertionError("farm split at tick " + i);
			for (var item : nearbyPiles(level, 118)) item.playerTouch(first);
		}
		var farm = nearbyPiles(level, 118).getFirst();
		expect(first.getInventory().isEmpty() && Pile.count(farm) == 20 && farm.getAge() == 5,
				"each new farm drop restarts both clocks");
		advance(farm, 5);
		farm.playerTouch(first);
		expect(Pile.count(farm) == 19 && farm.getAge() == 10, "farm unlocks ten ticks after last drop");
		first.getInventory().clearContent();
	}

	private void checkLatestDrop() {
		var logs = new ItemStack(Items.OAK_LOG);
		var stock = spawnPile(level, logs, 56, 100);
		((ItemAccess) stock).itemstacker$setAge(5999);
		var newest = spawnPile(level, logs, 56, 64);
		newest.setPos(26.5, 56, 22.5);
		newest.setPickUpDelay(40);
		MergeManager.flush(level);
		expect(stock.isRemoved() && Pile.count(newest) == 164 && newest.getX() == 26.5 && newest.getAge() == 0,
				"all 164 logs move to the newest position with fresh lifetime");
		newest.playerTouch(first);
		advance(newest, 39);
		newest.playerTouch(first);
		expect(Pile.count(newest) == 164 && first.getInventory().isEmpty(), "all 164 unavailable through tick 39");
		advance(newest, 1);
		newest.playerTouch(first);
		expect(Pile.count(newest) == 100 && first.getInventory().countItem(Items.OAK_LOG) == 64, "64 collected on tick 40");
		advance(newest, 1);
		newest.playerTouch(first);
		expect(Pile.count(newest) == 36 && newest.getAge() == 41, "64 collected on tick 41, age unchanged");
		newest.playerTouch(first);
		expect(Pile.count(newest) == 36, "no second pickup on tick 41");
		advance(newest, 1);
		newest.playerTouch(first);
		expect(newest.isRemoved() && first.getInventory().countItem(Items.OAK_LOG) == 164, "last 36 collected on tick 42");
		first.getInventory().clearContent();
	}

	private void checkStaggeredDrops() {
		var logs = new ItemStack(Items.OAK_LOG);
		var early = spawnPile(level, logs, 42, 8);
		early.setPickUpDelay(5);
		var late = spawnPile(level, logs, 42, 12);
		late.setPickUpDelay(40);
		MergeManager.flush(level);
		expect(early.isRemoved() && Pile.count(late) == 20 && ((ItemAccess) late).itemstacker$getDelay() == 40,
				"newer longer delay wins");
		advance(late, 2);
		var newest = spawnPile(level, logs, 42, 4);
		newest.setPickUpDelay(6);
		MergeManager.flush(level);
		expect(late.isRemoved() && Pile.count(newest) == 24 && ((ItemAccess) newest).itemstacker$getDelay() == 6,
				"even a shorter delay wins when newest");
		advance(newest, 3);
		var restored = reload(level, newest);
		Pile.setCount(newest, 0);
		if (!level.addFreshEntity(restored)) throw new AssertionError("timer reload");
		expect(Pile.count(restored) == 24 && restored.getAge() == 3 && ((ItemAccess) restored).itemstacker$getDelay() == 3,
				"age and remaining delay survive saving");
		advance(restored, 3);
		expect(!restored.hasPickUpDelay(), "all unlock at the newest deadline");
		advance(restored, 5993);
		expect(restored.getAge() == 5999 && Pile.count(restored) == 24, "whole pile survives 5999 ticks from latest drop");
		advance(restored, 1);
		expect(restored.isRemoved(), "whole pile expires exactly 6000 ticks from latest drop");
	}

	private void checkVanillaTimers() {
		var stack = new ItemStack(Items.OAK_LOG);
		var old = spawnPile(level, stack, 65, 100);
		old.setDefaultPickUpDelay();
		((ItemAccess) old).itemstacker$setAge(4000);
		var newest = first.createItemStackToDrop(stack.copy(), false, true);
		var control = first.createItemStackToDrop(stack.copy(), false, true);
		newest.setPos(24.5, 65, 22.5);
		control.setPos(24.5, 76, 22.5);
		var motion = newest.getDeltaMovement();
		if (!level.addFreshEntity(newest) || !level.addFreshEntity(control)) throw new AssertionError("player drops");
		MergeManager.flush(level);
		expect(old.isRemoved() && Pile.count(newest) == 101 && newest.getX() == 24.5
				&& newest.getDeltaMovement().equals(motion) && Pile.count(control) == 1,
				"latest player drop keeps position and motion, separate control stays unmerged");
		// Keep both drops stationary and outside pickup range during the time comparison.
		for (var drop : List.of(newest, control)) {
			drop.setNoGravity(true);
			drop.setDeltaMovement(0, 0, 0);
		}
		int ticks = 0;
		boolean unlocked = false;
		while (control.isAlive() && ticks < 13000) {
			advanceTime(level);
			control.tick();
			newest.tick();
			MergeManager.flush(level);
			ticks++;
			if (newest.getAge() != control.getAge() || newest.isAlive() != control.isAlive()
					|| ((ItemAccess) newest).itemstacker$getDelay() != ((ItemAccess) control).itemstacker$getDelay()) {
				throw new AssertionError("vanilla timer mismatch at tick " + ticks);
			}
			if (!unlocked && !control.hasPickUpDelay()) {
				expect(!newest.hasPickUpDelay(), "real player drop and pile unlock together on tick " + ticks);
				unlocked = true;
			}
		}
		expect(unlocked && newest.isRemoved() && control.isRemoved(), "player drop and pile despawn together on tick " + ticks);

		var fixed = spawnPile(level, stack, 65, 1);
		fixed.setUnlimitedLifetime();
		var ordinary = spawnPile(level, stack, 65, 85);
		var extended = spawnPile(level, stack, 65, 1);
		extended.setExtendedLifetime();
		extended.setDefaultPickUpDelay();
		int age = extended.getAge();
		int delay = ((ItemAccess) extended).itemstacker$getDelay();
		MergeManager.flush(level);
		expect(Pile.count(fixed) == 1 && ordinary.isRemoved() && Pile.count(extended) == 86
				&& extended.getAge() == age && ((ItemAccess) extended).itemstacker$getDelay() == delay,
				"vanilla extended lifetime and default delay retained, unlimited drop kept separate");
		advance(extended, delay);
		expect(!extended.hasPickUpDelay() && extended.getAge() == age + delay, "default delay ends on the vanilla tick");
	}

	private void checkDelayedAutomation() {
		var logs = new ItemStack(Items.OAK_LOG);
		spawnPile(level, logs, 30, 5);
		spawnPile(level, logs, 30, 10).setPickUpDelay(4);
		var pile = spawnPile(level, logs, 30, 20);
		pile.setPickUpDelay(12);
		MergeManager.flush(level);
		var hopper = new SimpleContainer(1);
		hopper.setItem(0, new ItemStack(Items.OAK_LOG, 56));
		HopperBlockEntity.addItem(hopper, pile);
		expect(Pile.count(pile) == 27 && hopper.countItem(Items.OAK_LOG) == 64 && pile.hasPickUpDelay(),
				"vanilla hopper transfer does not reset the player timer");
		var ready = spawnPile(level, logs, 30, 1);
		MergeManager.flush(level);
		expect(pile.isRemoved() && Pile.count(ready) == 28 && !ready.hasPickUpDelay(),
				"new ready drop overrides older cooldown");
		advance(ready, 4);
		var moving = spawnPile(level, logs, 30, 2);
		((ItemAccess) moving).itemstacker$setAge(200);
		moving.setPickUpDelay(20);
		MergeManager.flush(level);
		expect(moving.isRemoved() && ready.getAge() == 4 && !ready.hasPickUpDelay() && Pile.count(ready) == 30,
				"older incoming drop never extends either timer");
		var never = spawnPile(level, logs, 30, 3);
		never.setNeverPickUp();
		MergeManager.flush(level);
		expect(Pile.count(never) == 3 && Pile.count(ready) == 30 && never.hasPickUpDelay(),
				"permanent pickup restriction still excludes merging");

		var legacy = new ItemEntity(level, 22.5, 15, 22.5, logs.copy());
		Pile.setCount(legacy, 164);
		legacy.setPickUpDelay(27);
		((ItemAccess) legacy).itemstacker$setAge(13);
		legacy.setAttached(ItemStacker.LEGACY_DELAYS, List.of(Map.of("offset", 0, "amount", 64)));
		var migrated = reload(level, legacy);
		expect(migrated.hasAttached(ItemStacker.LEGACY_DELAYS), "old batch data present before migration");
		if (!level.addFreshEntity(migrated)) throw new AssertionError("legacy load");
		expect(!migrated.hasAttached(ItemStacker.LEGACY_DELAYS) && Pile.count(migrated) == 164
				&& migrated.getAge() == 13 && ((ItemAccess) migrated).itemstacker$getDelay() == 27,
				"alpha.2.1 migration keeps amount and vanilla clocks");
	}
}
