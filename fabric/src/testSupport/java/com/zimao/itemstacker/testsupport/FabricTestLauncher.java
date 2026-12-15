package com.zimao.itemstacker.testsupport;

import net.fabricmc.api.EnvType;
import net.fabricmc.loader.impl.launch.knot.Knot;

public final class FabricTestLauncher {
	public static void main(String[] args) {
		try {
			// Load the selected runner through Fabric so the server classes have their mixins.
			ClassLoader loader = new Knot(EnvType.SERVER).init(new String[0]);
			Class.forName(args[0], true, loader).getMethod("run").invoke(null);
		} catch (Throwable failure) {
			failure.printStackTrace();
			System.exit(1);
		}
		System.exit(0);
	}
}
