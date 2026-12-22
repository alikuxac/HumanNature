# Physiology System

The physiology module handles sleep, stamina, digestion, nutrient reserves, stress and blood loss. Poison and Wither build up before they take effect. Values below use the default settings in Human Nature 0.5.0.

## Mechanics

### Sleep Deprivation & Fatigue

The server tracks consecutive awake ticks for survival and adventure players outside of bed. Every 24,000 ticks (one in-game day) adds 33.3% to the hidden `fatigue score`, reaching 100% (1.0) after 72,000 ticks (three in-game days). Sleeping in bed resets this counter.

| Awake Time | Server Ticks | Fatigue Score | Symptoms |
| :--- | :--- | :--- | :--- |
| **0 Days** | 0 | 0% | Rested |
| **1 Day** | 24,000 | 33.3% | Mild fatigue |
| **2 Days** | 48,000 | 66.7% | Moderate fatigue |
| **2.4 Days** | 57,600 | 80.0% | Severe fatigue (involuntary blinks start) |
| **3+ Days** | 72,000+ | 100.0% | Complete exhaustion (2x toxin vulnerability) |

#### Involuntary Darkness Blinks

At 80% fatigue, moving players trigger a 1-second (20-tick) Darkness blink every 300 to 800 ticks (15 to 40 seconds). Stationary players do not blink.

### Toxin Buildup (Poison & Wither)

Incoming `minecraft:poison` and `minecraft:wither` attacks add to a hidden 0–100% buildup gauge instead of applying immediate status effects. Other status effects apply normally.

#### Buildup Calculation

Each exposure adds buildup based on effect duration and amplifier, with a minimum of 25%:

$$\text{BaseValue} = \max(\text{baseHit}, \min(100, \text{durationFactor} \times \text{amplifierFactor}))$$

Exhaustion and physical injuries scale this base value:

$$\Delta\text{Buildup} = \text{BaseValue} \times \left(1.0 + \frac{\text{FatigueScore}}{100}\right) \times (\text{isFractured} \mathbin{?} 1.5 : 1.0)$$

- **Fatigue scaling**: Rested players take 1.0x buildup. Full sleep deprivation (100% fatigue) doubles incoming buildup (2.0x).
- **Fracture multiplier**: Any active bone fracture adds a 1.5x multiplier.
- **Combined vulnerability**: A player both fully exhausted and fractured accumulates toxins 3.0x faster.

#### Effect Trigger

At 100% buildup, Poison or Wither applies with the accumulated duration and amplifier. The gauge then resets to 0%.

#### Buildup Decay

After 80 ticks (4 seconds) without new toxin hits, buildup drains at 2.0% per second.

Resting (sleeping or crouching while still) or nearby heat triples decay to 6.0 percentage points per second. Heat and rest use the same multiplier; resting beside a fire still gives 3x decay. Nutrient bonuses apply afterward.

Heat includes lit campfires, furnaces, blast furnaces, smokers and Farmer's Delight stoves, plus fire, soul fire, lava, magma and tagged blocks. The toxin check covers two blocks horizontally, one below and two above. It works with the temperature module disabled. See [Shared Heat Sources](HEAT_SOURCES.md) for tags and cache timing.

#### Treatment Items

- **Milk Bucket**: Clears 100% of accumulated buildup.
- **Honey Bottle**: Reduces current buildup by 50%.

### Physical Exertion & Stamina

Physical actions drain stamina from a 0–100% capacity gauge. Reaching 100% exertion triggers muscle failure.

#### Exertion Triggers & Costs

- **Continuous Mining / Chopping**: Breaking blocks continuously adds 0.5% exertion per tick, triggering muscle failure at 10 seconds (200 ticks). Mining actions count at most once per tick.
- **Sprinting**: Adds 0.08% exertion per tick (~1.6% per second), depleting full stamina in ~60 seconds.
- **Consecutive Jumping**:
  - Base jump cost: 10.0% exertion per jump.
  - Bunny hopping: Jumps within 40 ticks (2 seconds) of each other increase cost by +1% per jump after the second jump, capping at +6% (10% on jumps 1–2, 11% on jump 3, up to 16% on jump 8).
  - 8 consecutive jumps guarantee 100% exertion and immediate muscle failure.
  - Jump threshold: Jumping requires at least 10% stamina (<90% exertion) and no active muscle failure. Otherwise, vertical jump velocity zeroes out and `generic.jump_strength` drops by 100%.
