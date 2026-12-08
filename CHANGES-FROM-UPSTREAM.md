# Changes from upstream

This distribution is based on MCreator `2026.2.33518` at commit `361429609b772039a3eb9ab81662c25b225f1d0d`. The built-in Fabric generator is based on `26.1.2-2026.2-2.8` at commit `abfe19329126b679a26baafe5cade5a75d455528`.

## Integration: MCreator 2026.3.49611 sync (branch `integration/2026.3`, not released)

- Import the MCreator `2026.3.49611` tree (commit `b3bc648485848dca471679fd5d59fc1cabf9ce30`) with a three-way merge against `2026.2.33518`, renames off. Upstream history is not a parent of the merge commit; the tag and commit are recorded here. `main` and released packages still use `2026.2.33518`.
- Keep `generator-26.1.x`, `generator-addon-26.1x` and `mcreator-link/neoforge-26.1.2` as Copperbench plugins (upstream 2026.3 removes them). Hold back upstream `generator-26.3.x`, `generator-addon-26.5x` and `mcreator-link/neoforge-26.3`: their generator names would deep-merge with the native `neoforge-26.3` and `fabric-26.3` tracks.
- Keep the deleted `.idea` files, `FUNDING.yml` and the dependency-submission workflow deleted. Keep Copperbench CI, README and branding; take upstream security fixes (`SingleAppHandler` deserialization filter, `javax.xml.accessExternalDTD`), the per-WebView `http://mcreator/` resource handler in place of the global scheme handler, and upstream fixes in `neoforge-1.21.1`.
- Move to JBR 25.0.5.1 b635.102 (`jbr.version`/`jbr.build` in `gradle.properties`; the download tasks unpack into a versioned folder and link `jdk/jbr25_*` to it, as upstream does) and to Gradle 9.8.2 for the product build and Tooling API, with the wrapper distribution on the mirror and its checksum, and the 9.8.2 wrapper and distribution added to the generator integrity inventory.
- Keep the MCP server that upstream 2026.3 adds (`net.mcreator.ui.mcp`) off: `UpstreamMcpPolicy` never allows it, and its `mcpEnable`/`mcpPort` preferences are not registered, so they are neither shown nor loaded. That server is unauthenticated loopback HTTP outside Core permissions; Copperbench serves MCP through `DesktopMcpRuntime` only.
- Keep Java plugins disabled by default (ADR-0006): upstream 2026.3 removes `hidden.enableJavaPlugins`, Copperbench keeps the preference and the gate in `PluginLoader`.
- Declare `base_types` in the element definitions of the Copperbench generators (1.20.1, Fabric 1.21.1, 26.1.x, 26.2, Fabric 26.1.2/26.2, the 26.3 native tracks and the 26.1x add-on); 2026.3 reads them from the definition instead of Java. The entries translate the 2026.2 `getBaseTypesProvided` methods, including the Copperbench rule that only NeoForge 1.21.1 builds boats without an entity type.
- Test element presence with `?has_content` in the Copperbench generators' mod base templates. 2026.3 passes every element and base type to them, with an empty list when the workspace has none (2026.2 passed only present types, as counts), and names base types `base_<plural>` instead of `base:<plural>`; the old `types["x"]??` checks were always true, so generated mod classes called registries that were not generated.
- `addon-26.1x` entities: 2026.3 removes `isPushableByPiston`, so a pushable entity is also pushable by pistons, the component's default.
- `neoforge-26.2`: map waxed oxidized copper bars, the exposed copper golem statue and the light blue carpet to the Minecraft 26.2 collections. The 2026.3 block list is longer, so the Stage 11 build's seeded picks reached these inherited `datapack-26.1.x` names, which Minecraft 26.2 no longer has.
- Rename the overlay grid fields as upstream 2026.3 does (`spacingX`, `spacingY`, `offsetX`, `offsetY`; defaults 9/9/0/0, offsets measured from the grid origin and allowed from 0). Core paths and the shell's form follow the new names.
- Accept the 2026.3 Launcher versions in the Copperbench plugins' `supportedversions`.
- Retire Minecraft 26.1.2 (`fabric-26.1.2`, `neoforge-26.1.2`) for new workspaces (decided 2026-12-08). `VersionTrackCatalog` keeps both registrations and execution profiles but marks them `unavailable` with reason `TRACK_RETIRED`. Creation through Core, MCP, the SDKs and bootstrap `create-workspace` returns `GENERATOR_RETIRED`, and the Swing generator pickers, loader migration and the golden-compile claim leave them out. Existing 26.1.2 workspaces still open and build on a best-effort basis, and the workspace overview labels them as a retired track. Version copy has no 26.1.2 source: it only copies 26.2 to 26.3. The plugins stay installed because 26.2 imports them. `generator-26.2` needs `generator-26.1.x` (`neoforge-26.1.2`, `datapack-26.1.x`), and `generator-fabric-26.2` needs `generator-26.1.x` and `generator-fabric-26.1.2`. The Bedrock `generator-addon-26.1x` and the `datapack-26.1.x` data pack target are not part of the retirement.
- Quote the JSON values that upstream 2026.3 quoted when its tests began parsing generated JSON strictly (`536e7639a`), plus its later escapes (`7c1a85bd9`, `d8fc270cc`), in the templates Copperbench keeps: `datapack-26.1.x` enchantment `slots` and description, vegetation patch `surface`, `entity_hurt_player` `blocked` (was `TRUE`, which the lenient production parser turned into the string "TRUE"), advancement title and description in `datapack-26.1.x` and `datapack-1.20.1`, and the `"variants"` key of the `neoforge-26.1.2` and `neoforge-1.20.1` block states (also used by 26.2 and Fabric 1.20.1). A scan of the other kept `.json.ftl` field interpolations against the core block definitions found no further unquoted text or checkbox values.
- 1.20.1: add the `feature_no_op` feature template (the mapping to `minecraft:no_op` already existed). `data_component_predicate_damage` stays unsupported, since 1.20.1 has no data components; `GeneratorsTest` skips a block whose toolbox defaults nest a block of the same editor that the generator has no template for (`item_damaged` here). 2026.3 logs Blockly compile errors at WARN, so these gaps, silent on main, failed the sweep.
- Gate the 2026.3 multipart block state format by generator instead of porting it (ADR-0019 decision 3). Block definitions of the kept block templates (1.20.1, Fabric 1.21.1, 26.1.2, 26.2 and the 26.3 native tracks) declare `multipart_block_states: false`; upstream generators such as `neoforge-1.21.1` keep it. `BlockStateFormatSupport` reads the key: the block editor disables the format selector there (a block already using multipart can still switch back), generation refuses such a block with a clear message instead of emitting `if ( )`, the structured block contract explains why `multipartModel` is not writable, and the `GeneratorsTest` sample uses multipart only where it is supported.
- `GeneratorGradleCache`: 2026.3 makes the generated import tree unmodifiable, so the Minecraft source index (written by `neoforge-1.20.1`) is now added to a copy (`ImportTreeBuilder.withIndexedSources`) instead of the shared map; the old code threw `UnsupportedOperationException` during workspace setup.

