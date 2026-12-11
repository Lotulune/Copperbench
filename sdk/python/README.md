# Copperbench Python API

Python 3.11+。`Workspace` 直接调用产品 Core，可连接桌面当前工作区，也可独立打开工作区；`CopperbenchClient` 提供可选的 MCP 调用方式。

按[公开调用路线](../agent-workflows.md)选择入口；W1 字段失败修复、W2 revision／源码 hash 冲突、W3 原任务恢复与真实验收精确导出都有可执行示例。最低合同与不兼容行为见[兼容表](../compatibility.md)。

字段能力、内部名称与游戏注册 ID、冷工程准备、模型回导和可信产物导出见[结构化编辑与验收产物](../../docs/stage-17-agent-workflow.md)。发行包同时提供该文档，以及 [Fabric / NeoForge 1.21.1 Code 生命周期示例](../../examples/agent-native/lifecycle-1.21.1/README.md)。

通用 `workspace.command` / `workspace.query` 的操作参数可查随包 [Core 命令 schema](../../ui-core/schemas/v1.0/command.schema.json) 与 [Core 查询 schema](../../ui-core/schemas/v1.0/query.schema.json)：各 operation 对应的 `payload` 就是关键字参数结构，SDK负责协议封装；跨文件引用的定义也在同一目录。MCP工具的参数以服务端 `tools/list` 为准，不能直接照搬 Core 请求封装。

建模查询的返回结构见 [Core 查询结果 schema](../../ui-core/schemas/v1.0/query-result.schema.json) 和 [资产定义中的 modelingTask](../../ui-core/schemas/v1.0/asset.schema.json)。`elementContext` 记录任务开始时选定的元素与建议路径，`binding` 单独描述当前关联；旧任务可以没有这两项。`state=imported` 或 `binding.state=bound` 均不代表构建或游戏验证已通过。

桌面内可直接使用导航栏的「Python 工作台」：持久控制台、脚本编辑与执行、当前选择、代码补全、异常定位和停止/重启，详见 [Python 工作台使用说明](../../docs/user/python-workbench.md)。源码仓库中的文档路径为 `docs/user/python-workbench.md`，发行包 SDK 可参考本页接口说明。

## 安装与打开工作区

接入前只读检查可运行 `copperbench headless --workspace <path.mcreator|Gradle 工程文件夹> doctor`；它不打开写入会话、不下载依赖，也不创建授权。已有 Native 或 MCP 会话可调用 `workspace.doctor()` / `client.doctor()`。报告区分产品 Java 25、工作区 JDK、wrapper、缓存和未知的网络/渲染状态；查询成功不代表构建或游戏通过。报告结构见随包 [doctor schema](../../ui-core/schemas/v1.0/workspace-doctor.schema.json)。

item/recipe 创建前可调用 `workspace.discover_field_contract("item")`：
`availability` 为 `available`、`not_exposed` 或 `unsupported`，只有
`complete=True` 才提供完整字段与最小创建示例。例如：

```python
contract = workspace.discover_field_contract("item")
if contract["complete"]:
    created = workspace.create_mod_element(**contract["minimalExample"])
options = workspace.field_reference_options(
    "recipe", "blocksitems", search="Items.STICK", limit=20)
```

旧 Core 未公开新查询时返回 `not_exposed`；原 `field_contract()` 的成功返回格式保持不变。
缺失契约统一使用 `NATIVE_FIELD_CONTRACT_UNAVAILABLE`，详情包含 `availableTypes`、
`reason`、`nextAction` 和原始 `environment`；畸形元数据使用 `NATIVE_INVALID_RESPONSE`。
早期草稿的错误码及详情字段迁移见 [SDK 兼容说明](READINESS.md)。
查询不创建探针元素。字段默认值、嵌套输入形状、条件要求、
引用入口和生成器限制来自 Core；最小示例进入八轨道的保存、生成与重开验证。
物品的 `/useDuration` 另带 `defaultWhen`：创建时 `isFood` 为 `true`，或把非食物物品改成食物，
且请求没有给出 `useDuration` 时，Core 写入 32 tick（1.6 秒），与桌面物品编辑器勾选“食物”时一致。
显式给出的值（包括表示瞬间吃完的 `0`）保持不变；已经是食物的物品不会被改写。
真实构建与可信导出的固定样本位于源码仓库：原生代码路线见
`examples/agent-readiness/m1-native/README.md`，结构化元素路线见
`examples/agent-readiness/m1-delivery/README.md`。

