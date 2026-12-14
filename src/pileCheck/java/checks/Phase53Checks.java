package checks;

import com.mojang.authlib.GameProfile;
import com.zimao.itemstacker.stacking.MergeManager;
import com.zimao.itemstacker.stacking.Pile;
import java.util.UUID;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityEquipment;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

final class Phase53Checks {
	static void run(ServerLevel level) {
		checkIndex(level);
		checkRepeatedSearch(level);
		checkInventory(level);
	}

	private static void expect(boolean ok, String label) {
		if (!ok) throw new AssertionError(label);
		System.out.println("PASS " + label);
	}

	private static ItemEntity named(ServerLevel level, String name, int x, int y, int z) {
		var stack = new ItemStack(Items.OAK_LOG);
		stack.set(DataComponents.CUSTOM_NAME, Component.literal(name));
		var item = new ItemEntity(level, x + 0.5, y + 0.5, z + 0.5, stack, 0, 0, 0);
		if (!level.addFreshEntity(item)) throw new AssertionError("spawn failed");
		return item;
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
		PileChecks.advanceTime();
		inventory.accepted = 64;
		pile.playerTouch(player);
		expect(Pile.count(pile) == 62 && inventory.countItem(Items.OAK_LOG) == 85,
				"failed player insert after full stack debits once");
		PileChecks.advanceTime();
		inventory.accepted = -1;
		pile.playerTouch(player);
		expect(pile.isRemoved() && inventory.countItem(Items.OAK_LOG) == 147, "player pickup resumes with exact total");
	}
}
