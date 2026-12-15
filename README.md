# 低碳校园资源循环流转桌面系统（campus-loop）

> 《软件构造》分组实验 —— 张颢严、黄昌睿、吕福星
> 一个帮助校园闲置物品"流动起来"的 Java 桌面应用：发布、检索、收藏、流转、评价，并按分类折算低碳减排量。

![登录窗口](docs/截图/01-登录窗口.png)

## 一、功能概览

| 模块 | 能力 | 状态 |
|---|---|---|
| 账号 | 注册、登录、修改密码、账号启停 | 已实现 |
| 物品 | 发布、修改、下架、详情、浏览量 | 已实现 |
| 检索 | 关键词（标题/描述/标签）、分类、价格区间、四种排序 | 已实现 |
| 收藏 | 收藏、取消收藏、我的收藏 | 已实现 |
| 流转 | 意向 → 接受 → 完成 / 取消的状态机 | 已实现（迭代 2） |
| 评价 | 成交后互评、信用分更新 | 已实现（迭代 2） |
| 统计 | 用户/物品/在售/流转/分类分布、完成流转碳减排、CSV 导出 | 已实现（迭代 2） |
| 管理 | 用户管理、分类新增/改名/启停、违规下架、操作日志 | 已实现（日志可追溯） |

![主界面](docs/截图/02-主界面-物品检索.png)

## 二、技术栈

| 项 | 选择 |
|---|---|
| 语言 | Java 8 |
| 界面 | Swing（Nimbus 外观，中文字体适配） |
| 数据库 | SQLite 3 + JDBC（`org.xerial:sqlite-jdbc`） |
| 构建 | Maven 多模块 + Maven Wrapper |
| 测试 | JUnit 4 |
| 打包 | `maven-shade-plugin` 生成可执行 fat jar |

## 三、快速开始

### 环境要求

- 构建需要 JDK 8 或更高；运行已构建的 JAR 需要 Java 运行环境和图形桌面。
- 无需单独安装 Maven，项目自带 Maven Wrapper。首次构建可能需要联网下载 Maven 和依赖。
- 以下命令均在项目根目录（包含 `pom.xml` 和 `mvnw.cmd` 的目录）执行。

### Windows PowerShell：构建并启动

1. 检查 Java 是否可用：

   ```powershell
   java -version
   ```

   如果提示找不到 `java`，先安装 JDK，或使用 IntelliJ IDEA 自带的 JBR，并在**当前 PowerShell 窗口**临时设置路径。将下面的路径改为实际 JDK 或 JBR 目录（目录内应有 `bin\java.exe` 和 `bin\javac.exe`）：

   ```powershell
   $env:JAVA_HOME = 'D:\Program Files\JetBrains\IntelliJ IDEA 2026.2.3\jbr'
   ```

   ```powershell
   $env:Path = "$env:JAVA_HOME\bin;$env:Path"
   ```

   上面的 IDEA 路径仅为示例；设置只对当前窗口生效。重新打开终端后需要再次设置，或自行配置系统的 `JAVA_HOME` 和 `Path`。设置完成后再次运行 `java -version`。

2. 构建项目：

   ```powershell
   .\mvnw.cmd -B -ntp package
   ```

   构建成功会显示 `BUILD SUCCESS`，并生成 `campus-app/target/campus-loop.jar`。`target` 不随 Git 提交，首次克隆或清理构建目录后需要重新构建。

3. 启动应用：

   ```powershell
   java '-Dfile.encoding=UTF-8' -jar 'campus-app/target/campus-loop.jar'
   ```

   如果提示 `Unable to access jarfile`，请确认当前目录为项目根目录且上一步构建成功。出现 SLF4J 日志绑定提示时，只要登录窗口正常显示即可继续使用。

### Git Bash / macOS / Linux

确认已安装可用 JDK，并在项目根目录执行：

```bash
sh ./mvnw -B -ntp package
```

```bash
java -Dfile.encoding=UTF-8 -jar campus-app/target/campus-loop.jar
```

### 数据保存

首次运行会自动建库并写入演示数据，后续运行沿用已有数据库。默认以启动时的工作目录为应用目录；从项目根目录启动时，数据库位于 `data/campus.db`，日志位于 `logs`，配置中的图片目录为 `data/images`。

可通过 JVM 参数 `-Dcampusloop.home=目录` 指定应用目录，数据库默认存放在该目录的 `data/campus.db`；也可通过 `-Dcampusloop.db=数据库文件路径` 单独指定数据库文件，图片目录和日志目录仍按应用目录配置。相对路径按启动时的工作目录解析。

