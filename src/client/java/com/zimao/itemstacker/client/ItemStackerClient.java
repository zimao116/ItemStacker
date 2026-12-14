package com.zimao.itemstacker.client;

import net.fabricmc.api.ClientModInitializer;

public class ItemStackerClient implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		// EntityRendererMixin handles dropped item labels without event registration.
	}
}