## 2026-12-08 security backports from MCreator 2026.3.49611

- Backport upstream `4b6764bcfaf8b5791288f1d6122dd96ba8f55637`. The single-instance channel (`SingleAppHandler`) now accepts only `String` objects, which covers the forwarded `String[]` arguments, and rejects every other class before deserializing it.
- Backport upstream `9d3fa657711047e729734e0f7888a09812a40352`. `Launcher` and `IntegrationTestSetup` set `javax.xml.accessExternalDTD` to an empty value, so XML parsers no longer load external DTDs or external entities. The code editor themes still load, because RSyntaxTextArea supplies their `theme.dtd` itself.
- Not backported: the `ZipIO.unzip` fix from the same release (`07d4482207551c5f061bed4d81646a920752b3bf`). Our `ZipIO.safeExtractionTarget` already rejects entries outside the target directory.

## 2026-12-06 0.1.21 trial fixes and Fabric generator recheck (0.1.22)

- Port the `fabric-1.21.1` templates that came from newer Fabric generators to Minecraft 1.21.1 / Fabric API 0.116, so every element type, trigger and procedure block in a full `GeneratorsTest` sweep compiles and the generated mod starts a dedicated server. Swords build their main-hand attribute modifiers directly, because vanilla 1.21.1 `SwordItem.createAttributes` takes an integer and the template passed a float; fractional damage is kept. Procedure blocks that are plain vanilla code come from `neoforge-1.21.1`; `fabric-1.21.1/mappings/` drops the NeoForge `DeferredHolder.get()` suffix; dimension portal templates are explicit ports instead of patches on decompiled source; item JSON no longer emits `neoforge:separate_transforms`; the enchanting table mixin targets `EnchantingTableBlock.isValidBookShelf`; strippable blocks strip in `useItemOn`; client-only triggers are guarded by `EnvType.CLIENT`; walls drop custom block-state properties and MISC entities are not added as natural spawns. `GTServerRun` passes the Fabric `build` and `runServer` task names separately.
- Recheck `fabric-26.1.2` and port `fabric-1.20.1` for the same compile and runtime-only template traps; both pass a full `GeneratorsTest` sweep with the dedicated server run, twice in a row. On 26.1.2 the portal templates are written against the 26.1.2 API instead of patching decompiled source, the enchanting mixin injects at `TAIL`, MISC spawns and client-only triggers are guarded, the chunked blocks init lists every block and the tree fruit decorator is written out. On 1.20.1 about 100 procedure blocks, triggers, the menu-state bridge (`FabricPacket`), variables, biome decorators and the noise-settings mixins, entity AI tasks, init order (mob effects before blocks, brewing after potions), item models, paintings and banner patterns are ported to Minecraft 1.20.1 / Fabric API 0.92.2, and its own `mcitems` utilities name wall signs, armor pieces and custom blocks by their registry names in data files. Still unsupported on fabric-1.20.1: GUI sliders, custom boat textures, block stripping and loom use of item-provided banner patterns.
- Fix 1.20.1 data templates shared with other generators: `datapack-1.20.1` gains dimension, direction, enchantment, fluid, game event, generation step, structure and configured feature mappings and writes dimension types, structures, template pools, recipe unlocking advancements and JSON triggers in the 1.20.1 format. `neoforge-1.20.1` block loot tables use the 1.20.1 shears and silk-touch predicates, `configured_plantgen` wraps `biased_to_bottom` in `value`, and its mappings drop potions, step sounds, attributes, animations, block state properties and game rules that do not exist on 1.20.1. A full `neoforge-1.20.1` sweep still fails to build on its own templates, as before this change.
- Stop vanilla references silently becoming a mapping table's `_default`. The upstream mapper replaced any missing name with the fallback, so `Items.COAL` (keyed `Items.COAL#0` in 1.21.1), `Items.CHARCOAL` and about 400 other modern names became `minecraft:air` or a stand-in. Core stores the name that exactly one mapped output carries and reports `FIELD_REFERENCE_NORMALIZED`, rejects names the generator would replace with `FIELD_REFERENCE_INVALID`, and generation preparation refuses stored fallback references. Tables whose fallback means "none" are not checked.
- Allow unattended workspace creation under chosen directories: `bootstrap allow-unattended-create --root <dir> --label <text>` records a signed policy, and `create-workspace` under that root needs no prompt and reports `approval.source: unattended_create`. It covers creation only; `revoke-unattended-create` and `list-unattended-create` manage the policies.
- Keep removed entries out of saved files. The saved-file merge kept unknown fields and could not tell them from removed map keys, so deleted elements' language keys, deleted language registry entries, removed custom properties and cleared procedure fields returned after reopening. Map-typed values are marked in the known shape (`UnknownFieldPreservingJsonMerge.MAP_SHAPE`) and drop removed keys; the element definition shape includes nulls. `pendingGeneration` keeps only elements still in the workspace.
- Answer `get_mod_element_field_contract` for block, procedure, function, code, loot table, projectile and advancement with `FIELD_CONTRACT_DEDICATED` and the type's own contract as `dedicatedContract`, matching `get_workspace_environment`.
- Build the Wayfinder Bell example with Gradle as its README says, with the wrapper on `services.gradle.org`.

