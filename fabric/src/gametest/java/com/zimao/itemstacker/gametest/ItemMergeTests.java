package com.zimao.itemstacker.gametest;

import static com.zimao.itemstacker.gametest.TestFixtures.advanceTime;
import static com.zimao.itemstacker.gametest.TestFixtures.endTick;
import static com.zimao.itemstacker.gametest.TestFixtures.named;
import static com.zimao.itemstacker.gametest.TestFixtures.newPlayer;
import static com.zimao.itemstacker.gametest.TestRunner.expect;

import com.zimao.itemstacker.mixin.ItemAccess;
import com.zimao.itemstacker.stacking.MergeManager;
import com.zimao.itemstacker.stacking.Pile;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.vehicle.minecart.MinecartHopper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;

final class ItemMergeTests {
	private final ServerLevel world;

	ItemMergeTests(ServerLevel world) {
		this.world = world;
	}

	void run() {
		var player = newPlayer(world, "Merge");
		checkMergeAndTransfers(player);
		checkVirtualPile(player);
		checkMovement();
		checkIndex(world);
		checkRepeatedSearch(world);
	}

	private ItemEntity drop(int x, int y, int z, int count, int age, String name) {
		ItemStack stack = new ItemStack(Items.OAK_LOG, count);
		if (name != null) stack.set(DataComponents.CUSTOM_NAME, Component.literal(name));
		ItemEntity item = new ItemEntity(world, x + 0.5, 80 + y, z + 0.5, stack, 0, 0, 0);
		((ItemAccess) item).itemstacker$setAge(age);
		if (!world.addFreshEntity(item)) throw new AssertionError("spawn");
		return item;
	}

	private void checkMergeAndTransfers(ServerPlayer player) {
		var a = drop(-8, -8, -8, 64, 100, null);
		var b = drop(8, 8, 8, 64, 20, null);
		var far = drop(9, 0, 0, 12, 22, null);
		var named = drop(0, 0, 0, 10, 20, "My Oak");
		var same = drop(1, 0, 1, 5, 10, "My Oak");
		var other = drop(0, 0, 1, 13, 20, "My Oak 2");
		var restricted = drop(0, 0, 0, 7, 20, null);
		restricted.setTarget(UUID.randomUUID());
		var anchor = drop(0, 0, 0, 2, 1, null);
		endTick(world);
		expect(a.isRemoved() && b.isRemoved() && anchor.isAlive() && Pile.count(anchor) == 130
				&& anchor.getAge() == 1, "newest and both 3D corners");
		expect(far.isAlive() && Pile.count(far) == 12, "no chaining past 8 blocks");
		expect(named.isRemoved() && Pile.count(same) == 15 && Pile.count(other) == 13, "custom names");
		expect(restricted.isAlive() && Pile.count(restricted) == 7, "pickup restriction");

		var out = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, world.registryAccess());
		anchor.saveWithoutId(out);
		var loaded = new ItemEntity(world, 0, 0, 0, new ItemStack(Items.OAK_LOG));
		loaded.load(TagValueInput.create(ProblemReporter.DISCARDING, world.registryAccess(), out.buildResult()));
		expect(Pile.count(loaded) == 130 && loaded.getItem().getCount() == 64, "entity save/load");

		var hopper = new SimpleContainer(1);
		hopper.setItem(0, new ItemStack(Items.OAK_LOG, 60));
		expect(HopperBlockEntity.addItem(hopper, anchor) && Pile.count(anchor) == 126
				&& hopper.getItem(0).getCount() == 64, "partial hopper transfer");
		expect(!HopperBlockEntity.addItem(hopper, anchor) && Pile.count(anchor) == 126, "full hopper");
		hopper.clearContent();
		expect(HopperBlockEntity.addItem(hopper, anchor) && Pile.count(anchor) == 62
				&& hopper.getItem(0).getCount() == 64, "empty hopper slot");