数据库包含使用过程中产生的数据。备份或迁移前请先退出应用并确保没有其他进程访问数据库，再备份数据库文件；如果数据库旁仍有同名的 `-wal`、`-shm` 文件，也应一并保留。如果 `data/images` 中有需要保留的文件，也请一并备份。需要重置时，请先备份，不要直接删除原数据。

### 默认账号

| 角色 | 用户名 | 密码 |
|---|---|---|
| 管理员 | `admin` | `Admin@123` |
| 学生 | `linxiaolv` | `Student@123` |
| 学生 | `chenxy` | `Student@123` |

## 四、项目结构

```
campus-loop/
├─ pom.xml                 父 POM：模块、版本、编码
├─ mvnw / mvnw.cmd         Maven Wrapper
├─ campus-core/            领域模型、枚举、异常、工具、仓储与服务接口
├─ campus-dao/             SQLite 实现、连接与事务、schema 与种子数据
├─ campus-service/         业务规则、校验、统计
├─ campus-ui/              Swing 窗口、面板、对话框、表格模型
├─ campus-app/             组合根 + 可执行 Jar
├─ data/                   运行时数据库（不入库）
├─ docs/
│  ├─ 项目管理/            分工与交接方案
│  ├─ 设计/                需求规格、模块化设计、数据库设计、接口契约、UML
│  ├─ 交接/                每轮交接单
│  ├─ 协作/                Git 规范、会议记录、提交记录
│  └─ 截图/                运行截图
└─ README.md
```

依赖方向单向：`core ← dao / service / ui ← app`。业务层只依赖接口，可注入伪造仓储做单测。

## 五、设计要点

| 模式 | 落点 |
|---|---|
| 单例 | `AppConfig` |
| 工厂 | `DaoFactory`、`ServiceFactory` |
| 模板方法 | `AbstractJdbcDao` |
| 建造者 | `ItemQuery` |

更多见 [模块化设计](docs/设计/模块化设计.md) 与 [UML 类图](docs/设计/UML/类图.png)。

## 六、测试

在项目根目录执行，Windows PowerShell：

```powershell
.\mvnw.cmd -B -ntp test
```

Git Bash / macOS / Linux：

```bash
sh ./mvnw -B -ntp test
```

测试覆盖工具类、数据访问边界、事务回滚、流转与评价业务、统计导出、完整业务闭环，以及 Swing 表格模型和流转按钮权限。

## 七、文档索引

| 文档 | 说明 |
|---|---|
| [小组分工与交接方案](docs/项目管理/小组分工与交接方案.md) | 三人分工、交接机制、DoD |
| [需求规格](docs/设计/需求规格.md) | 角色、功能与非功能需求 |
| [数据库设计](docs/设计/数据库设计.md) | 表结构、索引、事务、种子数据 |
| [接口契约](docs/设计/接口契约.md) | 冻结的接口签名与错误契约 |
| [类图](docs/设计/UML/类图.png) / [登录时序图](docs/设计/UML/时序图-登录.png) / [物品流转时序图](docs/设计/UML/时序图-物品流转.png) | PlantUML 绘制，源文件同目录 |
| [Git 协作规范](docs/协作/Git协作规范.md) | 分支、提交、推送、证据 |
| [会议记录](docs/协作/小组会议记录.md) | 计划会与验收会 |
| [最终差距与交付清单](docs/交付/迭代4-最终差距分析与交付清单.md) | 课程要求逐项验收 |
| [最终测试报告](docs/质量/最终测试报告.md) | 153 项测试与关键场景 |
| [部署与使用说明](docs/交付/部署与使用说明.md) | 发布包、启动、备份和常见问题 |
| [重构与设计模式说明](docs/质量/迭代4-重构与设计模式说明.md) | 迭代4重构和模式落点 |
| [最终提交统计](docs/协作/最终提交统计.md) | 提交、PR、代码和测试统计 |
| [各迭代交接单](docs/交接/) | 三位成员的完成项、依赖和风险 |

## 八、迭代计划

| 迭代 | 内容 | 标签 |
|---|---|---|
| 1 | 分工、接口、数据库、可运行骨架 | `iter1` |
| 2 | 流转与评价业务、CSV 导出、单测补全、界面联调 | `iter2` |
| 3 | GUI 自动化、管理员后台完善、质量检查 | `iter3` |
| 4 | 数据库实例解耦、发布版本固化、测试与交付材料 | `v1.0.0` |

## 九、已知限制

- 评价后主窗口页头的信用分需切换账号或重新登录后刷新
- GUI 暂未提供分页控件，数据访问层已支持分页查询
- 图片本地存储、二级分类属于选做扩展，本版本未包含

## 十、开发约定

- 全项目 UTF-8，Java 8 语法
- 提交信息：`类型(范围): 中文描述`
- 每轮结束必须 `clean package` 与 `test` 双绿后合并
