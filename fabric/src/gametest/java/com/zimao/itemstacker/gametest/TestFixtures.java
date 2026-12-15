package com.zimao.itemstacker.gametest;

import com.mojang.authlib.GameProfile;
import com.zimao.itemstacker.stacking.Pile;
import java.util.List;
import java.util.UUID;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackTemplate;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.storage.ServerLevelData;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.AABB;

final class TestFixtures {
	private TestFixtures() {}

	static ServerPlayer newPlayer(ServerLevel level, String name) {
		var player = new ServerPlayer(level.getServer(), level, new GameProfile(UUID.randomUUID(), name),
				ClientInformation.createDefault());
		player.getAbilities().instabuild = false;
		return player;
	}

	static void endTick(ServerLevel world) {
		ServerTickEvents.END_LEVEL_TICK.invoker().onEndTick(world);
	}

	// GameTestServer runs these checks synchronously. Entity.tick alone does not
	// advance the shared clock seen by players touching the same pile.
	static void advanceTime(ServerLevel world) {
		((ServerLevelData) world.getLevelData()).setGameTime(world.getGameTime() + 1);
	}

	static ItemEntity spawn(ServerLevel level, ItemStack stack, int y) {
		var item = new ItemEntity(level, 0, y, 0, stack.copy(), 0, 0, 0);
		if (!level.addFreshEntity(item)) throw new AssertionError("Spawn failed");
		return item;
	}

	static List<ItemEntity> nearby(ServerLevel level, int y) {
		return level.getEntitiesOfClass(ItemEntity.class, new AABB(-3, y - 2, -3, 3, y + 2, 3));
	}

	static ItemEntity reload(ServerLevel level, ItemEntity item) {
		var out = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, level.registryAccess());
		item.saveWithoutId(out);
		var loaded = new ItemEntity(level, 0, 0, 0, new ItemStack(Items.STONE));
		loaded.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), out.buildResult()));
		return loaded;
	}

	static ItemEntity named(ServerLevel level, String name, int x, int y, int z) {
		var stack = new ItemStack(Items.OAK_LOG);
		stack.set(DataComponents.CUSTOM_NAME, Component.literal(name));
		var item = new ItemEntity(level, x + 0.5, y + 0.5, z + 0.5, stack, 0, 0, 0);
		if (!level.addFreshEntity(item)) throw new AssertionError("spawn failed");
		return item;
	}

	static ItemEntity spawnPile(ServerLevel level, ItemStack stack, int y, int count) {
		var item = new ItemEntity(level, 22.5, y, 22.5, stack.copy(), 0, 0, 0);
		item.setNoGravity(true);
		Pile.setCount(item, count);
		if (!level.addFreshEntity(item)) throw new AssertionError("test spawn");
		return item;
	}

	static List<ItemEntity> nearbyPiles(ServerLevel level, int y) {
		return level.getEntitiesOfClass(ItemEntity.class, new AABB(19, y - 2, 19, 26, y + 2, 26));
	}

	static int total(ServerLevel level, Item type, int y) {
		return nearbyPiles(level, y).stream().filter(it -> it.getItem().is(type)).mapToInt(Pile::count).sum();
	}

	static ItemStack filled(Item type) {
		var stack = new ItemStack(type);
		var slots = List.of(new ItemStack(Items.DIAMOND, 7), new ItemStack(Items.EMERALD, 2));
		if (type == Items.SHULKER_BOX) stack.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(slots));
		else stack.set(DataComponents.BUNDLE_CONTENTS,
				new BundleContents(slots.stream().map(ItemStackTemplate::fromNonEmptyStack).toList()));
		return stack;
	}
}
