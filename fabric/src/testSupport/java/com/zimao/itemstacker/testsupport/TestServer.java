package com.zimao.itemstacker.testsupport;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import net.fabricmc.fabric.impl.registry.sync.trackers.vanilla.BlockInitTracker;
import net.fabricmc.loader.impl.game.minecraft.Hooks;
import net.minecraft.SharedConstants;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestServer;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.packs.repository.ServerPacksSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.entity.PersistentEntitySectionManager;
import net.minecraft.world.level.storage.LevelStorageSource;

public final class TestServer {
	private TestServer() {}

	@FunctionalInterface
	public interface Scenario {
		void run(ServerLevel level) throws Exception;
	}

	// Every invocation starts in a dedicated Gradle process with a fresh save.
	public static void run(Scenario scenario) throws Exception {
		SharedConstants.tryDetectVersion();
		Bootstrap.bootStrap();
		Hooks.startServer(new File("."), null);
		BuiltInRegistries.bootStrap();
		BlockInitTracker.postFreeze();

		Path root = Files.createDirectories(Path.of("saves"));
		var saves = LevelStorageSource.createDefault(root);
		String id = Files.createTempDirectory(root, "check-").getFileName().toString();
		try (var save = saves.createAccess(id)) {
			var server = GameTestServer.create(Thread.currentThread(), save,
					ServerPacksSource.createPackRepository(save), Optional.empty(), false, 1);
			try {
				initialize(server);
				scenario.run(server.overworld());
			} finally {
				server.close();
			}
		}
		// Only discard this invocation's world on success. Keep failures for diagnosis.
		try (var completed = saves.createAccess(id)) {
			completed.deleteLevel();
		}
	}

	// Keep the version-specific Minecraft internals out of the scenarios.
	private static void initialize(GameTestServer server) throws Exception {
		var init = GameTestServer.class.getDeclaredMethod("initServer");
		init.setAccessible(true);
		init.invoke(server);
		var world = server.overworld();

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
	}
}