在包含本功能的 Copperbench 构建中，SDK 位于 `sdk/python`。也可使用源码中的同名目录：

```powershell
python -m pip install ./sdk/python
```

无需安装第三方运行时依赖。也可以把该目录加入脚本的模块搜索路径，直接导入。

## 连接桌面当前工作区

先在支持此功能的 Copperbench 中打开工作区，再在同一个操作系统用户下运行：

```python
from copperbench import Workspace

with Workspace.connect(r"D:\ModProjects\bell\bell.mcreator") as workspace:
    bell = workspace.elements["copper_bell"]  # 精确名称或稳定 ID
    print(bell["/displayName"])
    bell.update(displayName="铜铃")
    bell["/displayName"] = "共鸣铜铃"
    # 新建与批量字段更新同样经过 Core 校验和持久化。
    item = workspace.elements.new("item", "python_item", displayName="脚本物品")
```

这条路径复用桌面已打开的工作区、任务和 Core，不重新获取写锁，不启动 Java 子进程，也不需要 MCP 或 MCP token。修改通过桌面现有事件通道同步。退出 `with` 只断开此脚本，桌面工作区和任务继续运行；桌面关闭则连接失效，不会自动切换到独立写入。

通用元素检查器在没有草稿时自动刷新外部修改；存在草稿时保留输入并暂停提交，提供“丢弃草稿并加载最新内容”。界面保存使用读取时的 revision，避免静默覆盖脚本已提交的修改。

本地原生协议使用 `127.0.0.1` 随机端口，凭据在操作系统用户目录的 `.copperbench/python-sessions` 中自动发现，使用 POSIX 权限或 Windows ACL 限制访问，不写进项目。凭据随桌面会话启动生成，正常关闭时删除。连接本身不赋予 `UI` 身份，批准规则仍生效。

元素句柄记录读取时的 revision。其他脚本或桌面修改之后，旧句柄写入会得到 `REVISION_CONFLICT`；确认新状态后显式调用 `bell.refresh()` 再决定是否修改。字段读取会刷新该句柄，其他对象的读取不会偷偷刷新它。`update(...)` 一次提交多个顶层字段；下标使用 Core 的 JSON Pointer，赋值立即提交。

桌面工作台会管理独立 CPython 进程，自动绑定 `cb.context`、`cb.data`、`cb.ops`、`cb.types`、`cb.utils` 和 `cb.app`。外部脚本可 `import copperbench as cb`，再调用 `cb.use_workspace(workspace)` 绑定同样的对象接口。它不把 CPython 嵌入 Java 进程，也不开放任意内部 Java 对象。

## 独立打开工作区

```python
from copperbench import Workspace

with Workspace.open(
    r"D:\ModProjects\bell\bell.mcreator",
    launcher=r"D:\Apps\Copperbench\copperbench.exe",
) as workspace:
    print(workspace.workspace_id, workspace.revision)
    for element in workspace.list_mod_elements():
        print(element["name"], element["type"])
```

Linux 的 `launcher` 使用发行包内的 `copperbench.sh`。省略时，从 `COPPERBENCH_EXECUTABLE` 或 PATH 中查找 `copperbench`。开发构建可以传入完整参数列表，例如 `[java, "-cp", classpath, "net.mcreator.Launcher"]`，并用 `cwd` 指定发行资源根目录。

