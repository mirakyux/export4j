# 版本与当前状态

本文区分已发布候选版、当前开发源码和历史验收。API 使用方法见[文档导航](README.md)，各能力的准确边界见[能力矩阵](capabilities-api.md)。

## 选择使用版本

| 版本 | 获取方式 | 使用前确认 |
| --- | --- | --- |
| `0.1.0-rc.5` | Maven Central，29 个库及 BOM | 当前发布候选。[从 RC4 升级](releases/0.1.0-rc.5.md#从-rc4-升级) |
| `0.1.0-rc.4` | Maven Central，29 个库及 BOM | 历史发布候选。[RC4 迁移与模块变化](releases/0.1.0-rc.4.md) |
| `0.1.0-rc.3` | Maven Central，16 个库及 BOM | 历史发布候选。功能范围见 [RC3 说明](releases/0.1.0-rc.3.md) |
| `develop`／`0.1.0-SNAPSHOT` | 从源码构建，默认本地仓库为 `build/repository/` | 适用于验证当前源码。构建和消费见[发布规范](releasing.md#本地验证流程) |
| `0.0.0-verification-*` | 验收记录中指定的本地隔离仓库 | 用于锁定一次测试的制品和摘要，不是可从 Central 安装的正式版本 |

Java 基线为 21。BOM 对齐同批模块版本。`export4j-designer` 是可选本地应用，`examples` 是示例工程，两者均不进入库发布和 BOM。

## RC5 的变化

Starter 默认将受支持的公式写成可编辑的 Word 公式。HTML 和 Markdown 可按特性启用局部降级，诊断提供源块和 UTF-16 区间。[RC5 升级指南](releases/0.1.0-rc.5.md)

## RC4 新增入口

| 需求 | 入口 | 使用条件与证据 |
| --- | --- | --- |
| 一次配置字体与样式，导出 PDF／DOCX | [`export4j-starter`／`Export4j`](easy-export-api.md) | PDF 可使用已安装字体，普通 DOCX 可在无字体包时导出。XML 支持分节与页眉页脚，也可直接导出 Java `Document`。[验收](verification/easy-export.md) |
| 单格式导出 Java `Document` | `export4j-starter-pdf` 的 `PdfExport`，或 `export4j-adapter-docx` 的 `DocxExport` | 模板、Web 和公式按输入需要另行引入。 [模块选择](easy-export-api.md#按输出格式选择依赖) |
| 直接传 DTO、record 或 JavaBean | [`DocumentTemplate.render(Object)`／`Export4j.xml(String, Object)`](xml-template-api.md#java-对象绑定) | 保留 Map 接口；读取 record 组件或公开 getter，嵌套 List／Map 共用预算；null、日期等需先整理。[验收](verification/easy-export.md#2026-11-14-dto-record-绑定补齐) |
| 按块声明字体、颜色、解析方式并继承全局配置 | [源内容块](content-blocks-api.md) | Java 和 XML 支持显式文本／Markdown／HTML 及公式、表格开关；不自动猜测内容格式。[验收](verification/content-blocks.md) |
| 公式识别与跨格式表示 | [`export4j-math`](math-api.md)和[混合内容编译](rich-content-api.md) | 受限 TeX／Markdown 入口、PDF 矢量与 Word 原生数学；不是 OCR 或完整 LaTeX 执行器。[验收](verification/rich-content.md) |
| 重复导出时复用字体，空闲后释放 | [字体缓存](font-cache-api.md) | 有界缓存和解析租约，不依赖 PDFBox 的系统字体磁盘缓存；[资源生命周期验收](verification/font-cache.md) |
| 复用同一 XML 的静态语法 | [`XmlTemplate.Syntax`／`Export4j.prepareXml`](xml-template-api.md#复用已解析语法) | 按次重新应用主题、资源、parser、绑定与预算；[架构优化验收](verification/architecture-convergence.md) |

浏览器[模板编辑工具](documentation-site.md#浏览器模板编辑)是文档站功能，使用 XML＋JSON 和近似预览；Java 对象绑定在 JVM 中执行。完整 Java 引擎预览、资源包和导出使用[本地设计器](designer.md)。

## 使用前需确认的限制

- 公式文字字体的数量、单字体及合计字节预算超限均严格失败，显式 `TEXT` 候选也不能绕过；受限公式子集及修复证据见[统一入口验收](verification/easy-export.md#2026-11-19-修复结果)。
- starter 可用 `fontRole(name, family)` 登记具名角色及字体变体。需要让业务字体参与默认回退时，显式登记为回退候选。未知角色与缺失变体会报错。[业务字体角色](easy-export-api.md#稳定的业务字体角色)
- PDF／DOCX／HTML 等格式的支持按具体入口分别定义，DOCX 和 PDF 不保证相同分页。现有业务迁移仍需使用真实模板、字体、图片和容量重新验收。

平台覆盖、稳定 API／版本及更广输入兼容的待办，以[能力缺口表](capability-gaps.md)为准；推进顺序见[执行计划](remaining-capabilities-plan.md)。

## 验收记录

PDF 和 DOCX 的输出验收见 [RC5 发布说明](releases/0.1.0-rc.5.md)。正式签名和 Maven Central 远端消费见[发布记录](releasing.md#已发布候选记录)。

[验收导航](verification/README.md)按主题连接实际证据；阶段文件保留各自日期、输入、工具与限制。[ADR](adr/README.md)解释设计取舍，“已采纳”不等于已经完成全部输出验收。发布到 Central、文档站部署和搜索引擎收录是分别验证的结果。
