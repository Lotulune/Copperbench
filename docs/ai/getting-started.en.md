# Agent onboarding

[简体中文](getting-started.md) · [The same Trail Block](trail-block.en.md) · [SDK compatibility](../../sdk/compatibility.md)

## Choose one entry

| Situation | Entry | Lifetime/authentication |
| --- | --- | --- |
| Workspace open in Copperbench | Python `Workspace.connect(...)` | Same OS user; shares the live desktop Core. Disconnecting the script keeps the desktop/tasks alive. |
| Independent Python automation | `Workspace.open(...)` | Existing `.mcreator`, installed launcher and exclusive write lock. Keep this host alive until its tasks/client exit. |
| Existing Fabric or NeoForge Gradle project (the mod is the root project or one module) | `Workspace.attach(project_folder)` or `headless --workspace <folder>` | Not created by Copperbench: every file is hand-written and nothing is generated. `workspaceKind` is `gradle_project`; tests go to the brief's `gameTestSources` (inside the mod's module when it is one) and compile with Mojang mappings in a separate host; list the other mods the mod needs at runtime under `hostMods` in `copperbench-tests.json` ([acceptance guide](task-authorization-and-acceptance.md), Chinese). [Scope and limits](../adr/0020-adopt-existing-gradle-projects.md) (Chinese). On the desktop, use **Open folder** on the start page; MCP and the built-in chat start with that window. |
| General MCP client | Desktop **Tools → AI & MCP** | User pairs and supplies a workspace-scoped token. Discover the random loopback endpoint from `.copperbench/mcp-connection.json`; credentials are not in that file. |

Use the [minimal executable examples](../../sdk/agent-workflows.md). Open the workspace and use **Tools → AI & MCP** for pairing; this route does not depend on the **Connect external Agent** help entry in older startup windows. Help text never issues a token. A lost desktop session never automatically becomes an independent writing host.

## Default route: write code, verify through Copperbench

Write the mod as Java, JSON and resources in the workspace, then build and verify it with Copperbench. Structured elements, Procedures and templates are optional shortcuts for content they clearly cover; you do not need to read field contracts before writing code.