`Workspace.open` 启动一个持续运行的本地 Java 核心进程，通过私有 stdin/stdout 管道直接调用 Core。它不创建 HTTP 端口，不启动 MCP，不读取 MCP 连接文件，也不要求 MCP token。Java 仍使用 Copperbench 自带的运行时；这不是把整个 Java 引擎嵌入 CPython 内存空间。

创建 `tool`、`armor`、`livingentity` 或 `specialentity` 前可查询 `get_mod_element_field_contract` 获取默认值和必填字段。工具可使用默认镐配置；生物需要工作区内已导入的 `mobModelTexture`（文件名含 `.png`），船等特殊实体需要 `entityTexture`（资源名；贴图选择器传入的 `.png` 文件名会自动规范化）；盔甲需要 `armorTextureFile`（已导入的 `<名称>_layer_1.png` 与 `<名称>_layer_2.png` 中的 `<名称>`）。缺少贴图返回 `FIELD_REQUIRED`，找不到资源返回 `FIELD_REFERENCE_INVALID`。过程字段（如 `onEntityHitWith`）必须指向已有的过程，取返回值的字段还要求返回类型一致，否则同样返回 `FIELD_REFERENCE_INVALID`。方块发光使用 `luminance`（例如 `15` 或 `{"fixedValue":15}`），遮光使用 `lightOpacity`；固定值均为 `0..15` 的整数，`lightValue` 不是当前字段名。

物品、方块、实体、音效等原版引用以工作区生成器的映射表为准，可用 `get_field_reference_options` 分页查询。部分原版物品在表里用旧键名，例如煤是 `Items.COAL#0`、木炭是 `Items.COAL#1`。写入 `Items.CHARCOAL`、`minecraft:charcoal` 这类能唯一对应到某个键的名字时，Core 会改存为该键，并在提交结果里附一条 `FIELD_REFERENCE_NORMALIZED`（info）诊断。表里找不到、生成时会被替换成兜底值（如空气）的名字返回 `FIELD_REFERENCE_INVALID`，诊断路径指向具体字段。

正常空闲时，`close()` 或退出 `with` 会发送 EOF，最多等待 30 秒让独立宿主完成保存和本地历史关闭；超时仍会终止该进程。启动或传输故障、请求仍在进行时的关闭继续使用较短的中断预算，不延长请求超时，也不重放操作。`Workspace.connect(...)` 的关闭仍只断开脚本连接。

独立打开采用独占写锁。如果桌面编辑器或另一个脚本已打开该工作区，会返回 `WORKSPACE_WRITE_LOCKED`。需要操作桌面当前工作区时，使用上面的 `Workspace.connect(...)`，也可选择 MCP 客户端。

### 打开现有的 Gradle 工程

`Workspace.open`、`Workspace.attach` 和 `Workspace.connect` 也接受文件夹：其中恰好有一个 `.mcreator` 文件时打开该工作区；没有时，把含 `build.gradle` 或 `build.gradle.kts` 的文件夹作为不是由 Copperbench 创建的 Fabric/NeoForge 工程打开；模组可以是根工程或 `settings.gradle` 包含的某一个模块。

```python
with Workspace.attach(r"D:\ModProjects\emberkit", launcher=r"D:\Apps\Copperbench\copperbench.exe") as project:
    print(project.native_edit_brief())
```

工程的每个文件都是手写文件，产品只在 `.copperbench/` 写入，构建使用工程自己的 Gradle Wrapper。结构化元素、Procedure、注册表、生成与版本复制返回 `GRADLE_PROJECT_OPERATION_UNAVAILABLE`；识别不出版本或加载器的工程仍可编辑，构建返回 `GRADLE_PROJECT_UNSUPPORTED` 并列出原因。开工摘要的 `gameTestSources` 是测试目录，`gameTestHost` 是验收宿主固定的版本：测试一律按 Mojang 映射编译，与工程自己的映射无关。

