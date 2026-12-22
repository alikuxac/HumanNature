# Shared Heat Sources

In Human Nature 0.5.0, temperature drying, thawing and toxin decay use the same heat-source
rules and cached scan. A lit Farmer's Delight stove can provide both benefits. Farmer's Delight
is optional.

Recognized sources are lit campfires (including `minecraft:campfires`), lit furnaces, blast furnaces
and smokers, fire, soul fire, lava (including lava fluid states), magma blocks and tagged blocks.
Light alone does not provide heat: glowstone, sea lanterns, redstone lamps and redstone ore
need a heat tag to qualify.

## Datapack Tags

| Block tag | Rule | Default |
| --- | --- | --- |
| `humannature:lit_heat_sources` | Must have `lit=true` | Optional `farmersdelight:stove` |
| `humannature:heat_sources` | Always hot unless it has `lit=false` | Empty |

For Minecraft 1.21.1, add lit sources to `data/humannature/tags/block/lit_heat_sources.json`
in a datapack. Nature's default file contains this optional entry:

```json
{
  "replace": false,
  "values": [
    { "id": "farmersdelight:stove", "required": false }
  ]
}
```

Add another block ID to `values` if that block has a `lit` property. For a source without
that property, use `data/humannature/tags/block/heat_sources.json`. Run `/reload` after
changing the datapack. A stove with `lit=false` provides neither benefit, even if it belongs
to both tags.

## Range and Configuration

Ranges start at the player's block position and include every block in the stated box.

| System | Horizontal reach | Vertical reach | Required settings |
| --- | --- | --- | --- |
| Temperature | Rounded `temperature.heatSourceRadius`, clamped to 1–10; default 3 | The same radius, capped at 2 blocks above and below | `general.enableTemperature` and `temperature.enableHeatRewarming` |
| Toxin decay | 2 blocks | 1 below to 2 above | `general.enablePhysiology` and `physiology.enableToxinBuildup` |

At horizontal distance three, a source can dry the player without boosting toxin decay.
Disabling temperature or heat rewarming leaves toxin heat checks enabled when their own
settings allow them. Burning or standing in lava gives each enabled system an immediate heat
result.

Resting or nearby heat applies `physiology.toxinRestingHeatDecayMultiplier` once (3x by
default). Resting beside heat still gives 3x. Vitamin bonuses apply afterward. Wetness,
freezing, drying and thawing keep their temperature-module rules.

## Scan Cache

Both systems share one scan covering their enabled ranges. At most 245 blocks are candidates
at the default temperature radius, or 2,205 at radius ten. The scan stops when it has found
heat for every enabled system. It skips unloaded chunks without reading or loading them.

Results last 20 game ticks. Moving to another block, changing dimension, changing the
effective radius or enabled heat checks, or moving the game clock backward forces the next
query to scan. Lighting or extinguishing a nearby source can take up to 20 ticks to appear.
Datapack reload clears all results; logout, death and respawn clear the player's result.
Server stop clears the cache.

The cache holds weak player keys. Values contain a block position, dimension key, range,
results and time. The client HUD uses a separate entry from the server player.
