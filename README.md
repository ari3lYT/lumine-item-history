**English** · [Русский](README.ru.md)

# Lumine Item History

A server-side Fabric mod that records the history and usage of individual tools, weapons and armor.

[![CI](https://github.com/ari3lYT/lumine-item-history/actions/workflows/ci.yml/badge.svg)](https://github.com/ari3lYT/lumine-item-history/actions/workflows/ci.yml) · [MIT](LICENSE)

## Behavior

- Records crafting, loot origins and work such as enchanting and smithing. Upgrading a tracked item keeps its history.
- Counts blocks mined, damage dealt and damage absorbed by each armor piece where applicable.
- Displays a summary in the item's tooltip and more detail through `/itemhistory` while holding it. Messages and tooltips are currently in Russian.
- Gives existing items a first recorded interaction. Counters persist across restarts in the overworld's saved data. Item identity and provenance travel with the item, but transferring it to another world does not transfer the world's counters.

## Quick start

**Minecraft Java 26.3 · Fabric Loader 0.19.5+ · Fabric API · Java 25**

Run `./gradlew build` and copy `build/libs/lumine-item-history-1.0.2+26.3.jar` and the matching Fabric API into the server's `mods/` directory. Clients can read the tooltip using ordinary Java item lore.

The server-side fixtures covered loot, crafting, smithing, combat, existing lore and persistence after restarting. Earlier Minecraft releases and Bedrock clients are unverified.