- **Attacking**: Swings add 4.0% exertion per hit.
- **Upstream Swimming**: Moving against fluid flow (`fluid.getFlow()`) adds 0.75% exertion per tick.
- **Heavy-Load Heat Stress**: Moving while overburdened ($\ge 85\%$ carry load) in hot biomes (Nether, Badlands, Desert) adds $+0.10\%$ exertion per tick, accelerating stamina depletion alongside rising core body temperature.

#### Muscle Failure Threshold

At 100% exertion:
- **Attack Speed**: -50% (`generic.attack_speed`).
- **Mining Speed**: -50% block break speed.
- **Sprinting**: Stops sprinting and prevents it from restarting.
- **Jumping**: Sets vertical jump velocity to zero and applies a -100% modifier to `generic.jump_strength`.

#### Stamina Recovery

- **Stationary Rest**: Standing still on ground (`!isMoving && onGround`) without mining or jumping for 3.5 seconds (70 ticks) restores full stamina and clears muscle failure.
- **Walking Decay**: Moving without sprinting or muscle failure clears exertion at 0.2% per tick (4.0% per second).

### Swimming Cramps

#### Triggers & Consequences

- **Trigger**: Swimming or diving continuously for more than 30 seconds (600 ticks) triggers a leg cramp.
- **Speed Penalty**: Reduces horizontal swimming speed by 40%.
- **Audio Feedback**: Plays water struggle and pain sounds.

#### Recovery

- Move onto dry ground (`!isInWater && onGround`) or enter a vehicle.
- Resting on land or in a boat for 3 seconds (60 ticks) clears the cramp.

### Digestion & Overeating

#### Digestion Buffer

Half the food's hunger points, rounded up, and 30% of its saturation apply immediately. The remaining hunger and saturation enter the digestion buffer. Digestion absorbs 1 buffered hunger point and proportional saturation every 1.5 seconds (30 ticks).