- Leave files whose `ownership` is `generated` (from `list_workspace_files` or `read_workspace_file`) to the generator. The exception is the user code blocks of generated Java files: `read_workspace_file` lists them as `userCodeBlocks` (for example the main class's `mod init`), and regeneration keeps their contents. A Core replacement must leave every byte outside the blocks unchanged. One call added to the main class's `mod init` block runs your own class at startup. Edit hand-written files with your own tools, or through Core with Native `write_file(path, text, expected_sha256=...)`. Without a hash, `write_file(path, text)` adds a new file and fails if it already exists. Core writes take a recovery point first.
- Import textures, sounds and models with Native `import_asset(local_file, target_relative_path)`. It grants the local file to the same-user host, then runs the existing preview, recovery point and reference checks. Hosts without this grant report `NATIVE_OPERATION_UNAVAILABLE`.
- Build, then prove behavior with GameTest: `prepare_game_tests()` once, test methods under `src/gametest/java`, then `run_game_tests()` and wait for the original task. A built JAR is not gameplay acceptance.

## Pairing and recovery after losing a token

In **Tools → AI & MCP**, reveal the one-time token before copying the complete configuration. **Copy URL** copies only the address, without authentication. Supply tokens only to a trusted local client, never to a conversation, repository or log.

The current source adds **Reset pairing**; this source change does not publish a new installer. In a desktop version that exposes the action, a user who left the page without saving the revealed token can confirm a reset. Old tokens and MCP connections stop working, while the permission profile stays the same and this action does not cancel workspace tasks already started. Reveal the new token, update the client configuration and reconnect, then query the original task ID instead of starting it again. A failed reset can be retried in the dialog. If the stored permission settings are invalid, close the dialog and explicitly select a valid permission profile, then obtain a token after the service recovers.

If the action is absent or unsupported by the host, reopen the workspace to obtain a new token. Selecting the already active permission profile does not reset pairing. See [current downloads](../releases/current.md) for changes included in each published platform package.

## Discover before writing

These examples describe the current client routes. Published platform versions and package verification are linked from [current downloads](../releases/current.md); discover the connected host's actual capabilities. Check MCP `2025-11-25`, Native transport `1`, Core handshake/ordinary operations `1.0`, and actual catalog/ready operations. Editor queries separately select `1.1`; a successful `1.0` handshake does not establish editor support. Required semantics must not silently downgrade; see [contract floors](../../sdk/compatibility.md).

1. Negotiate/initialize; for MCP inspect `tools/list`, not guessed tool names.
2. Read `get_workspace_environment`: active generator, toolchain/execution, application identity and `data.fieldContracts`. Current main exposes `get_mod_element_field_contract` and `get_field_reference_options`. Native `discover_field_contract(...)` reports available/not_exposed/unsupported without creating probe elements. Types with their own environment contract (block, procedure, function, code and others) report not_exposed with reason `FIELD_CONTRACT_DEDICATED`; `dedicatedContract` is the same contract as the environment's `fieldContracts` entry, and those types can be created. The Native legacy environment helper uses `NATIVE_FIELD_CONTRACT_UNAVAILABLE` for an absent type; MCP/TypeScript legacy helpers use `FIELD_CONTRACT_NOT_EXPOSED`. Core unavailability and malformed metadata retain their distinct errors.
3. Use bounded selected-field lists, then read the target object. Traverse to `nextCursor=null`; discard an incomplete set on stale cursor before starting another traversal. Public project configuration is the source for unexposed mapping settings; do not infer mappings from “Fabric”.
4. Before each write, read the applicable revision/hash. Preserve generated/manual ownership and unknown fields. The [Trail Block example](trail-block.en.md) uses the actual contract and fresh revision.

Reuse one freshly read environment within its preparation step to avoid repeated large reads. There is no implicit TTL cache; re-read after reconnecting or changing workspace/generator/contract context. Native `get_workbench` and `get_mod_element_editor` map to MCP `get_workspace` and `read_mod_element`; their request wrappers differ.

Current main also retains `get_workspace_doctor`/`workspace.doctor()`, `preview_generation`, explicit 26.3 preview and [version-copy negotiation](version-copy-upgrade.md). Doctor and generation preview do not download dependencies, start a build or grant write permission. Modern SDK editor reads select [editor schema 1.1](editor-schema.md); request `1.0` explicitly for legacy editor projections. Ordinary operations remain at `1.0`.

## Repair, resume and deliver

Retain every diagnostic's stable code and original `details`. Correct fields from the exposed contract or follow the actual compiler source path. Revision/hash conflicts retain the newer disk bytes and your unsaved draft; inspect/reread before explicitly retrying a corrected action. Do not parse a stack trace to guess valid input.

Start a long task once and save `task.id`. Poll that original ID with the last persisted `afterLogSequence`. Python `wait_task(..., after_log_sequence=N, on_update=save_increment)` and TypeScript `waitTask(id, { afterLogSequence: N, onUpdate: saveIncrement })` checkpoint original increments. Timeout ends waiting, not the task; transport loss preserves raw errors and the last successful checkpoint. Failed/cancelled tasks remain terminal observations, not success. Do not automatically replay an uncertain write/start response.

The fixed public [W1/W2/W3 runners](../../sdk/agent-workflows.md) cover create/fail/fix, stale revision/source rejection and build/reconnect/exact export. MCP W2 explicitly lacks protected workspace-file editing; full source-hash coverage uses Native. W3 requires a real passed packaged-JAR acceptance task. Ordinary build/export is not acceptance; exact export compares the selected JAR/report/source identities, and historical input requires explicit selection. [GUI build/export](../user/build-and-export.en.md) describes the corresponding creator route.

## Permissions and records

Tokens stay in trusted client memory, not commands, repository, conversation, diagnostics or logs. Existing read-only/workspace/full-access profiles remain enforced. User-issued task grants can scope operations/root/lifetime and be revoked; the Agent cannot issue them, claim UI approval or accept EULA. Cancellation/revocation remain explicit operations. Protected recovery first uses its existing preview and user-authorized apply path.

The SDK [protocol](../../sdk/protocol.md) defines the audited read retry allowlist; writes, unknown tools and plan/service probes stay single-attempt. Optional metrics retain counts/bytes/time only, without payloads or credentials. Record the tested source/artifact identity and actual limitations; a unit fixture or loading smoke is not gameplay acceptance. Manual gameplay/persistence follows [the same first creation](../user/first-creation.en.md).
