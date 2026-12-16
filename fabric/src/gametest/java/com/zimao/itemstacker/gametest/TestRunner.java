package com.zimao.itemstacker.gametest;

import com.zimao.itemstacker.stacking.MergeManager;
import com.zimao.itemstacker.testsupport.TestServer;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;
import net.minecraft.server.level.ServerLevel;

public final class TestRunner {
	private static final TestReport REPORT = new TestReport();

	private TestRunner() {}

	public static void run() throws Exception {
		Map<String, Consumer<ServerLevel>> suites = new LinkedHashMap<>();
		suites.put("merge", level -> new ItemMergeTests(level).run());
		suites.put("pickup", ItemPickupTests::run);
		suites.put("containers", ContainerTests::run);
		suites.put("safety", SafetyTests::run);
		suites.put("timers", level -> new ItemTimerTests(level).run());
		suites.put("transfers", level -> new TransferFailureTests(level).run());
		suites.put("dense", DenseMergeTests::run);

		String selected = System.getProperty("itemstacker.suite", "all");
		try {
			if (!selected.equals("all") && !suites.containsKey(selected)) {
				throw new IllegalArgumentException("Unknown suite '" + selected + "'. Choose all or " + suites.keySet());
			}
			TestServer.run(level -> {
				TestEvents.register();
				suites.forEach((name, tests) -> {
					if (!selected.equals("all") && !selected.equals(name)) return;
					REPORT.startSuite(name);
					try {
						tests.accept(level);
						REPORT.finishSuite();
					} finally {
						TestEvents.reset();
						MergeManager.clear(level);
					}
				});
			});
		} catch (Exception | Error failure) {
			REPORT.failure(failure);
			throw failure;
		} finally {
			REPORT.write();
		}
		System.out.println("ItemStacker checks passed (" + REPORT.count() + " assertions)");
	}

	static void expect(boolean ok, String label) {
		if (!ok) throw new AssertionError(label);
		REPORT.pass(label);
		System.out.println("PASS " + label);
	}
}
