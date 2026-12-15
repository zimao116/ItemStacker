package com.zimao.itemstacker.gametest;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;

// Fabric registrations are permanent. Keep one dispatcher and release captured test
// entities, players and simulated failures when the owning suite ends.
final class TestEvents {
	static ServerEntityEvents.AllowLoad allowLoad;
	static ServerEntityEvents.Load onLoad;
	static ServerEntityEvents.Unload onUnload;

	private TestEvents() {}

	static void register() {
		ServerEntityEvents.ALLOW_LOAD.register((entity, level, reason, fromDisk) ->
				allowLoad == null || allowLoad.onAllowLoad(entity, level, reason, fromDisk));
		ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
			if (onLoad != null) onLoad.onLoad(entity, level);
		});
		ServerEntityEvents.ENTITY_UNLOAD.register((entity, level) -> {
			if (onUnload != null) onUnload.onUnload(entity, level);
		});
	}

	static void reset() {
		allowLoad = null;
		onLoad = null;
		onUnload = null;
	}
}