## 2026-11-29 adopted Gradle projects (0.1.21)

- Open Fabric and NeoForge Gradle projects that Copperbench did not create (ADR-0020, ADR-0021): a folder with `build.gradle` or `build.gradle.kts` opens from the start page's "Open folder", `Workspace.attach`/`open` and `headless --workspace` as a `gradle_project` workspace whose files are all hand-written. Core keeps its metadata, recovery points and task records under `.copperbench/`, builds with the project's own Gradle Wrapper and never rewrites build scripts. Building, running, GameTest acceptance in the pinned host and verified export use the version track the project targets; the mod may be the root project or one literally included module. `copperbench-tests.json` `hostMods` adds listed mods (Maven coordinates resolved through Gradle module metadata, or project JARs) to the acceptance host with their hashes in the verification record. Structured elements, Procedures, registries, generation and version copies are refused with their reason.

## 2026-11-23 asset workbench (0.1.21)

- Pick texture fields by thumbnail in the element editor, including texture fields inside structured lists: the field shows the current texture, and a searchable grid lists the workspace textures of the field's texture type. Choices store the MCreator texture name (the path under `textures/<type>/` without `.png`); the earlier suggestion list wrote file names with `.png`, which generators turned into references such as `coppertrails:block/copper_lamp.png` that do not resolve. Values typed with `.png` still match their texture. Thumbnails reuse `get_asset_preview`, cached per content hash.
- Delete assets with a reviewed impact: `preview_asset_delete` lists the files, the asset references that would stop resolving (references from files deleted in the same plan excepted) and the workspace usage found by name; `delete_asset` applies an unchanged plan as one revision after an ASSET recovery point and rolls back on failure. Anything other than assessed cleanup candidates needs `confirmAffectedReferences`; generator outputs and `pack.mcmeta` cannot be deleted. The asset browser deletes single files and cleans up all candidates; MCP and both SDKs expose the pair, and task authorizations treat it as `edit`. UI-Core 1.0 gains both operations and the `asset_deleted` event.
- Classify textures by use and list structure templates: the asset projection reports `usage` for textures (the folder under `textures/`: block, item, entity, gui and the other vanilla folders, or `other`), and the asset browser filters by it. Structure templates (`.nbt`) under `src/main/resources/data` and `src/main/data` are assets of the new `STRUCTURE` category and can be imported, moved and deleted; data JSON stays source. `get_asset_preview` returns `kind: "audio"` with the bytes of `.ogg` and `.wav` files up to 4 MiB, which the browser plays.
- Register sound events as a fourth registry, `sounds`, beside variables, tags and language keys: entries `{name, files, category, subtitle?}` map to MCreator sound elements, so generators keep writing `sounds.json` and sound registrations from them. Names, files (paths under `sounds/` without `.ogg`) and the vanilla sound categories are validated. Sound file details in the asset browser list the events that play a file and register new ones. Removing an event only unregisters it: upstream `Workspace.removeSoundElement` also deletes the `.ogg` files, so `Workspace` gains `unregisterSoundElement`, which keeps them as assets with their own reviewed deletion. UI-Core 1.0 and MCP accept `sounds` as a registry.

