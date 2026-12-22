# Addon API & Events

Addon reference for Human Nature 0.5.0 on Minecraft 1.21.1 (Forge and NeoForge).
The consumption accessor requires 0.5.0. Food datapacks, nutrition events and JEI support
were introduced in 0.4.1.

## Dependency Setup

### JitPack

Add the JitPack repository and API dependency to your `build.gradle`:

```groovy
repositories {
    mavenCentral()
    maven { url = 'https://jitpack.io' }
}

dependencies {
    compileOnly "com.github.alikuxac.HumanNature:humannature-api:${humannature_version}"
}
```

## API Access

Access the API through `com.alikuxac.humannature.api.HumanNatureAPI`:

```java
import com.alikuxac.humannature.api.HumanNatureAPI;

if (HumanNatureAPI.isAvailable()) {
    HumanNatureAPI api = HumanNatureAPI.getInstance();
}
```

## Accessors

### 1. Injury (`IInjuryAccessor`)

Query and modify limb trauma and fractures across 6 body parts (`HEAD`, `TORSO`, `MAIN_ARM`, `OFF_ARM`, `LEFT_LEG`, `RIGHT_LEG`).

```java
import com.alikuxac.humannature.api.HumanNatureAPI;
import com.alikuxac.humannature.api.injury.LimbType;
import com.alikuxac.humannature.api.injury.InjuryTier;

var injury = HumanNatureAPI.getInstance().getInjury();

byte headSeverity = injury.getLimbSeverity(player, LimbType.HEAD);
injury.setLimbSeverity(player, LimbType.HEAD, 2);

boolean hasFracture = injury.hasFracture(player);
InjuryTier tier = injury.getFractureTier(player);

injury.treatLimb(player, LimbType.LEFT_LEG);
injury.clearInjuries(player);
```

#### Limb Splints (`SplintTier`)

`InjuryModule` and `SplintTier` belong to the runtime mod. This example requires that
dependency; the standalone API artifact does not contain these classes.

Read the active splint for a limb:

```java
import com.alikuxac.humannature.modules.injury.InjuryModule;
import com.alikuxac.humannature.item.SplintTier;

SplintTier splint = InjuryModule.getSplint(player.getUUID(), LimbType.LEFT_LEG);
boolean isSplinted = splint != null;
```

### 2. Nutrition & Physiology (`INutritionAccessor`)

Read and change nutrient reserves (clamped to 0–100), toxin buildup, and exertion.

```java
import com.alikuxac.humannature.api.HumanNatureAPI;

var nutrition = HumanNatureAPI.getInstance().getNutrition();

byte calcium = nutrition.getCalcium(player);
nutrition.modifyCalcium(player, 15);

byte carbs = nutrition.getCarbohydrates(player);
byte vitamins = nutrition.getVitamins(player);

float toxin = nutrition.getToxinBuildup(player);
float exertion = nutrition.getExertionScore(player);
```

#### Nutrient Reserves

Calcium, carbohydrates, and vitamins are stored as `byte` reserves (0–100) in the player's `HumanNatureNutrition` NBT. Consuming an item adds the gains defined by its server datapack entry:

| Reserve | Effect at full |
| :--- | :--- |
| Calcium | fracture healing +25%, safe fall +2 blocks, fall damage −25% |
| Carbohydrates | exertion cap 100 → 150 |
| Vitamins | cold buildup −50%, toxin decay ×2 |

Each reserve loses 1 point every 30 seconds by default (`nutrientDepletionIntervalTicks = 600`). An empty reserve disables its buff without causing damage or a debuff. Buff strength scales with the reserve level. Configure depletion and buff multipliers under `[physiology.nutrition]` in `humannature-server.toml`; food gains come from datapacks.

#### Food Datapacks (0.4.1)

For item `<namespace>:<path>`, use `data/<namespace>/humannature/nutrition/<path>.json`.
For example, `data/minecraft/humannature/nutrition/apple.json`:

```json
{
  "calcium": 0,
  "carbohydrates": 8,
  "vitamins": 20
}
```

All three fields are required integers from 0 to 100, representing reserve points gained per
consumption. The highest-priority pack's file replaces the whole entry; fields are not merged.
Use three zeros to disable gains for a food. Items without an entry give zero nutrients,
regardless of their tags. Invalid entries are logged and ignored, giving zero gains unless an
addon supplies values. `/reload` replaces the server's loaded entries, including removing stale ones.

