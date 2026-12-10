# Public installer lifecycle — 0.2.0

[Cloud replay 48635911974](https://github.com/Lotulune/Copperbench/actions/runs/48635911974) passed for the **published Windows EXE and the Linux graphical Setup.tar.gz**. It upgraded from the published 0.1.22 installers. The product packages were downloaded and verified against their public digests and signed source/run provenance. The harness did not rebuild or replace any product binary.

- **Binary source:** `bec2c34364a29ff116ade3e3cca83d2a5e602806` for both platforms.
- **Harness:** `b2a5f2b927fe81b659b94681c4bf46d528292d42`, the merge of [PR #217](https://github.com/Lotulune/Copperbench/pull/217) and the commit of the signed Linux tag. The run was dispatched after both releases existed.
- **Scope:** the published-package checks use `packs_only=true`, so this is installation plus selected Core and data-pack acceptance, not a full mod or desktop certification.
- **Attempts:** both jobs passed on the first attempt.

## Passed checks

Each variant passed 16 lifecycle checkpoints:

- **Provenance:** public package and metadata provenance and the extracted installer identity were checked for 0.2.0 and 0.1.22, together with the bilingual language and theme component checks and offscreen previews. For Linux, the published authorization of each version was downloaded and digest-checked. It names the same candidate and source as the package metadata.
- **Fresh installation:** per-user installation, OS registration and the installed application bytes were checked, along with a smoke test of installed Core data packs: create, edit and export.
- **Fresh uninstall:** user additions, preferences and the external workspace sentinel were preserved.
- **Upgrade:** 0.1.22 was installed and then upgraded to 0.2.0. The version and registration were confirmed. The installed JAR matches the new public payload and differs from the old application hash.
- **After the upgrade:** the user-file, preference, workspace and export sentinels were kept. The installed Core exported `datapack-1.20.1`, `datapack-1.21.1` and `datapack-26.1.x` ZIPs. Normal shutdown worked, and the upgraded uninstall finished with user data retained.

| Variant | Lifecycle checkpoints | Installed 0.2.0 JAR SHA-256 | Upgraded-from 0.1.22 JAR SHA-256 |
| --- | --- | --- | --- |
| windows-setup | 16 passed | `bb8157a4cc1735f4f5454b5f4caa36f2e42cfd1ccdebe9a3546923adc4b2591f` | `6b67ed104ec4c6b5eee7d54b817533b206cda50716b64b6e13bb0a53df6890af` |
| linux-setup | 16 passed | `7ff1f3d9776cac0fcad04ede74331e15d6564cc1150317a81210f6c8ec1d9bea` | `7bc6a8b1eddf01c79388711d6173a2e38006aba612659083a3c463366c2e1a7a` |

The installed 0.2.0 JAR hashes also match the independent inspections of two packages:

- the public Windows portable ZIP ([verifier 48635900410](https://github.com/Lotulune/Copperbench/actions/runs/48635900410));
- the frozen Linux portable tarball ([consumer 48612226026](https://github.com/Lotulune/Copperbench/actions/runs/48612226026)).

The 0.1.22 hashes are the same as those recorded in [the 0.1.22 acceptance](installed-release-0.1.22.md).

Every downloaded evidence-file digest was checked locally: 163 Windows files and 154 Linux files. Raw results, previews, command logs, task receipts and hash manifests stay in the workflow artifacts.

## Scope

The runners were Windows Server 2025, and Ubuntu 24.04 under Xvfb. The Windows result lists non-ASCII installation paths as unverified, because of how the external Java test driver encodes its arguments.

This run does not certify:

- a Windows 11 interactive desktop, UAC, or MSIX or DEB installation;
- full GNOME Wayland/Xorg sessions;
- real-account CLI workflows;
- full installed Fabric/NeoForge acceptance;
- player controls or saving and reopening a world.

It does not exercise Minecraft 26.3, the preview workspace migration or the other 0.2.0 generator changes either. On Windows, those were checked on a local candidate of the sync branch, described in the [Windows record](maintenance-release-0.2.0.md#release-preparation). That candidate was not the published bytes. They were not checked on Linux.

Linux `formalSupportClaim=false` is unchanged.