## 2026-11-22 data packs as a workspace kind (0.1.21)

- Offer the inherited `datapack-26.1.x`, `datapack-1.21.1` and `datapack-1.20.1` generators in the new-workspace flow, CLI and MCP catalog without a Java package, and project their workspaces as `kind` / `loader` `data_pack`. Earlier projections derived the loader from the generator id (`datapack`), a value outside the UI-Core enum that the shell displayed as Fabric. UI-Core 1.0 gains the `data_pack` value in its loader, track and workspace-kind enums, following the earlier `resource_pack` addition; strict older clients need the updated schema. No generator templates changed.
- Offer and accept only the element types the workspace generator declares templates for. `list_mod_elements` reports them in `availableTypes` and the create dialog lists them, so a data pack is not offered blocks or items; `create_mod_element` rejects other types with `GENERATOR_ELEMENT_TYPE_UNSUPPORTED` instead of storing an element that generates no files. Preview targets keep their negotiated scope. UI-Core 1.0 types `availableTypes` like list item types, since Core already returned the whole first-party catalog there.
- Check data pack content before validation, build and export succeed, whether a generator or a person wrote it: JSON Minecraft cannot parse, resource paths it skips, folders the target version does not read (1.21 singular versus 1.20.1 plural names; multi-version packs that keep both are accepted), `pack.mcmeta` without a format or description, malformed tag entries, and references into the workspace's own namespace that the pack does not define (functions, function tags, tags, advancements, loot tables, recipes and data-driven registry entries). References into other namespaces are not resolved. Problems fail the task with `DATA_PACK_*` diagnostics that name the file, before Gradle runs. Generation tasks are not checked, and mod workspaces are unaffected.
- Start a data pack workspace from an existing data pack ZIP: `create_workspace` `importArchivePath`, `bootstrap create-workspace --import-archive` and a desktop picker in the new-workspace view. Core inspects the archive before writing (pack root or one wrapping folder, declared formats, namespaces; at most 20000 entries, 64 MiB per file and 256 MiB in total; no `..`, absolute or duplicate names), suggests the generator and ID, then copies `data/` and `pack.png` into the generated skeleton. The generator keeps owning `pack.mcmeta`, so only a plain-text description carries over; skipped entries, dropped `pack.mcmeta` fields and the data pack content check are reported in `data.imported`. Under a task authorization the ZIP must lie inside the authorized root. UI-Core 1.0 gains the optional `importArchivePath` payload field and the `imported` result.

## 2026-11-17 Agent route and creation defaults (0.1.21)

- Start the Gradle wrapper as `.\gradlew` from `GradleDaemonUtils.stopAllDaemons` and the Fabric task runner, so builds and daemon stops still find the workspace wrapper when `NoDefaultCurrentDirectoryInExePath` is set.
- Give blocks created through Core the block editor's drop defaults (`dropAmount` 1, empty `customDrop`); they previously generated a loot table that dropped nothing. Plants created through Core also default `dropAmount` to 1.

## 2026-11-11 Notebook refinements and repository reductions

- Refined the new-workspace view, settings, confirmation and open-workspace dialogs, scoped the simple-creation control reset away from embedded workbench views, and let composer option menus open below when there is no room above, for 0.1.20.

## 2026-10-30 Notebook interface and Agent approvals

- Restyled the product shell, simple creation, professional workbench, dialogs and specialist editors as the Notebook interface with shared element identity plates and short reduced-motion-aware transitions; kept professional Agent approvals visible above the run settings and shared CLI permission guidance across both workbenches for 0.1.19.

## 2026-10-23 previews, professional Agent and Blockbench

- Added static model/element previews and the shared professional Agent workflow; kept Blockbench recovery preparation responsive and saved-model synchronization active after navigation. Added the Three.js license to distributions for 0.1.18.

## 2026-10-22 creator guidance and assistant workflow

