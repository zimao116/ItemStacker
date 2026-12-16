# ItemStacker technical notes

[Back to ItemStacker](../README.md)

## How piles work

ItemStacker combines matching dropped items at the youngest drop. The client
shows the total above it, for example **▶ x288 Oak Log**. Minecraft controls
the position and viewing distance of the label.

- The area extends eight blocks in each direction on X, Y and Z (17×17×17).
  Walls do not block merging. Only loaded entities participate.
- Items must have identical components, including their custom names. Drops
  with different entity names or pickup restrictions stay separate.
- Filled Shulker Boxes and Bundles can merge when their color, name and other
  components match. Contents must have identical items, counts and components
  in the same Shulker Box slots or the same Bundle order. Players and hoppers
  collect one intact container at a time.
- When damage destroys a pile, each entry drops its contents multiplied
  by the number of containers. If another mod rejects a drop, the containers
  remain on the ground with only the contents that have yet to drop.
- Other filled containers stay separate.
- Eligible drops merge at the end of the current level tick. The youngest
  item entity survives with its original position, motion, age and pickup
  delay. Minecraft advances both timers. Ties go to the highest entity ID.
  An older drop moving into range does not restart either timer.
- For example, throwing 64 logs onto 100 ready logs creates one pile of 164.
  If the latest drop has a 40-tick pickup delay, players wait for that delay,
  then collect 64, 64 and 36 at ticks 40, 41 and 42. A stream of new drops
  can postpone pickup until the stream pauses.
- Already damaged drops stay separate. A healthy drop in fire, lava or a
  cactus can attract the entire pile, which can then take normal damage.
- The server stores extra units on the dropped entity. Inventory stacks keep
  their normal limits. Hoppers collect up to one normal stack per transfer
  and ignore pickup delays as in vanilla.
- A pile transfers at most one normal stack to players per world tick
  (0.05 seconds at 20 TPS). All players share this interval, which starts
  on a successful pickup and carries over when piles merge. Nearby piles and hopper
  transfers are independent. Only the amount that fits is removed.
- Minecraft handles despawn. For a normal drop in 26.3 this means 6,000
  active ticks (five minutes at 20 TPS) from the latest drop. An extended
  lifetime stays extended. Drops with unlimited lifetime or permanent pickup
  restrictions stay separate. Partial pickups and reloading do not extend
  the lifetime. Time pauses while the entity is not ticking.
- Each successful player pickup plays the vanilla sound without the flying
  item effect. Silent entities stay silent. A full inventory leaves items on
  the ground in both Survival and Creative.

## Installation

Use Minecraft Java Edition 26.3 with Fabric Loader 0.20.1 or later and Fabric API for 26.3.
For singleplayer, put the ItemStacker JAR in the client's `mods` folder.
For multiplayer, install it on the server for merging and pickup and on clients to show
the full count. A client alone cannot change drops on a remote server.

Back up your world before testing. Collect virtual piles before removing the
mod. Vanilla cannot restore the extra units stored by ItemStacker.

## Upgrading existing worlds

Piles saved by alpha.2.1 retain their full count, saved age and vanilla
pickup delay. The old per-batch timers are discarded on load. The next
merge with a newer drop adopts that drop's timers.

The server binds counts from older saves to the item and components present
when the pile loads. It cannot reconstruct an item that was already missing
or incorrectly changed in a previous save. Filled Shulker Boxes and Bundles remain piled.
Other filled containers unpack automatically, up to eight per pile per tick.
If another mod blocks a spawn, the remaining containers stay in the pile
and the server retries later.

While a pile holds extra items, direct slot replacements are blocked. Collect
the pile first if you need to edit the items. On a live, healthy pile, an
external collector that takes the visible stack and calls `discard()` leaves
the reserve behind. Cleanup mods using that same call will also remove only
the visible batch. Intentional kills, despawn and lethal damage still apply.
For custom collectors, use `Pile.transferOneStack` on the server thread,
return the unaccepted count and do not discard the entity afterwards.

If a hopper or player inventory throws during insertion, ItemStacker checks
how many matching items reached the inventory and subtracts that amount
from the pile. This assumes that the inventory reports its contents accurately.
Mods that hide or immediately forward items, mutate other slots during
callbacks, or bypass normal removal need separate tests.

## Project layout

- `common/src/main` contains merging, pickup, container handling, mixins and shared assets.
  `common/src/client` contains the label renderer mixin. Keep loader imports out of both.
