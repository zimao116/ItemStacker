package checks;

import com.zimao.itemstacker.ItemStacker;
import com.zimao.itemstacker.stacking.MergeManager;
import com.zimao.itemstacker.stacking.Pile;
import java.util.List;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackTemplate;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.AABB;

final class SafetyChecks {
	static void run(ServerLevel level, ServerPlayer player) {
		player.getInventory().clearContent();
		player.getAbilities().instabuild = false;
		var box = new ItemStack(Items.SHULKER_BOX);
		box.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(new ItemStack(Items.DIAMOND, 7))));
		var bundle = new ItemStack(Items.BUNDLE);
		bundle.set(DataComponents.BUNDLE_CONTENTS, new BundleContents(List.of(new ItemStackTemplate(Items.DIAMOND, 7))));
		checkContents(level, box, 120);
		checkContents(level, bundle, 130);
		checkShulkerIdentity(level, player);
		checkShulkerSpill(level);
		checkBundleIdentity(level, player);
		checkBundleSpill(level);
		var chest = new ItemStack(Items.CHEST);
		chest.set(DataComponents.CONTAINER, box.get(DataComponents.CONTAINER));
		checkLegacy(level, chest);
		checkIdentity(level);
		checkHoppers(level, player);
		checkMergeCallback(level, player);
		checkMob(level);
	}

	private static ItemEntity spawn(ServerLevel level, ItemStack stack, int y) {
		var item = new ItemEntity(level, 0, y, 0, stack.copy(), 0, 0, 0);
		if (!level.addFreshEntity(item)) throw new AssertionError("Spawn failed");
		return item;
	}

	private static List<ItemEntity> nearby(ServerLevel level, int y) {
		return level.getEntitiesOfClass(ItemEntity.class, new AABB(-3, y - 2, -3, 3, y + 2, 3));
	}

	private static void checkContents(ServerLevel level, ItemStack stack, int y) {
		for (int i = 0; i < 3; i++) spawn(level, stack, y);
		MergeManager.flush(level);
		var containers = nearby(level, y);
		expect(containers.size() == 1 && Pile.count(containers.getFirst()) == 3, "three filled containers merge: " + stack.getItem());
		var pile = containers.getFirst();
		pile.tick();
		pile.hurtServer(level, level.damageSources().generic(), 1);
		expect(Pile.count(pile) == 3 && nearby(level, y).size() == 1, "nonlethal damage keeps pile intact: " + stack.getItem());
		pile.hurtServer(level, level.damageSources().generic(), 10);
		pile.hurtServer(level, level.damageSources().generic(), 10);
		int diamonds = nearby(level, y).stream().filter(it -> it.getItem().is(Items.DIAMOND)).mapToInt(Pile::count).sum();
		expect(diamonds == 21, "all 21 diamonds survive destruction: " + stack.getItem());
	}

	static ItemEntity reload(ServerLevel level, ItemEntity item) {
		var out = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, level.registryAccess());
		item.saveWithoutId(out);
		var loaded = new ItemEntity(level, 0, 0, 0, new ItemStack(Items.STONE));
		loaded.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), out.buildResult()));
		return loaded;
	}

	private static ItemStack filledBox(ItemStack... slots) {
		var box = new ItemStack(Items.DYED_SHULKER_BOX.blue());
		box.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(slots)));
		return box;
	}

	private static void checkShulkerIdentity(ServerLevel level, ServerPlayer player) {
		var gems = new ItemStack(Items.DIAMOND, 7);
		var box = filledBox(gems);
		var original = spawn(level, box, 205);
		spawn(level, filledBox(ItemStack.EMPTY, gems), 205);
		spawn(level, filledBox(gems.copyWithCount(6)), 205);
		spawn(level, filledBox(new ItemStack(Items.EMERALD, 7)), 205);
		var named = box.copy();
		named.set(DataComponents.CUSTOM_NAME, Component.literal("Storage"));
		spawn(level, named, 205);
		var red = new ItemStack(Items.DYED_SHULKER_BOX.red());
		red.set(DataComponents.CONTAINER, box.get(DataComponents.CONTAINER));
		spawn(level, red, 205);
		var namedGems = gems.copy();
		namedGems.set(DataComponents.CUSTOM_NAME, Component.literal("Treasure"));
		spawn(level, filledBox(namedGems), 205);
		var newest = spawn(level, filledBox(gems.copy()), 205);
		MergeManager.flush(level);
		expect(original.isRemoved() && Pile.count(newest) == 2 && nearby(level, 205).size() == 7,
				"only identical color, name, slot, contents, count and components combine at newest box");

		checkContainerPickup(level, player, filledBox(ItemStack.EMPTY, namedGems), 220);
	}

	private static void checkContainerPickup(ServerLevel level, ServerPlayer player, ItemStack stack, int y) {
		var old = new ItemEntity(level, 0, y, 0, stack);
		old.setAttached(ItemStacker.EXTRA, 2);
		var loaded = reload(level, old);
		if (!level.addFreshEntity(loaded)) throw new AssertionError("container reload");
		loaded.tick();
		expect(Pile.count(loaded) == 3 && ItemStack.isSameItemSameComponents(old.getItem(), loaded.getItem()),
				"legacy filled pile survives save and tick: " + stack.getItem());
		loaded.playerTouch(player);
		loaded.playerTouch(player);
		expect(Pile.count(loaded) == 2 && ItemStack.isSameItemSameComponents(old.getItem(), player.getInventory().getItem(0)),
				"one intact container on first pickup: " + stack.getItem());
		var hopper = new SimpleContainer(1);
		HopperBlockEntity.addItem(hopper, loaded);
		expect(Pile.count(loaded) == 1 && ItemStack.isSameItemSameComponents(old.getItem(), hopper.getItem(0)),
				"hopper takes one intact container: " + stack.getItem());
		loaded.playerTouch(player);
		expect(Pile.count(loaded) == 1 && player.getInventory().countItem(stack.getItem()) == 1,
				"hopper transfer preserves player cooldown: " + stack.getItem());
		PileChecks.advanceTime();
		loaded.tick();
		loaded.playerTouch(player);
		expect(loaded.isRemoved() && player.getInventory().countItem(stack.getItem()) == 2
				&& ItemStack.isSameItemSameComponents(old.getItem(), player.getInventory().getItem(1)),
				"last container retains its contents: " + stack.getItem());
		player.getInventory().clearContent();
	}

	private static void checkShulkerSpill(ServerLevel level) {
		var gems = new ItemStack(Items.DIAMOND, 64);
		var emeralds = new ItemStack(Items.EMERALD, 2);
		emeralds.set(DataComponents.CUSTOM_NAME, Component.literal("Treasure"));
		var pile = spawn(level, filledBox(gems, ItemStack.EMPTY, emeralds), 235);
		Pile.setCount(pile, 1000);
		boolean[] veto = {true};
		ServerEntityEvents.ALLOW_LOAD.register((entity, world, reason, fromDisk) ->
				!veto[0] || !(entity instanceof ItemEntity item) || !item.getItem().is(Items.EMERALD));
		pile.hurtServer(level, level.damageSources().generic(), 10);
		veto[0] = false;
		var remaining = filledBox(ItemStack.EMPTY, ItemStack.EMPTY, emeralds);
		expect(Pile.count(pile) == 1000 && ItemStack.isSameItemSameComponents(remaining, reload(level, pile).getItem()),
				"veto retains only undropped slots across save");
		pile.hurtServer(level, level.damageSources().generic(), 10);
		var drops = nearby(level, 235);
		expect(pile.isRemoved() && drops.size() == 2
				&& drops.stream().anyMatch(it -> it.getItem().is(Items.DIAMOND) && Pile.count(it) == 64000)
				&& drops.stream().anyMatch(it -> ItemStack.isSameItemSameComponents(it.getItem(), emeralds) && Pile.count(it) == 2000),
				"1000 destroyed boxes spill two complete piles without duplication after veto");

		int boxes = Integer.MAX_VALUE / 64 + 1;
		var large = spawn(level, filledBox(gems), 250);
		Pile.setCount(large, boxes);
		large.hurtServer(level, level.damageSources().generic(), 10);
		MergeManager.flush(level);
		var split = nearby(level, 250);
		expect(large.isRemoved() && split.size() == 2 && split.stream().allMatch(it -> it.getItem().is(Items.DIAMOND))
				&& split.stream().mapToLong(Pile::count).sum() == 64L * boxes,
				"destruction splits oversized contents without integer overflow");
	}

	private static ItemStack filledBundle(ItemStack... entries) {
		var bundle = new ItemStack(Items.DYED_BUNDLE.blue());
		bundle.set(DataComponents.BUNDLE_CONTENTS, new BundleContents(
				List.of(entries).stream().map(ItemStackTemplate::fromNonEmptyStack).toList()));
		return bundle;
	}

	private static void checkBundleIdentity(ServerLevel level, ServerPlayer player) {
		var gems = new ItemStack(Items.DIAMOND, 7);
		var gold = new ItemStack(Items.GOLD_INGOT, 4);
		var bundle = filledBundle(gems, gold);
		var original = spawn(level, bundle, 265);
		spawn(level, filledBundle(gold, gems), 265);
		spawn(level, filledBundle(gems.copyWithCount(6), gold), 265);
		spawn(level, filledBundle(new ItemStack(Items.EMERALD, 7), gold), 265);
		var named = bundle.copy();
		named.set(DataComponents.CUSTOM_NAME, Component.literal("Storage"));
		spawn(level, named, 265);
		var red = new ItemStack(Items.DYED_BUNDLE.red());
		red.set(DataComponents.BUNDLE_CONTENTS, bundle.get(DataComponents.BUNDLE_CONTENTS));
		spawn(level, red, 265);
		var namedGems = gems.copy();
		namedGems.set(DataComponents.CUSTOM_NAME, Component.literal("Treasure"));
		spawn(level, filledBundle(namedGems, gold), 265);
		var newest = spawn(level, filledBundle(gems.copy(), gold.copy()), 265);
		MergeManager.flush(level);
		expect(original.isRemoved() && Pile.count(newest) == 2 && nearby(level, 265).size() == 7,
				"only matching bundle color, name, entry order, item, count and components merge at newest");
		var saved = reload(level, newest);
		expect(Pile.count(saved) == 2 && ItemStack.isSameItemSameComponents(bundle, saved.getItem()),
				"merged bundle survives save and reload");
		checkContainerPickup(level, player, filledBundle(namedGems, gold), 280);
	}

	private static void checkBundleSpill(ServerLevel level) {
		var diamonds = new ItemStack(Items.DIAMOND, 16);
		var emeralds = new ItemStack(Items.EMERALD, 4);
		emeralds.set(DataComponents.CUSTOM_NAME, Component.literal("Treasure"));
		var nested = filledBundle(new ItemStack(Items.GOLD_INGOT, 2));
		var pile = spawn(level, filledBundle(diamonds, emeralds, nested), 295);
		Pile.setCount(pile, 1000);
		boolean[] veto = {true};
		ServerEntityEvents.ALLOW_LOAD.register((entity, world, reason, fromDisk) ->
				!veto[0] || !(entity instanceof ItemEntity item) || !item.getItem().is(Items.EMERALD));
		pile.hurtServer(level, level.damageSources().generic(), 10);
		veto[0] = false;
		var saved = reload(level, pile);
		expect(Pile.count(saved) == 1000 && ItemStack.isSameItemSameComponents(filledBundle(emeralds, nested), saved.getItem()),
				"bundle veto preserves only remaining entries in order across save");
		pile.hurtServer(level, level.damageSources().generic(), 10);
		var drops = nearby(level, 295);
		var inner = drops.stream().filter(it -> ItemStack.isSameItemSameComponents(it.getItem(), nested)).findFirst().orElseThrow();
		expect(pile.isRemoved() && drops.size() == 3 && Pile.count(inner) == 1000
				&& drops.stream().anyMatch(it -> it.getItem().is(Items.DIAMOND) && Pile.count(it) == 16000)
				&& drops.stream().anyMatch(it -> ItemStack.isSameItemSameComponents(it.getItem(), emeralds) && Pile.count(it) == 4000),
				"1000 destroyed bundles spill intact nested bundles and correct amounts after veto");
		inner.hurtServer(level, level.damageSources().generic(), 10);
		expect(nearby(level, 295).stream().filter(it -> it.getItem().is(Items.GOLD_INGOT)).mapToInt(Pile::count).sum() == 2000,
				"nested bundle pile spills all contents once");
	}

	private static void checkLegacy(ServerLevel level, ItemStack box) {
		var old = new ItemEntity(level, 0, 145, 0, box.copy(), 0, 0, 0);
		old.setAttached(ItemStacker.EXTRA, 2);
		var loaded = reload(level, old);
		expect(Pile.count(loaded) == 3 && loaded.hasAttached(ItemStacker.TEMPLATE), "legacy attachment migration");
		if (!level.addFreshEntity(loaded)) throw new AssertionError("legacy spawn");
		boolean[] veto = {true};
		ServerEntityEvents.ALLOW_LOAD.register((entity, world, reason, fromDisk) ->
				!veto[0] || !(entity instanceof ItemEntity item) || !item.getItem().is(box.getItem()));
		loaded.tick();
		loaded.hurtServer(level, level.damageSources().generic(), 10);
		expect(loaded.isAlive() && Pile.count(loaded) == 3 && nearby(level, 145).size() == 1,
				"rejected spawn preserves legacy reserve");
		veto[0] = false;
		loaded.tick();
		MergeManager.flush(level);
		var boxes = nearby(level, 145);
		expect(boxes.size() == 3 && boxes.stream().allMatch(it -> Pile.count(it) == 1
				&& ItemStack.isSameItemSameComponents(box, it.getItem())), "legacy containers unpack once");
	}

	private static void checkIdentity(ServerLevel level) {
		var drop = new ItemEntity(level, 0, 0, 0, new ItemStack(Items.OAK_LOG, 64));
		var staleSlot = drop.getSlot(0);
		Pile.setCount(drop, 1000);
		expect(!staleSlot.set(new ItemStack(Items.DIAMOND)) && !drop.getSlot(0).set(new ItemStack(Items.DIAMOND)),
				"current and cached slots reject replacement");
		drop.setItem(new ItemStack(Items.DIAMOND));
		expect(drop.getItem().is(Items.OAK_LOG) && Pile.count(drop) == 1000, "direct replacement blocked");
		drop.getItem().set(DataComponents.CUSTOM_NAME, Component.literal("Edited"));
		var loaded = reload(level, drop);
		expect(loaded.getItem().is(Items.OAK_LOG) && !loaded.getItem().has(DataComponents.CUSTOM_NAME)
				&& Pile.count(loaded) == 1000, "saved template binds item components");
		Pile.setCount(loaded, 32);
		expect(!loaded.hasAttached(ItemStacker.TEMPLATE) && !loaded.hasAttached(ItemStacker.EXTRA)
				&& loaded.getSlot(0).set(new ItemStack(Items.STONE)), "ordinary slots work after reserve drains");
	}

	private static void checkHoppers(ServerLevel level, ServerPlayer player) {
		var drop = spawn(level, new ItemStack(Items.OAK_LOG, 64), 155);
		drop.playerTouch(player);
		var other = new SimpleContainer(3);
		expect(drop.isRemoved() && !HopperBlockEntity.addItem(other, drop) && other.isEmpty()
				&& player.getInventory().countItem(Items.OAK_LOG) == 64, "removed drop cannot be collected twice");
		var pile = spawn(level, new ItemStack(Items.OAK_LOG, 64), 155);
		Pile.setCount(pile, 128);
		var hopper = new SimpleContainer(3) {
			boolean attempted;
			@Override
			public void setChanged() {
				super.setChanged();
				if (attempted) return;
				attempted = true;
				HopperBlockEntity.addItem(other, pile);
				pile.playerTouch(player);
			}
		};
		HopperBlockEntity.addItem(hopper, pile);
		expect(hopper.attempted && other.isEmpty() && Pile.count(pile) == 64 && hopper.countItem(Items.OAK_LOG) == 64
				&& player.getInventory().countItem(Items.OAK_LOG) == 64, "nested hopper and player cannot double debit");
		try {
			Pile.transferOneStack(pile, batch -> { throw new IllegalArgumentException("receiver rejected"); });
			throw new AssertionError("missing receiver failure");
		} catch (IllegalArgumentException expected) {
			expect(!Pile.busy(pile) && Pile.count(pile) == 64, "failure releases transfer guard");
		}
		expect(HopperBlockEntity.addItem(other, pile) && other.countItem(Items.OAK_LOG) == 64
				&& pile.isRemoved(), "normal pickup after callback");
	}

	private static void checkMergeCallback(ServerLevel level, ServerPlayer player) {
		player.getInventory().clearContent();
		var source = spawn(level, new ItemStack(Items.OAK_LOG, 64), 170);
		var anchor = spawn(level, new ItemStack(Items.OAK_LOG, 1), 170);
		boolean[] called = {false};
		ServerEntityEvents.ENTITY_UNLOAD.register((entity, world) -> {
			if (entity != source) return;
			called[0] = true;
			anchor.playerTouch(player);
			anchor.discard();
			anchor.remove(Entity.RemovalReason.DISCARDED);
			MergeManager.queue(world, anchor);
			MergeManager.flush(world);
		});
		MergeManager.flush(level);
		expect(called[0] && source.isRemoved() && anchor.isAlive() && Pile.count(anchor) == 65
				&& player.getInventory().isEmpty(), "anchor survives nested unload callback");
		anchor.playerTouch(player);
		expect(Pile.count(anchor) == 1 && player.getInventory().countItem(Items.OAK_LOG) == 64,
				"merge guard released after commit");
	}

	private static void checkMob(ServerLevel level) {
		var pile = spawn(level, new ItemStack(Items.DIAMOND_HELMET), 180);
		Pile.setCount(pile, 8);
		ServerEntityEvents.ALLOW_LOAD.register((entity, world, reason, fromDisk) ->
				!(entity instanceof ItemEntity item) || !item.getItem().is(Items.DIAMOND_HELMET));
		var zombie = new Zombie(level);
		zombie.setCanPickUpLoot(true);
		zombie.setPos(pile.position());
		zombie.aiStep();
		expect(zombie.getItemBySlot(EquipmentSlot.HEAD).is(Items.DIAMOND_HELMET)
				&& pile.isAlive() && Pile.count(pile) == 7, "mob leaves reserve on original despite spawn veto");
	}

	private static void expect(boolean ok, String message) {
		if (!ok) throw new AssertionError(message);
		System.out.println("PASS " + message);
	}
}
