# 26.2 generators in game (2026-12-12)

In-game check for PR #229 on Minecraft 26.2 clients for fabric-26.2 and neoforge-26.2.

## What was tested

The generator plugins match branch head 159520a04:

- **fabric-26.2**: unchanged since 911e6be9e.
- **neoforge-26.2**: matches 426efe102.

| File | SHA-256 |
| --- | --- |
| `lib/copperbench.jar` (export of 911e6be9e) | 62f6728ccf40bb9a55ffdced0e170791777f41294139c8beade018ab64dc7764 |
| `plugins/generator-fabric-26.2.zip` | be5293f7ce51a6c70ecd72849c5e29a3d7b801af97fd013242141368719ca40c |
| `plugins/generator-26.2.zip`, with `potioneffect.java.ftl` from 426efe102 | 282fb39f8911a93c315bce790f780e7e3d999ea2efbaec5d5056e05c5eae0ed9 |
| Built mod `g262f-1.0.jar` (Fabric) | 66adb1c8ac9918567e0764ea2b24127950c9fbaa0b65babff6fc2e6c092205fe |
| Built mod `g262n-1.0.jar` (NeoForge) | 38a212a6a9d2cc011f2f8c4ba86a3f64bc9629bae53eed603a0c9d8a89ff79d0 |

The test workspaces started empty. These elements were created through the Python SDK:

- a block
- a potion effect with a +100 % movement speed modifier
- an instant potion effect hidden in the inventory
- a dimension with a red wool portal frame and an igniter

Each client was started with `run_client` and played in a new superflat creative world (`g262f-check-1212`, `g262n-check-1212`).

## Results

| Check | fabric-26.2 | neoforge-26.2 |
| --- | --- | --- |
| The player places the block (right click); it shows its texture | Passed | Passed |
| `/effect give` G262 Swift | Passed: the HUD and inventory show the icon, and speed reads 0.2 (base 0.1) | Passed: same |
| `/effect give` G262 Instant | Passed: applied, no error | Passed: applied, no error |
| The player lights the frame with the igniter (right click) | Passed: portal block with its texture and particles | Passed: same |
| Enter the portal | Passed: F3 shows `g262f:g_262_dim` | Passed: F3 shows `g262n:g_262_dim` |
| Save and quit, then reopen the same world | Passed: still in the dimension; back in the overworld, the block and the lit portal are still there | Passed: same |
| Client quits from the title screen; the lifecycle task ends | Passed: `succeeded` | Passed: `succeeded` |

![fabric-26.2](fabric-26.2-in-game.jpg)

![neoforge-26.2](neoforge-26.2-in-game.jpg)

## Preparation versus player actions

Commands typed in chat were preparation, not player actions:

- `time`, `weather`, `difficulty`
- `fill` for the floor and the portal frame
- `give` for the block and the igniter
- `tp` to stand in front of each target
- `/effect give` and `/attribute … get`

The player actions were the right clicks that placed the block and lit the portal, entering the portal, and the menu clicks for save, reopen and quit.

The portal opening starts one block above the floor, so walking into it needs a jump. The player was therefore moved into the lit portal with `tp`, and the portal then carried the player to the dimension. The return to the overworld after reopening also used `execute in minecraft:overworld run tp`.

## Not verified here

- **A staging function failed to load.** It used `g262f:g262_block` instead of the registry name `g_262_block`. This was a mistake in the test data, and the same steps were typed by hand instead.
- **Logs.** Apart from that function, the only errors in the client logs are from the environment: OSHI performance counters and an offline account (401).
- **Coverage.** Only these element types were checked. Armor, features, signs and the other element types were compiled by the sweep but not run.
- **Dedicated server.** None was started, because that needs the owner's Minecraft EULA confirmation.

The raw receipts, logs and all screenshots are under `output/minecraft-validation/generator-262-compile-2026-12-12` in the main checkout. That folder is not committed.
