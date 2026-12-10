# 26.3 预览工作区迁移

[English](preview-26.3-migration.en.md) · [用户指南](README.md)

本说明面向用早期 Copperbench 的 **Minecraft 26.3 预览轨**创建的工作区。预览轨需要显式开启，Fabric 和 NeoForge 各只提供物品、方块、配方、函数和代码五类元素。

## 发生了什么变化

26.3 现在是正式支持的最新稳定轨，两个生成器换成了上游的实现：

| 生成器 ID | 之前（预览） | 现在 |
| --- | --- | --- |
| `fabric-26.3` | Copperbench 原生预览插件 | 内置的 Goldorion Fabric 生成器 `26.3-2026.3-2.10.3` |
| `neoforge-26.3` | Copperbench 原生预览插件 | MCreator 2026.3 的 NeoForge 26.3 生成器 |

生成器 ID 没变，所以预览工作区会直接由新生成器打开，不再需要预览协商。元素按生成器支持的全部类型和字段编辑，与其他正式轨道相同。

## 第一次打开时 Copperbench 做什么

预览模板在工作区里写了依赖锁和依赖校验文件，新模板不使用这些文件。如果留在原处，Gradle 会拿预览的依赖清单校验新模板的依赖，导致构建失败（`Dependency verification failed`）。因此，第一次打开预览工作区时（桌面、headless、MCP 或 SDK 都一样）：

1. 把以下文件移到 `.copperbench/migrations/preview-26.3/preview-files/`，保持原有相对路径：
   - `gradle.lockfile`
   - `gradle/verification-metadata.xml`
   - `gradle/normalize-local-minecraft.gradle`（Fabric）
   - `gradle/linux.lockfile`（NeoForge）
2. 把 `build.gradle`、`settings.gradle`、`gradle.properties` 和 `gradle/wrapper/gradle-wrapper.properties` 的预览版本复制到同一目录。
3. 应用新生成器的工作区模板，并安排 Gradle 设置和代码重新生成。
4. 写出 `.copperbench/migrations/preview-26.3/report.json`。

这个过程不删除任何文件，也只执行一次。如果中途失败，已移动的文件会放回原处，工作区照常打开，下次打开时再试。

## 保留的内容

- 所有元素定义（`elements/*.mod.json`）和 Copperbench 元素元数据。
- 代码元素及其附加源文件。代码元素是锁定代码，重新生成不会覆盖。
- 工作区内的其他文件，包括纹理、声音和手写源码。

## 打开后请检查

- **迁移报告。** 打开 `report.json`：
  - `unsupported` 为空、`complete` 为 `true` 时，不需要处理。
  - 否则按每项的 `code` 处理：

    | `code` | 含义 |
    | --- | --- |
    | `ELEMENT_TYPE_NOT_GENERATED` | 新生成器不生成该类型 |
    | `ELEMENT_DEFINITION_UNREADABLE` | 定义无法加载 |
    | `PREVIEW_VALUES_WITHOUT_FIELD` | 预览值在新定义里没有对应字段，仍保存在元数据中 |
    | `CODE_FILE_MISSING` | 代码元素登记的源文件不存在 |
- **工作区诊断。** 结果中的 `preview_retirement` 一项给出同样的结论：
  - 打开前是 `PREVIEW_26_3_RETIREMENT_PENDING`；
  - 打开后是 `PREVIEW_26_3_RETIRED`。
- **手动修改过的构建文件。** 如果改过预览的 `build.gradle`（例如加了依赖），请对照备份目录中的副本，把改动加到新模板里。新模板的依赖写法和预览不同，不要整体覆盖。
- **构建。** 第一次构建会下载新模板需要的 Gradle 发行版和依赖，比平时慢。

## SDK、MCP 和 Agent 客户端

26.3 的命令、验收和版本复制与其他正式轨道一样直接发送。通过预览协议对 `fabric-26.3` 或 `neoforge-26.3` 发出的请求（`opt_in`、`command` 或 `acceptance`）会被拒绝，代码为 `PREVIEW_TARGET_UNKNOWN`；预览目录中不再有 `previewRequired: true` 的目标。

## 回到预览

新版本已不包含预览插件。需要回到预览状态时，请用旧版 Copperbench，把备份目录中的文件放回原处，并删除 `report.json`。
