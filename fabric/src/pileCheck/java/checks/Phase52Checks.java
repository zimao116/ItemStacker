package checks;

import com.mojang.authlib.GameProfile;
import com.zimao.itemstacker.ItemStacker;
import com.zimao.itemstacker.mixin.ItemAccess;
import com.zimao.itemstacker.stacking.MergeManager;
import com.zimao.itemstacker.stacking.Pile;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackTemplate;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.phys.AABB;

final class Phase52Checks {
	private final ServerLevel level;
	private final ServerPlayer first;
	private final ServerPlayer second;
	private enum Failure { NONE, BEFORE_LOAD, AFTER_LOAD, AFTER_COLLECTION, VETO }
	private Failure failure = Failure.NONE;

	Phase52Checks(ServerLevel level, ServerPlayer first) {
		this.level = level;
		this.first = first;
		first.getAbilities().instabuild = false;
		first.getInventory().clearContent();
		second = new ServerPlayer(level.getServer(), level, new GameProfile(UUID.randomUUID(), "Second"),
				ClientInformation.createDefault());
		second.getAbilities().instabuild = false;
	}

	void run() {
		checkClockAndExpiry();
		checkDelay();
		checkLatestDrop();
		checkStaggeredDrops();
		checkVanillaTimers();
		checkDelayedAutomation();
		checkHazards();
		checkExternalCollectors();
		checkHopper();
		checkSpills();
	}

	private static void expect(boolean ok, String label) {
		if (!ok) throw new AssertionError(label);
		System.out.println("PASS " + label);
	}

	private ItemEntity spawn(ItemStack stack, int y, int count) {
		var item = new ItemEntity(level, 22.5, y, 22.5, stack.copy(), 0, 0, 0);
		item.setNoGravity(true);
		Pile.setCount(item, count);
		if (!level.addFreshEntity(item)) throw new AssertionError("test spawn");
		return item;
	}

	private List<ItemEntity> nearby(int y) {
		return level.getEntitiesOfClass(ItemEntity.class, new AABB(19, y - 2, 19, 26, y + 2, 26));
	}

	private int total(Item type, int y) {
		return nearby(y).stream().filter(it -> it.getItem().is(type)).mapToInt(Pile::count).sum();
	}

