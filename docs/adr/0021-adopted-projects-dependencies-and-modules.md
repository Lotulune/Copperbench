# ADR-0021：接管工程第二阶段：模组依赖、多模块与多加载器

- 状态：已采纳。选择 A、B 由项目所有者于 2026-11-29 按建议确认
- 日期：2026-11-28
- 细化：[ADR-0020](0020-adopt-existing-gradle-projects.md) 决定 9 与“已知限制”
- 待办落点：[维护清单第 11 项](../remaining-work.md#下一阶段方向调整)

## 背景

ADR-0020 的第一阶段已经实现，完成标准也已满足：对照实验的裸工程原样构建并通过验收；同一任务上，接管路线与 `.mcreator` 路线评分和验证深度相同，成本更低。按当时的决定，以下两类工程留到第一阶段验证之后再定。

**依赖其他模组的工程。** 按源码，打包 JAR 验收宿主（`GameTestSupport.host`）只做三件事：

- 把被测 JAR 放进宿主的 `run/mods`；
- 编译测试时只引用这个目录；
- 运行时只额外带上该轨道固定的加载器，以及 Fabric API 或 NeoForge。

工程声明的其他模组（例如用 `modImplementation` 引入的配置库）不会出现在宿主里，被测模组因缺少依赖而无法加载。

现在的出路是 `copperbench-tests.json` 的 `workspace` 模式：运行工程自己的测试任务，任务名可以带模块路径（如 `:fabric:runGameTest`）。这条路要求工程自己配好 GameTest，而且有两个缺口：

- 验收结果不绑定被测 JAR 的哈希；
- 不支持必需用例（`GAMETEST_REQUIRED_CASES_INVALID`），没有产品提供的隔离。

**多模块工程。** 识别规则是：

- `settings.gradle` 含 `include` 时记为 `GRADLE_PROJECT_MULTI_MODULE`；
- 同时带 Fabric 与 NeoForge 元数据时记为 `GRADLE_PROJECT_MULTI_LOADER`。

这两类工程可以打开、浏览和编辑，但不能构建和验收。验收用的产物也只在根目录的 `build/libs` 中查找（`GameTestSupport.artifact`）。

常见形态有三种：

- 一个模组加若干辅助模块；
- MultiLoader 模板（`common`、`fabric`、`neoforge` 三个模块）；
- Architectury（同样三分，用 Architectury Loom 插件）。

这三种形态在实际工程中各占多少，没有测量过。

## 决定

1. **验收宿主带上显式声明的模组依赖。**
   - `copperbench-tests.json` 新增 `hostMods`，列出要随被测 JAR 一起放进宿主 `run/mods` 的模组。每项是工程内的 JAR 相对路径，或 Maven 坐标加仓库地址。
   - 宿主编译测试时也引用这些模组。
   - 验收证据为每个附加模组记录来源和 SHA-256，与被测 JAR 一起绑定。
   - 传递依赖同样要列出；缺少时以加载器的报错说明缺什么。
   - Agent 可以按构建脚本填写 `hostMods`，开工摘要同时给出该字段的说明。
2. **支持只有一个加载器模块的多模块工程。**
   - 加载器模块指带 `fabric.mod.json` 或 `neoforge.mods.toml` 的模块。识别时在 `settings` 列出的模块里查找，版本与模组 ID 的读取规则沿用第一阶段（根目录与模块的 `gradle.properties`、元数据中的占位符）。
   - 构建用 `:<模块>:build`，产物取该模块的 `build/libs`。
   - 起步测试放在该模块的 `src/copperbenchTest`。
   - 不改写构建脚本、不为模块新增 Gradle 配置的原则不变。
3. **多加载器工程暂不进入第二阶段。**
   - 等出现实际工程或测得需求后再定。
   - 届时的方向是：一次会话只以一个加载器为目标，目标记在 `.copperbench/workspace.json` 的 `settings` 中、可以切换；每个目标各自构建和验收；公共模块的改动需要分别验收。
4. **检验方式沿用 ADR-0019 决定 7。** 每一项都用一个真实形态的工程完成构建与验收，并在同一任务上记录 Agent 的成本与验证深度：
   - 第 1 项：一个依赖常见配置库的 Fabric 工程；
   - 第 2 项：一个带辅助模块的工程。

## 后果

- 测试配置多一个字段，验收证据多一组附加模组；旧配置不受影响。
- 依赖多的工程仍可选择 `workspace` 模式，两条路并存。
- 第 2 项需要识别器、构建参数、产物位置和起步测试位置都按模块处理；会话、元数据和恢复点仍以工程根目录为单位。
- 多加载器工程在第二阶段仍只能浏览和编辑，原因照旧显示在总览页和诊断中。

## 未采纳的方案

- **自动读取工程的依赖。** 用产品的 init 脚本解析工程的运行时类路径（Loom 的 `modRuntimeClasspath`，ModDevGradle 则要逐个判断哪些是模组），不需要修改文件。不采纳的原因有三：
  - 它要在工程的构建里执行产品代码；
  - 各构建插件的配置名不同；
  - 会把工程的开发期依赖（如模组菜单、调试工具）也带进验收，验收结果因此依赖开发环境。

  显式声明更容易审阅，也能写进证据。
- **在构建脚本中加入测试依赖或产品插件。** 违反 ADR-0020 决定 2。
- **一个会话同时以两个加载器为目标。** 任务、诊断、环境和验收证据都要成对处理。在需求得到确认之前，成本过高。

## 实施进展

**决定 1（2026-11-29）。** `copperbench-tests.json` 的 `hostMods` 已实现，格式与错误码见[验收说明](../ai/task-authorization-and-acceptance.md)：

- Maven 条目先读该版本的 Gradle 模块元数据（`.module`），按 Gradle 的规则选出运行时 JAR：`java-runtime` 用途，优先 `external` 打包而不是 shadow 副本。下载后核对元数据中的 SHA-256。没有元数据时取 Maven 布局的主 JAR。
  - 原因：Loom 发布的模组常把运行时 JAR 带上分类器（如 Cloth Config 的 `cloth-config-fabric-15.0.140-fabric.jar`），只按坐标拼出的地址不存在。
- 下载经 Gradle 用户目录 `gradle.properties` 中的 HTTPS 代理，与工程自己的构建走同一条路。文件保存在产品缓存中，之后不再联网。
- 工程内的 JAR 从冻结副本中取。每项都必须是该加载器的模组 JAR，文件名不能与被测 JAR 冲突。
- 宿主编译和运行都使用这些模组。验收记录的 `hostMods` 给出来源、文件名和 SHA-256，运行结束后再次核对。
- 内置对话指令和开工摘要（`gameTestHost.hostMods`）说明了这个字段。

检验用的工程是对照实验裸工程（Fabric 1.21.1）的副本，加入 Cloth Config 15.0.140：

- 构建脚本用 `modApi` 引入 Cloth Config，模组初始化时用 AutoConfig 注册配置，`fabric.mod.json` 声明依赖 `cloth-config`；
- 两个用例分别断言 Cloth Config 已加载，以及配置按默认值注册并写入 `config/emberkit.json`。

结果（本地证据 `D:\cbx\adr21`，不入库）：

- 不列 `hostMods` 时，工程构建成功，验收以 `GAMETEST_PROCESS_EXITED` 失败，Fabric Loader 报告 `emberkit` 缺少 `cloth-config`。
- 列出后，两个用例都通过。验收记录中 Cloth Config 的 SHA-256 与 `.module` 给出的一致，已验证导出成功，工程原有文件没有改动。
- 验收任务用时 56 秒，其中包含首次下载。

**决定 2（2026-11-29）。** 模组可以是根工程，也可以是 `settings` 包含的某一个模块。

- 识别：只读取字面量写出的 `include`（Groovy 与 Kotlin DSL，可以跨行、嵌套路径如 `:platform:fabric`）。
  - 在根工程和每个模块的 `src/main/resources`（或 `src/main/templates`）中查找模组元数据；模块自己的 `gradle.properties` 覆盖根目录的同名属性。
  - 恰好一处带元数据时，它就是模组模块；其他模块是辅助模块。
  - 以下情况报告 `GRADLE_PROJECT_MULTI_MODULE`，并说明原因：两处都带同一加载器的元数据；`include` 的名字是计算出来的；用了 `includeFlat`；改了 `projectDir`。
  - 同时有 Fabric 与 NeoForge 元数据时，仍报告 `GRADLE_PROJECT_MULTI_LOADER`。
- 任务：构建、导出、运行客户端和服务器都按模块路径执行（如 `:mod:build`），辅助模块只作为它的依赖参与构建。
  - 导出的产物收据取该模块的归档任务。
  - 验收产物取该模块的 `build/libs`。
  - 起步测试写在该模块的 `src/copperbenchTest`。
  - 服务器的 EULA 与端口设置写在该模块的运行目录。
- 冻结副本与输入监视把模块的 `build`、`out`、`run`、`runs` 和 `.kotlin` 当作输出，和根目录的同名目录一样不复制。旧 JAR 因此不会混进验收，模块运行目录里的存档也不会被复制。
- 总览页显示「模组模块」，执行环境给出 `module` 和带模块路径的任务名。会话、元数据和恢复点仍以工程根目录为单位，构建脚本不改动。

检验用的工程同样从对照实验裸工程（Fabric 1.21.1）改出，由根工程、纯 Java 辅助库 `lib` 和模组模块 `mod` 组成。根工程只以 `apply false` 声明 Loom；`mod` 用 `implementation` 引用 `lib`，并用 Loom 的 `include` 把它嵌入 JAR；模组初始化时调用 `lib` 中的方法。结果（本地证据 `D:\cbx\adr21`，不入库）：识别出模组模块 `:mod`；构建、起步测试、验收和两种导出都在该模块上完成；两个用例都通过，其中一个断言辅助库的代码在模组内运行；工程原有文件没有改动。第一次实机运行发现，导出发布只接受根目录 `build` 下的产物，已改为按归档任务所属模块的构建目录核对。

**决定 4（2026-11-29）。** Agent 的成本与验证深度。

- 被试为 Claude Opus 5.5（effort=high），每格一次全新子代理运行。
- 各组依次运行，在同一台机器上，使用同一个已预热的 Gradle 用户目录。
- 提示词沿用 ADR-0020 对比实验的模板；接管组带的是现行内置指令，其中包括 `hostMods` 一句。
- 产品为 #193 的构建产物。

| 组 | 起点 | 结束时上下文（token） | 工具调用 | 时长 | 自己做的运行时检查 | 独立评分 |
| --- | --- | ---: | ---: | ---: | --- | :---: |
| 裸 Gradle | 上面的 Cloth Config 工程 | 80,281 | 18 | 167 秒 | 无（查看 jar、`javap`） | 7/7 + 4/4 |
| 接管的工程，Python SDK | 同一工程 | 81,686 | 7 | 204 秒 | 5 个 GameTest，Cloth Config 经 `hostMods` 装载 | 7/7 + 4/4 |
| 接管的工程，Python SDK | 上面的两模块工程 | 90,195 | 14 | 222 秒 | 4 个 GameTest，其中一个让熔炉实际烧掉两个碎片 | 5/5 + 4/4 |

- **任务**：都是加一个物品「余烬碎片」。
  - Cloth Config 工程上，最大堆叠数取新增的配置项（加载时限制在 1 到 64），右键给予火焰抗性并消耗 1 个。
  - 两模块工程上，燃烧时间规则写在辅助库中，物品注册为熔炉燃料。
- **独立评分**：
  - 在去掉各组自带测试和测试配置的干净副本上，用产品的验收宿主运行同一组 GameTest：Cloth Config 任务 7 个，两模块任务 5 个。
  - 另外检查 JAR 中的模型、贴图和中英文名称，共 4 项。
  - 评分重新构建出的 JAR 与各组自己的 JAR 哈希相同。
  - 没有一组改动构建文件。
- **`hostMods`**：接管组按构建脚本自行在 `hostMods` 中列出 Cloth Config，第一次运行验收就通过。
- **成本对比**：同一依赖任务上，接管路线与裸 Gradle 的上下文几乎相同（多 1.8%），工具调用从 18 次降到 7 次，时长为 1.2 倍。多出的时间换来了带依赖的 5 个运行时 GameTest，裸组没有做运行时检查。两组的独立评分都是满分。
- **两模块组的两处缺口**：
  - 开工摘要按根目录读取 `src/main/...`，返回 `needs_discovery`。Agent 自己读了模块的构建脚本。这一处已修正：摘要现在从模组模块读取，并给出 `module`。
  - `import_asset` 拒绝写入 `mod/src/main/resources`，Agent 改用普通文件写入。这一处已修正：资产工具现在也认模组模块的资源目录，见下文“已知限制”。
- **局限**：每格一次运行，只有一个模型、一个轨道，任务都很小。没有进入游戏客户端，不是游戏内验收。本地证据在 `D:\cbx\adr21-exp`，不入库。

## 已知限制

- 资产工具原先只认根目录下的资源目录，2026-11-29 已修正。模组是某个模块（如 `:mod`）时，资产根包括：
  - 根目录原有的资源目录；
  - 该模块的 `src/main/resources/assets`；
  - 该模块的 `src/main/resources/data` 中的结构模板 `.nbt`。数据 JSON 仍按源码处理。
- 认这些目录的工具：资产页与资产索引、`import_asset`、移动与删除、引用图、模型预览、Blockbench 导入。
  - Blockbench 建议的导出路径放在该模块下。
  - 引用解析先查引用文件所在的资源目录，再查模组模块，最后查根目录。
- 仍不是资产根、写入会被拒绝的位置：其他模块（如辅助库 `lib`）、模块的 `build` 输出、模块下的 `src/main/assets`。
- 是否为被接管的工程，以 `.copperbench/workspace.json` 的 `kind` 为准。生成的 `.mcreator` 工作区不受影响。
- 本地模板与工作区计划只用于生成的工作区，被接管的工程拒绝这些操作，所以模板资产路径没有改动。

## 确认记录

2026-11-29，项目所有者按建议确认：

- A. 依赖来源：显式 `hostMods`，不自动读取工程依赖。
- B. 第二阶段的范围：模组依赖与只有一个加载器模块的多模块工程；多加载器工程暂不做。
