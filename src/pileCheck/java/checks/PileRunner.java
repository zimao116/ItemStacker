package checks;

import net.fabricmc.api.EnvType;
import net.fabricmc.loader.impl.launch.knot.Knot;

public final class PileRunner {
	public static void main(String[] args) {
		try {
			// Load the checks through Fabric so the server classes have their mixins.
			ClassLoader loader = new Knot(EnvType.SERVER).init(new String[0]);
			Class.forName("checks.PileChecks", true, loader).getMethod("run").invoke(null);
		} catch (Throwable failure) {
			failure.printStackTrace();
			System.exit(1);
		}
		System.exit(0);
	}
}