		var inventory = player.getInventory();
		for (int i = 0; i < 36; i++) inventory.setItem(i, new ItemStack(Items.OAK_LOG, 64));
		inventory.setItem(0, new ItemStack(Items.OAK_LOG, 53));
		player.getAbilities().instabuild = false;
		loaded.playerTouch(player);
		expect(Pile.count(loaded) == 119 && inventory.getItem(0).getCount() == 64, "partial pickup");
		inventory.clearContent();
		loaded.playerTouch(player);
		expect(inventory.countItem(Items.OAK_LOG) == 0, "no second pickup in the same tick");
		advanceTime(world);
		loaded.tick();
		loaded.playerTouch(player);
		expect(Pile.count(loaded) == 55 && inventory.countItem(Items.OAK_LOG) == 64, "one stack on next tick after partial pickup");
		loaded.playerTouch(player);
		expect(Pile.count(loaded) == 55, "remainder waits until next tick");
		advanceTime(world);
		loaded.tick();
		loaded.playerTouch(player);
		expect(loaded.isRemoved() && inventory.countItem(Items.OAK_LOG) == 119, "pickup remainder");
	}

	private void checkVirtualPile(ServerPlayer player) {
		world.setBlockAndUpdate(new BlockPos(4, 80, 0), Blocks.STONE.defaultBlockState());
		var first = drop(0, 0, 0, 64, 5, "Virtual");
		var second = drop(8, 0, 0, 64, 5, "Virtual");
		var last = drop(8, 0, 0, 32, 5, "Virtual");
		var outY = drop(8, 9, 0, 8, 21, "Virtual");
		var outZ = drop(8, 0, -9, 8, 21, "Virtual");
		Pile.setCount(first, 192);
		first.setPickUpDelay(20);
		second.setPickUpDelay(20);
		last.setPickUpDelay(20);
		endTick(world);
		expect(first.isRemoved() && second.isRemoved() && Pile.count(last) == 288
				&& last.getX() == 8.5 && outY.isAlive() && outZ.isAlive(), "wall, tied age, Y/Z limits, remerge");
		last.playerTouch(player);
		expect(Pile.count(last) == 288, "pickup delay");
		last.setNoPickUpDelay();
		player.getAbilities().instabuild = true;
		var inventory = player.getInventory();
		for (int i = 0; i < 36; i++) inventory.setItem(i, new ItemStack(Items.OAK_LOG, 64));
		last.playerTouch(player);
		expect(Pile.count(last) == 288, "full creative inventory");
		inventory.setItem(0, last.getItem().copyWithCount(49));
		last.playerTouch(player);
		expect(Pile.count(last) == 273 && inventory.getItem(0).getCount() == 64, "partial creative pickup");

		var cart = new MinecartHopper(EntityTypes.HOPPER_MINECART, world);
		cart.setPos(last.position());
		expect(cart.suckInItems() && cart.countItem(Items.OAK_LOG) == 64 && Pile.count(last) == 209, "hopper minecart");
	}

	private void checkMovement() {
		var moving = drop(0, 0, 3, 42, 10, "Moving");
		var stationary = drop(12, 0, 3, 3, 0, "Moving");
		endTick(world);
		moving.setPos(4.5, 80, 3.5);
		moving.tick();
		endTick(world);
		expect(moving.isRemoved() && Pile.count(stationary) == 45, "moving toward a younger drop");
	}

	private static void checkIndex(ServerLevel level) {
		var stationary = named(level, "Aa", 23, 263, 23);
		var far = named(level, "Aa", 6, 255, 15);
		MergeManager.flush(level);
		var collision = named(level, "BB", 15, 255, 15);
		var restricted = named(level, "Aa", 15, 255, 15);
		restricted.setTarget(UUID.randomUUID());
		var newest = named(level, "Aa", 15, 255, 15);
		// The newest, unrelated drop triggers the first direct search in this section.
		named(level, "Other", 15, 255, 15);
		MergeManager.flush(level);
		expect(stationary.isRemoved() && Pile.count(newest) == 2 && Pile.count(far) == 1,
				"indexed lookup includes stationary +8 corner across sections and excludes -9");
		expect(ItemStack.hashItemAndComponents(newest.getItem()) == ItemStack.hashItemAndComponents(collision.getItem())
				&& Pile.count(collision) == 1, "hash collision cannot merge different names");
		expect(Pile.count(restricted) == 1, "indexed lookup respects pickup target");
		var next = named(level, "Aa", 15, 255, 15);
		named(level, "Other", 15, 255, 15);
		MergeManager.flush(level);
		expect(newest.isRemoved() && Pile.count(next) == 3, "new flush sees updated pile and newest drop");
	}

	private static void checkRepeatedSearch(ServerLevel level) {
		// Both old drops move within range of a newer stationary drop, but
		// not of each other. Only one is queued, forcing two indexed searches.
		var left = named(level, "moving", -2, 285, 2);
		var right = named(level, "moving", 16, 285, 2);
		var middle = named(level, "moving", 7, 285, 2);
		MergeManager.flush(level);
		left.setPos(0.5, 285.5, 2.5);
		right.setPos(15.5, 285.5, 2.5);
		MergeManager.queue(level, left);
		var old = named(level, "other", 3, 285, 2);
		var next = named(level, "other", 4, 285, 2);
		named(level, "first search", 4, 285, 2);
		MergeManager.flush(level);
		expect(left.isRemoved() && right.isRemoved() && Pile.count(middle) == 3,
				"second indexed search uses the stationary anchor's full range");
		expect(old.isRemoved() && Pile.count(next) == 2, "search results stay separate across groups");

		var a = named(level, "unload", 0, 0, 0);
		var b = named(level, "unload", 1, 0, 0);
		MergeManager.clear(level);
		MergeManager.flush(level);
		expect(a.isAlive() && b.isAlive(), "clearing a level releases its pending merge requests");
		MergeManager.queue(level, b);
		named(level, "first search", 2, 0, 0);
		MergeManager.flush(level);
		expect(a.isRemoved() && Pile.count(b) == 2, "fresh index works in section zero after clear");
	}
}
