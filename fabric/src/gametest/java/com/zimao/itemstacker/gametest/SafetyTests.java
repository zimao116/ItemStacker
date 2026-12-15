package com.zimao.itemstacker.gametest;

import static com.zimao.itemstacker.gametest.TestFixtures.newPlayer;
import static com.zimao.itemstacker.gametest.TestFixtures.reload;
import static com.zimao.itemstacker.gametest.TestFixtures.spawn;
import static com.zimao.itemstacker.gametest.TestRunner.expect;

import com.zimao.itemstacker.ItemStacker;
import com.zimao.itemstacker.stacking.MergeManager;
import com.zimao.itemstacker.stacking.Pile;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.entity.HopperBlockEntity;

final class SafetyTests {
	static void run(ServerLevel level) {
		var player = newPlayer(level, "Safety");
		checkIdentity(level);
		checkHoppers(level, player);
		checkMergeCallback(level, player);
		checkMob(level);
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
		TestEvents.onUnload = (entity, world) -> {
			if (entity != source) return;
			called[0] = true;
			anchor.playerTouch(player);
			anchor.discard();
			anchor.remove(Entity.RemovalReason.DISCARDED);
			MergeManager.queue(world, anchor);
			MergeManager.flush(world);
		};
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
		TestEvents.allowLoad = (entity, world, reason, fromDisk) ->
				!(entity instanceof ItemEntity item) || !item.getItem().is(Items.DIAMOND_HELMET);
		var zombie = new Zombie(level);
		zombie.setCanPickUpLoot(true);
		zombie.setPos(pile.position());
		zombie.aiStep();
		expect(zombie.getItemBySlot(EquipmentSlot.HEAD).is(Items.DIAMOND_HELMET)
				&& pile.isAlive() && Pile.count(pile) == 7, "mob leaves reserve on original despite spawn veto");
	}
}