- `ItemStackerCommon` handles item loading and exposes the active `platform/PileStorage`.
  The Fabric entry point registers events and installs `FabricPileStorage` for persistence
  and sync. Client mixins load through the client-only entry in `fabric.mod.json`.
- `fabric/src/gametest` contains server integration tests. `fabric/src/benchmark` measures
  performance separately. Both use the Fabric launcher and Minecraft server setup in
  `fabric/src/testSupport`. These sources ship in the source ZIP only.
- The loader compiles both modules together. Only the Fabric JAR goes in the mods folder.
  Keep the shared main and client directories separate when adding another loader.
  Implement `PileStorage` once per loader and install it before registering callbacks.
  Sync the extra count to clients, persist the template and last pickup on the server,
  and keep the four existing Fabric attachment IDs and codecs compatible with old saves.

## Development

Use JDK 25. In PowerShell, run these commands from the project directory.

- `.\gradlew.bat runClient` launches the development client.
- `.\gradlew gameTest` runs all seven suites against the packaged JAR. The existing
  `checkPiles` command still works. Gradle also runs the tests during `test`, `check`
  and `build`. To build a local JAR without running the server, use `.\gradlew assemble`.
- `.\gradlew gameTest -PgameTestSuite=pickup` runs just the pickup suite.
  Omit the property for a full build. A misspelled suite fails the task.
- `.\gradlew.bat benchmarkPiles` measures bursts of 100,
  1,000, 5,000 and 10,000 individual drops. The isolated test world and CSV
  results live under `build/pile-benchmark/`. The task checks counts, contents
  and surviving entities for identical logs, uniquely named logs and 100 types
  of filled boxes and bundles. Each size runs three times after warmup.
  `results.csv` times the merge pass alone. `level.csv` measures 60 paced ticks
  after 10 warmup ticks, including spawning, ticking and clearing 1,000 uniquely
  named items each tick. It excludes clients and network traffic. CPU time
  and allocated bytes cover the main thread only. Allocation is cumulative
  and does not measure peak memory usage. Use `-PticksOnly=true` to run the
  paced test separately, or `"-PpileBenchmarkJar=build/libs/<file>.jar"`
  to test a compatible older ItemStacker JAR.
- `.\gradlew.bat build` creates the release in `build/libs/`.
  Install the JAR without the `-sources` suffix.

### Integration tests

| Suite | Coverage |
| --- | --- |
| `merge` | Range, item names, movement, indexed searches and transfers |
| `pickup` | Stack limits, equipment, pickup sounds and inventory failures |
| `containers` | Shulker boxes, bundles, destruction and old saves |
| `safety` | Slot replacement, nested collection, removal and mob pickup |
| `timers` | Pickup delay, despawn, automation and legacy timer migration |
| `transfers` | Damage, external collectors, hopper failures and interrupted spills |
| `dense` | Large bursts, stationary piles, concurrent hopper access and interrupted merges |

Each invocation runs a fresh Minecraft GameTestServer in a separate JVM. A successful
run removes its own temporary world. Failed worlds remain in `build/pile-check/saves/`.
Failure scenarios intentionally throw inventory and entity callback exceptions.
Look for `ItemStacker checks passed` and a successful Gradle exit. The JUnit XML report
at `build/test-results/gameTest/TEST-ItemStacker.xml` lists each named assertion.
The runner stops at the first failure to avoid testing against invalid world state.

### Manual client check

To test, drop two full stacks of oak logs within eight blocks. Look for one
label with a yellow arrow, bold red x128 and a gray item name at the newer
drop. With two free slots, the first pickup should leave 64 on the ground.
The second pickup should clear the pile on the next tick.

## License

ItemStacker is licensed under the **GNU Lesser General Public License v3.0 only**
(`LGPL-3.0-only`). See [LICENSE](../LICENSE) for the LGPL, [COPYING](legal/COPYING)
for the incorporated GPL v3 terms and [NOTICE](legal/NOTICE) for attribution and warranty information.

When publishing a build, offer the matching `-source.zip` alongside the mod JAR
at no extra charge. Both files are created in `build/libs/`. The ZIP contains
the sources, resources, tests and Gradle build scripts. Extract it and run
`./gradlew build` or
`.\gradlew.bat build` with JDK 25 to rebuild the mod.
The project disables the configuration cache so Loom includes the client-only
entries in the JAR manifest on the first build.
The Gradle wrapper and other third-party materials retain their own licenses.
