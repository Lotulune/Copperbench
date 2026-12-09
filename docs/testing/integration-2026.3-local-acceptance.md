# MCreator 2026.3 sync: local Windows candidate acceptance

On 2026-12-09 and 2026-12-10, a Windows candidate of `integration/2026.3` was built and accepted locally. This was the local part of phase 4, before any push, pull request, workflow run or version bump. The product version string is still 0.1.22. User-visible changes are in the [release note draft](../releases/draft-2026.3-sync.md).

## Candidate

The candidate was built with `scripts/run-gradle-external.ps1 exportWindowsZip buildInstallerWin64 -Pbuilddate=202612092150`. The source was `35336819c54db927820241540d2ba3135aad5776`, with a clean tree. The runtimes were JBR 25.0.5.1 b635.102 and Temurin 21.0.12+8.

| File | Bytes | SHA-256 |
| --- | --- | --- |
| `Copperbench 0.1.22 Windows 64bit.exe` | 1090070356 | `c0842dcb70b5387234adbd91d80facd8e1b0e7a272efbd3c1b7e921e6162f18d` |
| `Copperbench 0.1.22 Windows 64bit.zip` | 2082656452 | `e34d942ccf81de090ea137cc2cb80dd3b33b40a13c716e3f9a69a066656e007b` |
| installed `lib/copperbench.jar` | 9408235 | `8fa7db16b6794e49e841921cba79ad74dc84bfde22e56a09566f3ab13d324d39` |

The local export is larger than a CI package, as in 0.1.22, because it copies the Gradle distributions found on the build machine.

The payload was installed with the product's install engine into a separate directory. It did not register with the OS, and the NSIS wrapper was not run. Every check used its own `COPPERBENCH_HOME`. The user's installed Copperbench and worlds were not touched.

## Installed-product checks

| Check | Result |
| --- | --- |
| Headless `bootstrap list-generators` | passed: `fabric-26.3` and `neoforge-26.3` are listed and 26.1.2 is not. |
| Desktop start and exit | passed: the welcome window and About show 0.1.22, and the title-bar close exits normally. |
| Desktop generator selector | **failed**: the selector behind the pencil button still lists Fabric and NeoForge 26.1.2. Choosing one is silently ignored, so no 26.1.2 workspace can be created, but no message is shown. `GeneratorSelector` does not apply the retirement filter that the combo boxes use. |
| `create-workspace neoforge-26.3` from a cwd other than the install root | passed: Gradle received `org.gradle.java.installations.paths` with the bundled `jdk` and `jdk21`, ModDevGradle `downloadAssets` ran, and no JDK was downloaded. The machine was online. The offline preference does not reach this headless setup build, so creation without a network was not tested. |
| 26.3 preview workspace migration, using copies of the preview fixtures in `src/test/resources` | passed for Fabric and NeoForge: before opening, the doctor reports `PREVIEW_26_3_RETIREMENT_PENDING`. The first open moves the lock and verification files, keeps copies of the build files and writes a complete `report.json` with no unsupported items. Elements and sources are unchanged except one recipe format upgrade (`_fv` 89 → 92). The second open reports `PREVIEW_26_3_RETIRED`. |

## In-game acceptance

Workspaces were created and filled through the installed headless CLI and Python SDK. Ore generation fields were written into the block definition by hand, because the structured contract does not expose them. Clients were started only through the SDK `run_client` lifecycle. Each loader used a uniquely named creative test world in its isolated workspace, with full-screen computer-use as the only input controller.

| Check | Fabric 26.3 | NeoForge 26.3 |
| --- | --- | --- |
| HUD overlay renders | passed | passed |
| Modded entity: `/summon` and spawn egg, max health 37 | passed | passed |
| Modded mob in a dungeon spawner, spawning in place | passed | passed |
| Ore generation in never-edited chunks | passed: 132 and 375 blocks | passed: 379 and 449 blocks |
| Plant generation | passed | passed |
| Block placed by right-click; food item eaten in survival | passed | passed (block also broken) |
| Save and Quit to Title, reopen the same world, state kept | passed | passed |
| Quit Game: process exit and lifecycle task `succeeded` | passed | passed |

Dungeon rooms were placed with the vanilla `monster_room` feature in a prepared location. A naturally generated dungeon was not searched for.

Screenshots, action records, logs and hashes are kept locally under `output/minecraft-validation/p4-candidate2-35336819c/`, which is not committed.

## Found and not changed

- The desktop generator selector still lists retired generators (see above).
- The legacy About dialog reports the core as `2026.3.99999`. `MCreatorVersionNumber` reads the build number from an `MCreator-Version` manifest attribute that Copperbench jars do not write. 0.1.22 showed `2026.2.99999` in the same way.
- Food items created through the SDK or headless commands get a use duration of 0, so they are eaten instantly. The desktop editor sets 32.
- If the process that started a lifecycle task is killed, its task record stays `running`. Reopening the workspace does not reconcile it.
- Gradle 9.8.2 reports the `-Porg.gradle.java.installations.*` arguments as deprecated, to be removed in Gradle 10.
- During the Fabric build, saving a task record once failed with `AccessDeniedException` when replacing the file. It was logged as a warning, and the task finished normally.

## Not covered

- Windows release workflow, installer EXE and MSIX installation and upgrade, signing and publication;
- Linux packages, which need CI packaging;
- building or running a migrated preview workspace;
- a preview workspace written by a released preview build.
