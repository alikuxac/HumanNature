# Temperature & Moisture System

Rain and water make the player wet. Armor changes how quickly they get soaked or freeze, while nearby heat dries them and clears freezing. Values below use the default settings in Human Nature 0.5.0.

## Mechanics

### 1. Wetness Accumulation

The server updates `wetnessBuffer` (0.0 to 1.0) each tick.

| Exposure | Condition | Rate | Time to 100% |
| :--- | :--- | :--- | :--- |
| **Water Submersion** | `player.isInWater()` or `player.isUnderWater()` | +0.015 / tick | ~3.3s (67 ticks) |
| **Rain (Helmet Equipped)** | `level.isRainingAt(pos)` | +0.0025 / tick | 20.0s (400 ticks) |
| **Rain (No Helmet)** | `level.isRainingAt(pos)` with empty `HEAD` slot | +0.0050 / tick (2.0x) | 10.0s (200 ticks) |

#### Helmet Protection

An empty helmet slot doubles rain accumulation (2.0x). Any helmet or wearable in the `HEAD` slot prevents this penalty.

#### Insulating Armor

Items tagged `#humannature:insulating_armor` or `#minecraft:freeze_immune_wearables` reduce wetness accumulation up to 65%. Each equipped piece grants a 16.25% reduction:
$$\text{Reduction} = \text{equippedPieces} \times 16.25\%$$
Full insulating armor extends rain soaking time from 20 seconds to ~57 seconds. Custom modpack gear can be added via the `#humannature:insulating_armor` item tag.

#### Freezing in Armor

Armor affects how quickly the player freezes:
- **Leather Armor** (`#humannature:insulating_armor` / `#minecraft:freeze_immune_wearables`): Cuts hypothermia freeze tick rate by $15\%$ per piece (up to $60\%$, `LEATHER_INSULATION_FREEZE_REDUCTION`).
- **Metallic Armor** (`#c:metallic_items` / `#humannature:metallic_items`): Increases cold conduction by $+12.5\%$ per piece (up to $+50\%$, `METALLIC_ARMOR_COLD_CONDUCTION_MULTIPLIER`) when wet or in cold biomes (`coldEnoughToSnow` or base temperature $< 0.15$).

### 2. Heat Sources, Drying & Core Body Temperature

#### Core Body Temperature

`PlayerTemperatureData` stores core temperature between $25.0^\circ\text{C}$ and $45.0^\circ\text{C}$, with a baseline of $37.0^\circ\text{C}$. It is saved across reconnects and resets to $37.0^\circ\text{C}$ on respawn.

#### Heat Sources

Temperature and toxin decay use the same heat-source rules. Temperature checks a box around the player's block position: `heatSourceRadius` blocks horizontally (3 by default), with vertical reach capped at 2 blocks.

- **Campfires**: Block tagged `#minecraft:campfires` with `lit=true`.
- **Furnaces**: Furnace, blast furnace, or smoker with `lit=true`.
- **Lava**: Lava source or flowing blocks (`Blocks.LAVA` or fluid tag `#minecraft:lava`).
- **Fire**: Fire and Soul Fire (`Blocks.FIRE`, `Blocks.SOUL_FIRE`).
- **Magma Blocks**: `Blocks.MAGMA_BLOCK`.
- **Farmer's Delight Stoves**: Optional `farmersdelight:stove` entry in `#humannature:lit_heat_sources`, requiring `lit=true`.
- **Datapack Sources**: `#humannature:lit_heat_sources` requires a `lit` property set to true. `#humannature:heat_sources` accepts blocks without that property, but rejects `lit=false`.
- **Direct Burning**: `player.isOnFire()` or `player.isInLava()`.

Nearby block-state changes can take up to 20 ticks to affect the cached result. Moving to another block or reloading datapacks refreshes it sooner. The scan skips unloaded chunks. Toxins keep their own smaller range and work independently of temperature settings. See [Shared Heat Sources](HEAT_SOURCES.md) for datapack examples and cache rules.

#### Drying & Thawing

