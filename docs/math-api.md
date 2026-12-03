# 可选公式 API

`export4j-math` 提供受限 TeX 转换和 Markdown 公式识别。使用端不用维护公式正则、Java2D 轮廓捕获或 TeX→OMML 转换器。该模块按需引入，核心模型、普通 Markdown 导入和输出后端不依赖公式库。

公式模块自 `0.1.0-rc.4` 提供。下文标明的 RC5 公式子集属于本地候选版。发布版用法见 [RC4 说明](releases/0.1.0-rc.4.md)。

## 从 Markdown 导出 PDF 和 Word

引入 `com.mirakyux.export4j:export4j-starter` 后，`Export4j` 会识别 Markdown 中的公式。以下源文本可用于已发布的 RC4 及 RC5 候选版。PDF 生成矢量公式，DOCX 生成原生可编辑公式。

```java
import com.mirakyux.export4j.Export4j;
import java.nio.file.Path;

try (var export = Export4j.builder().build()) {
    var document = export.markdown("The result is $x=\\frac{a+b}{c}$.");
    document.pdf(Path.of("report.pdf"));
    document.docx(Path.of("report.docx"));
}
```

PDF 正文使用可用的本机字体。需要固定字体、混合 HTML 表格或逐目标降级时，见 [Starter 配置](easy-export-api.md)和[混合内容与跨格式公式](rich-content-api.md)。

## 引入与直接转换

| 需求 | 坐标 | 入口 |
| --- | --- | --- |
| TeX 矢量轮廓 | `export4j-math-core` | `TexVectorMath.vector(...)` |
| Markdown／HTML 等语义输入中的视觉公式 | `export4j-math-web` | `ContentImporter.builder().formulaProcessor(VisualMathContent.processor())` |
| Word 可编辑公式树 | `export4j-math-docx` | `DocxTexMath.parse(...)` |
| Markdown／HTML 整篇导出可编辑 Word 公式 | `export4j-math-docx-web` | `DocxMathContent.read(...)`、`DocxAdapter.writeMath(...)` |
| 同源跨格式导出 | `export4j-math` | `TexMath`、`MarkdownMath`、`MathContent` |

公式类型按职责归入 `com.mirakyux.export4j.math` 下的不同包。`api` 提供 `MathOptions` 和 `MathException`，`core` 提供 `TexVectorMath` 和 `MathTextFonts`，`web` 提供 `VisualMathContent`，`docx` 提供 `DocxTexMath`，`docx.web` 提供 `DocxMathContent`。只使用原生 Word 公式时可使用 `math-docx` 或 `math-docx-web` 的对应入口。

使用 BOM 对齐 Export4j 模块版本。

```kotlin
dependencies {
    implementation(platform("com.mirakyux.export4j:export4j-bom:0.1.0-rc.4"))
    implementation("com.mirakyux.export4j:export4j-math")
}
```

```java
import com.mirakyux.export4j.math.api.MathOptions;
import com.mirakyux.export4j.math.TexMath;

var options = MathOptions.builder().fontSize(14).display(true).build();
var vector = TexMath.vector("\\frac{a+b}{c}", options);
var nativeMath = TexMath.docx("\\frac{a+b}{c}", options);
```

`vector` 返回现有 `InlineVector`，可用于 `Paragraph.mixed`、`Heading.mixed`、`NumberedItem.mixed`、`BulletItem.mixed`、`TableCell.mixed` 和显式 HTML 图片资源登记。PDF／SVG／PNG 继续由共享布局与后端绘制真实曲线；不启动 TeX、浏览器、Office 或打印服务。公式是不可拆的原子内容，此直接转换入口不自动缩放到行宽。调用方显式提供正文字体，并预留足够的固定行高。

矢量坐标与字号单位是 pt，轮廓相对基线。`logicalText` 保存 TeX，仅将换行、回车和制表符替换为空格，以满足行内阅读文字契约；原 Markdown 源码范围由 `FormulaSpan` 保留。PDF ActualText、搜索和逐字选区是不同能力，不能把阅读文字当成逐个 TeX 字符的轮廓坐标。

`docx` 返回既有 `DocxMath` 类型树，可绑定到 `DocxMathDocument` 后交给 `DocxAdapter.writeMath`。原生公式字号继承宿主段落，`fontSize` 只控制矢量排版。原生树不自动参与 PDF 排版。

## 将 Markdown 或 HTML 导出为可编辑的 Word 文档

使用 `export4j-math-docx-web` 和同版本 BOM。`DocxMathContent.read` 将正文、表格和支持的 TeX 公式编译成 `DocxMathDocument`。`DocxAdapter.writeMath` 将它写入调用方持有的流，Word 负责公式宽度和分页。`read` 的配置回调接受导入样式、元数据、页面设置、图片和额度。遇到不支持的 TeX 或额度错误时，编译明确失败。需要公式宽度预检或图片回退时，可选择 `MathContent`。 [混合内容与跨格式公式](rich-content-api.md)

