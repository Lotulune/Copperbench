# Windows and Linux 0.1.22 release preparation

On 2026-12-05 the project owner asked to follow up the 2026-12-02 weekly trial of v0.1.21-linux-stable (Fabric 1.21.1) with in-game acceptance and a 0.1.22 release, so that the next trial runs on the fixes. On 2026-12-06 the owner chose to wait for the recheck of the other Fabric generators. Four pull requests were merged into `main` after 0.1.21: [#200](https://github.com/Lotulune/Copperbench/pull/200), [#201](https://github.com/Lotulune/Copperbench/pull/201), [#202](https://github.com/Lotulune/Copperbench/pull/202) and [#204](https://github.com/Lotulune/Copperbench/pull/204). Each passed the required `main` checks on its merged head.

User-visible changes are listed in the [Windows release notes](../releases/v0.1.22.md):

- Fabric 1.21.1 swords and the remaining Fabric 1.21.1 templates ported to Minecraft 1.21.1;
- the same recheck for Fabric 1.20.1 and Fabric 26.1.2, with fixes to the shared 1.20.1 data templates;
- vanilla references that no longer fall back to air;
- unattended workspace creation under chosen directories;
- saved files that keep removed map entries and cleared fields out;
- field contract discovery that points at each type's own contract;
- the Wayfinder Bell example build.

Product identity, first-party release fixtures, About/help and the UI handshake advance to 0.1.22 together.

## Source verification

The pull requests recorded their own checks; they are not repeated here. Highlights:

- `GeneratorsTest` with the external profile passed all phases for `fabric-1.21.1`, twice in a row, and for `neoforge-1.21.1`. The phases include the workspace build with every element type and a dedicated server run. No CI job runs this sweep.
- After #204, `fabric-1.20.1` and `fabric-26.1.2` each passed all 22 phases of the same sweep twice in a row on the final templates, and the dedicated server reached `Done` each time. Each sweep fills elements with random data, so two green sweeps are two samples, not every combination.
- #204 also changed templates and mappings that `neoforge-1.20.1` uses. A full `neoforge-1.20.1` sweep on its head passed 17 of 22 phases. The build failed, so the server phase did not run. The same sweep on `main` before #204 failed 8 phases. The remaining failures come from `neoforge-1.20.1`'s own templates, which #204 did not touch (see the known issues below).
- New tests:
  - `VanillaReferenceMappingTest`;
  - the unattended creation cases in `TaskAuthorizationStoreTest` and `BootstrapProductLauncherTest`;
  - `SavedWorkspaceRemovalTest`, whose four cases failed before the change;
  - `FieldContractProjectionTest.discoveryAgreesWithEveryContractTheEnvironmentPublishes`;
  - the Fabric 1.21.1, 1.20.1 and 26.1.2 template guards in `NewWorkspaceFabricGeneratorPluginsTest`.

On the release-preparation source, UI-Core contracts, `ReleaseManifestTest`, `verify-product-status` and the Markdown link check passed locally.

### In-game acceptance of the trial fixes

On 2026-12-05 and 2026-12-06, the trial items were accepted on Fabric 1.21.1 in a client. The product was a Windows development export of `main` at `197dd4609`, which still carries the 0.1.21 version strings. Elements were created through the Python SDK with the exported `copperbench.exe`, and the client was started through the SDK's `run_client`. The workspace session stayed open until the client exited. Player actions used real mouse and keyboard input in a new test world.

| Trial item | Result |
| --- | --- |
| Sword compiles | passed: the build succeeded, and in game the sword's tooltip reads 6.5 attack damage and 1.6 attack speed, as written. |
| Coal and charcoal recipe | passed: both names were normalized when written, the generated recipe names `minecraft:coal` and `minecraft:charcoal`, and a player crafted 1 coal and 1 charcoal into a diamond. |
| Unattended workspace creation | passed: `create-workspace --no-prompt true` under an allowed directory recorded `unattended_create`. The policy was revoked afterwards. |
| Wayfinder Bell example | passed: built with `gradlew.bat build` as its README says, with Gradle downloaded from `services.gradle.org`. It was not played in game. |
| Deleted element language keys | passed: the keys were absent after the delete, after the build and after reopening the workspace. |
| Field contract discovery | not re-run; covered by `FieldContractProjectionTest`. |

The client was closed with Quit Game. Its process exited and the run task ended `succeeded`.

The client log reports that it removed the mod's resource pack from its options as "no longer compatible". The generated `pack.mcmeta` declares `pack_format` 48, the 1.21.1 data pack format, while the client resource format is 34. Mod assets still loaded. The template has been unchanged since the initial tree, so this is not a regression of these fixes.

Screenshots, logs, artifact hashes and the action record are kept locally under `output/minecraft-validation/accept-fabric1211-20261205/`, which is not committed.

Not covered by the in-game acceptance:

- NeoForge 1.21.1 swords;
- the other ported Fabric 1.21.1 templates (portals, stripping, the enchanting table, client-only triggers);
- removed custom properties and cleared procedures after reopening, which are covered by an automated test only;
- every Fabric 1.20.1 and Fabric 26.1.2 change from #204, which was merged after this acceptance;
- installer, MSIX and Linux packages.

### Known issues

- A full `neoforge-1.20.1` sweep does not build. Its own templates use NeoForge 1.21 APIs, such as the event bus annotations and cancellable events, and three templates generate invalid Java. This was already the case in 0.1.21. Workspaces that use only some element types may still build.
- `neoforge-1.20.1` writes block loot tables and recipes to the 1.21 folder names, which 1.20.1 ignores. So #204's loot table predicate fix has no effect there yet.
- #204 removed mapping entries that do not exist on 1.20.1. Existing workspaces that used them did not compile before. Attributes are a checked table, so stored values are now reported as `FIELD_REFERENCE_INVALID` before generation. Potions, step sounds, animations, block state properties and game rules are not checked, so stored values fall back to the upstream default without a diagnostic.
- Still unsupported on `fabric-1.20.1`: GUI sliders, custom boat textures, block stripping, and loom use of banner patterns provided by items.

## Local package check

PENDING

## Package and publication boundary

Official 0.1.22 packages are not published at this source snapshot. Public downloads stay at 0.1.21 until two things happen: the signed Windows latest-main build passes, and the frozen Linux producer, consumer and promotion pass. Package metadata, checksums, provenance and post-publication receipts will identify the actual bytes. The in-game acceptance above used a development export of `main`, not the published bytes.

Existing workspace formats are unchanged. Generated gameplay code changes in these places:

- the Fabric 1.21.1, 1.20.1 and 26.1.2 templates;
- the shared 1.20.1 data templates and the `neoforge-1.20.1` loot table, plant feature and mappings;
- references that previously fell back to a mapping default.

Full installer upgrades, Linux GNOME/Wayland certification and player-controlled gameplay on the other loaders and versions were not repeated. Linux retains `formalSupportClaim=false`; historical support records keep their original scope.
