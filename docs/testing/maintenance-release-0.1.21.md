# Windows and Linux 0.1.21 release preparation

On 2026-12-02 the project owner accepted ADR-0019, chose the version number 0.1.21 and asked for a release that ships the work merged after 0.1.20. Fourteen pull requests were merged into `main` between 0.1.20 and this preparation: [#177](https://github.com/Lotulune/Copperbench/pull/177), [#178](https://github.com/Lotulune/Copperbench/pull/178), [#181](https://github.com/Lotulune/Copperbench/pull/181), [#183](https://github.com/Lotulune/Copperbench/pull/183), [#184](https://github.com/Lotulune/Copperbench/pull/184), [#187](https://github.com/Lotulune/Copperbench/pull/187) to [#193](https://github.com/Lotulune/Copperbench/pull/193), [#195](https://github.com/Lotulune/Copperbench/pull/195) and [#196](https://github.com/Lotulune/Copperbench/pull/196). Each passed the required `main` checks on its merged head.

User-visible changes are listed in the [Windows release notes](../releases/v0.1.21.md): data pack workspaces, adopted Fabric and NeoForge Gradle projects, asset deletion with texture use, structures and sounds, the native-code Agent route as the default, and fixes. Product identity, first-party release fixtures, About/help and the UI handshake advance to 0.1.21 together.

## Source verification

The feature pull requests recorded their own checks; they are not repeated here. Highlights:

- The full Java suite with Javadoc passed locally on the ADR-0021 decision 1 source (1715 passed, 67 skipped). The later pull requests passed the `main` required checks: Java tests and Javadoc, UI contract, build and smoke tests, and MCP conformance.
- Data packs: a Core-built `datapack-1.21.1` ZIP loaded in the Fabric 1.21.1 GameTest host. Its four checks passed: the pack is enabled, a function runs, and recipes and tags load.
- Adopted projects: unmodified real projects were built, accepted with GameTests and exported, with no build file changed. These were a plain Fabric 1.21.1 project, one that depends on Cloth Config through `hostMods`, and one whose mod is the `:mod` module beside a helper library. The desktop entry, the `.gitignore` question and the Gradle user home choice were checked in a native window launched from source.
- Agent route: the comparison runs are recorded in ADR-0019, ADR-0020 and ADR-0021.

On the release-preparation source, UI-Core contracts and `verify-product-status` passed locally.

## Local package check

Before tagging, `exportWindowsZip` was built locally from the release-preparation commit `493c78b16`. The resulting `Copperbench 0.1.21 Windows 64bit.zip` has SHA-256 `302c089b…94809`. It was extracted and started through its own `copperbench.exe` with these settings:

- an isolated `COPPERBENCH_HOME`;
- the warm product Gradle user home;
- for the desktop data pack step, an isolated `user.home`, so that no workspace was written to the real `MCreatorWorkspaces` folder.

| Check | How | Result |
| --- | --- | --- |
| Adopted project with a mod dependency | Python SDK with the packaged `copperbench.exe` on a copy of the Cloth Config project: brief, build, GameTest preparation, two acceptance cases with `hostMods`, verified export | passed. Cloth Config was downloaded into the isolated cache, and its recorded SHA-256 matches the module metadata. |
| Adopted project whose mod is a module | The same steps on a copy of the `lib` + `mod` project | passed. The brief was `ready` with module `:mod`, and the build ran as `:mod:build`. |
| Desktop start page | Packaged app, first run | The title and footer show 0.1.21. After the mirror prompt and tour, the start page shows "打开文件夹". |
| Desktop adopted project | The module project folder passed as a launch argument | The project window shows target, mod ID and mod module `:mod`. Its Build succeeded (`:mod:build`), and one click on the title-bar close exited the app normally. |
| Desktop data pack | New workspace → 数据包 (`datapack-1.21.1`) → professional workbench | The workspace was created and its Build succeeded. The new-element dialog lists exactly the 10 data pack types. |

Screenshots and logs are kept locally under `output/minecraft-validation/release-0.1.21-package/`, which is not committed.

The check found that simple creation in the new data pack workspace suggested mod ideas (a glowing ore, a sword). The starter ideas now follow the workspace kind: recipes and loot for data packs, and textures and colors for resource packs. This is covered by `simple-creation-defaults.test.mjs` and the Playwright spec `data-pack-simple-creation.spec.ts`, which uses a new `data-pack` mock scenario. The fix was made after the package was built, so the package check above did not cover it.

Not covered by the package check:

- the ZIP import of a data pack from the desktop, which needs the native file picker;
- installer EXE and MSIX installation and upgrade;
- Linux packages;
- gameplay in a client.

## Package and publication boundary

Official 0.1.21 packages are not published at this source snapshot. Public downloads stay at 0.1.20 until two things happen: the signed Windows latest-main build passes, and the frozen Linux producer, consumer and promotion pass. Package metadata, checksums, provenance and post-publication receipts will identify the actual bytes. The local package check above used a package built from this source; it is not the published bytes.

Existing workspace formats are unchanged; data packs and adopted projects are new workspace kinds. The only change to generated gameplay code is the default drop of blocks created through Core. Data pack loading and adopted-project acceptance ran in GameTest hosts, not as player-controlled gameplay in a client. Full installer upgrades, Linux GNOME/Wayland certification and player-controlled gameplay were not repeated. Linux retains `formalSupportClaim=false`; historical support records keep their original scope.
