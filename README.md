# ItemStacker

![Java 25](https://img.shields.io/badge/Java-25-9554A0?style=flat-square)
[![LGPL-3.0-only](https://img.shields.io/badge/license-LGPL--3.0--only-E76F22?style=flat-square)](LICENSE)
![Fabric](https://img.shields.io/badge/loader-Fabric-0078D4?style=flat-square)
![Minecraft 26.3](https://img.shields.io/badge/Minecraft-26.3-43853D?style=flat-square)
[![Download on Modrinth](https://img.shields.io/badge/Download-Modrinth-1BD96A?style=flat-square&logo=modrinth&logoColor=white)](https://modrinth.com/mod/itemstacker)

ItemStacker merges matching dropped items into piles to reduce lag. [Changelog](docs/CHANGELOG.md)

[Download ItemStacker](https://modrinth.com/mod/itemstacker) and [Fabric API](https://modrinth.com/mod/fabric-api) for Minecraft 26.3. Place both JARs in your `mods` folder and launch with Fabric Loader 0.20.1 or newer.

> **Alpha** · Back up your world before testing. Pick up all piles before removing ItemStacker to avoid losing items.

## Item merging

Drop two stacks of 64 oak logs within eight blocks of each other and you'll see **▶ x128 Oak Log** above the newer drop. The pile keeps that drop's pickup delay and despawn timer.

The search extends eight blocks in every direction, including up and down. Items with different names or enchantments stay separate. Shulker boxes and bundles must also match in contents and order.

## Item pickup

You pick up at most one regular stack per pile each tick. With enough inventory space, the 128 logs take two ticks to collect. Swords come one at a time. Anything that doesn't fit stays on the ground.

## Building from source

The [common](common) module contains the shared game logic. The [fabric](fabric) module builds it into a single Fabric mod.

### Prerequisites

- Java Development Kit (JDK) 25
- Git

### Compiling

1. Clone the repository and navigate into the cloned repository.

   ```sh
   git clone https://github.com/zimao116/ItemStacker.git
   cd ItemStacker
   ```

2. From the project directory, build ItemStacker using the Gradle wrapper included in the repository.

   - Windows (PowerShell)

     ```powershell
     .\gradlew build
     ```

   - Linux/macOS

     ```sh
     sh ./gradlew build
     ```

3. The first build may take a few minutes while Gradle downloads the dependencies. Once the build finishes, you can find the compiled mod in `build/libs/`. Use the JAR ending in `-fabric.jar`.

The build runs the [server integration tests](docs/technical-notes.md#integration-tests) automatically.

## Reporting issues

[Open an issue](https://github.com/zimao116/ItemStacker/issues) to report a bug or suggest a feature. For bugs, include your Minecraft and ItemStacker versions, what you did, and what happened.

### FAQ

**Why can't I pick up a pile while more items are dropping?**

Each new drop that joins the pile can restart the pickup delay. Try pausing the flow of items for a moment.

**Can items merge through walls?**

Yes. Two matching drops can merge even if a wall separates them. See the [technical notes](docs/technical-notes.md) for details.

## License

ItemStacker is licensed under GNU LGPLv3, a free and open-source license. For more information, please see the [license file](https://github.com/zimao116/ItemStacker/blob/main/LICENSE).
