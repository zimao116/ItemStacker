package checks;

import com.mojang.authlib.GameProfile;
import com.zimao.itemstacker.mixin.ItemAccess;
import com.zimao.itemstacker.stacking.Pile;
import java.io.File;
import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.impl.registry.sync.trackers.vanilla.BlockInitTracker;
import net.fabricmc.loader.impl.game.minecraft.Hooks;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestServer;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.packs.repository.ServerPacksSource;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.entity.vehicle.minecart.MinecartHopper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.entity.PersistentEntitySectionManager;
import net.minecraft.world.level.storage.LevelStorageSource;
import net.minecraft.world.level.storage.ServerLevelData;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;

public final class PileChecks {
	private static ServerLevel world;

	public static void run() throws Exception {
		SharedConstants.tryDetectVersion();
		Bootstrap.bootStrap();
		Hooks.startServer(new File("."), null);
		BuiltInRegistries.bootStrap();
		BlockInitTracker.postFreeze();

		var save = LevelStorageSource.createDefault(Path.of("saves")).createAccess("check-" + UUID.randomUUID());
		var server = GameTestServer.create(Thread.currentThread(), save,
				ServerPacksSource.createPackRepository(save), Optional.empty(), false, 1);
		var init = GameTestServer.class.getDeclaredMethod("initServer");
		init.setAccessible(true);
		init.invoke(server);
		world = server.overworld();

		// No connected player is present to activate chunks in this test level.
		var field = ServerLevel.class.getDeclaredField("entityManager");
		field.setAccessible(true);
		var manager = (PersistentEntitySectionManager<?>) field.get(world);
		for (int x = -1; x <= 1; x++) {
			for (int z = -1; z <= 1; z++) {
				world.getChunk(x, z);
				manager.updateChunkStatus(new ChunkPos(x, z), FullChunkStatus.ENTITY_TICKING);
			}
		}
		if (Boolean.getBoolean("itemstacker.benchmark")) {
			PileBenchmark.run(world);
			return;
		}
		var player = new ServerPlayer(server, world, new GameProfile(UUID.randomUUID(), "Tester"),
				ClientInformation.createDefault());
		checkMergeAndTransfers(player);
		checkVirtualPile(player);
		checkMovement();
		checkEquipment(player);
		checkSequentialPickup(server, player);
		SafetyChecks.run(world, player);
		new Phase52Checks(world, player).run();
		Phase53Checks.run(world);
		System.out.println("ItemStacker checks passed");
	}

	private static ItemEntity drop(int x, int y, int z, int count, int age, String name) {
		ItemStack stack = new ItemStack(Items.OAK_LOG, count);
		if (name != null) stack.set(DataComponents.CUSTOM_NAME, Component.literal(name));
		ItemEntity item = new ItemEntity(world, x + 0.5, 80 + y, z + 0.5, stack, 0, 0, 0);
		((ItemAccess) item).itemstacker$setAge(age);
		if (!world.addFreshEntity(item)) throw new AssertionError("spawn");
		return item;
	}

	private static void endTick() {
		ServerTickEvents.END_LEVEL_TICK.invoker().onEndTick(world);
	}

	// GameTestServer runs these checks synchronously. Entity.tick alone does not
	// advance the shared clock seen by players touching the same pile.
	static void advanceTime() {
		((ServerLevelData) world.getLevelData()).setGameTime(world.getGameTime() + 1);
	}

	private static void checkMergeAndTransfers(ServerPlayer player) {
		var a = drop(-8, -8, -8, 64, 100, null);
		var b = drop(8, 8, 8, 64, 20, null);
		var far = drop(9, 0, 0, 12, 22, null);
		var named = drop(0, 0, 0, 10, 20, "My Oak");
		var same = drop(1, 0, 1, 5, 10, "My Oak");
		var other = drop(0, 0, 1, 13, 20, "My Oak 2");
		var restricted = drop(0, 0, 0, 7, 20, null);
		restricted.setTarget(UUID.randomUUID());
		var anchor = drop(0, 0, 0, 2, 1, null);
		endTick();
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
		advanceTime();
		loaded.tick();
		loaded.playerTouch(player);
		expect(Pile.count(loaded) == 55 && inventory.countItem(Items.OAK_LOG) == 64, "one stack on next tick after partial pickup");
		loaded.playerTouch(player);
		expect(Pile.count(loaded) == 55, "remainder waits until next tick");
		advanceTime();
		loaded.tick();
		loaded.playerTouch(player);
		expect(loaded.isRemoved() && inventory.countItem(Items.OAK_LOG) == 119, "pickup remainder");
	}

	private static void checkVirtualPile(ServerPlayer player) {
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
		endTick();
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

	private static void checkMovement() {
		var moving = drop(0, 0, 3, 42, 10, "Moving");
		var stationary = drop(12, 0, 3, 3, 0, "Moving");
		endTick();
		moving.setPos(4.5, 80, 3.5);
		moving.tick();
		endTick();
		expect(moving.isRemoved() && Pile.count(stationary) == 45, "moving toward a younger drop");
	}

	private static void checkEquipment(ServerPlayer player) {
		var helmet = new ItemStack(Items.DIAMOND_HELMET);
		var first = new ItemEntity(world, 5, 90, 5, helmet.copy());
		var second = new ItemEntity(world, 6, 90, 5, helmet.copy());
		var damaged = new ItemEntity(world, 9, 90, 5, helmet.copy());
		damaged.getItem().setDamageValue(5);
		world.addFreshEntity(first);
		world.addFreshEntity(second);
		world.addFreshEntity(damaged);
		endTick();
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
			advanceTime();
			if (i > 0) boots.tick();
			boots.playerTouch(player);
			if (player.getInventory().countItem(Items.IRON_BOOTS) != i + 1) throw new AssertionError("boot count");
		}
		expect(boots.isRemoved() && player.getInventory().countItem(Items.IRON_BOOTS) == 3
				&& player.getInventory().getItem(2).getCount() == 1, "equipment split into vanilla slots");
	}

	private static void checkSequentialPickup(GameTestServer server, ServerPlayer other) {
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
		var logs = new ItemEntity(world, 0, 80, 0, new ItemStack(Items.OAK_LOG));
		var pearls = new ItemEntity(world, 0, 80, 0, new ItemStack(Items.ENDER_PEARL));
		var swords = new ItemEntity(world, 0, 80, 0, new ItemStack(Items.DIAMOND_SWORD));
		Pile.setCount(logs, 1000);
		Pile.setCount(pearls, 33);
		Pile.setCount(swords, 3);
		var inventory = collector.getInventory();
		for (int tick = 0; tick < 16; tick++) {
			advanceTime();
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
		server.getPlayerList().getPlayers().remove(collector);
	}

	private static void expect(boolean ok, String message) {
		if (!ok) throw new AssertionError(message);
		System.out.println("PASS " + message);
	}
}