- Restored legacy native CLI conversation continuation without a model override; retained attachment cleanup ownership after message truncation, kept attachment failures bilingual during locale changes, and corrected compact mode-label spacing for 0.1.17.
- Added bilingual Simple creation onboarding and runtime messages, live model discovery/manual selection, reasoning effort, file/image attachments and per-conversation permission controls for the host CLI adapters.
- Added safe Markdown/copy, history export/deletion/capacity recovery, and corrected Stop/draft/attachment cleanup feedback.
- Refined the native startup tour, mode selector and delivery controls; omitted inactive Simple-mode sidebar derivation while retaining session/draft/task ownership. Native scale checks now retain failure evidence and exact-source Windows comparison samples.
- Collected the upstream license texts for production UI dependencies and bound package verification to the notice file in the tested source.

## Stage 0 product changes

- Added the Copperbench `0.1.0` distribution identity, `dev.copperbench.studio` application ID, `dev.copperbench` product namespace, and `.copperbench` user-data directory.
- Replaced launch, window, About, workspace-selector, installer, MSIX, icon, logo, and splash branding. The user-provided Copperbench icon master is retained in `assets/branding`, and its 23 deterministic platform derivatives are locked in `compliance/branding-assets.lock.json`.
- Removed `pylo.svg` from processed product resources while retaining textual upstream copyright and GPL attribution.
- Added an offline distribution Web API and disabled automatic news, update, analytics, and Discord connections. Explicit upstream documentation and source/license links remain available where attribution or compatibility requires them.
- Renamed the application JAR and Windows launcher to `copperbench.jar` and `copperbench.exe` and added product/source metadata to the JAR manifest.
- Bundled the audited Fabric generator as `generator-fabric-26.1.2` and verified that its 704 packaged entries match the reproducible source-built plugin content.
- Pinned the Windows runtime to JetBrains Runtime with JCEF `25.0.3+1-b329.124`; its 551-file content lock is stored with the stage 0 evidence.

## Build and test fixes

- Removed the in-tree `vendor/fabric-generator` copy of the Fabric generator source. The bundled `plugins/generator-fabric-26.1.2` plugin is the maintained copy, the upstream tag and commit stay pinned in `compliance/baseline.lock.json`, and `scripts/stage0/Test-Baseline.ps1` checks a separately cloned upstream checkout against that lock.
- Resolve unchanged Fabric and NeoForge 26.2 templates, procedures and triggers from their 26.1.2 generators through generator imports instead of shipping byte-identical copies; each 26.2 plugin keeps its own mappings, definitions, variables, workspace base and changed templates, and declares its baseline plugin as a dependency.
- Keep task entry points bound to their selected task, preserve log reading position with readable follow-status text, and confine keyboard navigation to the topmost product-shell dialog with focus restored after pairing completes.
- Refresh authorization, history, function snippets and workspace group labels with the selected locale while retaining user drafts and selections.
- Add explicit desktop MCP pairing recovery with old-credential/session invalidation, unchanged permissions and task ownership, and complete-configuration copying only after token reveal.
- Route current user/developer documentation through the platform release index while keeping historical acceptance records and published identities intact.
- Share themed, branded native prompts across the workbench, Java setup wizard and standalone updater; preserve locale/theme at update launch, keep long messages scrollable, and show measured progress only when available.
- Open indexed JSON models in Blockbench with the existing recovery lifecycle, prepare launches off Chromium's callback thread, and show setup and launch feedback directly at their entry points.
- Dispatch Core bridge requests in order off Chromium's message-router thread, prune non-asset directories from resource listing, and reject dependency snapshots with newer workspace inputs before hashing contents or loading unusable vanilla catalogs.
- Compare recovery points with the working tree without staging files or writing Git objects during history/health reads; stop comparing a recovery point at its first changed input.
- Reuse desktop-compatible request IDs for preview capability and version-copy queries on JCEF origins without `crypto.randomUUID`.
- Snapshot conditional base/global generator targets before element mutations, reject failed base generation, and disambiguate Fabric model-layer registration so failed element probes cannot poison later builds.
- Register 26.3 exact targets behind per-operation preview negotiation; keep workspace-scoped opt-in separate from permissions, protected approval, EULA and published support.

