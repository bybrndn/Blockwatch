![Blockwatch: Minecraft Security Mod](docs/banner.png)

# Blockwatch

**Security cameras in Minecraft.** Put up cameras, watch their live feeds on monitors and wall TVs, run your base from a camera console, and seal it in a lockdown behind armoured blast shields. Then there's the other side: jam their cameras and cut through their shields.

> Blockwatch is in **beta**. Expect the odd rough edge, and please report anything that breaks in [Issues](../../issues).

**Download:** [Modrinth](https://modrinth.com/mod/blockwatch) · Fabric · Minecraft 26.3 · requires [Fabric API](https://modrinth.com/mod/fabric-api)

---

## Cameras and screens

- **Dome Camera**: mount it on a wall, ceiling or floor. Name it, aim it and set its zoom.
- **Live feeds**: a real view from the camera, updating live on any screen that shows it.
- **Desk Monitor, Wall TV and Large Wall TV**: large TVs can split into four quarters, and corner TVs hang diagonally across a corner.
- **Security Linker**: link cameras to screens and consoles. It can select several cameras at once.
- **Motion alarms**: arm a camera from a Camera Console and pick what sets it off (players, hostile mobs or anything alive). It gives off a redstone signal and can flash a warning on screen.

## Camera Console

A touchscreen desk console for up to 8 cameras:
- A **camera panel** for the selected camera: its modules, motion alarm, controls, and who owns the console.
- Switch between **split** (main view plus a strip of live thumbnails), **full-screen** and **grid** layouts.
- Steer and zoom cameras live, or set them **scanning** back and forth.
- With the Tracking Module, cameras **lock on** to whatever they see.
- A **site map**: a tinted top-down map of the area around your cameras, with a square for each one. Click a square to switch to that camera. Press **G** to show or hide it.

**Modules**: put two in a console. Tracking, Night Vision, Thermal and Alert are switched on per camera; Playback and Encryption cover every camera on the console.

| Module | What it does |
|---|---|
| Tracking | Tracking boxes and lock-on |
| Night Vision | See in the dark |
| Playback | Rewind the last 60 seconds |
| Thermal | Mobs and players glow in their exact shape through walls |
| Alert | Pings you when motion starts, wherever you are |
| Encryption | Its cameras can't be jammed |

**Access Cards**: a console belongs to whoever places it. Only the owner, or someone carrying one of its keyed cards, can open it, link cameras to it or change its modules. The owner can revoke every card at once.

## Blast shields and lockdown

- **Blast Shield** and **Sentinel Blast Shield**: hang them on windows, doors or open gaps. There's no extra block: the shutter comes down from the top of the opening and disappears when it's up.
  - Shields side by side join into one wide shutter.
  - Rows that meet at a corner join with a corner pillar.
  - The Sentinel is a staggered shutter that locks in panel by panel, with a different face design depending on how wide it is.
- **Lockdown Panel**: one red button under a flip-up glass cover. Doors close first, then each window, one after another.
- While a shutter is down, gaps become solid and the doors behind it lock.

## Elytra redeployment

- **Elytra Launcher**: a block you load with elytras and firework rockets. It needs open sky above it.
- **Elytra Tracker**: carry it in your inventory and right-click a launcher to bind it. If your elytra breaks or you fall a long way, the launcher sends an elytra to you. It carries you, puts itself on and swoops you into a glide. The tracker is used up once the elytra reaches you.
- A slow-fall assist eases the drop while the elytra is on its way, so you're kept alive even over the void.

## Breaking in

- **Signal Jammer**: a hacker laptop with a terminal. Scan for cameras nearby, pick some or jam them all, and their feeds turn to static for 30 seconds. Encrypted cameras can't be jammed, and their owner is warned that someone tried.
- **Breach Cutter**: hold it on a closed shutter to cut through. Shutters crack as they weaken, then burst open and stay jammed open for 30 seconds. Explosions damage shutters too, which can be turned off in the settings (or in `config/blockwatch-server.json` on a server).

---

## Recipes

Every item has a recipe, and they all show in the recipe book.

| Item | Made from |
|---|---|
| Dome Camera | Iron ingots, observer, black stained glass |
| Security Linker | Iron ingot, redstone, glass pane |
| Desk Monitor | Iron ingot, black concrete, glass pane, redstone |
| Wall TV | Black concrete, glass panes, redstone |
| Large Wall TV | Wall TVs, black concrete, glass pane |
| Camera Console | Black concrete, glass pane, comparator, lever, redstone |
| Modules | Gold, redstone and a comparator, plus one key ingredient each |
| Blast Shield (×2) | Iron ingots, obsidian, piston |
| Sentinel Blast Shield (×2) | Iron, obsidian, piston, redstone lamp, netherite scrap |
| Lockdown Panel | Iron ingots, glass pane, stone button, redstone, yellow dye |
| Signal Jammer | Iron, glass pane, redstone, comparator, ender pearl |
| Breach Cutter | Flint and steel, blaze rod, redstone, iron ingot |
| Access Card | Paper, gold nugget, redstone |
| Elytra Launcher | Iron ingots, firework rocket, pistons, dispenser |
| Elytra Tracker | Ender eye, compass, redstone, iron ingot |

## Settings

Open the settings from **Mod Menu**, with `/blockwatch`, or with a key you set in Controls. You can change feed resolution, update rate, how many feeds run live and their view distance, plus the console layout, accent colour, animations and more. Hover over any setting to see what it does.

## Compatibility

- **Required:** Fabric API.
- **Optional:** Mod Menu, for the settings button.
- **Sodium:** supported.
- **Distant Horizons:** supported. Camera feeds show its distant terrain from the camera's point of view, so cameras can see past your loaded chunks. You can turn this off in the feed settings.
- **Iris:** camera feeds pause while a shader pack is on. You can choose to run shaders in feeds too, but it's heavy.
- **Also tested with:** Immersive VFX, Rustling Leaves, Entity Culling, Swinging Lanterns and LambDynamicLights.
- **Multiplayer:** install it on both the server and every player's game.

## Good to know

- A camera only has a picture while it's within your own render distance. With Distant Horizons, its view carries on into DH's distant terrain.
- Each camera is one feed, however many screens show it. If you run more cameras than the live-feed limit, the extra screens keep their last picture until a slot frees up.
- Camera feeds don't show particles. With Immersive VFX they also skip its sky, particles and grass effects, and with Rustling Leaves they show leaves on the ground but not falling ones.
- A light you're holding (LambDynamicLights) lights up the world around you, so cameras that can see near you will see it too.

---

## Building from source

You need Java 17 or newer to start Gradle; it downloads the Java 25 toolchain itself.

```
./gradlew build          # the mod jar ends up in build/libs/
./gradlew runClient      # a test game with the mod
```

## Licence

MIT, see [LICENSE](LICENSE). You're welcome to use Blockwatch in modpacks, videos and builds; please credit it.

Made by **bybrndn**.
