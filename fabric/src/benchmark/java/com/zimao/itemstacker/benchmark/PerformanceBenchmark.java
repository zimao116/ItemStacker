package com.zimao.itemstacker.benchmark;

import com.sun.management.ThreadMXBean;
import com.zimao.itemstacker.stacking.MergeManager;
import com.zimao.itemstacker.stacking.Pile;
import com.zimao.itemstacker.testsupport.TestServer;
import java.io.PrintWriter;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.locks.LockSupport;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackTemplate;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.phys.AABB;

public final class PerformanceBenchmark {
	private static final ThreadMXBean METRICS = metrics();
	private enum Case { SAME, UNIQUE, CONTAINERS }

	private PerformanceBenchmark() {}

	private static ThreadMXBean metrics() {
		if (!(ManagementFactory.getThreadMXBean() instanceof ThreadMXBean bean)
				|| !bean.isThreadAllocatedMemorySupported() || !bean.isCurrentThreadCpuTimeSupported()) {
			throw new IllegalStateException("Benchmark requires per-thread CPU and allocation counters");
		}
		if (!bean.isThreadAllocatedMemoryEnabled()) bean.setThreadAllocatedMemoryEnabled(true);
		if (!bean.isThreadCpuTimeEnabled()) bean.setThreadCpuTimeEnabled(true);
		return bean;
	}

	public static void run() throws Exception {
		TestServer.run(PerformanceBenchmark::measureAll);
		System.out.println("ItemStacker benchmark passed");
	}

	private static void measureAll(ServerLevel level) throws Exception {
		if (Boolean.getBoolean("itemstacker.ticksOnly")) {
			measureTicks(level);
			return;
		}
		try (var out = new PrintWriter(Files.newBufferedWriter(Path.of("results.csv")))) {
			out.println("case,entities,run,merge_ms,thread_cpu_ms,allocated_bytes,items_after,piles_after");
			for (int i = 0; i < 4; i++) {
				for (var mode : Case.values()) measure(level, mode, 500, 0, out);
			}
			for (int n : new int[]{100, 1000, 5000, 10000}) {
				for (var mode : Case.values()) {
					for (int i = 1; i <= 3; i++) measure(level, mode, n, i, out);
					System.out.println("Verified " + mode + " x " + n);
				}
			}
			if (out.checkError()) throw new AssertionError("CSV write failed");
		}
		measureTicks(level);
	}

