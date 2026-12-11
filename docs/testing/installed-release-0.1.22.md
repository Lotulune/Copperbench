# Public installer lifecycle — 0.1.22

[Cloud replay 47853046886](https://github.com/Lotulune/Copperbench/actions/runs/47853046886) passed for the **published Windows EXE and the Linux graphical Setup.tar.gz**. It upgraded from the published 0.1.21 installers. The product packages were downloaded and verified against their public digests and signed source/run provenance. The harness did not rebuild or replace any product binary.

- **Binary sources:** Windows `e23f55ea27787136646a087de7ef3c9087e02aaf`; Linux `b2da4d8ab8fd96e44632e15f59decb4f6116f4b2`. Only `docs/testing/maintenance-release-0.1.22.md` and `product-status.json` differ between them.
- **Harness:** `5324f55311642cbb71109734cc5d6f60144aa1f1`, the merge of [PR #208](https://github.com/Lotulune/Copperbench/pull/208). The run was dispatched after both releases existed.
- **Scope:** the published-package checks use `packs_only=true`, so this is installation plus selected Core and data-pack acceptance, not a full mod or desktop certification.
- **Attempts:** both jobs passed on the first attempt of this run.

An earlier dispatch on `eb9223f16` ([run 47842971558](https://github.com/Lotulune/Copperbench/actions/runs/47842971558)) passed `windows-setup`. Its `linux-setup` job stopped during the package identity check, before installing anything. That harness took the Linux binary source from the Windows tag; 0.1.22 is the first release where the two sources differ. #208 binds the Linux package to the source named by the published `LINUX-RELEASE-AUTHORIZATION.json`. That source must be in the history of the signed Linux tag. The Windows check is unchanged.

## Passed checks

Each variant passed 16 lifecycle checkpoints:

- **Provenance:** public package and metadata provenance and the extracted installer identity were checked for 0.1.22 and 0.1.21, together with the bilingual language and theme component checks and offscreen previews. For Linux, the published authorization of each version was downloaded and digest-checked. It names the same candidate and source as the package metadata.
- **Fresh installation:** per-user installation, OS registration and the installed application bytes were checked, along with a smoke test of installed Core data packs: create, edit and export.
- **Fresh uninstall:** user additions, preferences and the external workspace sentinel were preserved.
- **Upgrade:** 0.1.21 was installed and then upgraded to 0.1.22. The version and registration were confirmed. The installed JAR matches the new public payload and differs from the old application hash.
- **After the upgrade:** the user-file, preference, workspace and export sentinels were kept. The installed Core exported `datapack-1.20.1`, `datapack-1.21.1` and `datapack-26.1.x` ZIPs. Normal shutdown worked, and the upgraded uninstall finished with user data retained.

| Variant | Lifecycle checkpoints | Installed 0.1.22 JAR SHA-256 | Upgraded-from 0.1.21 JAR SHA-256 |
| --- | --- | --- | --- |
| windows-setup | 16 passed | `6b67ed104ec4c6b5eee7d54b817533b206cda50716b64b6e13bb0a53df6890af` | `e0778b4d24d4aed7689e854168493072fbef421cdfd894a7d2f2a29ec9fbd223` |
| linux-setup | 16 passed | `7bc6a8b1eddf01c79388711d6173a2e38006aba612659083a3c463366c2e1a7a` | `3f32412d2fb7fb0565749f999a00b4ddaee96e88223fe82dfc28cdbfbd07098e` |

The installed 0.1.22 JAR hashes also match the independent inspections of two packages:

- the public Windows portable ZIP ([verifier 47842958004](https://github.com/Lotulune/Copperbench/actions/runs/47842958004));
- the frozen Linux portable tarball ([consumer 47824644264](https://github.com/Lotulune/Copperbench/actions/runs/47824644264)).

The 0.1.21 hashes are the same as those recorded in [the 0.1.21 acceptance](installed-release-0.1.21.md).

Every downloaded evidence-file digest was checked locally: 163 Windows files and 154 Linux files. Raw results, previews, command logs, task receipts and hash manifests stay in the workflow artifacts.

## Scope

The runners were Windows Server 2025, and Ubuntu 24.04 under Xvfb. The Windows result lists non-ASCII installation paths as unverified, because of how the external Java test driver encodes its arguments.

This run does not certify:

- a Windows 11 interactive desktop, UAC, or MSIX or DEB installation;
- full GNOME Wayland/Xorg sessions;
- real-account CLI workflows;
- full installed Fabric/NeoForge acceptance;
- player controls or saving and reopening a world.

It does not exercise the 0.1.22 generator fixes either. Those were checked in other ways, described in the [Windows record](maintenance-release-0.1.22.md#release-preparation):

- a Fabric 1.21.1 client run on a development export;
- workspace builds on a locally built portable package.

Linux `formalSupportClaim=false` is unchanged.