Human Nature includes presets for vanilla foods consumed from the hand, milk, and bone broth.
Placed foods need a server adapter through the [consumption accessor](#3-consumption-iconsumptionaccessor).
One block serving uses the datapack entry for its serving item. The vanilla placed-cake route
has no adapter in Nature. These values balance gameplay. Addons and modpacks can define
entries for other item IDs using the same directory layout. These files change nutrient
reserves; vanilla hunger, saturation and food effects keep their own rules.

#### JEI Nutrition Category (0.4.1)

With JEI installed on the client, a food's Uses view includes a Nutrition category showing
calcium, carbohydrate and vitamin gains per consumption. Foods with three zero gains are
omitted. No nutrition text is added to normal item tooltips.

The category uses the server's datapack values, synchronized on login and `/reload`. Leaving
the server clears that data. Addon listeners that calculate consumption-specific overrides
are not evaluated for this preview. JEI is optional on both loaders; the declared minimum is
`19.21.0.247` for Minecraft `1.21.1`. See [JEI Support](JEI.md) for setup and compatibility details.

#### Custom Food Gains (0.4.1)

Register a `NutritionConsumptionEvent` listener during addon initialization. It runs on the
server before nutrients are added, for a captured item or confirmed block serving with a
nonempty stack, including items without nutrient tags. Both physiology and nutrient reserves must be enabled;
creative and spectator players are excluded.

Call `setValues(new NutritionValues(calcium, carbohydrates, vitamins))` to replace all three
gains for that consumption. Leave it uncalled to keep the datapack values, or pass `(0, 0, 0)` to
give no nutrients. Each gain and the resulting reserves are clamped to 0–100; negative gains
become zero. Null values are rejected.

For example, this listener gives apples 8 vitamins and no calcium or carbohydrates:

```java
import com.alikuxac.humannature.api.event.HumanNatureEvents;
import com.alikuxac.humannature.api.nutrition.NutritionValues;
import net.minecraft.world.item.Items;

HumanNatureEvents.registerNutritionConsumptionListener(event -> {
    if (event.getStack().is(Items.APPLE)) {
        event.setValues(new NutritionValues(0, 0, 8));
    }
});
```

| Method | Returns |
| :--- | :--- |
| `getPlayer()` | The consuming player. |
| `getStack()` | A copy of the consumed stack, including its data components. Editing it does not change the original. |
| `getContext()` | An `Optional<ConsumptionContext>` for core-owned consumption. Empty for events constructed with the legacy three-argument constructor. |
| `getDefaultValues()` | The food's datapack gains, or `(0, 0, 0)` if no entry exists. Listener replacements do not change this value. |
| `getValues()` | The replacement gains, or the defaults if no listener has replaced them. |
| `isOverridden()` | Whether a listener called `setValues()`, including with all zeros. |

Register each listener once. To remove one, keep its `Consumer<NutritionConsumptionEvent>`
reference and pass it to `unregisterNutritionConsumptionListener(listener)`. This event uses
`HumanNatureEvents` on both loaders; it has no native `@SubscribeEvent` wrapper.

Datapack gains are resolved before the hook, so addons can replace them without coordinating
listener order with Human Nature. If several addons replace the same food's gains, the last
replacement wins.

The core adds the final gains once, checks `max_nutrition`, and sends one `SyncNutritionPayload`,
even if the gains are zero. The advancement triggers only when consumption fills the last
reserve to 100. Ineligible consumptions skip the event, gains, advancement check and sync.
Supply values through the event; applying them again from a separate Finish listener would
count the food twice.

`INutritionAccessor` mutators only change stored data. They clamp reserves but do not check
gameplay eligibility, sync clients or award advancements. `Player` overloads delegate by UUID.
Call them from the server thread.

Human Delight supplies Farmer's Delight food values and tooltips.
Human Nature has no dependency on Human Delight or Farmer's Delight.

### 3. Consumption (`IConsumptionAccessor`)

#### Item and Block Consumption

Use `HumanNatureAPI.getInstance().getConsumption()` for a block that feeds the player directly.
One serving corresponds to one item. For example, one pie bite can use one matching slice item.
Stack count does not multiply gains. Represent a fractional portion with a matching serving item
and the food properties the block uses for that portion.

Nature owns normal item use from Start to Finish. Addons supply nutrients through the existing
`NutritionConsumptionEvent`; they must not report that item again through the block API, post an
extra nutrition event, or apply the same gains through an accessor. Each direct block route has one
adapter that owns its token. A token prevents repeated application of that action; creating two
tokens for the same bite violates the adapter contract.

`beginBlock(player, sourceId, position, serving, actualFood)` captures the state before eating.
Pass the `FoodProperties` the block will actually use. Passing null resolves food from the serving
and player using the loader: NeoForge uses `getFoodProperties(player)`, Forge uses its FOOD component.
Non-food consumables such as milk are supported. Requests require a live, eligible server player on
the server thread, a nonempty serving and valid food values. Preparation has no consumption effects.

Call `confirm(player, token)` in the same server tick only after the block has consumed a serving
successfully, for example after a validated change to its bites. A successful interaction result
alone does not prove consumption: taking a serving into inventory or cutting a slice is not eating.
Call `cancel(player, token)` for failure or cancellation. Nature trusts that confirmation from the
server adapter; it cannot infer success from hunger, which can stay unchanged when eating while full.

In this helper, `eatOneServing` runs the block's existing consumption logic and returns true
only after a bite was eaten:

```java
import com.alikuxac.humannature.api.HumanNatureAPI;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.ItemStack;
import java.util.function.BooleanSupplier;

static boolean consumeServing(Player player, BlockPos pos, ItemStack slice,
                              FoodProperties foodActuallyUsed, BooleanSupplier eatOneServing) {
    var api = HumanNatureAPI.getInstance().getConsumption();
    var preparation = api.beginBlock(player, ResourceLocation.parse("examplemod:pie"),
            pos, slice, foodActuallyUsed);
    boolean consumed = false;
    try {
        consumed = eatOneServing.getAsBoolean();
        if (consumed) preparation.token().ifPresent(token -> api.confirm(player, token));
        return consumed;
    } finally {
        if (!consumed) preparation.token().ifPresent(token -> api.cancel(player, token));
    }
}
```

Use this at the final eligible consumption branch. A rejected preparation must not cancel vanilla
interaction behavior. During an item use or a consumption callback, a new block request returns
`BUSY`; adapters must not queue that request or replay it after the action.

#### Food Responses and Natural Blood Recovery

Register providers once during addon initialization on either loader. Providers only resolve a
response; they must not change player data or call the consumption API recursively. Nature calls them
after successful consumption with the same snapshot used for nutrients and digestion.

```java
import com.alikuxac.humannature.api.consumption.FoodResponse;
import com.alikuxac.humannature.api.consumption.ConsumptionFeature;

var consumption = HumanNatureAPI.getInstance().getConsumption();
consumption.registerFoodResponseProvider(ResourceLocation.parse("examplemod:raw_food"), 100, context -> {
    var serving = context.getServing();
    if (serving.is(myRawFoodTag)) return new FoodResponse(25, 0);
    if (serving.is(mySoothingSoupTag)) return new FoodResponse(-30, 1200);
    return null;
});

if (consumption.isEnabled(ConsumptionFeature.BLOOD_RECOVERY)) {
    var result = consumption.grantBloodRecoveryBoost(player, ResourceLocation.parse("examplemod:recovery"), 1200);
}
```

The highest priority non-null, valid response wins. Equal priorities use ascending namespaced ID,
independent of registration order. Reusing an ID replaces that provider. Invalid responses and
exceptions abstain; with no match, vanilla raw meat risks, milk/honey relief and meat recovery remain
the fallback. A response replaces both fields, so return zero explicitly when that food should have
no response. Indigestion is clamped to -100..100 per serving; non-finite deltas and negative durations
are rejected. Each feature checks its own physiology configuration before changing data.

Recovery duration is clamped to `ServerConfig.BLOOD_MEAT_BOOST_DURATION_TICKS` (1,200 by
default) and an absolute 72,000 ticks. A boost
refreshes the existing timer using the maximum remaining duration; repeated calls and multiple
sources never add durations or multipliers. `grantBloodRecoveryBoost` requires a live survival or adventure server
player on its owning server thread, no bleeding, and at least 18 hunger. It returns `APPLIED`,
`REJECTED`, or `DISABLED`. It only refreshes the natural recovery timer.
The normal blood tick rechecks hunger and bleeding before regeneration and uses
`ServerConfig.BLOOD_MEAT_BOOST_MULTIPLIER` (3 by default). Blood ticks count down the timer
and recheck its cap. It saves immediately on a grant and on logout, and resets on death/respawn. Blood volume still
uses Nature's existing owner packet and diagnostic display; the private boost timer has no new
client packet or diagnostic field. Unregister providers with `unregisterFoodResponseProvider(id)`.
These blood settings are code defaults in 0.5.0; see [Blood Configuration](PHYSIOLOGY_SYSTEM.md#server-humannature-servertoml).

`ConsumptionFeature` exposes `NUTRIENTS`, `DIGESTION`, `OVEREATING`, `OVEREATING_EXEMPTION`,
`INDIGESTION`, and `BLOOD_RECOVERY`. Every query includes the parent physiology module. Disabling a
feature rejects its new effects.

#### One-Serving Overeating Exemptions

```java
var consumption = HumanNatureAPI.getInstance().getConsumption();
consumption.registerOvereatingPolicy(ResourceLocation.parse("examplemod:nourishment"),
        context -> context.getPlayer().hasEffect(myNourishmentEffect));
```

The addon supplies `myNourishmentEffect`. This policy
does not make an item edible while full. It runs only for a confirmed food serving whose snapshot
had at least 20 hunger, with physiology, overeating and `physiology.enableAddonOvereatingExemptions`
enabled. It works identically for normal item use and confirmed block consumption.

Policies combine with OR in a stable ID order. Exceptions abstain. Only the current serving's new
overeating count and penalty are skipped: previous counters, timestamps and speed penalties stay
intact. Nutrients, digestion, raw-food risk, relief and blood eligibility keep their usual behavior.
The exemption applies to that serving only. Registering the same ID replaces its policy;
use `unregisterOvereatingPolicy(id)` to remove it.

#### Confirmation Results and Context

| Result | Meaning |
| :--- | :--- |
| `PREPARED` | The preparation includes a token; no Nature effects have run. |
| `APPLIED` | The pipeline ran once under the current module configuration. |
| `DUPLICATE` | This token already reached the pipeline; no further effects run. |
| `CANCELLED` | The token was cancelled; it cannot be confirmed. |
| `BUSY` | The player already has a pending consumption or is inside its callback. |
| `REJECTED` | Invalid input, wrong owner/thread/side, expired token or invalidated lifecycle. |
| `DISABLED` | All participating parent modules are disabled. |

Confirmation claims the token before `Injury → Physiology → Temperature`, including the existing
nutrition event and its one sync. It does not call `FoodData.eat`, replay vanilla effects, shrink
items or create containers. Nature's digestion normalization can still adjust hunger/saturation.
Each subsystem respects its own parent module. Listener exceptions propagate as before; the token
stays used even if a listener throws after an earlier subsystem has changed state. There is no retry
or rollback of that partly applied action.

`ConsumptionContext` exposes the player, original stack, count-one serving, resolved food,
initial hunger/saturation, and `ConsumptionSource`. Stack getters return copies. Food properties
are a captured value and must be treated as read-only. Block sources carry the adapter ID, dimension
and an immutable position; item sources carry the hand and use `humannature:item_use`.
Item hunger/saturation snapshots retain the existing Start timing, so hunger changes during the
use animation do not refresh them. Block snapshots are captured immediately before the bite.

Stop, death, clone/respawn, logout, datapack reload and server stop invalidate pending contexts,
including when modules are disabled. Abandoned native uses and expired block preparations are
cleared on player tick. Tokens belong to the captured player entity, server and dimension and must
not be persisted, sent in packets or reused after a lifecycle change. Two separate valid servings
in one tick receive separate tokens and both apply.

### 4. Blood (`IBloodAccessor`)

Query and modify blood volume, ABO/Rh type, and active bleeding tier. Volume is clamped to 0–5,000 ml.

```java
import com.alikuxac.humannature.api.HumanNatureAPI;
import com.alikuxac.humannature.api.blood.BloodType;

var blood = HumanNatureAPI.getInstance().getBlood();

short ml = blood.getBloodVolume(player);
blood.modifyBloodVolume(player, -500);
BloodType type = blood.getBloodType(player);
blood.setBloodType(player, BloodType.O_POSITIVE);
byte bleedingTier = blood.getBleedingTier(player);
blood.setBleedingTier(player, (byte) 0);
```

Every method also accepts a `UUID` to address data by player ID.
For a temporary natural recovery boost, use
[`grantBloodRecoveryBoost`](#food-responses-and-natural-blood-recovery), which checks hunger,
bleeding, player eligibility and module settings before granting the timer.

### 5. Temperature (`ITemperatureAccessor`)

Read and write core body temperature, wetness buffer, and heat source proximity. Core temperature lives in `PlayerTemperatureData`, clamped to `[25.0°C, 45.0°C]` around a `37.0°C` baseline.

```java
import com.alikuxac.humannature.api.HumanNatureAPI;

var temp = HumanNatureAPI.getInstance().getTemperature();

float coreTemp = temp.getCoreTemperature(player);
temp.setCoreTemperature(player, 38.5f);
temp.modifyCoreTemperature(player, -0.5f);

boolean freezing = temp.isFreezing(player);
boolean overheating = temp.isOverheating(player);
boolean nearHeat = temp.isNearHeatSource(player);

float wetness = temp.getWetnessBuffer(player);
temp.setWetnessBuffer(player, 0.5f);
```

### 6. Weight & Encumbrance (`IWeightAccessor`)

Query current carried weight, max carrying capacity, and encumbrance tier.

```java
import com.alikuxac.humannature.api.HumanNatureAPI;
import com.alikuxac.humannature.api.weight.EncumbranceTier;

var weight = HumanNatureAPI.getInstance().getWeight();

float carried = weight.getCarriedWeight(player);
float max = weight.getMaxCapacity(player);
EncumbranceTier tier = weight.getEncumbranceTier(player);
boolean encumbered = weight.isEncumbered(player);
```

## Events

Events are sent through `HumanNatureEvents`. Injury, fracture, encumbrance and hypothermia events
also have native wrappers on `NeoForge.EVENT_BUS` or `MinecraftForge.EVENT_BUS`.
`NutritionConsumptionEvent` uses only the common functional bus on both loaders.

### Event Types

| Event | Cancellable | Modifiable Fields | Description |
| :--- | :--- | :--- | :--- |
| `LimbInjuryEvent` | Yes | `setSeverity(int)` | Fired before injury application to a specific limb. |
| `FractureEvent` | No | None | Fired when bone fracture starts or resolves. |
| `EncumbranceChangeEvent` | No | None | Fired when total weight transitions between encumbrance tiers. |
| `HypothermiaEvent` | Yes | None | Fired when severe cold trauma applies to a player. |
| `NutritionConsumptionEvent` | No (use zero gains) | `setValues(NutritionValues)` | Replaces all nutrient gains before a server consumption is applied. |

### Registering Without a Loader Dependency

Register listeners on `HumanNatureEvents`:

```java
import com.alikuxac.humannature.api.event.HumanNatureEvents;
import com.alikuxac.humannature.api.event.LimbInjuryEvent;
import com.alikuxac.humannature.api.injury.LimbType;

HumanNatureEvents.registerInjuryListener(event -> {
    if (event.getLimb() == LimbType.HEAD) {
        event.setCanceled(true);
    }
});
```

### Registering on the Loader Event Bus

Use the wrapper event class for the target loader. These classes require the runtime mod
dependency. Register each handler on that loader's game event bus.

#### NeoForge

```java
import net.neoforged.bus.api.SubscribeEvent;
import com.alikuxac.humannature.neoforge.event.NeoForgeHumanNatureEventBridge.NeoForgeLimbInjuryEvent;

@SubscribeEvent
public void onLimbInjury(NeoForgeLimbInjuryEvent event) {
    if (event.getSeverity() > 1) {
        event.setSeverity(1);
    }
}
```

#### Forge

```java
import net.minecraftforge.eventbus.api.SubscribeEvent;
import com.alikuxac.humannature.forge.event.ForgeHumanNatureEventBridge.ForgeHypothermiaEvent;

@SubscribeEvent
public void onHypothermia(ForgeHypothermiaEvent event) {
    event.setCanceled(true);
}
```

## KubeJS Integration

With KubeJS installed, server scripts can use the `HumanNature` binding:

```javascript
PlayerEvents.tick(event => {
    let player = event.player
    let severity = HumanNature.getLimbSeverity(player, 'HEAD')
    if (severity > 0) {
        HumanNature.modifyCalcium(player, 5)
    }
})
```

These helpers delegate to the accessors. Nutrient mutations change stored reserves only;
they do not sync the client or award advancements. Use a `NutritionConsumptionEvent`
listener for gains that should follow the normal food-consumption path.

## Enums & Formatting

| Enum | Translation Key Pattern | Style / Formatting | Description |
| :--- | :--- | :--- | :--- |
| `LimbType` | `humannature.limb.<name>` | `ChatFormatting` | Represents 6 tracked body parts (`HEAD`, `TORSO`, `MAIN_ARM`, etc.). |
| `EncumbranceTier` | `humannature.encumbrance.<name>` | Green, Yellow, Gold, Red | Carried weight load tier (`NORMAL`, `LIGHT`, `MEDIUM`, `OVERBURDENED`). |
| `TraumaSeverity` | `humannature.severity.<name>` | Gray, Gold, Dark Red | Injury degree (`NONE`, `SPRAIN`, `FRACTURE`). |
| `SplintTier` | `humannature.splint_tier.<name>` | Wood, Iron, Gold, Diamond, Netherite | Medical splint grade (`WOODEN`, `REINFORCED`, `GOLDEN`, `DIAMOND`, `NETHERITE`). |
| `ToxinType` | `humannature.toxin.<name>` | Dark Green, Dark Purple | Active poison or wither toxin accumulation. |
| `HudMode` | `humannature.hud_mode.<name>` | White, Aqua, Gold | HUD overlay display mode (`OFF`, `PHYSIOLOGY`, `ENVIRONMENT`, `INJURY`, `WEIGHT`, `COMBINED`). |

## Network Payloads

The loaders register these custom payloads:

| Payload ID | Direction | Purpose | Contents |
| :--- | :--- | :--- | :--- |
| `humannature:treat_limb` (`TreatLimbPayload`) | Client $\rightarrow$ Server | Requests a splint or bandage from the diagnostic screen. | `byte limbIndex`, `byte treatmentType` (0 = splint, 1 = bandage) |
| `humannature:sync_injury` (`SyncInjuryPayload`) | Server $\rightarrow$ Client | Updates the client's limb injuries and active splint tiers. | 6 limb severities + 6 limb splint tier indices |
| `humannature:sync_nutrition` (`SyncNutritionPayload`) | Server $\rightarrow$ Client | Updates the player's nutrient reserves. | 3 reserve bytes |
| `humannature:sync_food_nutrition` (`SyncFoodNutritionPayload`) | Server $\rightarrow$ Client | Sends food datapack values for client previews. | First/last batch flags and up to 256 item/value entries per packet |
| `humannature:sync_blood` (`SyncBloodPayload`) | Server $\rightarrow$ Client | Updates blood volume, type and bleeding. | `short bloodVolume`, `byte bloodTypeId`, `byte bleedingTier` |

Consumption tokens stay on the server. The blood-recovery timer has no client payload.

## Data Tags

Tags for datapacks and modpacks:

| Tag | Target | Purpose |
| :--- | :--- | :--- |
| `#humannature:calcium_foods` | Items | Foods that trigger or refresh the `Osteogenesis` fracture healing buff (3 minutes, 2.0x healing rate). |
| `#humannature:insulating_armor` | Items / Armor | Wearables providing thermal insulation against rain wetness and hypothermia freeze ticks. Defaults to `#minecraft:freeze_immune_wearables`. |
| `#c:metallic_items` / `#humannature:metallic_items` | Items / Armor | Metallic items that accelerate cold conduction in sub-zero biomes and overheat under heavy physical loads. |
| `#humannature:enchantable/load_bearing` | Items / Containers | Armor pieces, Shulker Boxes, and Bundles eligible for the `Load Bearing` enchantment. |
| `#c:heavy_blocks` / `#humannature:heavy_blocks` | Items / Blocks | High-density blocks calculated at 0.8 kg/item. |
| `#c:light_items` / `#humannature:light_items` | Items | Low-density items calculated at 0.005 kg/item. |
| `#humannature:hot_stews` | Items / Soups | Hot soups granting the `Internal Warming` buff. |
| `#humannature:lit_heat_sources` | Blocks | Heat sources that require `lit=true`. Includes an optional Farmer's Delight stove entry. |
| `#humannature:heat_sources` | Blocks | Heat sources that are always hot, except when they have `lit=false`. Empty by default. |

See [Shared Heat Sources](HEAT_SOURCES.md) for tag files, scan ranges and cache behavior.
