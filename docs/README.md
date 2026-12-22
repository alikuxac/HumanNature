# Human Nature Documentation

These guides describe Human Nature 0.5.0 on Minecraft 1.21.1 for Forge and NeoForge.
Mechanic values use the default settings. Server and client settings use
`humannature-server.toml` and `humannature-client.toml`.

| Guide | Contents |
| --- | --- |
| [Injuries](INJURY_SYSTEM.md) | Limb penalties, splints, recovery foods and treatment |
| [Physiology](PHYSIOLOGY_SYSTEM.md) | Sleep, stamina, toxins, digestion, nutrients, overeating and blood |
| [Temperature](TEMPERATURE_SYSTEM.md) | Wetness, freezing, heat stress and warming foods |
| [Weight](WEIGHT_SYSTEM.md) | Item weights, encumbrance, containers and capacity bonuses |
| [Shared Heat Sources](HEAT_SOURCES.md) | Lit stoves, block tags, scan ranges and caching |
| [Advancements](ADVANCEMENTS.md) | Milestones, trigger IDs and manual checks |
| [JEI](JEI.md) | Nutrition previews, installation and development runs |
| [Addon API](API.md) | Accessors, events, food datapacks and item/block consumption |
| [0.5.0 Validation](0.5.0-VALIDATION.md) | Recorded build results and runtime checks still needed |

In 0.5.0, item use and addon block servings share one consumption path. Addons can register
a policy that exempts a serving from new overeating penalties, supply indigestion and
blood-recovery responses, or request a bounded natural blood-recovery boost. Temperature
and toxin decay share heat-source rules, including an optional lit Farmer's Delight stove.

Placed foods require a server adapter. Nature provides the API; Human Delight's Nourishment
and PieBlock adapters are separate work. See the validation record before treating those
interactions as tested.