### 多个脚本共用一个 Core

每次 `Workspace.open` 都要启动一次产品（实测约 6–8 秒），Agent 分多个短脚本工作时这部分开销会重复累积。`Workspace.attach` 先尝试连接桌面或已在运行的后台宿主；两者都没有时，启动 `headless --workspace <file> serve`，再连接它：

```python
with Workspace.attach(r"D:\ModProjects\bell\bell.mcreator",
                      launcher=r"D:\Apps\Copperbench\copperbench.exe") as workspace:
    accepted = workspace.build()
# 下一个脚本再次 attach 时只建立本机连接，并可用 wait_task() 接着等待上一个任务。
```

后台宿主与桌面使用同一份仅当前系统用户可读的连接记录和令牌，只监听 `127.0.0.1`，期间持有工作区写锁。没有已连接脚本、也没有排队或运行中的任务，持续 `idle_timeout` 秒（默认 900，范围 5–28800）后自动退出，并删除连接记录。关闭 `attach` 得到的会话只断开连接，不停止宿主或任务。两个脚本同时启动宿主时，后启动的一方收到写锁冲突后会改连先启动的宿主。

## 修改与任务

先调用 `workspace.native_edit_brief()` 获取开工摘要。标准 Java Fabric 工程（单个类入口、常规目录、显式 Mojang 映射）返回 `ready`，列出入口路径、Core 报告的归属、用户代码块和映射声明。摘要只读，不创建恢复点、不扫描源码树。遇到 `needs_discovery` 时按 `reason` 和 `path` 检查自定义布局，必要时再用 `list_workspace_files`。`ready` 不是写入许可；其他文件的归属仍需分别确认。

临时脚本、任务 ID／回执和待导入的草稿资产放在**当前工作区**的 `.gradle/copperbench-agent/`，不要放在工程根目录或共享的 `GRADLE_USER_HOME`。开工摘要的 `scratchDir` 返回这个相对路径；按需用 `Path(workspace_file).parent / brief["scratchDir"]` 定位并创建。草稿可以作为 `workspace.import_asset()` 的输入，最终资源仍写入 `src/main/resources`。这里不是源码目录：不要让构建或 GameTest 依赖其中的文件。

默认直接编写工作区内的 Java、JSON 与资源，再用产品构建和验证。经 Core 写入时，每次写入前都会建立恢复点；生成器拥有的文件（`list_workspace_files` 或 `read_file` 结果中 `ownership` 为 `generated`）保持只读，只有 `read_file` 结果 `userCodeBlocks` 列出的用户代码块内容可以修改，块外字节必须保持不变。

```python
# 新建手写文件：文件必须尚不存在。
workspace.write_file("src/main/java/com/example/bell/CopperBellItem.java",
                     "package com.example.bell;\n\npublic class CopperBellItem {}\n")

# 替换已有文件：传入当前读取得到的 sha256，磁盘内容变化时返回 WORKSPACE_SOURCE_CONFLICT。
current = workspace.read_file("src/main/java/com/example/bell/CopperBellItem.java")["data"]
workspace.write_file(current["relativePath"], current["content"].replace("{}", "{ }"),
                     expected_sha256=current["sha256"])

# 在生成主类的用户代码块末尾追加一行：保留文件原有的 CRLF/LF 换行和缩进，
# 代码已在块内时不重复写入，并按读取时的 sha256 防止覆盖外部修改。
workspace.insert_user_code("src/main/java/com/example/bell/BellMod.java", "mod init",
                           "com.example.bell.content.BellContent.register();")

# 语言文件由生成器维护：通过 languageKeys 注册表添加名称，下一次构建会写出各语言文件。
workspace.command("create_registry_entry", registry="languageKeys",
                  entry={"key": "item.bell.copper_bell",
                         "translations": {"en_us": "Copper Bell", "zh_cn": "铜铃"}})

# 导入本机纹理、声音或模型：经过预览、恢复点与引用检查；替换不同内容需 confirm_replace=True。
workspace.import_asset("D:/Art/copper_bell.png",
                       "src/main/resources/assets/example/textures/item/copper_bell.png")

# 结构化元素、Procedure 与模板是可选捷径，适合时再用；先用 discover_field_contract() 确认字段。
created = workspace.create_mod_element(
    elementType="item",
    name="copper_bell",
    initialValues={"displayName": "铜铃"},
)

# 返回的是核心结果，保留 diagnostics、revision 和 task 等结构。
accepted = workspace.build()
if accepted["status"] == "accepted":
    result = workspace.wait_task(accepted["task"]["id"])
    if result["data"]["task"]["state"] != "succeeded":
        raise RuntimeError(result["data"])
```