- Exclude Copperbench runtime metadata and workspace write locks from legacy local-history indexing while preserving authored files and existing history ignore rules.
- Resolve persisted Java generator identities and execution profiles independently of the four display tracks, preserving older workspaces when a display track rotates.
- Add separately negotiated required-case manifests across Native/MCP/SDK, bind each manifest to one task and host, and revalidate required identities at verified export while retaining the strict v1.0 projections.
- Align Native missing-contract errors and preserve diagnostic braces across SDK/UI consumers; expose safe per-file generation conflict navigation without changing source ownership.
- Use one Native discovery query on advertised hosts, retain compatible GameTest shortfall codes, and enrich portable verified-export evidence with observed toolchain and acceptance metadata.
- Label the legacy HTTP eval harness as protocol-contract coverage, retain compatible case identifiers, and verify both SDK conflict codes and original Core diagnostics.
- Load the external application JAR from the Windows launcher instead of embedding a second copy, so runtime and package identity checks refer to the same bytes; verify the real launcher through read-only doctor in Windows CI.
- Extract the Windows NSIS compiler directly into its tool directory and repair missing compiler/plugin files independently; reject incomplete downloads before installer compilation.
- Normalize copied workspace `gradlew` launchers to LF and mark them owner-executable on POSIX so cold managed dependency preparation can start them before later generation stages.
- Apply the configured Gradle offline mode to managed build, test and client processes, including Native SDK tasks, without duplicating explicit offline arguments.
- Protect unsaved React element and function drafts, as well as source drafts, through the native workspace close confirmation.
- Added a shared structural Blockbench texture reader for the asset graph and round-trip inspection, including array textures, UUID/index face bindings, embedded images, local files and external references. Intentional deletions remain reviewable changes, not automatic import vetoes. Regression inputs include the original lantern review models and a native Blockbench 5.1.6 save.
- Resolve generated metadata, GameTest starters and generation diagnostics from the persisted workspace mod ID before legacy projection defaults. A real Fabric 1.21.1 packaged-JAR smoke test covers `Copper Signal Lantern` / `copper_signal` with a newly generated loading assertion.
- Increased the JCEF cold-start preload wait from 5 to 30 seconds.
- Added the standard FlatLaf artifact to the test runtime so Windows native window resources are available to UI integration tests.
- Corrected the Windows CopySpec so `lib/copperbench.jar` is included in ZIP, installer, and MSIX payloads.
- Restricted MSIX assets to PNG files, made MSIX rebuilding overwrite-safe, and changed the Windows packaging shell to `pwsh`.
- Added reproducible branding generation, package scanning, clean-build reporting, runtime/content locks, and G0 evidence aggregation scripts.

## Compatibility identifiers retained

- The `net.mcreator` Java namespace, `.mcreator` workspace extension, core version `2026.2`, plugin IDs such as `mcreator-core`, and upstream file formats remain unchanged where plugin or workspace compatibility depends on them.
- MCreator, Pylo, Minecraft, Fabric, NeoForge, and Blockbench names are used only for source attribution or compatibility descriptions, not as the Copperbench product brand.

## Known follow-up work

- Windows 10 is out of first-release scope. The NSIS installer and `SupportedPlatform` refuse builds older than 22000. Clean-machine G7 evidence is Windows 11 Hyper-V only.
- Public Git history starts from this Copperbench tree. It is an independent GPL derivative of MCreator, not an official Pylo distribution.
- Legacy workspace conversion fixtures with the Fabric generator and the full generator Gradle matrix are tracked for G1/G2 rather than the G0 build gate.
- Public identity is Copperbench. First public distribution is unsigned GitHub Releases with no product website, store listing, or Authenticode (ADR-0015). Product ID `dev.copperbench.studio` is a reverse-DNS identifier, not a live website.
- G7 is closed as passed: the Windows 11 Hyper-V guest completed silent install/upgrade/uninstall with the NIC disconnected, preserved workspace/user data, and kept the guest GUI process alive through the 10-second check. Evidence: `evidence/stage-8/2026-08-23/hyperv-g7-guest-checks.json`.

## Stage 3 Fabric 1.21.1 vertical slice

- Added a Copperbench-owned Fabric 1.21.1 generator for the bounded block, item, shaped recipe, simple procedure, texture and localization slice.
- Based build layout and version pins on FabricMC's official `fabric-example-mod` branch `1.21.1` at commit `a4c6556aeab4eb100f9f0e3c11d44175384796e6`; no unavailable Goldorion 1.21.1 branch was claimed or copied.
- Added validation, generation, Gradle build, safe artifact export and managed `runClient` task gateways, with structured logs and diagnostics.
- Expanded first-party MCP tools to CRUD, validation, generation, build, export, run client and task reads through the shared application service.
- Froze UI-Core Schema `1.0`, retained the `0.1` schemas and fixtures, and added unbound Java/TypeScript JCEF bridge endpoints for stage 4 integration.

## Stage 4 product shell

- Added the offline React/JCEF product shell with versioned UI-Core, window-action and isolated legacy-plugin transports.
- Added recoverable JCEF browser hosting; a real renderer-process termination smoke test verifies browser/transport recreation while retaining the committed Java workspace session.
- Added Windows custom non-client handling for drag, eight-way resize, Snap Layout hit testing, system menu, minimize/maximize/restore, multi-monitor DPI changes and dynamic system-frame fallback.
- Added a real `JavaPlugin` C-level Swing fixture compiled and loaded through `PluginLoader`, while retaining Java plugins as an explicit full-trust opt-in.
- Added Playwright visual baselines for 1366×768 at 125%, 1920×1080 at 150%, 2560×1440 at 175% and 3840×2160 at 200%.

## Stage 6 remainder and stage 7 G slice