	private static ItemStack filled(Item type) {
		var stack = new ItemStack(type);
		var slots = List.of(new ItemStack(Items.DIAMOND, 7), new ItemStack(Items.EMERALD, 2));
		if (type == Items.SHULKER_BOX) stack.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(slots));
		else stack.set(DataComponents.BUNDLE_CONTENTS,
				new BundleContents(slots.stream().map(ItemStackTemplate::fromNonEmptyStack).toList()));
		return stack;
	}

	private void checkClockAndExpiry() {
		var stack = filled(Items.BUNDLE);
		var pile = spawn(stack, 80, 10);
		((ItemAccess) pile).itemstacker$setAge(5998);
		pile.playerTouch(first);
		pile.tick();
		pile.playerTouch(second);
		expect(Pile.count(pile) == 9 && pile.getAge() == 5999 && second.getInventory().isEmpty(),
				"player-item-player ordering allows only one pickup without refreshing age");
		var anchor = spawn(stack, 80, 1);
		MergeManager.flush(level);
		anchor.playerTouch(second);
		expect(pile.isRemoved() && Pile.count(anchor) == 10 && second.getInventory().isEmpty(),
				"same-tick pickup limit follows the new anchor");
		var replacement = spawn(stack, 80, 1);
		MergeManager.flush(level);
		replacement.playerTouch(second);
		expect(anchor.isRemoved() && Pile.count(replacement) == 11 && second.getInventory().isEmpty(),
				"merging again during cooldown cannot bypass it");
		anchor = replacement;
		PileChecks.advanceTime();
		anchor.playerTouch(second);
		expect(Pile.count(anchor) == 10 && second.getInventory().countItem(Items.BUNDLE) == 1 && anchor.getAge() == 0,
				"second player can collect on the next tick after merging without changing age");

		var boxes = spawn(filled(Items.SHULKER_BOX), 92, 10);
		((ItemAccess) boxes).itemstacker$setAge(5999);
		boxes.playerTouch(first);
		expect(Pile.count(boxes) == 9 && boxes.getAge() == 5999
				&& first.getInventory().countItem(Items.SHULKER_BOX) == 1, "partial pickup never extends expiry");
		boxes.tick();
		expect(boxes.isRemoved(), "the remaining boxes expire at age 6000");
		var inv = first.getInventory();
		for (int i = 0; i < 36; i++) inv.setItem(i, new ItemStack(Items.STONE, 64));
		PileChecks.advanceTime();
		((ItemAccess) anchor).itemstacker$setAge(5999);
		anchor.playerTouch(first);
		anchor.tick();
		expect(anchor.isRemoved(), "failed pickup does not change expiry");
		inv.clearContent();
		second.getInventory().clearContent();
	}

	private void advance(ItemEntity item, int ticks) {
		for (int i = 0; i < ticks; i++) {
			PileChecks.advanceTime();
			item.tick();
			MergeManager.flush(level);
		}
	}

	private void checkDelay() {
		var stack = filled(Items.BUNDLE);
		var ready = spawn(stack, 106, 10);
		var delayed = spawn(stack, 106, 1);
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
			PileChecks.advanceTime();
			if (i % 5 == 0) spawn(stack, 118, 1).setPickUpDelay(10);
			for (var item : nearby(118)) item.tick();
			MergeManager.flush(level);
			if (nearby(118).size() != 1) throw new AssertionError("farm split at tick " + i);
			for (var item : nearby(118)) item.playerTouch(first);
		}
		var farm = nearby(118).getFirst();
		expect(first.getInventory().isEmpty() && Pile.count(farm) == 20 && farm.getAge() == 5,
				"each new farm drop restarts both clocks");
		advance(farm, 5);
		farm.playerTouch(first);
		expect(Pile.count(farm) == 19 && farm.getAge() == 10, "farm unlocks ten ticks after last drop");
		first.getInventory().clearContent();
	}

	private void checkLatestDrop() {
		var logs = new ItemStack(Items.OAK_LOG);
		var stock = spawn(logs, 56, 100);
		((ItemAccess) stock).itemstacker$setAge(5999);
		var newest = spawn(logs, 56, 64);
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
		var early = spawn(logs, 42, 8);
		early.setPickUpDelay(5);
		var late = spawn(logs, 42, 12);
		late.setPickUpDelay(40);
		MergeManager.flush(level);
		expect(early.isRemoved() && Pile.count(late) == 20 && ((ItemAccess) late).itemstacker$getDelay() == 40,
				"newer longer delay wins");
		advance(late, 2);
		var newest = spawn(logs, 42, 4);
		newest.setPickUpDelay(6);
		MergeManager.flush(level);
		expect(late.isRemoved() && Pile.count(newest) == 24 && ((ItemAccess) newest).itemstacker$getDelay() == 6,
				"even a shorter delay wins when newest");
		advance(newest, 3);
		var restored = SafetyChecks.reload(level, newest);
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
		var old = spawn(stack, 65, 100);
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
			PileChecks.advanceTime();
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

		var fixed = spawn(stack, 65, 1);
		fixed.setUnlimitedLifetime();
		var ordinary = spawn(stack, 65, 85);
		var extended = spawn(stack, 65, 1);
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
		spawn(logs, 30, 5);
		spawn(logs, 30, 10).setPickUpDelay(4);
		var pile = spawn(logs, 30, 20);
		pile.setPickUpDelay(12);
		MergeManager.flush(level);
		var hopper = new SimpleContainer(1);
		hopper.setItem(0, new ItemStack(Items.OAK_LOG, 56));
		HopperBlockEntity.addItem(hopper, pile);
		expect(Pile.count(pile) == 27 && hopper.countItem(Items.OAK_LOG) == 64 && pile.hasPickUpDelay(),
				"vanilla hopper transfer does not reset the player timer");
		var ready = spawn(logs, 30, 1);
		MergeManager.flush(level);
		expect(pile.isRemoved() && Pile.count(ready) == 28 && !ready.hasPickUpDelay(),
				"new ready drop overrides older cooldown");
		advance(ready, 4);
		var moving = spawn(logs, 30, 2);
		((ItemAccess) moving).itemstacker$setAge(200);
		moving.setPickUpDelay(20);
		MergeManager.flush(level);
		expect(moving.isRemoved() && ready.getAge() == 4 && !ready.hasPickUpDelay() && Pile.count(ready) == 30,
				"older incoming drop never extends either timer");
		var never = spawn(logs, 30, 3);
		never.setNeverPickUp();
		MergeManager.flush(level);
		expect(Pile.count(never) == 3 && Pile.count(ready) == 30 && never.hasPickUpDelay(),
				"permanent pickup restriction still excludes merging");

		var legacy = new ItemEntity(level, 22.5, 15, 22.5, logs.copy());
		Pile.setCount(legacy, 164);
		legacy.setPickUpDelay(27);
		((ItemAccess) legacy).itemstacker$setAge(13);
		legacy.setAttached(ItemStacker.LEGACY_DELAYS, List.of(Map.of("offset", 0, "amount", 64)));
		var migrated = SafetyChecks.reload(level, legacy);
		expect(migrated.hasAttached(ItemStacker.LEGACY_DELAYS), "old batch data present before migration");
		if (!level.addFreshEntity(migrated)) throw new AssertionError("legacy load");
		expect(!migrated.hasAttached(ItemStacker.LEGACY_DELAYS) && Pile.count(migrated) == 164
				&& migrated.getAge() == 13 && ((ItemAccess) migrated).itemstacker$getDelay() == 27,
				"alpha.2.1 migration keeps amount and vanilla clocks");
	}

	private void checkHazards() {
		var box = filled(Items.SHULKER_BOX);
		var older = spawn(box, 130, 19);
		var damaged = spawn(box, 130, 1);
		damaged.hurtServer(level, level.damageSources().generic(), 4);
		MergeManager.flush(level);
		damaged.hurtServer(level, level.damageSources().generic(), 1);
		expect(Pile.count(older) == 19 && damaged.isRemoved() && total(Items.DIAMOND, 130) == 7,
				"damaged newest box cannot destroy the healthy pile");
		var logs = new ItemStack(Items.OAK_LOG);
		for (var block : List.of(Blocks.FIRE, Blocks.LAVA, Blocks.CACTUS)) {
			var source = spawn(logs, 142, 128);
			var newest = spawn(logs, 142, 1);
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
		var boxes = spawn(filled(Items.BUNDLE), 154, 10);
		var received = boxes.getItem();
		boxes.discard();
		received.shrink(1);
		expect(Pile.count(boxes) == 9 && ItemStack.isSameItemSameComponents(boxes.getItem(), filled(Items.BUNDLE)),
				"external vanilla discard consumes only the detached visible bundle");
		var logs = spawn(new ItemStack(Items.OAK_LOG), 166, 192);
		var stack = logs.getItem();
		logs.discard();
		stack.shrink(64);
		expect(Pile.count(logs) == 128 && logs.getItem().getCount() == 64, "external collector cannot mutate next batch");
		logs.getItem().split(64);
		logs.discard();
		expect(Pile.count(logs) == 64 && Pile.extra(logs) == 0, "already split stack is not charged twice");
		logs.discard();
		expect(logs.isRemoved(), "last visible batch can be discarded");

		var source = spawn(new ItemStack(Items.STONE), 178, 22);
		var anchor = spawn(new ItemStack(Items.STONE), 178, 10);
		ServerEntityEvents.ENTITY_UNLOAD.register((entity, world) -> {
			if (entity == source) anchor.remove(Entity.RemovalReason.KILLED);
		});
		MergeManager.flush(level);
		expect(source.isRemoved() && Pile.count(anchor) == 32, "nested removal cannot kill locked merge anchor");
		anchor.remove(Entity.RemovalReason.KILLED);
		expect(anchor.isRemoved(), "intentional kill works after unlock");
	}

	private void checkHopper() {
		var pile = spawn(filled(Items.BUNDLE), 190, 10);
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
		var logs = spawn(new ItemStack(Items.OAK_LOG), 190, 128);
		hopper.clearContent();
		hopper.setItem(0, new ItemStack(Items.OAK_LOG, 60));
		hopper.fail = true;
		HopperBlockEntity.addItem(hopper, logs);
		expect(Pile.count(logs) == 124 && hopper.countItem(Items.OAK_LOG) == 64,
				"partial hopper write debits exactly four on failure");
	}

	private void checkSpills() {
		var collector = new SimpleContainer(1);
		ServerEntityEvents.ALLOW_LOAD.register((entity, world, reason, fromDisk) -> {
			if (!(entity instanceof ItemEntity item) || !item.getItem().is(Items.EMERALD)) return true;
			if (failure == Failure.BEFORE_LOAD) throw new IllegalStateException("test before registration");
			return failure != Failure.VETO;
		});
		ServerEntityEvents.ENTITY_LOAD.register((entity, world) -> {
			if (!(entity instanceof ItemEntity item) || !item.getItem().is(Items.EMERALD)) return;
			if (failure == Failure.AFTER_COLLECTION) {
				HopperBlockEntity.addItem(collector, item);
				throw new IllegalStateException("test after immediate collection");
			}
			if (failure == Failure.AFTER_LOAD) throw new IllegalStateException("test after registration");
		});
		int y = 205;
		for (var type : List.of(Items.SHULKER_BOX, Items.BUNDLE)) {
			for (var scenario : List.of(Failure.BEFORE_LOAD, Failure.AFTER_LOAD, Failure.AFTER_COLLECTION, Failure.VETO)) {
				collector.clearContent();
				int count = scenario == Failure.VETO ? 1 : 10;
				var pile = spawn(filled(type), y, count);
				failure = scenario;
				try {
					pile.hurtServer(level, level.damageSources().generic(), 10);
				} finally {
					failure = Failure.NONE;
				}
				boolean collected = scenario == Failure.AFTER_COLLECTION;
				expect(total(Items.DIAMOND, y) == 7 * count && total(Items.EMERALD, y) == 0
						&& collector.countItem(Items.EMERALD) == (collected ? 2 * count : 0)
						&& Pile.count(pile) == (collected ? 0 : count) && !Pile.busy(pile),
						"correct outstanding contents " + type + " " + scenario);
				pile.hurtServer(level, level.damageSources().generic(), 10);
				expect(pile.isRemoved() && total(Items.DIAMOND, y) == 7 * count
						&& total(Items.EMERALD, y) + collector.countItem(Items.EMERALD) == 2 * count,
						"retry conserves all items " + type + " " + scenario);
				y += 12;
			}
		}
	}
}