`import_asset()` 需要支持本机导入授权的宿主；旧宿主返回 `NATIVE_OPERATION_UNAVAILABLE`。不带 `expected_sha256` 的 `write_file()` 在旧宿主上被拒绝为无效请求，不会覆盖文件。

以上调用须放在 `Workspace.open(...)` 或 `Workspace.connect(...)` 的会话内部。`build()` / `generate()` / `validate()` / `run_client()` / `run_server()` / `run_game_tests()` 返回任务受理结果；受理不等于成功。`get_task()`、`wait_task()` 和 `cancel_task()` 用于跟进任务；取消成功返回 `cancelled`。`wait_task()` 返回终态及等待期间收集的日志，其超时只结束等待，任务仍可查询或取消。独立会话关闭时会释放工作区并关闭其任务执行器，需运行客户端时应保持独立会话存活；连接桌面的脚本断开不关闭桌面任务。

所有 Core 操作还可以通过统一入口访问：

断线恢复时传入原 taskId 和最后保存的日志序列，不重新调用 `build()`。例如 `workspace.wait_task(task_id, after_log_sequence=last_sequence, on_update=save_increment)`；`on_update` 在下一次查询前接收本次原始增量回执。超时 `NativeApiError.details` 保留本次全部已收到日志与任务身份／状态，任务不会自动取消。传输错误保留原始 details，使用上次成功保存的回执重连。`wait_task()` 返回的 `failed`／`cancelled` 终态仍须由调用者判定业务结果。

`workspace.require_schema()` 在写前确认 Core 握手和普通操作的 `1.0` 合同；`workspace.get_workspace_environment()` 返回生成器、工具链及 `data.fieldContracts`。完整字段合同约 18 万字符；只写原生代码时用 `get_workspace_environment(field_contracts="summary")`，每个合同只保留版本、可用性和字段数量（`data.fieldContractDetail` 为 `summary`），其余环境字段不变。摘要直接从 `data.fieldContracts` 读取；需要某一类型的创建字段时调用 `workspace.discover_field_contract("item")`。只有完整环境回执可传给 `workspace.field_contract("block", environment=environment)`；传摘要会返回 `NATIVE_FIELD_CONTRACT_SUMMARY`，不会隐式发起查询。Native 缺类型合同使用 `NATIVE_FIELD_CONTRACT_UNAVAILABLE`，畸形元数据使用 `NATIVE_INVALID_RESPONSE`；MCP Python／TypeScript 的旧环境提取便捷方法仍使用 `FIELD_CONTRACT_NOT_EXPOSED`。现代字段发现 API 与这些旧环境提取方法分别保留合同。SDK 不自动缓存 revision、hash 或合同。

Native `get_mod_element_editor` 与 MCP `read_mod_element` 的 SDK 编辑器读取默认明确选择 `1.1`；显式传 `schema_version="1.0"` 可保留旧投影。编辑器版本独立于普通操作的 `1.0`，详见[editor schema](../../docs/ai/editor-schema.md)。主线已有的 doctor、生成预检、26.3 预览和版本复制仍按各自协商与授权边界使用。