- Added a first-party four-track catalog: latest Minecraft 26.2 (preview generate), previous stable 26.1 (preview), and maintenance tracks 1.21.1 (supported) and 1.20.1 (preview generate).
- Added copy-only Fabric/NeoForge loader migration and upstream workspace import. Source trees are hashed and never written; unknown fields are preserved and reported.
- Added asset publish batches and resource-pack test-client preparation (`run/resourcepacks` + `options.txt`). `prepare_resource_pack_client` still does not launch Minecraft. A Fabric 1.21.1 `runClient` probe later listed `file/copper_ready_pack.zip` in ResourceManager.
- Exposed the new operations through UI-Core 1.0, MCP tools and headless commands.
- After a complete 1.21.1 loader copy, the destination generator validates and generates into the copy. Source trees stay unchanged. Gradle rebuild of the copy is gated by `copperbench.stage7.migrationBuild`.
- Added first-party Fabric/NeoForge 26.1.2 vertical-slice generation (Java 25 pins). 26.1 stays preview until a golden compile is claimed. Same-version 26.1 Fabric↔NeoForge copy and rebuild are enabled.
- Added first-party Fabric/NeoForge 1.20.1 maintenance vertical-slice generation (Java 17 pins, `ResourceLocation` ctor, NeoForge userdev/`mods.toml`/`RegistryObject`). Same-version 1.20.1 Fabric↔NeoForge copy and rebuild are enabled. Golden compile remains gated.
- Added first-party Fabric/NeoForge 26.2 latest-track vertical-slice generation (Java 25; Fabric Loader `0.19.3`, Fabric API `0.158.0+26.2`, NeoForge `26.2.0.63`). Same-version 26.2 Fabric↔NeoForge copy and rebuild are enabled. Golden compile remains gated.

## Stage 8 G7 automation slice