	private static ItemStack sample(Case mode, int index) {
		if (mode == Case.CONTAINERS) {
			var content = new ItemStack(Items.DIAMOND, index / 2 % 50 + 1);
			if (index % 2 == 0) {
				var box = new ItemStack(Items.SHULKER_BOX);
				box.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(content)));
				return box;
			}
			var bag = new ItemStack(Items.BUNDLE);
			bag.set(DataComponents.BUNDLE_CONTENTS, new BundleContents(List.of(ItemStackTemplate.fromNonEmptyStack(content))));
			return bag;
		}
		var log = new ItemStack(Items.OAK_LOG);
		if (mode == Case.UNIQUE) log.set(DataComponents.CUSTOM_NAME, Component.literal("Log " + index));
		return log;
	}

	private static ItemEntity[] spawn(ServerLevel level, Case mode, int n) {
		var items = new ItemEntity[n];
		for (int i = 0; i < n; i++) {
			var drop = new ItemEntity(level, 4.5 + i % 8, 180, 4.5 + i / 8 % 8, sample(mode, i), 0, 0, 0);
			drop.setNoGravity(true);
			if (!level.addFreshEntity(drop)) throw new AssertionError("spawn " + i);
			items[i] = drop;
		}
		return items;
	}

	private static void measure(ServerLevel level, Case mode, int n, int run, PrintWriter out) {
		var items = spawn(level, mode, n);
		long bytes = METRICS.getCurrentThreadAllocatedBytes();
		long cpu = METRICS.getCurrentThreadCpuTime();
		long start = System.nanoTime();
		MergeManager.flush(level);
		long elapsed = System.nanoTime() - start;
		cpu = METRICS.getCurrentThreadCpuTime() - cpu;
		bytes = METRICS.getCurrentThreadAllocatedBytes() - bytes;
		int groups = switch (mode) { case SAME -> 1; case UNIQUE -> n; case CONTAINERS -> 100; };
		int total = 0, alive = 0;
		for (int i = 0; i < n; i++) {
			var item = items[i];
			if (item.isAlive() != (i >= n - groups)) throw new AssertionError("wrong anchor " + mode + " " + i);
			if (!item.isAlive()) continue;
			if (Pile.count(item) != n / groups || !ItemStack.isSameItemSameComponents(item.getItem(), sample(mode, i))) {
				throw new AssertionError("wrong contents " + mode + " " + i);
			}
			total += Pile.count(item);
			alive++;
			Pile.setCount(item, 0);
		}
		if (total != n || alive != groups || !level.getEntitiesOfClass(ItemEntity.class,
				new AABB(0, 170, 0, 16, 190, 16), ItemEntity::isAlive).isEmpty()) {
			throw new AssertionError("incorrect total or unexpected extra drops");
		}
		if (run > 0) {
			out.printf(Locale.ROOT, "%s,%d,%d,%.4f,%.4f,%d,%d,%d%n", mode, n, run, elapsed / 1e6, cpu / 1e6, bytes, total, alive);
			out.flush();
		}
	}

	// Time a single test level, with a fresh burst every tick. No clients or network.
	private static void measureTicks(ServerLevel level) throws Exception {
		// No players are connected to hold the chunk while the level ticks.
		level.setChunkForced(0, 0, true);
		for (int i = 0; i < 5; i++) level.tick(() -> false);
		final int ticks = 60;
		long busy = 0, maximum = 0, start = 0, cpu = 0, bytes = 0;
		int slow = 0;
		for (int i = -10; i < ticks; i++) {
			if (i == 0) {
				cpu = METRICS.getCurrentThreadCpuTime();
				bytes = METRICS.getCurrentThreadAllocatedBytes();
				start = System.nanoTime();
			}
			long tick = System.nanoTime();
			var items = spawn(level, Case.UNIQUE, 1000);
			level.tick(() -> false);
			MergeManager.flush(level);
			for (var item : items) {
				if (Pile.count(item) != 1 || item.getAge() != 1 || level.getEntity(item.getId()) != item) {
					throw new AssertionError("tick " + i + " item age=" + item.getAge() + " count=" + Pile.count(item)
							+ " removal=" + item.getRemovalReason());
				}
				Pile.setCount(item, 0);
			}
			if (i < 0) continue;
			long elapsed = System.nanoTime() - tick;
			busy += elapsed;
			maximum = Math.max(maximum, elapsed);
			if (elapsed > 50_000_000L) slow++;
			long wait;
			while ((wait = start + (i + 1) * 50_000_000L - System.nanoTime()) > 0) LockSupport.parkNanos(wait);
		}
		long duration = System.nanoTime() - start;
		cpu = METRICS.getCurrentThreadCpuTime() - cpu;
		bytes = METRICS.getCurrentThreadAllocatedBytes() - bytes;
		String metrics = String.format(Locale.ROOT, "%d,%.3f,%.3f,%.3f,%d,%.3f,%d%n",
				ticks, busy / 1e6 / ticks, maximum / 1e6, ticks * 1e9 / duration, slow, cpu / 1e6 / ticks, bytes / ticks);
		String header = "ticks,mspt,max_ms,tps,over_50_ms,thread_cpu_ms_per_tick,allocated_bytes_per_tick\n";
		Files.writeString(Path.of("level.csv"), header + metrics);
		System.out.print(header + metrics);
	}
}
