# AAM Air Combat 3.2.2

Air-combat mod for **Fabric 1.21.11** — guns, missiles, RWR radar, flares, thrusters, armour and turrets.

> Version jump 2.2.1 → 3.2.2 marks the **gear update**: guns can now fire missiles / rockets / grenades / railgun slugs, and flight itself has a cost (G-force overload, thruster energy, armour durability).

## Installation

1. Install **Fabric Loader 0.20.1+**
2. Put **Fabric API 0.141.5+** and `aam-air-combat-3.2.2.jar` into `.minecraft/mods/`
3. Install on **both** client and server (HUD is client-side, combat logic is server-side)

| Requirement | Version |
|---|---|
| Minecraft | 1.21.11 |
| Fabric Loader | >= 0.20.1 |
| Fabric API | >= 0.141.5 |

## Changes in 3.2.2

### Added — new equipment

- **Armored Elytra** — chest-slot item, glides like an elytra, **+6 armour**, 4000 durability.
- **Jet Thruster** — boot-slot item, +3 armour, 1000 energy. Holding it on your feet and leaving the ground pushes you along your look direction (up to 5 b/s) at 13 energy/s; it recharges 1 energy per 0.1 s while stored in the inventory.
- **Turret Spawner** — places an **Auto Turret** (100 HP). It picks hostile mobs and players within 300 blocks that it has line of sight to, firing every 2 ticks.
- **Armour Repair Kit** — restores armour durability (see the armour system below).
- **Rocket Launcher** — unguided rocket launcher, salvo size adjustable (default 1), 4-round magazine.

### Added — gun types

`lmg_type` now selects what a gun actually shoots:

| Value | Type | Behaviour |
|---|---|---|
| 0 | Bullet | classic hitscan, keeps the 5 bullet types |
| 1 | Laser | instant beam |
| 2 | Missile | guided, spawns missile entities |
| 3 | Rocket | unguided, spawns rocket entities |
| 4 | Grenade | ballistic arc with manual gravity |
| 5 | Kinetic | railgun slug, breaks exactly **one** block on impact |
| 6 | Grenade MG | rapid grenade launcher |

Salvo count (`msalvo` / `rsalvo`) works for any projectile type, up to 32 at once.

### Added — self-defence mode

`lmg_def`: `0` off, `1` **self-defence** (the gun automatically shoots entities behind you, free of ammo), `2` **half-defence** (fire rate halved).

### Added — five-stage missile acceleration

Missiles no longer use a single fixed ramp. `macc1`–`macc5` define five acceleration segments across the boost phase, followed by a constant top-speed cruise. `mheight` caps how high above the launch altitude a missile may climb (`0` = unlimited).

### Added — G-force overload

- G is computed from **lateral** acceleration each tick (gravity excluded), smoothed to avoid jitter.
- Above 10 b/s and 4 G, load accumulates; past 350 the screen darkens from the edges (blackout) and real damage starts ticking, scaling with how far past 350 you are.
- Load decays to zero within ~3 s once you drop below 4 G.
- A HUD readout shows `Overload 7.3G` / `EXTREME OVERLOAD 12.1G` above 4 G.

### Added — armour durability system

- Any equippable helmet / chestplate / leggings / boots gets a durability pool (diamond starts at 7000).
- Damage taken is reduced by `total durability / 400 %`, capped at **85 %**.
- Hits consume durability from all four pieces; repairing permanently lowers the cap (`cap -= wear / 20`).
- The bottom-right HUD lists per-piece durability plus the total reduction, and the item lore is rebuilt every second.

### Changed — tuning bench

- The parameter GUI now shows **only the parameters that matter for the selected gun type**.
- Tick-based values are displayed in **seconds** (reload, life, cooldown, freeze…), converted back on save.
- Enumerated options (`lmg_type`, `lmg_def`, `lmg_bullet_type`) are chosen from a list instead of typed numbers.
- Item lore only lists key parameters (`lmg_type`, `lmg_dmg`, `lmg_rps`, `lmg_mag`, `lmg_bspeed`, `lmg_boom`, `mspeed`, `mpower`, `msalvo`).

### Fixed

- `LmgGun` no longer NPEs when called without a level (creative-menu slot checks); gun detection falls back to item-id suffixes.
- Thrusters were ticked **twice per player tick** through two identical mixins — energy drained at double rate. Duplicate injection removed.
- New overload and armour HUD text is now translatable instead of hardcoded Chinese, so it follows the game language.
- **Armour lore** no longer overwrites other lore lines; the durability line is replaced in place.
- **Armour HUD** is read-only on the client — it used to write item components every frame.
- **Durability no longer drains during invulnerability** (`invulnerableTime > 10`), so standing in fire doesn't melt a full set in seconds.
- **Repair kit now actually wears the durability cap** (`max -= repaired / 20`); previously the final top-up repaired 0 and the cap never dropped.
- **Magazine default** now comes from the item's own `lmg_mag` — the rocket launcher used to start with 1200 rounds instead of 4.
- **Missile salvo** no longer inherits `rsalvo` when a missile gun has its own `msalvo`.
- **Charge bar** keeps its fractional remainder (cap is `bars + 1`) — 15 rps guns actually fired at 10 rps.
- **Tuning bench saving** only submits parameters you actually edited; it used to re-base every visible parameter, stacking `att` modifiers on each save.
- **Tuning bench values are re-clamped server-side** to each option's range (pellets / bars / spread are also clamped in `shoot`), so a forged packet can't freeze the server.
- **Missile speed defaults retuned**: the five-stage curve now reaches 9 b/t (180 b/s) at `maccelt`, and the V stage spans the last 2/3 so the accel time means what it says.
- **Missile altitude cap** can now descend when the missile is already above the ceiling.
- **Overload decay** matches the documented ~3 s (was 10 s from 350); player state is cleared on disconnect.
- **Auto turret** only targets hostile mobs and players (no more cows/villagers), respects allied entities, and uses a spherical 300-block range instead of a cube corner (up to 219 blocks extra).

## New commands / parameters

```mcfunction
/aam lmg_type <0-6>            # bullet / laser / missile / rocket / grenade / kinetic / grenade MG
/aam lmg_def <0-2>             # off / self-defence / half-defence
/aam macc1..macc5 <0.0-1.0>    # five-stage missile acceleration
/aam mheight <0-512>           # missile altitude cap, 0 = unlimited
```

## Highlights

- **24 guns** with unique 3D models and recipes, now able to launch missiles, rockets, grenades and railgun slugs
- **5 bullet types** (tracer interval / ignite chance / armour penetration) plus chain lightning, freeze, poison, homing and knockback modifiers
- **Missiles**: five-stage acceleration, re-tracking, flares, stealth, proximity fuse, shootable and interceptable
- **RWR radar** with three distance rings, target arcs, lock box and missile warnings
- **Flight gear**: armoured elytra, jet thrusters, armour durability and G-force blackout

## Credits

Made by Yuike.
