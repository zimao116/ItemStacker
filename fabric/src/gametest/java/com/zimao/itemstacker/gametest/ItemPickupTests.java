package com.zimao.itemstacker.gametest;

import static com.zimao.itemstacker.gametest.TestFixtures.advanceTime;
import static com.zimao.itemstacker.gametest.TestFixtures.endTick;
import static com.zimao.itemstacker.gametest.TestFixtures.named;
import static com.zimao.itemstacker.gametest.TestFixtures.newPlayer;
import static com.zimao.itemstacker.gametest.TestRunner.expect;

import com.mojang.authlib.GameProfile;
import com.zimao.itemstacker.stacking.Pile;
import java.util.UUID;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityEquipment;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

final class ItemPickupTests {
	static void run(ServerLevel level) {
		var player = newPlayer(level, "Pickup");
		checkEquipment(level, player);
		checkSequentialPickup(level, player);
		checkInventory(level);
	}

	private static void checkEquipment(ServerLevel world, ServerPlayer player) {
		var helmet = new ItemStack(Items.DIAMOND_HELMET);
		var first = new ItemEntity(world, 5, 90, 5, helmet.copy());
		var second = new ItemEntity(world, 6, 90, 5, helmet.copy());
		var damaged = new ItemEntity(world, 9, 90, 5, helmet.copy());
		damaged.getItem().setDamageValue(5);
		world.addFreshEntity(first);
		world.addFreshEntity(second);
		world.addFreshEntity(damaged);
		endTick(world);
		expect(first.isRemoved() && Pile.count(second) == 2 && second.getItem().getCount() == 1
				&& damaged.isAlive(), "single-slot equipment and different durability");

		var zombie = new Zombie(world);
		zombie.setCanPickUpLoot(true);
		zombie.setPos(second.position());
		zombie.aiStep();
		var rest = world.getEntitiesOfClass(ItemEntity.class, zombie.getBoundingBox().inflate(1));
		expect(zombie.getItemBySlot(EquipmentSlot.HEAD).is(Items.DIAMOND_HELMET)
				&& rest.size() == 1 && Pile.count(rest.getFirst()) == 1, "mob takes only one helmet");

		var boots = new ItemEntity(world, 4, 90, 4, new ItemStack(Items.IRON_BOOTS));
		Pile.setCount(boots, 3);
		player.getAbilities().instabuild = false;
		player.getInventory().clearContent();
		for (int i = 0; i < 3; i++) {
			advanceTime(world);
			if (i > 0) boots.tick();
			boots.playerTouch(player);
			if (player.getInventory().countItem(Items.IRON_BOOTS) != i + 1) throw new AssertionError("boot count");
		}
		expect(boots.isRemoved() && player.getInventory().countItem(Items.IRON_BOOTS) == 3
				&& player.getInventory().getItem(2).getCount() == 1, "equipment split into vanilla slots");
	}