- Added a machine-readable release manifest (`get_release_notes` / `headless release`) with the four-track matrix, honest golden vs generate-ready claims, known limitations, and the final machine-verified G7 status.
- NSIS uninstall now defaults to keeping `$PROFILE\.copperbench` in both UI and silent/upgrade paths, and no longer deletes the upstream `.mcreator` folder. User-chosen workspace directories are never removed.
- Release notes now include the Windows export layout contract and the first-party plugin compatibility inventory. Existing `build/export/win64` is checked when present.
- Added a Windows 11 silent install/upgrade/uninstall rehearsal against an isolated directory. It refuses to run if a real Copperbench uninstall key exists, preserves a planted workspace and `.copperbench` entries, and writes evidence under `evidence/stage-8/`.
- Added Fabric and NeoForge 1.21.1 cache-warm then Gradle `--offline` build gates. This is software offline mode after dependencies are cached, not an OS network disconnect.
- Clean Windows 11 G7 install/upgrade/uninstall ran in a Hyper-V guest (`Copperbench-G7`) with the NIC disconnected. Workspace and `.copperbench` survived uninstall. The final 2026-08-23 rerun also kept `copperbench.exe` alive through the 10-second guest check. Evidence: `evidence/stage-8/2026-08-23/hyperv-g7-guest-checks.json`.
- `list_installed_plugins` (UI / MCP / `headless plugins`) returns the live first-party and user plugin inventory with A/B/C/X classification and does not load Java.
- First-party mod-element slice is machine-readable (`elementCoverage` / `get_element_coverage` / `headless elements`): block, item, recipe, procedure on all eight generators. Imported upstream types are listed read-only; updates are rejected.
- Upstream MCreator tools are mapped in `upstreamTools` / `get_upstream_tools` / `headless upstream-tools` onto new UI, legacy window, unsupported, or out of scope. The legacy window is not a visual promise.
- U0 visual direction is closed: Direction A (workshop / left rail + inspector) is the shipped shell. Packaged `copperbench.exe` and `runMCreator` default to `-Dcopperbench.productShell=true`. Opt out with `false`.
- Authenticode and public brand remain postponed (GA). JCEF product-shell Snap/DPI (`HTMAXBUTTON=9`, `WM_DPICHANGED` 144) and Fabric 1.21.1 resource-pack client load are claimed from 2026-08-20 evidence.
- Added a first-release feature-coverage audit and a development-stage component inventory (not a signed production SBOM). Added `docs/user/README.md`.
- First-party 26.1/26.2 Fabric uses unobfuscated Loom. Fabric 26.1 is pinned to Minecraft `26.1.2` and Fabric API `0.155.2+26.1.2`. NeoForge 26.1 is pinned to Minecraft `26.1.2` / NeoForge `26.1.2.95`. Compile and runClient probes succeeded for Fabric/NeoForge 26.2 and 26.1.2; those four generators are now `SUPPORTED`.
- Added an honest Fabric 1.20.1 compile probe (`scripts/verify-fabric-1201-compile.ps1`). The 1.20.1 generator now emits Gradle 8.8 (matching fabric-loom 1.7). Cache-warm and `--offline` produced a jar. runClient and golden status are not claimed.
- Fabric 1.20.1 `fabric.mod.json` now depends on `java >=` the profile release (17 for 1.20.1). The runClient probe saw `COPPERBENCH_STAGE7_FABRIC1201_READY`. Fabric 1.20.1 is now `SUPPORTED`.
- NeoForge 1.20.1 pin is NeoForged Forge `1.20.1-47.1.106` (`net.neoforged:forge` + userdev 7.0.165). Cache-warm compile produced a jar. The runClient probe saw `COPPERBENCH_STAGE7_NEOFORGE1201_READY`. NeoForge 1.20.1 is now `SUPPORTED`. Gradle `--offline` for this track is still not claimed.
- First launch asks whether the user is in mainland China. Choosing yes writes Huawei Cloud Gradle-distribution and Aliyun Maven/Plugin Portal mirrors into `%USERPROFILE%\.copperbench\gradle`, and rewrites workspace wrapper URLs away from `services.gradle.org`. The setting remains available under Preferences → Gradle.
- Workspace Gradle setup shows download progress (file name, bytes, percent). A distribution pool copies an already-extracted Gradle install into the hash folder for the current wrapper URL so official and China-mirror URLs do not re-download the same version.
- Current trusted-preview and Stage 9 closure work is specified in [PRD-NEXT.md](https://github.com/Lotulune/Copperbench/blob/07924ba11a00a8bab9ac1b720bbc01867f27a506/PRD-NEXT.md) (status index: `docs/remaining-work.md`). New Workspace generator plugins cover Fabric and NeoForge 26.2, 26.1.2, 1.21.1, and 1.20.1. The product shell, MCP, and headless share `list_new_workspace_generators` / `create_workspace`; the Swing dialog remains as fallback. Eight empty-workspace generator compiles and the real-workspace asset browser are covered by Stage 8 evidence.
- Mainland-China mirrors also rewrite `libraries.minecraft.net` to BMCLAPI. Fabric Maven and NeoForge specialised repositories stay official. Workspace generators for 26.x and 1.21.1 share Gradle 9.7.0; 1.20.1 stays on 8.8. Windows export copies ready Gradle installs from `~\.copperbench\gradle` or `~\.gradle` into `gradle-dists` when present, and startup seeds them into the shared Gradle user home.
- About dialog now opens the development-test user guide (`docs/user/README.md` or bundled `user/README.md`). The Windows export recipe copies that file into `user/`.

## UI/UX readability and localization pass (ui-ux-readability-i18n)

- Raised product-shell `--text-sub` to WCAG AA contrast in both themes (dark `#7d8798`, light `#66707b`; previously ~2.4-3.0:1) and added `--accent-copper-fill` / `--text-on-accent` tokens so filled buttons and active tabs keep white text at >=4.5:1 (dark theme was 3.3:1).
- Softened the hard-coded neon advancement-toast preview colors; element type badges and active filter pills in workbenches now use theme tokens and Chinese labels.
- Rewrote the in-app help user-guide sections in plain user-facing Chinese, removing internal jargon (UI-Core, headless, JVM flags, reason codes) and the source-document callout.
- Localized bundled `plugin.json` display names/descriptions into Chinese. The third-party Goldorion Fabric generator keeps its English name for attribution; only its description is localized. Plugin IDs are unchanged, so plugin and workspace compatibility is unaffected. The product-shell plugin compatibility center shows Chinese labels with the original English names as subtitles.
- Technical identifiers remain English per the shell i18n policy: enum states (VALID/DRAFT), task kinds, raw logs, and MCP permission profile names are not translated.

## First-creation and public-route documentation changes (2026-10-15 source)

These are unreleased source changes; this entry records implementation, not a new package or runtime acceptance result.

- `src/main/java/net/mcreator/ui/workspace/selector/WorkspaceSelector.java`: add the native **First creation · Trail Block** and **Connect external Agent** help entries while retaining existing new/open workspace actions. Agent help points to the existing workspace/AI-MCP setup and does not issue a token.
- `src/main/java/net/mcreator/ui/dialogs/workspace/NewWorkspaceDialog.java`: add the first-creation entry using the Fabric 1.21.1 preset (`First Creation`, `first_creation`, `com.example.firstcreation`) with the existing directory validation and explicit creation confirmation.
- `src/main/java/net/mcreator/ui/dialogs/workspace/AbstractWorkspacePanel.java`: pass the first-creation preset through the existing native workspace-panel path rather than introducing an independent workspace format or creation service.
- Add paired Chinese/English public routes from installation to saved element, build recovery, client behavior/persistence and delivery. Move the Agent block example out of the GUI tutorial; persistence now requires normal exit followed by a new client process reopening the same world. Preserve published 0.1.5 behavior and historical 0.1.4 screenshot/evidence identities.
- Extend only the explicit public-guide/SDK allowlists in `platform/export.gradle`, retaining legacy `user/` copies and repository-relative `docs/` / `sdk/` paths. Do not copy private sessions, authorization stores, user workspaces or release caches. This does not change versions, signing or publishing.
