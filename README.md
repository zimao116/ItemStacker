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

### Prerequisites

- Java Development Kit (JDK) 25
- Git

### Compiling

1. Clone the repository and open the project directory.

   ```sh
   git clone https://github.com/zimao116/ItemStacker.git
   cd ItemStacker
   ```

2. Run the Gradle wrapper for your platform.

   **Windows (PowerShell)**

   ```powershell
   .\gradlew.bat build --no-configuration-cache
   ```

   **Linux / macOS**

   ```sh
   sh ./gradlew build --no-configuration-cache
   ```

3. Open `build/libs/` and copy the JAR ending in `-fabric.jar` to your `mods` folder.

## Reporting issues

[Open an issue](https://github.com/zimao116/ItemStacker/issues) to report a bug or suggest a feature. For bugs, include your Minecraft and ItemStacker versions, what you did, and what happened.

### FAQ

**Why can't I pick up a pile while more items are dropping?**

Each new drop that joins the pile can restart the pickup delay. Try pausing the flow of items for a moment.

**Can items merge through walls?**

Yes. Two matching drops can merge even if a wall separates them. See the [technical notes](docs/technical-notes.md) for details.

## License

ItemStacker is licensed under the [GNU LGPL v3.0 only](LICENSE). See [COPYING](docs/legal/COPYING) and [NOTICE](docs/legal/NOTICE) for details.