- **Heat Drying**: Drains `wetnessBuffer` at ~0.004 / tick (12.5 seconds to dry 100%).
- **Rapid Thaw**: Decrements vanilla `ticksFrozen` by 10 ticks per tick (5x natural thaw rate).
- **Sound**: Plays `SoundEvents.FIRE_EXTINGUISH` every 35 ticks while drying or thawing near heat.
- **Air Drying**: Sheltered players out of rain and water dry passively at 0.0005 / tick (~100s for full drying).

### 3. Hot Stews & Internal Warming

Eating hot stew (`Mushroom Stew`, `Rabbit Stew`, `Beetroot Soup`, `Suspicious Stew`, or items tagged `#c:foods/soups`, `#c:soups` or `#humannature:hot_stews`):
- Cuts `wetnessBuffer` by 50% immediately.
- Clears all `ticksFrozen` (`player.setTicksFrozen(0)`).
- Grants `Internal Warming` for 80 seconds (1600 ticks).
- Blocks freeze accumulation while exposed to rain during the buff duration.

Normal item use and confirmed block servings both apply these effects through the [consumption accessor](API.md#3-consumption-iconsumptionaccessor). The block adapter supplies the serving item.

### 4. Hypothermia, Freezing Penalties & Heat Stress

#### Hypothermia & Freezing

When `wetnessBuffer` reaches 1.0 (100% soaked) away from heat sources, hypothermia accumulates vanilla `ticksFrozen` (+3 per tick, capped at `ticksRequiredToFreeze + 80`). Metallic armor amplifies this rate in cold environments.

Once `ticksFrozen` reaches 60% of `ticksRequiredToFreeze` (84/140 ticks by default):
- **Mining Fatigue I**: Applied continuously while hypothermic.
- **Physical Penalties**: -35% attack speed (`Attributes.ATTACK_SPEED`) and -1.0 block interaction range (`Attributes.BLOCK_INTERACTION_RANGE`).
- **Camera Tremor**: High-frequency screen shivering on client (`enableShiveringCamera`).
- **Cold Stumble**: Periodic stumble every 15 to 20 seconds while walking on ground (brief `Slowness I` and freeze sound).
- **Core Temp Drop**: Severe prolonged freezing steadily drains core temperature below $35.0^\circ\text{C}$.

Penalties clear as soon as `ticksFrozen` drops below 60%.

#### Heavy-Load Heat Stress & Hyperthermia

Moving while `OVERBURDENED` (weight ratio $\ge 0.85$) in hot biomes (Nether, Badlands, Desert, or biome temperature $\ge 1.5$):
- Core temperature rises by $+0.0015^\circ\text{C}$/tick (`HEAT_STRESS_TEMP_RISE_RATE`), faster if wearing metallic armor.
- Stamina drains at $+0.10$ exertion/tick (`HEAT_STRESS_EXERTION_DRAIN`), accelerating muscle failure.
- **Heat Exhaustion** ($> 39.5^\circ\text{C}$): Continuous `Slowness I` and panting audio (`SoundEvents.PLAYER_BREATH`).
- **Lethal Hyperthermia** ($> 42.0^\circ\text{C}$): Deals 1.0 dry-out damage and plays hurt audio every 40 ticks (`HEAT_STRESS_DAMAGE_INTERVAL_TICKS`).
- Core temperature cools toward $37.0^\circ\text{C}$ when resting, unburdened, or in water.

### 5. HUD & Diagnostics

#### HUD Modes

- **`ENVIRONMENT` Mode**: Shows `[HUD Mode]: ENVIRONMENT` on switch, then `Wetness: X% | Temp: Normal/Chilly/Freezing` in the action bar when wet, cold, or buffed. Hides when dry and warm.
- **`COMBINED` Mode**: Shows a wetness bar and `Temperature: %s (%s)` (e.g. `Temperature: 37.0°C (Normal)`), colored by temperature tier.
- **`OFF` / `PHYSIOLOGY` / `INJURY` / `WEIGHT`**: Hides temperature lines.

#### Auto-Hide HUD (`ClientConfig.AUTO_HIDE_HEALTHY_HUD`)

With this option enabled, the temperature display hides when all of these are true:
- `wetnessBuffer <= 0.0f`
- `ticksFrozen <= 0`
- `coreTemperature` is stable between $36.5^\circ\text{C}$ and $37.5^\circ\text{C}$
- No active hypothermia debuff, internal warming buff, or nearby heat source

#### Diagnostic Screen (`H` Key)

- The overview lists active warnings: `Wetness: Damp/Soaked`, `Freezing`, `Heat Exhaustion`, `Hyperthermia`, `Internal Warming`.
- Temperature and wetness rows show exact values and current stages.
- Supports 7 languages: `en_us`, `vi_vn`, `zh_cn`, `ru_ru`, `es_es`, `pt_br`, `de_de`.

### 6. Configuration Options

#### Server (`humannature-server.toml`)

`enableTemperature` under `[general]` enables body temperature and climate effects (default: `true`).

Core thresholds and rate scaling under `[temperature]`:

| Setting | Type | Default | Description |
| :--- | :--- | :--- | :--- |
| `temperatureChangeRateMultiplier` | Double | `1.0` (0.1–10.0) | Global multiplier for temperature change rates, wetness accumulation, and heating/cooling speed. |
| `hypothermiaThreshold` | Double | `0.60` (0.1–1.0) | Fraction of max freeze ticks required to trigger hypothermia physical penalties and shivering (60%). |
| `heatExhaustionThreshold` | Double | `39.5` (37.5–43.0) | Core body temperature (°C) triggering heat exhaustion debuffs (panting, slowness). |
| `heatDamageThreshold` | Double | `42.0` (39.0–45.0) | Core body temperature (°C) triggering periodic lethal hyperthermia damage. |
| `enableWetnessAccumulation` | Boolean | `true` | Accumulate wetness from rain and water. |
| `wetnessRainAccumulationRate` | Double | `0.0025` | Wetness added per tick in rain before modifiers. |
| `wetnessWaterAccumulationRate` | Double | `0.015` | Wetness added per tick in water before modifiers. |
| `wetnessNoHelmetMultiplier` | Double | `2.0` | Rain accumulation multiplier without a helmet. |
| `wetnessFreezeImmuneReduction` | Double | `0.65` | Full-set insulating armor wetness reduction. |
| `enableHeatRewarming` | Boolean | `true` | Enable temperature's nearby-heat query, drying and thawing. |
| `heatSourceRadius` | Double | `3.0` (1.0–10.0) | Horizontal scan radius, rounded to a whole block. |
| `heatDryingTimeSeconds` | Double | `12.5` | Time to dry full wetness at a rate multiplier of 1.0. |
| `heatThawMultiplier` | Double | `5.0` | Thawing rate multiplier. |
| `enableHypothermia` | Boolean | `true` | Enable hypothermia mechanics. |
| `internalWarmingDurationTicks` | Integer | `1600` | Hot stew buff duration. |
| `hypothermiaMiningFatigue` | Boolean | `true` | Apply Mining Fatigue during hypothermia. |
| `hypothermiaAttackSpeedPenalty` | Double | `0.35` | Attack speed reduction during hypothermia. |
| `hypothermiaInteractionRangePenalty` | Double | `1.0` | Block interaction range removed during hypothermia. |

`temperatureChangeRateMultiplier` scales the temperature, wetness, drying and thawing rates. Armor freeze modifiers (60% insulation and +50% metallic conduction) and heavy-load heat-stress constants remain in code. The heat-damage interval is 40 ticks.

#### Client (`humannature-client.toml`)

`enableShiveringCamera` belongs under `[camera]`; the other keys below belong under `[hud]`.

| Setting | Type | Default | Description |
| :--- | :--- | :--- | :--- |
| `enableShiveringCamera` | Boolean | `true` | Shivering screen tremor during hypothermia. |
| `showActionBarEnvironmentCues` | Boolean | `true` | Environmental action bar warnings in ENVIRONMENT mode. |
| `autoHideHealthyHud` | Boolean | `false` | Automatically suppress HUD rendering when the player is completely healthy. |
| `defaultHudMode` | String | `"COMBINED"` | Initial HUD mode (`OFF`, `PHYSIOLOGY`, `ENVIRONMENT`, `INJURY`, `WEIGHT`, `COMBINED`). |