```java
import com.mirakyux.export4j.adapter.docx.DocxAdapter;
import com.mirakyux.export4j.math.docx.web.DocxMathContent;
import com.mirakyux.export4j.model.ContentOptions;
import java.nio.file.Files;
import java.nio.file.Path;

var document = DocxMathContent.read("# Report\n\nThe result is $x^2$.", ContentOptions.Format.MARKDOWN);
var adapter = DocxAdapter.builder().lineSpacing(DocxAdapter.LineSpacing.OBJECTS_AT_LEAST).build();
try (var output = Files.newOutputStream(Path.of("report.docx"))) {
    adapter.writeMath(document, output);
}
```

## Markdown 一步导入

```java
import com.mirakyux.export4j.adapter.docx.DocxAdapter;
import com.mirakyux.export4j.math.MarkdownMath;
import com.mirakyux.export4j.model.ParagraphFormat;

String markdown = "The result is $x^2 + y^2 = r^2$.";
var math = MarkdownMath.builder().options(options).build();
var pdfInput = math.vector(markdown, importer -> importer.paragraphFormat(
        ParagraphFormat.builder().fontSize(12).lineHeight(48).build()));
// pdfInput.document() can be laid out with DocumentEngine and explicit fonts.

var wordInput = math.docx(markdown);
// output is a caller-owned OutputStream.
new DocxAdapter().writeMath(wordInput.document(), output);
```

每次调用创建新的 Markdown 导入 Builder，并同步执行回调。回调可设置原有导入策略、正文格式、`cellFormat` 单元格格式、页面和显式资源；库不保留它。结果分别返回文档、普通 Markdown 的 `importReport`、公式 `degradations` 和原文 `formulas`。两类诊断都需要处理，公式策略不放宽普通导入的损失规则。

单个 `$...$` 限同一行，内侧首尾不可为空白，结束符后不可紧接数字。相邻的 `$a$$b$` 按两个行内公式解析，各有独立的原文区间。独占一行的 `$$` 可包围多行展示公式。代码块、行内代码、链接及图片整体、引用定义、HTML 标签和 HTML 块不参与识别；反斜线按奇偶数处理。此规则减少 `$5 and $10` 一类货币歧义，不能推断作者意图。未配对分隔符保留为普通 Markdown；`scan(source)` 可只获取识别结果。

`FormulaSpan.start/end` 是包含分隔符的原 Markdown UTF-16 半开区间；`tex` 去除边界空白。导入后的每个公式仍只占一个 U+FFFC。相同 TeX 的多次出现独立绑定，标题、有序／无序列表、正文及表格中的公式使用真实段落和 UTF-16 锚点，不以公式文字作为唯一标识。标题／列表中的图片、矢量与公式均由混合行内模型保留；表头公式使用真实物理单元格锚点。未支持的源结构继续明确失败。

## 支持子集

下表适用于 RC5 候选版。空基底公式可直接使用 `^{14}`、`_2` 和组合脚标。PDF 排版原始 TeX，DOCX 生成含空基底和上下标的可编辑 OMML。

| 语法 | 矢量 | Word 原生 |
| --- | --- | --- |
| 数学符号及希腊字母 | 支持内置无参数符号命令及对应的 Unicode 单符号映射。例如，`357.69±44.51^{1)}` 与用 `\pm` 写出的公式轮廓相同，阅读文字保留原写法 | W3C 单字符数学符号映射，保留合法 Unicode。两种正负号写法均为可编辑数学文字 |
| 分式、根式、根次数和上下标 | 支持 `\frac`、`\dfrac`、`\tfrac` 和 `\sqrt`，分式／根式参数要求花括号 | 支持 `\frac`、`\sqrt` 和上下标；强制文本或展示尺寸的 `\tfrac`、`\dfrac` 仍不支持 |
| `\text`／`\textrm` | 默认使用固定字体的 ASCII 子集；显式 `MathTextFonts` 可提供受限 Unicode 文本轮廓 | 支持 |
| `\mathrm`／`\mathit`／`\mathbf` | 支持有界字体样式 | 支持；另有 `\textbf`／`\textit` |
| `\hat`、`\bar`、`\vec`、`\dot` 等重音，`\overline`／`\underline` | 支持轮廓，另支持 `\widehat` 和 `\widetilde` | 重音用 `m:acc`，上划线、下划线用 `m:bar` |
| `\sin`、`\arctan`、`\lg`、`\det`、`\Pr`、`\limsup` 等 | 支持内置函数和极限 | 有明确操作数时生成原生函数，极限位置按公式模式及显式命令处理 |
| `\sum`、`\prod`、`\int`、`\iint`、`\oint` | 支持运算符和上下限 | 生成 `m:nary`，将紧随的单一数学项及其上下标作为操作数 |
| `\left`／`\right`，`matrix`、`pmatrix`、`bmatrix`、`Bmatrix`、`vmatrix`、`Vmatrix`、`cases` | 支持配对定界符及矩形矩阵；单式最多 64 格，`cases` 要求两列 | 生成 `m:d`／`m:m`，同样限制格数、形状和列数 |
| 宏定义、外部文件、URL、任意尺寸／字体命令 | 拒绝 | 拒绝 |