```python
registries = workspace.query("list_workspace_registries")
workspace.command(
    "create_registry_entry",
    registry="variables",
    entry={"name": "bell_count", "dataType": "number", "scope": "global"},
)
```

`query()` / `command()` 的操作名和 payload 字段沿用 UI-Core 契约，未承诺未实现的任意内部 Java 方法。常用便捷方法包括元素创建/更新、过程更新、生成/构建/校验、客户端/服务器、GameTest 和任务查询。完整公开操作名和参数见本页开头链接的随包 Core 命令与查询 schema，无需读取产品实现。

## 生成前只读预检

```python
preview = workspace.preview_generation()
data = preview["data"]
print(data["status"], data["revision"], data["inputFingerprint"])
for conflict in data["conflicts"]:
    print(conflict["relativePath"], conflict["reasonCode"], conflict["observedOwnership"])
```

`preview_generation()` 查询源文件归属与生成计划，不写文件、不启动 Gradle、不下载依赖，也不申请或颁发授权。Python MCP 客户端提供同名方法；TypeScript MCP 客户端提供 `previewGeneration()`。直接 Core/MCP 调用均使用 `preview_generation` 和空参数。

`data.status` 为 `ready`、`conflicted` 或 `unknown`。`ready` 仅表示本次生成源码保护检查通过；构建、Java 编译、GameTest 和游戏验收仍须分别执行。实际生成会重新检查 revision、路径、归属和逐文件指纹，预检结果不能作为写锁或接管文件的凭证。已有手写源码可继续使用原生路线，迁移归属需要另行明确评审。

`managedPaths` 最多返回 200 项，`conflicts` 最多返回 100 项；总数与 `managedPathsTruncated` / `conflictsTruncated` 明确标记省略。每个冲突保留工作区相对路径、`reasonCode`、预期归属和观察到的归属；越界路径返回 `relativePath=null`，链接路径仅用于定位，不能据此绕过文件读取保护。元数据损坏、无法建立完整计划或无法取得输入摘要时，`reasonCode` 给出原因，不推断为原生或受管工程。

`inputFingerprint` 使用任务快照相同的工作区输入摘要规则，排除缓存、构建输出和运行目录；无法安全读取时允许为 `null`。依赖准备是否需要执行由 `dependenciesRequired` 单独表示。旧 Core 不支持该查询时保留其错误码，不回退到创建探针元素或执行生成。源码冲突任务还在原始诊断的 `message.args.conflicts` 中提供结构化详情，原日志仍保留。

当前真实适配器验证范围记录在源码仓库
`docs/testing/generation-preflight-2026-10-09.md`。

`ELEMENT_CONVERSION_REQUIRED` 表示现有读取器需要转换元素格式；预检会返回 `unknown`，保留原文件，等待旧工程格式升级的明确评审。判断复用 Core 的转换注册表，无需转换的旧格式仍可读取。未来格式、类型不匹配或损坏定义也不会通过预检触发自动保存。

## 版本、授权与错误

每次修改默认使用当前会话最后观察到的 revision，也可显式传 `expected_revision=...`。冲突不会自动重试或覆盖；先检查 `NativeApiError.details`，重新读取状态，再决定后续操作。一次网络或进程故障不触发自动重放写操作。

普通本地工作区操作使用 `HEADLESS / WORKSPACE` 核心权限。创建工作区、历史恢复等受保护操作仍执行现有批准规则，不能通过 `userApproved=True` 伪造桌面用户。需要任务授权时，在打开会话时传入用户签发的 `task_authorization_id`；该 ID 自动附在核心声明支持任务授权的命令中。撤销授权和取消任务不依赖仍然有效的授权。服务器 EULA 规则保留。

