# Windows 0.1.22 publication

[Windows v0.1.22](https://github.com/Lotulune/Copperbench/releases/tag/v0.1.22) was published at **2026-12-07T13:16:10Z**. It was built from signed source `e23f55ea27787136646a087de7ef3c9087e02aaf`, the merge of the local package check record in [PR #206](https://github.com/Lotulune/Copperbench/pull/206). Since the release preparation in [PR #205](https://github.com/Lotulune/Copperbench/pull/205) (`b2da4d8ab`), only this record and `product-status.json` changed. [Main regression](https://github.com/Lotulune/Copperbench/actions/runs/47812126257) passed on that source.

## Public package verification

The [Windows release workflow](https://github.com/Lotulune/Copperbench/actions/runs/47819592791) ran these checks before publication, and they passed:

- release tests and Javadoc;
- packaging and installer branding;
- SBOM and provenance;
- payload and draft checks.

Its production deployment was approved on the repository owner's instruction.

The [independent public verifier](https://github.com/Lotulune/Copperbench/actions/runs/47842958004) did the following:

- downloaded and hashed all 15 public assets;
- checked the checksums, the API digests and the exact source and run provenance;
- inspected the packaged version, the source documents, the UI dependency license notices and the template and class markers.

Its 11 evidence files were hashed again locally, and the 14 entries of `SHA256SUMS.txt` match the release API digests. The published `plugins/generator-1.20.1.zip` has the same SHA-256 as in the local package check below and in the Linux candidate.

| File | Bytes | SHA-256 |
| --- | --- | --- |
| [Copperbench.0.1.22.Windows.64bit.exe](https://github.com/Lotulune/Copperbench/releases/download/v0.1.22/Copperbench.0.1.22.Windows.64bit.exe) | 503366945 | `8ac3aa7afd406b727793098f069a8c95d65dc83151d41b8d56184e4bc112063f` |
| [Copperbench.0.1.22.Windows.64bit.zip](https://github.com/Lotulune/Copperbench/releases/download/v0.1.22/Copperbench.0.1.22.Windows.64bit.zip) | 606535470 | `2b85d4be728bf86d88d71947b924c1b0f0384c7325ff52b3fa8d220c750bfe05` |
| [Copperbench.0.1.22.Windows.64bit.msix](https://github.com/Lotulune/Copperbench/releases/download/v0.1.22/Copperbench.0.1.22.Windows.64bit.msix) | 627001241 | `8aa5fbbff69c32cf9ebaf11cbc99f64c6948cb08b792c076ae71475c7745453f` |

Installation, upgrade, user-file retention and removal results are recorded separately in [public-package acceptance](installed-release-0.1.22.md).

The in-game acceptance below used a development export of `main`, and the local package check used a portable package built from `b2da4d8ab`. Neither is the published bytes.

Some things are not inferred from cloud automation:

- Windows packages remain Authenticode unsigned.
- MSIX installation, UAC and full Windows 11 desktop or player acceptance are not established by these checks.

[Linux publication](linux-publication-0.1.22.md) and [current downloads](../releases/current.md) cover the other platform and the public entry points. Tagged and shipped documentation keeps its build-time preparation text; this record does not change released bytes.

## Release preparation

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

### Source verification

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

#### In-game acceptance of the trial fixes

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

#### Known issues

- A full `neoforge-1.20.1` sweep does not build. Its own templates use NeoForge 1.21 APIs, such as the event bus annotations and cancellable events, and three templates generate invalid Java. This was already the case in 0.1.21. Workspaces that use only some element types may still build.
- `neoforge-1.20.1` writes block loot tables and recipes to the 1.21 folder names, which 1.20.1 ignores. So #204's loot table predicate fix has no effect there yet.
- #204 removed mapping entries that do not exist on 1.20.1. Existing workspaces that used them did not compile before. Attributes are a checked table, so stored values are now reported as `FIELD_REFERENCE_INVALID` before generation. Potions, step sounds, animations, block state properties and game rules are not checked, so stored values fall back to the upstream default without a diagnostic.
- Still unsupported on `fabric-1.20.1`: GUI sliders, custom boat textures, block stripping, and loom use of banner patterns provided by items.

### Local package check

Before tagging, `exportWindowsZip` was built locally from `main` at `b2da4d8ab`, after the release preparation was merged. The resulting `Copperbench 0.1.22 Windows 64bit.zip` has SHA-256 `83091bc4…4feb6e`. It is larger than a CI package because the local export copies the Gradle distributions found in the local caches. It was extracted and started through its own `copperbench.exe` with an isolated `COPPERBENCH_HOME` and the warm product Gradle user home.

| Check | How | Result |
| --- | --- | --- |
| Unattended creation | `bootstrap allow-unattended-create` for a test directory, then `create-workspace --no-prompt true` for each workspace below | passed: both workspaces were created without a prompt and recorded `unattended_create`. The policy was revoked afterwards. |
| Fabric 1.21.1 sword and coal recipe | Python SDK with the packaged `copperbench.exe`: a sword with 6.5 attack damage and 1.6 attack speed, a shapeless coal + charcoal → diamond recipe, then a build | passed: both names were normalized when written, the recipe names `minecraft:coal` and `minecraft:charcoal`, the sword's main-hand modifiers are 5.5 and −2.4, and the build succeeded. |
| Fabric 1.20.1 | The same elements and build in a `fabric-1.20.1` workspace | passed: the build succeeded. |
| Desktop | Packaged app, first run | The title, footer and About page show 0.1.22 (About: MCreator core 2026.2.99999). After the mirror prompt and tour, one click on the title-bar close exited the app normally. |

Screenshots, logs and hashes are kept locally under `output/minecraft-validation/release-0.1.22-package/`, which is not committed.

Found and not changed in this release; both are the same in 0.1.21:

- On 1.20.1, a bare `Items.COAL` maps to the `#minecraft:coals` tag, so the recipe's first ingredient also accepts charcoal. On 1.21.1 it is normalized to coal only.
- The Fabric and NeoForge 1.20.1 sword templates add `damageVsEntity` − 2 to the vanilla sword base of 3. By the vanilla formula, a sword set to 6.5 would show 8.5 attack damage, while the newer generators show 6.5. This was read from the generated code, not checked in game.

Not covered by the package check:

- gameplay in a client;
- installer EXE and MSIX installation and upgrade;
- Linux packages.

### Package and publication boundary

This section records the source state before packaging; the publication sections above identify the actual bytes.

Existing workspace formats are unchanged. Generated gameplay code changes in these places:

- the Fabric 1.21.1, 1.20.1 and 26.1.2 templates;
- the shared 1.20.1 data templates and the `neoforge-1.20.1` loot table, plant feature and mappings;
- references that previously fell back to a mapping default.

Full installer upgrades, Linux GNOME/Wayland certification and player-controlled gameplay on the other loaders and versions were not repeated. Linux retains `formalSupportClaim=false`; historical support records keep their original scope.
