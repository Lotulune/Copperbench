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

PENDING

## Package and publication boundary

Official 0.1.21 packages are not published at this source snapshot. Public downloads stay at 0.1.20 until two things happen: the signed Windows latest-main build passes, and the frozen Linux producer, consumer and promotion pass. Package metadata, checksums, provenance and post-publication receipts will identify the actual bytes. The local package check above used a package built from this source; it is not the published bytes.

Existing workspace formats are unchanged; data packs and adopted projects are new workspace kinds. The only change to generated gameplay code is the default drop of blocks created through Core. Data pack loading and adopted-project acceptance ran in GameTest hosts, not as player-controlled gameplay in a client. Full installer upgrades, Linux GNOME/Wayland certification and player-controlled gameplay were not repeated. Linux retains `formalSupportClaim=false`; historical support records keep their original scope.