For item use, Nature captures the original stack, food properties, hunger and saturation when use starts. A block adapter captures them immediately before eating a serving. Both routes apply the same consumption effects once. A full hunger bar ($\ge 20$) in that snapshot counts as overeating. Addons that feed the player from a block must use the [consumption accessor](API.md#3-consumption-iconsumptionaccessor).

#### Overeating & Vomit Reflex

- Eating with a full stomach causes:
  - **1st–2nd overeat**: Triggers hiccup/burp audio and a -15% movement slowdown.
  - **3rd consecutive overeat**: Triggers the vomit reflex. The player drops regurgitated food items, loses 5 hunger points (down to a minimum of 10), clears buffered digestion, and receives `Nausea` for 2 seconds.

An addon can exempt one confirmed serving from the new overeating count and penalty. This requires `physiology.enableAddonOvereatingExemptions = true` and a matching addon policy. The exemption leaves earlier counters and penalties in place. Nutrients, digestion and food responses still apply. Nature supplies the policy API; an addon must register the effect check, such as a Nourishment check.

#### Indigestion and Food Responses

Without an addon override, each serving changes the indigestion gauge (0–100) as follows:

| Serving | Indigestion points |
| --- | --- |
| Rotten flesh | +45 |
| Raw chicken | +40 |
| Raw beef, porkchop, mutton, rabbit or poisonous potato | +25 |
| Milk bucket | -100 |
| Honey bottle | -30 |

- At $\ge 50\%$ indigestion, the player gets stomach cramps and rumbling, with increased hunger drain (+0.025 exhaustion/tick).
- Indigestion decays at 1% every 40 ticks (2 seconds), tracked by a dedicated per-player counter.

Addons can register a food-response provider to replace the indigestion change and blood-recovery boost for a serving. Nutrient gains still come from food datapacks and the nutrition event. See [Food Responses](API.md#food-responses-and-natural-blood-recovery).

#### Nutrient Reserves

Calcium, carbohydrates and vitamins each range from 0 to 100. A serving adds its food datapack gains immediately, independently of the digestion buffer. Each reserve loses 1 point every 600 ticks (30 seconds).

| Reserve | Bonus at 100 points |
| --- | --- |
| Calcium | 25% faster fracture healing, +2 safe-fall blocks, 25% less fall damage |
| Carbohydrates | Exertion capacity rises from 100 to 150 |
| Vitamins | 50% less cold buildup, 2x toxin decay |

Bonuses scale with the reserve level. Empty reserves give no bonus. Configure them under `[physiology.nutrition]`. Food gains use [nutrition datapacks](API.md#food-datapacks-041), and [JEI](JEI.md) can display their values.

#### Osteogenesis Buff

Consuming Milk, Bone Broth, or `#humannature:calcium_foods` grants **Osteogenesis** for 3 minutes (3,600 ticks):
- **Healing speed**: Splinted fractures heal $2.0\times$ faster (`ServerConfig.CALCIUM_HEALING_MULTIPLIER`), stacking with the splint tier multiplier.
- **Instant reduction**: Eating calcium food with a splinted fracture immediately cuts remaining healing time by $35\%-50\%$.
- **Requirement**: Fractures must be splinted to receive this bonus.

#### Health Regeneration While Injured

- Active bone fractures cancel passive food-based health regeneration (`amount <= 1.0F`).
- Healing potions, golden apples, regeneration beacons, and resting/crouching recovery still work.

### Panic & Stress

#### Deep Underground Claustrophobia

- **Trigger**: Spending more than 5 seconds (100 ticks) at $Y < 0$ in absolute darkness (0 lux).
- **Symptoms**: Heart rate increases (+45 BPM), heartbeat audio plays, and ambient sounds are muffled.
- **Aim Tremor**: Drawing a bow or crossbow while panicking shakes the camera (~4.5–9.6 Hz, ~1.35° pitch/yaw displacement).

#### Calming Down

- Panic drops immediately and heart rate normalizes when:
  1. Holding a light-emitting item (torch, lantern, soul lantern) in either hand.
  2. Standing in ambient light (> 0 lux) or near any lit block.
  3. Standing within 8 blocks of an active Jukebox playing music.
  4. Staying within 10 blocks of an owned tamed pet (wolf, cat, parrot).

### Pain Shock & Adrenaline Surge

#### Adrenaline Surge

- **Trigger**: Sustaining a severe Tier 2 bone fracture (both legs broken from high falls, or severe torso trauma).
- For 4 seconds (80 ticks), adrenaline:
  - Temporarily suppresses the -85% limping penalty.
  - Grants +35% movement speed and restores sprinting.
  - Spikes heart rate to 170–190+ BPM (+60 BPM surge).

#### Pain Shock & Collapse

- When the 4-second surge ends:
  - Screen goes dark (`Darkness` and `Blindness` for 1.5–2s).
  - Muscle failure begins (100% exertion, 0 stamina).
  - Tier 2 injury penalties return in the same tick.

### Blood Volume & Bleeding

Players start with 5,000 ml of blood and receive an ABO/Rh blood type on first spawn.

#### Blood Volume & Hypovolemic Shock

Below 5,000 ml, maximum health falls in proportion to blood volume, down to 4.0 HP (2 hearts):

$$\text{MaxHealthTarget} = \max\left(4.0, 20.0 \times \frac{\text{BloodVolume}}{5000}\right)$$

Active bleeding or blood volume below 70% (3,500 ml) blocks natural food health regeneration. Potion effects (Regeneration, Instant Health) bypass this restriction.

Blood loss symptoms depend on the volume remaining:

| Blood Volume | Fraction | Shock State & Symptoms |
| :--- | :--- | :--- |
| **5,000 ml** | 100% | Normal circulation. |
| **< 4,000 ml** | < 80% | Tachycardia. Heartbeat audio plays every 25 ticks with pitch scaling from 1.0 to 1.5. Stamina drain doubles. |
| **< 3,000 ml** | < 60% | Hypoxic vision. Darkness effect applies continuously (tunnel vision and desaturation). |
| **< 2,000 ml** | < 40% | Circulatory collapse and syncope. Forces Darkness, Blindness, and Slowness IV; cancels sprinting. |
| **0 ml** | 0% | The player dies immediately. |

#### Bleeding Rates

Bleeding rate depends on injury severity:

| Tier | Bleed Rate | Cause | Clotting / Resolution |
| :--- | :--- | :--- | :--- |
| **Tier 1 (Minor)** | 2 ml/s | Physical damage $\ge 2.0$ HP (excluding freeze and magic). | Clots automatically after 35 seconds (700 ticks), or treated with bandages/tourniquets. |
| **Tier 2 (Arterial)** | 20 ml/s | Severe limb trauma or Tier 2 double leg fractures. | Does not clot naturally. Spawns redstone drip particles every 8 ticks. Requires medical intervention. |
| **Tier 3 (Massive)** | 40 ml/s | Critical open trauma. | Does not clot naturally. Requires immediate medical intervention. |

#### Bandages & Tourniquets

Use bandages or a makeshift tourniquet to stop bleeding:

- **Cloth Bandage** (`humannature:cloth_bandage`):
  - Stacks to 16.
  - Takes 1.5 seconds (30 ticks) to apply, with a brushing animation and wool particles.
  - Clears Tier 1 bleeding without side effects.
  - Stops Tier 2 arterial bleeding and applies Slowness I for 5 seconds (100 ticks).
  - Hold right-click in the air to treat yourself, or aim at another player to treat them.
  - Crafted shapelessly from 2 Wool (yields 4) or 4 String (yields 2).

- **Emergency Tourniquet (Makeshift)**:
  - Consumes 1 Leather or 1 String from the hand on right-click.
  - Instantly stops active bleeding of any tier.
  - Applies Slowness II and Mining Fatigue I for 8 seconds (160 ticks).
  - Can be applied to oneself (right-click in air) or to a teammate (interact while targeting player).

#### Blood Regeneration & Nutrition

When not bleeding and with hunger $\ge 18$ (9 drumsticks), blood replenishes naturally:
- **Baseline recovery**: +1 ml/tick (+20 ml/s).
- **Nutritional boost**: Eating Beef, Cooked Beef, or drinking Bone Broth grants a 60-second (1,200 ticks) boost, increasing recovery to 3 ml/tick (+60 ml/s).
- **Milk hydration**: Drinking a Milk Bucket instantly restores 500 ml of blood.

The meat/broth boost is granted only when the player has at least 18 hunger and is not bleeding. The timer refreshes to the longer of its remaining duration and the new grant; repeated servings do not add time or multiply recovery again. It saves on a grant and logout, counts down during blood-system ticks, and resets on death or respawn.

Addon food responses and `grantBloodRecoveryBoost` use the same timer, capped at `ServerConfig.BLOOD_MEAT_BOOST_DURATION_TICKS` (1,200 by default) and an absolute 72,000 ticks. The API operation changes the timer only. The normal blood tick rechecks hunger and bleeding before restoring blood.

### Blood Transfusions

Blood Bags (`humannature:blood_bag`) store the donor's blood type and volume. Empty bags stack to 16; filled bags have stack size 1.

#### Bag Capacity & Transfer Limits

- **Capacity**: 1,000 ml maximum.
- **Transfer step**: 500 ml per extraction or transfusion.
- **Safe extraction floor**: Donors must have $> 3,500$ ml blood. Extraction attempts at or below 3,500 ml fail to prevent donor collapse.
- **Extraction cost**: Drawing blood inflicts 1.0 HP generic needle damage and plays bottle fill audio.
- **Type locking**: A bag containing blood only accepts additional blood of the exact same ABO/Rh type.

#### Controls

| Action | Input Target | Mouse Interaction | Result |
| :--- | :--- | :--- | :--- |
| **Self Draw** | Air | Right-click (empty/partial bag) | Channels 1.5s (30 ticks, bow aim pose). Extracts 500 ml from self into bag. |
| **Self Transfuse** | Air | Shift + Right-click (filled bag) | Transfuses stored blood into self. Returns empty bag. |
| **Teammate Transfuse** | Teammate | Right-click (filled bag) | Transfuses stored blood into target player. Returns empty bag. |
| **Teammate Draw** | Teammate | Shift + Right-click (empty/partial bag) | Extracts 500 ml from target player into bag. |

#### ABO/Rh Blood Types & Compatibility

Every player is assigned one of 8 blood types on spawn:

| Recipient Type | Compatible Donor Blood Types |
| :--- | :--- |
| **O-** | O- only |
| **O+** | O-, O+ |
| **A-** | O-, A- |
| **A+** | O-, O+, A-, A+ |
| **B-** | O-, B- |
| **B+** | O-, O+, B-, B+ |
| **AB-** | O-, A-, B-, AB- |
| **AB+** | Universal Recipient (accepts all types) |

`O-` is the Universal Donor and can donate to all types.

#### Incompatible Transfusions

Incompatible blood causes:
- Sets toxin buildup to 100% (`POISON` type), triggering the poison effect immediately.
- Inflicts 6.0 magic damage directly to the recipient.
- Applies Nausea II for 15 seconds (300 ticks), Slowness III for 15 seconds (300 ticks), and Blindness I for 5 seconds (100 ticks).

### HUD & Diagnostic Screen

#### HUD Modes

The HUD has six modes:
- `OFF`: Hides the overlay.
- `PHYSIOLOGY`: Displays fatigue, toxicity, heart rate, stamina, and digestion.
- `ENVIRONMENT`: Displays wetness and temperature in the action bar or compact readout.
- `INJURY`: Displays active trauma, fractures, and limb penalties.
- `WEIGHT`: Displays detailed weight, encumbrance bar, and capacity buffs.
- `COMBINED`: Shows all active stats:
  - `Fatigue`: `Fatigue: %s (%s %s)` (colored awake duration, status tag, and percentage).
  - `Toxicity`: `Toxicity: %s (%s)` (buildup and active status).
  - `Heart`: `Heart: %s (%s)` (colored BPM and heart rate status).
  - `Stamina`: `Stamina: %s (%s)` (percentage and muscle/cramp condition).
  - `Digestion`: `Digestion: %s` (Active, Resting, or Hungry).
  - `Temperature`: `Temperature: %s (%s)` (core temp and climate tier).
  - `Weight`: `Weight: %s/%skg (%s %s)` (current/max load and encumbrance tier).

#### Auto-Hide Healthy HUD (`ClientConfig.AUTO_HIDE_HEALTHY_HUD`)

Hides the overlay when all of these conditions are met:
- Rested (`fatigueScore <= 0.0f`), no toxins (`toxinBuildup <= 0.0f`), and full stamina (`exertionScore <= 0.0f`).
- No active muscle failure, cramps, panic, or adrenaline surge.
- Normal temperature, light/normal encumbrance, and no limb injuries.

#### Temporary HUD Indicators

- **Stamina Crosshair Arc**: When stamina drops below 100%, a radial arc renders right of the crosshair (radius 19–23 px, angle -55° to +55°). Fades out over 1.5 seconds once stamina reaches 100%.
  - **Colors**: `#FFD23F` (yellow, normal), `#FF7043` (orange, < 25%), pulsing `#FF0000` (red, muscle failure), `#00E5FF` (cyan, swimming cramp).
- **Toxin Buildup Bar**: When toxin buildup exceeds 0%, renders a horizontal bar above the hotbar (green for Poison, purple for Wither).

#### Body Diagnostics Screen (`H` Key)

The diagnostic screen shows:
- Clickable body regions with fracture, injury severity, and splint status.
- Heart rate, fatigue, muscle status, and digestion buffer.
- Press `E` (the Inventory key) to return to the player inventory.
- Text in 7 locales (`en_us`, `vi_vn`, `zh_cn`, `ru_ru`, `es_es`, `pt_br`, `de_de`).

### Sleep, Death & Disconnects

- **Sleeping through the night**: Sleeping in a bed for at least 90 ticks resets awake ticks, fatigue, exertion, and cramps to 0.
- **Death & respawn**: Resets awake ticks, fatigue score, active toxin buildup, eruption flags, muscle failure, cramps and the blood-recovery boost. Invalidates pending consumption tokens and cached heat results.
- **Disconnect**: Saves blood data, including the boost timer, and invalidates pending consumption tokens and cached heat results.
- **Datapack reload**: Replaces food nutrition entries and invalidates pending consumption tokens and all cached heat results.

## Configuration

### Server (`humannature-server.toml`)

Set `enablePhysiology = true` under `[general]` to enable the module. The tables below list registered TOML keys for both loaders.

Sleep and toxins, under `[physiology]`:

| Key | Default | Effect |
| --- | --- | --- |
| `enableSleepDeprivation` | `true` | Track awake time and fatigue. |
| `sleepDeprivationFullFatigueTicks` | `72000` | Awake ticks to reach full fatigue; range 20–720000. |
| `sleepFatigueBlinkThreshold` | `0.80` | Fatigue fraction at which blinks begin. |
| `sleepFatigueBlinkMinIntervalTicks` | `300` | Minimum ticks between blinks. |
| `sleepFatigueBlinkMaxIntervalTicks` | `800` | Maximum ticks between blinks. |
| `enableToxinBuildup` | `true` | Accumulate Poison and Wither before applying them. |
| `toxinBaseBuildupPerHit` | `25.0` | Minimum buildup points per exposure. |
| `toxinDecayDelayTicks` | `80` | Delay after exposure before decay starts. |
| `toxinDecayRatePerSecond` | `2.0` | Buildup points removed per second. |
| `toxinRestingHeatDecayMultiplier` | `3.0` | One multiplier for rest or nearby heat. |
| `enableToxinFatigueScaling` | `true` | Increase buildup with fatigue. |
| `toxinFractureBuildupMultiplier` | `1.5` | Buildup multiplier while fractured. |

Stamina and swimming, also under `[physiology]`:

| Key | Default | Effect |
| --- | --- | --- |
| `enablePhysicalExertion` | `true` | Enable exertion and muscle failure. |
| `exertionContinuousMiningTicks` | `200` | Continuous mining ticks to muscle failure. |
| `exertionRestRecoveryTicks` | `70` | Idle ticks on the ground for full recovery. |
| `exertionAttackSpeedPenalty` | `0.50` | Attack speed reduction during muscle failure. |
| `exertionMiningSpeedPenalty` | `0.50` | Mining speed reduction during muscle failure. |
| `exertionSprintDrainPerTick` | `0.08` | Exertion points added per sprinting tick. |
| `enableSwimmingCramps` | `true` | Enable cramps during prolonged swimming. |
| `swimmingCrampThresholdTicks` | `600` | Swimming ticks before a cramp. |
| `swimmingCrampSpeedPenalty` | `0.40` | Horizontal swim speed reduction. |
| `swimmingCrampRecoveryTicks` | `60` | Rest ticks on land or in a vehicle to clear a cramp. |

Digestion and stress, also under `[physiology]`:

| Key | Default | Effect |
| --- | --- | --- |
| `enableDigestionWindow` | `true` | Buffer part of the food's hunger and saturation. |
| `digestionIntervalTicks` | `30` | Ticks between digestion steps. |
| `enableOvereatingReflex` | `true` | Enable overeating counts, slowing and vomiting. |
| `enableAddonOvereatingExemptions` | `true` | Allow registered addon policies to exempt one serving. |
| `enableIndigestion` | `true` | Apply food-response indigestion changes and cramps. |
| `enableCalciumHealing` | `true` | Enable the Osteogenesis food buff. |
| `calciumHealingMultiplier` | `2.0` | Healing multiplier while the calcium buff applies. |
| `enableClaustrophobiaPanic` | `true` | Enable panic in dark caves below Y=0. |
| `panicThresholdTicks` | `100` | Ticks in darkness before panic. |
| `enableAdrenalineSurge` | `true` | Enable the surge after severe fractures. |
| `adrenalineSurgeDurationTicks` | `80` | Surge duration. |

Nutrient settings belong under `[physiology.nutrition]`:

| Key | Default | Effect |
| --- | --- | --- |
| `enableNutrientReserves` | `true` | Track reserves and apply their bonuses. |
| `nutrientDepletionIntervalTicks` | `600` | Ticks between depletion steps. |
| `nutrientDepletionAmount` | `1` | Points removed from each reserve per step. |
| `nutritionCalciumKnittingBonus` | `0.25` | Fracture healing bonus at full calcium. |
| `nutritionCalciumFallBonusBlocks` | `2.0` | Extra safe-fall blocks at full calcium. |
| `nutritionCalciumFallDamageReduction` | `0.25` | Fall damage reduction at full calcium. |
| `nutritionCarbsStaminaBonus` | `50.0` | Extra exertion capacity at full carbohydrates. |
| `nutritionVitaminColdReduction` | `0.50` | Cold buildup reduction at full vitamins. |
| `nutritionVitaminToxinBonus` | `1.0` | Added toxin-decay multiplier at full vitamins; 1.0 gives 2x decay. |

Blood settings currently use `ServerConfig` defaults in code. Neither loader registers TOML keys for them in 0.5.0. The defaults are:

| Behavior | Default |
| --- | --- |
| Blood system, cloth bandages, blood bags and emergency tourniquets | Enabled |
| Blood sync delta | 25 ml |
| Natural recovery | 1 ml/tick while eligible |
| Milk restoration | 500 ml |
| Meat/broth recovery boost | 3x for 1200 ticks |
| Blood-loss maximum-health floor | 4 HP |
| Bleeding tiers 1 / 2 / 3 | 2 / 20 / 40 ml per second |
| Bandage numbness | 100 ticks |
| Tourniquet numbness | 160 ticks |
| Blood-bag capacity | 1000 ml |

The blood tick uses `BLOOD_REGEN_PER_TICK`; `BLOOD_NATURAL_REGEN_PER_SEC` does not control that recovery path.

### Client (`humannature-client.toml`)

HUD settings belong under `[hud]`:

| Key | Default | Effect |
| --- | --- | --- |
| `enableHudOverlay` | `true` | Show the status overlay. |
| `autoHideHealthyHud` | `false` | Hide the overlay while fully healthy. |
| `hudX`, `hudY` | `10`, `10` | Overlay position. |
| `enableToxinHudOverlay` | `true` | Show the transient toxin bar. |
| `enableStaminaHudOverlay` | `true` | Show the transient stamina indicator. |
| `enableSwappableHud` | `true` | Allow HUD mode cycling. |
| `defaultHudMode` | `"COMBINED"` | Initial mode; see HUD Modes above. |
| `swappableHudX`, `swappableHudY` | `10`, `10` | Swappable HUD position. |
| `showMetabolicDetails` | `true` | Show digestion, calcium healing and cramp details. |
| `showCardiacHud` | `true` | Show heart rate. |
| `enableBloodScreenEffects` | `true` | Enable blood-loss screen effects. |
| `bloodScreenEffectIntensity` | `1.0` | Blood screen-effect intensity, from 0 to 1. |
| `enableHeartbeatAudio` | `true` | Play heartbeat audio. |

Under `[camera]`, `enableCameraLimping = true` enables the camera wobble from fractured legs.
