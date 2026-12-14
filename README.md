# ItemStacker

![Minecraft 26.3](https://img.shields.io/badge/Minecraft-26.3-43853D?style=flat-square)
![Fabric](https://img.shields.io/badge/loader-Fabric-0078D4?style=flat-square)
![Java 25](https://img.shields.io/badge/Java-25-9554A0?style=flat-square)
[![LGPL-3.0-only](https://img.shields.io/badge/license-LGPL--3.0--only-E76F22?style=flat-square)](LICENSE)
[![Download on Modrinth](https://img.shields.io/badge/Download-Modrinth-1BD96A?style=flat-square&logo=modrinth&logoColor=white)](https://modrinth.com/mod/itemstacker)

ItemStacker merges nearby drops of the same item into one pile to reduce lag.

## How it works

Drop two stacks of oak logs within eight blocks of each other and you'll see **▶ x128 Oak Log** above the newer drop. Pick them up and you'll get two stacks of 64, one per tick.

- The newest drop sets the pile's position, pickup delay, and despawn timer.
- Items with different names or enchantments stay separate.
- Shulker boxes and bundles can stack when their contents and order match.

## Installation

[Download ItemStacker](https://modrinth.com/mod/itemstacker) and [Fabric API](https://modrinth.com/mod/fabric-api) for Minecraft 26.3. Place both JARs in your `mods` folder and launch with Fabric Loader 0.20.1 or newer.

> **Alpha** · Back up your world before testing. Collect all piles before removing ItemStacker or you may lose items.

## Building from source

With JDK 25 installed, run the command for your platform from the project root.

| Platform | Command |
| --- | --- |
| Windows (PowerShell) | `.\gradlew.bat build --no-configuration-cache` |
| Linux / macOS | `sh ./gradlew build --no-configuration-cache` |

The built JAR is in `build/libs/`. [Technical notes and tests](https://github.com/zimao116/ItemStacker/blob/main/docs/technical-notes.md)

## Feedback

[Report a bug or suggest a feature](https://github.com/zimao116/ItemStacker/issues) · [Changelog](https://github.com/zimao116/ItemStacker/blob/main/CHANGELOG.md)

## License

ItemStacker is licensed under the [GNU LGPL v3.0 only](LICENSE). See [COPYING](legal/COPYING) and [NOTICE](NOTICE) for details.