在桌面「AI 与 MCP → 任务授权」审查目录、操作和期限后创建授权。要发现已经签发的授权，可在同一系统用户下执行只读命令；此命令不创建授权，也不接受 EULA：

```powershell
# Windows：在安装目录中执行
.\copperbench.exe bootstrap list-authorizations
```

```sh
# Ubuntu deb 安装；便携包改用包内 ./copperbench.sh
/usr/bin/copperbench bootstrap list-authorizations
```

核对返回记录的 `root`、`capabilities`、`active`、`expiresAt`；运行专用服务器还须 `serverEulaAccepted=true`。NeoForge 1.20.1 的 GameTest 使用专用服务器，因此需要覆盖测试工作区的 `run_server` 授权。通过 `Workspace.open(..., task_authorization_id=authorization_id)` 或 `Workspace.connect(..., task_authorization_id=authorization_id)` 携带它。完整流程与各轨道边界见随包[任务授权与自动验收](../../docs/ai/task-authorization-and-acceptance.md)。

```python
from copperbench import NativeApiError

try:
    workspace.build(expected_revision=0)
except NativeApiError as error:
    print(error.code, error.details)
```

独立进程启动等待默认 120 秒，单次 API 等待默认 30 秒，可通过 `startup_timeout` / `request_timeout` 调整。请求超时覆盖发送阻塞和响应等待；其他线程也可以调用 `close()` 中断等待。超时、错位响应或断管会关闭当前连接，防止把迟到的结果误当成下一个请求的结果；失败前是否已写入，需要重新连接或打开工作区核对。独立进程协议独占 stdout，核心日志按产品日志设置保存。

## MCP 兼容

现有 `CopperbenchClient.from_workspace(path, token=...)` 保持原行为，仍连接桌面 MCP 服务。选择 `Workspace.open` 不会改变 MCP 的认证、权限或协议，也不会自动启动桌面应用。

SDK 显示诊断中的原始原因，并保留 `error.code` 与未经改写的 `error.details`。
若 MCP 在进入 Core 前以纯文本拒绝参数，错误码仍为 `MCP_TOOL_RESULT_INVALID`，
显示文本保留服务器的具体原因，`details` 保留完整工具响应；不会自动重放调用。

## 开发验证

在源码检出中运行以下开发回归：

`python -m unittest discover -s sdk/python` 运行 Python 传输与兼容性测试。
`gradlew runNativePythonSmoke` 创建隔离测试工作区，让真实外部 Python 进程通过产品启动器执行元素创建、校验任务、冲突和锁检查；随后连接仍持有写锁的产品会话，验证对象字段修改、跨连接冲突、桌面事件通知、重连和持久化，全程不开 MCP。桌面事件验证使用同一条 Core 订阅边界，未替代实际窗口的视觉验收。
可用 `-PnativePythonExecutable=<python路径>` 指定 Python。Windows 可通过项目的 `scripts/run-gradle-external.ps1 runNativePythonSmoke` 运行。测试输出保留测试工作区路径供排查。

真实构建回归：`gradlew test --tests dev.copperbench.headless.NativeBuildRecoveryTest -Dcopperbench.stage3.fabricBuild=true`。它通过产品启动器和 Python SDK 创建方块、物品、配方与空过程，执行不完整元素的失败探针，验证回滚后仍能生成、构建并检查 jar 内容；日志与哈希保存在 `build/native-build-recovery/`。Windows 可使用 `scripts/run-gradle-external.ps1` 执行同一组 Gradle 参数。

Linux 候选包检查在 `verify-stage15-linux-runclient-ci-smoke.sh` 中用解压后的产品与随包 SDK 执行相同脚本，回执随 CI 归档。单纯 validate/generate 成功或 InMemory 任务模拟不能代替这项构建验证。配方 `recipeSlots` 的空槽使用 `""`，不接受 Python `None` / JSON `null`；空过程可以只提供名称，Core 会保存默认 Blockly 过程体。