	private static void checkSequentialPickup(ServerLevel world, ServerPlayer other) {
		var server = world.getServer();
		var profile = new GameProfile(UUID.randomUUID(), "Collector");
		var collector = new ServerPlayer(server, world, profile, ClientInformation.createDefault()) {
			@Override
			public void take(Entity item, int amount) {
				throw new AssertionError("Unexpected vanilla pickup animation");
			}
		};
		collector.setPos(0, 80, 0);
		collector.getAbilities().instabuild = false;
		var listener = new ServerGamePacketListenerImpl(server, new Connection(PacketFlow.SERVERBOUND),
				collector, CommonListenerCookie.createInitial(profile, false)) {
			int sounds;
			@Override
			public void send(Packet<?> packet) {
				if (packet instanceof ClientboundSoundPacket sound && sound.getSound().value() == SoundEvents.ITEM_PICKUP) {
					sounds++;
				}
			}
		};
		server.getPlayerList().getPlayers().add(collector);
		try {
			var logs = new ItemEntity(world, 0, 80, 0, new ItemStack(Items.OAK_LOG));
			var pearls = new ItemEntity(world, 0, 80, 0, new ItemStack(Items.ENDER_PEARL));
			var swords = new ItemEntity(world, 0, 80, 0, new ItemStack(Items.DIAMOND_SWORD));
			Pile.setCount(logs, 1000);
			Pile.setCount(pearls, 33);
			Pile.setCount(swords, 3);
			var inventory = collector.getInventory();
			for (int tick = 0; tick < 16; tick++) {
				advanceTime(world);
				for (var pile : new ItemEntity[] { logs, pearls, swords }) {
					if (!pile.isAlive()) continue;
					if (tick > 0) pile.tick();
					pile.playerTouch(collector);
					pile.playerTouch(other);
				}
				int pickups = tick + 1;
				if (listener.sounds != pickups + 2 * Math.min(pickups, 3)) {
					throw new AssertionError("pickup sounds at tick " + tick);
				}
				if (inventory.countItem(Items.OAK_LOG) != Math.min(1000, pickups * 64)
						|| inventory.countItem(Items.ENDER_PEARL) != Math.min(33, pickups * 16)
						|| inventory.countItem(Items.DIAMOND_SWORD) != Math.min(3, pickups)) {
					throw new AssertionError("parallel pickup at tick " + tick);
				}
			}
			expect(logs.isRemoved() && pearls.isRemoved() && swords.isRemoved(), "64/16/1 parallel pickup every tick");
			expect(listener.sounds == 16 + 3 + 3, "one sound per pickup and no take animation");

			for (int i = 0; i < 36; i++) inventory.setItem(i, new ItemStack(Items.OAK_LOG, 64));
			var normal = new ItemEntity(world, 0, 80, 0, new ItemStack(Items.OAK_LOG, 14));
			normal.playerTouch(collector);
			expect(Pile.count(normal) == 14 && listener.sounds == 22, "full inventory stays silent");
			inventory.clearContent();
			normal.setTarget(other.getUUID());
			normal.playerTouch(collector);
			expect(normal.isAlive() && listener.sounds == 22, "target prevents unrelated pickup");
			normal.setTarget(collector.getUUID());
			normal.playerTouch(collector);
			expect(normal.isRemoved() && listener.sounds == 23 && inventory.countItem(Items.OAK_LOG) == 14,
					"ordinary pile uses the same sound-only path");
		} finally {
			server.getPlayerList().getPlayers().remove(collector);
		}
	}

	private static void checkInventory(ServerLevel level) {
		class FailingInventory extends Inventory {
			int accepted;
			FailingInventory(ServerPlayer player) {
				super(player, new EntityEquipment());
			}
			@Override public boolean add(ItemStack batch) {
				if (accepted < 0) return super.add(batch);
				if (accepted > 0) super.add(batch.split(accepted));
				throw new IllegalStateException("test player inventory after " + accepted);
			}
		}
		var player = new ServerPlayer(level.getServer(), level, new GameProfile(UUID.randomUUID(), "Transfer"),
				ClientInformation.createDefault()) {
			final FailingInventory receiver = new FailingInventory(this);
			@Override public Inventory getInventory() {
				return receiver == null ? super.getInventory() : receiver;
			}
		};
		player.getAbilities().instabuild = false;
		var pile = named(level, "Logs", 0, 275, 0);
		Pile.setCount(pile, 130);
		var inventory = player.receiver;
		inventory.setItem(0, new ItemStack(Items.OAK_LOG, 17));
		pile.playerTouch(player);
		expect(Pile.count(pile) == 130 && !Pile.busy(pile), "failed player insert before write leaves pile intact");
		inventory.accepted = 4;
		pile.playerTouch(player);
		expect(Pile.count(pile) == 126 && inventory.countItem(Items.OAK_LOG) == 21,
				"failed player insert after four items debits four");
		pile.playerTouch(player);
		expect(Pile.count(pile) == 126, "recovered partial player insert starts pickup cooldown");
		advanceTime(level);
		inventory.accepted = 64;
		pile.playerTouch(player);
		expect(Pile.count(pile) == 62 && inventory.countItem(Items.OAK_LOG) == 85,
				"failed player insert after full stack debits once");
		advanceTime(level);
		inventory.accepted = -1;
		pile.playerTouch(player);
		expect(pile.isRemoved() && inventory.countItem(Items.OAK_LOG) == 147, "player pickup resumes with exact total");
	}
}
