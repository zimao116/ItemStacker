# ItemStacker

![Java 25](https://img.shields.io/badge/Java-25-9554A0?style=flat-square)
[![LGPL-3.0-only](https://img.shields.io/badge/license-LGPL--3.0--only-E76F22?style=flat-square)](LICENSE)
![Fabric](https://img.shields.io/badge/loader-Fabric-0078D4?style=flat-square)
![Minecraft 26.3](https://img.shields.io/badge/Minecraft-26.3-43853D?style=flat-square)
[![Download on Modrinth](https://img.shields.io/badge/Download-Modrinth-1BD96A?style=flat-square&logo=modrinth&logoColor=white)](https://modrinth.com/mod/itemstacker)

A Minecraft Fabric mod that merges nearby dropped items of the same type to reduce lag.

[Modrinth](https://modrinth.com/mod/itemstacker) · [Issues](https://github.com/zimao116/ItemStacker/issues)

## How it works

ItemStacker merges identical items within 8 blocks into a single pile at the newest drop's location. The total item count appears above the pile.

- Items with different names, enchantments or other components stay separate.
- Shulker boxes and bundles can stack when their contents and order match.
- You pick up one vanilla stack per pile each tick, as long as you have room.
- Pickup delays and despawn timers follow the most recently dropped item.

## Installation

ItemStacker requires [Fabric Loader](https://fabricmc.net/) 0.20.1 or newer and [Fabric API](https://modrinth.com/mod/fabric-api) for Minecraft 26.3.

Download [ItemStacker from Modrinth](https://modrinth.com/mod/itemstacker) and place both the ItemStacker and Fabric API JARs in your `mods` folder.

> **Alpha** · Back up your world before testing. Pick up all piles before removing ItemStacker to avoid losing items.

## Building from source

### Prerequisites

- Java Development Kit (JDK) 25
- Git

### Compiling

1. Clone the repository and open the project folder.

   ```sh
   git clone https://github.com/zimao116/ItemStacker.git
   cd ItemStacker
   ```

2. Run the Gradle wrapper for your platform.

   - Windows (PowerShell)

     ```powershell
     .\gradlew build
     ```

   - Linux/macOS

     ```sh
     sh ./gradlew build
     ```

3. Once the build finishes, look in `build/libs/` for the JAR ending in `-fabric.jar`.

## Reporting issues

Found a bug or have a suggestion? Feel free to [open an issue](https://github.com/zimao116/ItemStacker/issues).

## License

ItemStacker is licensed under GNU LGPLv3, a free and open-source license. For more information, please see the [license file](https://github.com/zimao116/ItemStacker/blob/main/LICENSE).
