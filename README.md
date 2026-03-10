# Cobblemon Dex Jade

A Forge mod for Minecraft 1.20.1 + Cobblemon that shows Pokédex catch and seen status badges in [Jade](https://www.curseforge.com/minecraft/mc-mods/jade) tooltips when you hover over a Pokémon in the world.

## Features

- **Caught badge**: Shows a Poké Ball icon when you've caught that species (checks party and all PC boxes).
- **Shiny badge**: Shows a Nether Star icon next to the caught badge if you've caught a shiny of that species.
- **Seen badge**: Shows a Spyglass icon when you've seen (battled) but not yet caught that species.
- Historical catches are tracked: even if you released the Pokémon, the badge persists if it was logged in your advancement data.
- Badges appear inline on the Jade name line for minimal HUD clutter.

## Requirements

| Dependency | Version |
|---|---|
| Minecraft | 1.20.1 |
| Forge | 47.4.16 |
| Cobblemon | 1.5.2+ |
| Jade | Compatible with 1.20.1 |

## Building from source

1. Clone the repo
2. Place `cobblemon-forge-1.5.2+1.20.1.jar` and the Jade jar in `libs/`
3. Run `./gradlew build` — the jar ends up in `poke/`

## License

MIT