Word 的原生函数和大型运算符只吸收紧随的一个数学项。花括号、配对的圆括号或方括号、`\left`／`\right` 都可以把多项作为一个操作数。用 `\sin{xy}` 或 `\sum_{i=1}^n{a_i b_i}` 显式指定完整操作数。后续同级项保留在原来的位置。公式的源长度、分组深度、命令数和矩阵格数受单式预算约束。

公式中的中文单位等文字使用显式字体，而不是系统字体回退：

```java
import com.mirakyux.export4j.math.core.MathTextFonts;

var textFonts = MathTextFonts.of(explicitStaticFontBytes);
var withUnit = TexMath.vector("24\\text{岁}", options, textFonts);
// MathContent.builder().textFonts(textFonts) uses the same explicit text-font configuration.
```

`MathTextFonts` 仅扩展 `\text`／`\textrm` 内的文本：支持 BMP 范围内从左到右的拉丁、汉字、假名、韩文、希腊、西里尔及公共字符；拒绝组合字符、需要复杂塑形的文字、补充平面字符及控制字符。每个字符按配置顺序选择明确覆盖它的字体，缺字失败；不扩展普通 TeX 数学语法。配置最多 8 个静态独立 TrueType／OpenType CFF 字体，每个 32 MiB、总计 64 MiB；拒绝 TTC、可变字体及受限、仅位图或禁止子集化的嵌入权限。调用方仍须具有字体使用许可。

## 失败、预算与取消

默认严格失败。需要显式保留不支持公式的源码时：

```java
var lenient = MarkdownMath.builder()
        .fallback(MarkdownMath.Fallback.KEEP_SOURCE)
        .build();
var result = lenient.docx("Unsupported native size mode: $\\dfrac{a}{b}$.");
// result.degradations() contains the occurrence range and reason.
```

降级将完整公式作为转义后的普通文字保留，不重新解释为 Markdown。`MathException.reason()` 区分非法语法、未支持语法、预算及渲染失败，消息不包含正文。渲染异常的 cause 保留用于诊断，应用不得无审查地对外输出底层堆栈。预算超限与 `ExecutionException` 取消／超时始终传播，不能用降级绕过。

| 单式预算 | 默认及不可提高的硬上限 |
| --- | --- |
| 单式源码 | 1,024 UTF-16 单元 |
| 参数递归／命令 | 16 层／256 个 |
| 捕获路径／捕获及最终段数 | 2,048 条／10,000 段 |
| 公式最大宽高／字号 | 1,024 pt／6～72 pt |

`MathOptions` 可收紧上述单式预算，不能突破硬上限。文档累计预算与单式硬上限分别配置：

| 入口 | 默认累计预算 | 可调整入口 |
| --- | --- | --- |
| `MarkdownMath` | 输入 1,048,576 UTF-16 单元、256 式、400,000 矢量段 | `maxInputLength`、`maxFormulas`、`maxTotalSegments`，均可声明更大的正整数 |
| `MathContent` | `ImportLimits.DEFAULT` 的源输入／语法树／工作量、1,000 式、1,000,000 矢量段 | `limits`、`maxFormulas`、`maxVectorSegments`，仍执行各层有限额度 |

提高公式总数不会放宽单式源码、深度或轮廓限制。`MarkdownMath` 的导入回调还需配置相应 `MarkdownImporter.limits(...)`，不能只提高扫描额度而忽略后续输入／输出预算。Word 仍须符合既有 `DocxMathDocument`、`DocxMathLimits` 和包预算。使用 `ExecutionContext.execute(executionOptions, operation)` 包围整个调用，检查点覆盖扫描、参数解析、等待渲染锁及轮廓处理。第三方解析和 Java2D 操作在有界输入内同步执行，取消在其返回后的检查点生效，不是强制抢占沙箱。

## 并发、资源与分发

矢量转换使用库内锁协调 JLaTeXMath 的共享状态，缓存固定版本随附的数学字体。与直接调用 JLaTeXMath 的其他代码共享 JVM 时，应保持上游全局命令、字体、DPI、字号和缩放设置的默认值。已知的全局覆盖会导致转换失败。

`MathTextFonts.of` 保留字体字节的私有快照，生命周期与该配置及持有它的编译器相同；构造校验不进入共享字体缓存。需要文本轮廓的单次转换在局部解析物理字体，不注册系统字体或保留跨文档解析缓存。释放配置及编译器引用后才可回收这些字节；它不是自动过期缓存。

JLaTeXMath 1.0.7 为可选模块的私有运行依赖，许可是 **GPL-2.0-or-later 加上游原始 linking exception**，不是 LGPL 或标准 Classpath exception。原许可及字体条款保留；数学 JAR 包含固定上游 sources JAR 和原始 Maven 构建 POM，详见[依赖记录](dependencies.md)。不修改、重打包或遮蔽上游同名类。

## 验证

```powershell
.\gradlew.bat build sbom publishLocalBundle :examples:math
python scripts/verify_math.py
```

Linux／macOS 使用 `./gradlew`。独立验证使用项目锁定的 Python 环境和 Poppler；完整命令、制品消费及实际执行范围见[公式验收](verification/math.md)。
