# 声明式 XML 模板

模板源码可直接编辑；需要一起保存主源、片段、图片和字体时，使用普通 ZIP 的 [XmlTemplateBundle](xml-template-bundle-api.md)。重开后仍编译为同一 `DocumentTemplate`，不改变已有 XML 语法或绑定方式。

文本／Markdown／HTML 源、公式／表格解析及逐块默认值使用 `content` 与词法 `scope`。根级属性、逐项继承优先级、解析器装配和正文源格模式见[源内容块指南](content-blocks-api.md)；解析开关只作用于 `content`，不把普通 `p`／`span` 的插值文字重新当作标记语言。

已有 Java 语义文档可用 [XmlTemplateWriter](xml-model-saving-api.md) 按支持子集保存为同一 XML／ZIP，再重开编辑；无法映射的内容使用共享动作与损失策略。

根级 [navigation](portable-navigation-api.md) 可保存目录与书签声明，放在 page／页区之后、notes／正文／section 之前。使用 `renderSections` 或 `renderComplete` 保留，默认引擎自动根据编辑后的标题解析；较窄的旧绑定入口会拒绝丢失导航。

主源支持固定 header/footer、[首页／奇偶变体](page-variants-api.md)与独立主题，放在可选 page 后、正文前。使用 `DocumentTemplate.renderWithPageRegions` 和 `DocumentEngine.export(PageDocument)` 保留页区及最终页码；旧 render 遇到页区会明确拒绝。图片／语义表格和最终字段均保留；分节使用 renderSections，包含各节纸张／页码、页区继承／覆盖和清空。语法、限制及完整调用见[页区指南](xml-page-regions-api.md)、[分节指南](xml-sections-api.md)和[固定页面图层](page-overlays-api.md)。

正文／列表、六级标题和单元格可分别设置默认字体角色与颜色，局部 `role`／`color` 按存在性覆盖，链接与四类字段继承所在范围。使用 `.bodyText(...)`／`.headingText(...)`／`.cellText(...)`，完整规则见[文字默认值指南](xml-text-defaults-api.md)。字体资源仍由 Java 显式注册，模板不加载系统或网络字体。

主源首个可选 `<page>` 可声明 A4／LETTER、自定义宽高、横竖方向和四边边距；页面长度支持 pt／mm／cm／in，未声明项沿用 Java `pageSettings`。位置、覆盖顺序及 DOCX twip 边界见[纸张与边距指南](xml-page-settings-api.md)。

正文、六级标题、格／表格式及静态命名样式可通过 `XmlTemplate.Builder.theme(DocumentTheme)` 配置；`p`／`span` 的 `style` 规则及显式覆盖见 [XML 主题指南](xml-themes-api.md)，已完成[阶段三十一验收](verification/phase-31-xml-themes.md)。

重复报告区块可通过 `.fragment(name, source)` 显式登记，再用静态 `<include ref="panel" prefix="first"/>` 复用。支持最多 16 层非循环片段引用，父子前缀组合；名称空间、来源和预算见[离线片段指南](xml-includes-api.md)。

版本 1 模板把报告结构写在 XML 中，Java 负责数据、资源与输出。解析器属于 `export4j-adapter-template`，使用根包 `com.mirakyux.export4j.adapter.template`。它编译为现有 DocumentTemplate，不另行决定换行和分页。完整例子见[模板文件](../examples/src/main/resources/templates/report.xml)、[调用代码](../examples/src/main/java/com/mirakyux/export4j/examples/XmlTemplateExample.java)及[验收](verification/phase-21-xml-templates.md)。

## 最短调用

~~~java
var template = XmlTemplate.builder().build().compile("""
        <document version="1" title="${title}">
          <heading level="1">${title}</heading>
          <each items="items" as="item">
            <p>${item.name}：${item.result}</p>
          </each>
        </document>
        """);
var document = template.render(Map.of("title", "巡检报告", "items", List.of(
        Map.of("name", "东门仓", "result", "已复核"))));
engine.export(document).backend(new PdfBackend()).to(outputPath);
~~~

上例假设已显式配置 engine 的中文字体和 outputPath。加载文件时由调用方打开 Reader，再传给 `compile(reader)`；编译器不关闭借用 Reader，也没有文件路径或 URL 加载入口。日期、金额和本地化格式在传入数据前准备。

## 复用已解析语法

从 `0.1.0-rc.4` 起，可用 `XmlTemplate.prepare(String)`／`prepare(Reader)` 保存纯语法，再由 `compile(XmlTemplate.Syntax)` 应用本次配置。

```java
var syntax = XmlTemplate.builder()
        .fragment("summary", "<fragment version='1'><p>${summary}</p></fragment>")
        .build().prepare("<document version='1'><include ref='summary' prefix='main'/></document>");
var compiler = XmlTemplate.builder().theme(theme).build();
var first = compiler.compile(syntax).render(Map.of("summary", "First report"));
var second = compiler.compile(syntax).render(Map.of("summary", "Second report"));
```

`Syntax` 是用户显式持有的不可变对象，可供并发编译；它只保留字符串、来源位置、静态片段展开与输入／解析／展开预算计数，不保留创建它的编译器、主题、图片、字体、内容解析器、业务数据或运行期 `DocumentTemplate`。准备时检查安全 XML、根／片段结构及解析／展开限额，不打开内容会话或计算公式。正文属性、表达式与资源键等语义仍在每次 `compile(syntax)` 中按当前配置校验；准备成功不等于完整模板语义已通过。

片段在准备时固定展开，执行编译器的同名 `fragment` 不会替换计划中的片段。原主源与已登记片段的输入计数、源解析和展开计数及深度会重新按执行编译器的 `Limits` 检查，不能用较宽限额准备后绕过较窄执行限额。每次调用创建新编译状态，绑定继续使用当前 `bindingLimits` 和新的数据快照；源内容在每次绑定中打开新会话，保持累计预算、取消与关闭契约。

原有 `compile(String/Reader)` 仍返回 `DocumentTemplate`，并经过相同语法准备与语义编译。包含动态源块的运行模板可能持有其内容解析器；不要把捕获单次数学编译会话的模板放入长期缓存。需要按次提供解析器、主题或资源时，复用 `Syntax`，由调用方决定生命周期；库不建立全局字符串缓存。统一入口提供对应的 [`prepareXml`／`xml(syntax, data)`](easy-export-api.md#xml-模板与数据)。

## Java 对象绑定

从 `0.1.0-rc.4` 起，`DocumentTemplate.render(Object)` 接受 record 或 JavaBean 实例作为根数据，嵌套对象可直接与 Map、List 混用。`renderWithPageRegions`、`renderSections`、`renderComplete` 和 `Export4j.xml(template, data)` 使用相同规则。Map 数据仍可使用 `Map<String, ?>` 重载。

```java
record InspectionItem(String name, String result) {}
record InspectionData(String title, List<InspectionItem> items) {}

var data = new InspectionData("巡检报告",
        List.of(new InspectionItem("东门仓", "已复核")));
var document = template.render(data);
```

record 按声明的组件读取公开访问器。JavaBean 读取公开、非 static、无参数的 `getX()` 和返回 `boolean`／`Boolean` 的 `isX()`；`isX()` 优先于同名 `getX()`。属性名遵循 JavaBean 首字母规则，例如 `getName()` 对应 `name`，`getURL()` 对应 `URL`。不把 `getClass()`、synthetic／bridge 方法或字段当作数据属性，不调用构造器、setter 或任意模板方法表达式。属性按固定顺序读取。

本地或非 public 声明类型在 JVM 允许访问其公开访问器时也可使用。访问失败返回 `BindingException.Code.TYPE_MISMATCH`；库不读取私有字段，也不自动打开 JPMS 模块。普通 getter 执行异常返回脱敏的 `INVALID_VALUE`，不附带可能含数据的原异常；执行取消／超时和 `Error` 保持原样传播。

每次绑定在展开模板前读取并快照全部可绑定属性，不只读取模板使用的路径。叶值仍限于非 null 字符串、布尔值和既有标准有限数值；日期、枚举、数组、Set、未知数值类型及其他对象不自动字符串化或序列化。包含这些值的未引用属性也会失败，需由调用方先整理为受支持的数据类型。Map 的键继续要求 String，条件和循环只使用快照后的既有数据结构。

对象、Map 和 List 共用节点、文本和深度预算。集合的元素数量超过剩余节点数时，快照在遍历前返回 `BUDGET_EXCEEDED`。循环引用返回 `INVALID_VALUE`。共享对象引用每次出现均计费。

读取快照失败时，`BindingException.path()` 标明属性和从零开始的列表下标。例如 `data.rows[1].source` 表示第二条记录的 `source` 属性。Map 条目用 `[*]` 隐去键名。读取 getter 前后均检查取消和超时。getter 是同步执行的应用代码，应及时返回。统一入口在每次输出时绑定，绑定期间请保持输入稳定。

## 结构语法

所有元素均无命名空间，根为 `<document version="1">`，可选 `title`、`author`、`literal-text`，也可声明源内容默认值；根／词法属性见[源内容块指南](content-blocks-api.md)。结构之间允许空白和注释；正文、span 和单元格内的空白原样保留，因此正文不要为美化 XML 而额外缩进换行。

| 元素 | 内容和属性 |
| --- | --- |
| `page` | 仅主根首个可选空节点；静态纸张／宽高／方向／边距，不生成正文块，详见页面指南 |
| `p` | 普通文字、span、image、静态 vector、link、四类页码／编号字段及正文 note-marker；普通段落可自然跨页 |
| `content` | 显式源内容块；整字段 `source` 或静态文本／CDATA，支持局部外观、排版和解析选项；绑定时使用显式解析器 |
| `scope` | 词法配置范围；逐项继承根／外层默认值，离开后恢复，不生成布局容器；属性见源内容块指南 |
| `columns` | 正文连续分栏；count 1～3、pt gap、balanced、可选 weights；段落／表格及动态子节点，支持中间通栏图表，见[分栏指南](column-flow-api.md) |
| `grid`／`item` | 1～12 轨正文栅格；显式行号／起始轨／跨轨数及 pt 行列间距，整行原子分页；见[栅格指南](grid-layout-api.md) |
| `heading` | 必填 `level="1"`～`"6"`；文字、span、link、image、静态 vector 及页码／编号字段；禁止脚注标记 |
| `bullet` | 1～9 级无序列表；可选 level（默认 1）、marker（默认 `•`）；完整混合行内内容 |
| `numbered` | 1～9级十进制列表；必填静态 list-id，可选level（默认1）、restart；完整混合行内内容 |
| `caption` | 必填非空 kind；仅原始文字，保留段落格式与 role／color 外观，在布局阶段按 kind 独立编号 |
| `cross-reference` | 独立块；必填 kind="PAGE"／"NUMBER" 与 target，正文为纯文字前缀，支持 role／color；最终页码／编号和链接由布局解析 |
| `notes` | 主根页配置／页区后、正文或分节前至多一个；只包含 note，详见注释与题注 |
| `page-break` | 空元素；显式换页 |
| `if` | 必填 `test="flag"`；可选 `operator`／`value`，默认布尔 TRUE；先且仅一个 then，随后可选一个 else，分支可嵌套 if |
| `each` | 必填 `items="items"`、`as="item"`；内部为块，可嵌套 |
| `list` | 动态列表容器；必填 `items`、`as`，内部恰好一个 `bullet` 或 `numbered` 列表项模板，逐条展开；空数组不生成列表项 |
| `include` | 必填静态 ref／prefix；主模板及片段合法块列表选择已登记片段，拒绝循环、行内和格内位置 |
| `table` | columns、零至多个 header、一个以上 row，顺序固定 |
| `rows` | 同 table，但恰好一个模板 row；必填 items、as；展开为空集合时失败 |

`if` 按运算符读取布尔、字符串或数值；each／list／rows 的值须为 List。`list` 与 `each` 使用相同的词法变量、ID 后缀和预算；`rows` 的空数组仍明确失败。Map／List 及 Java 对象的快照仅作结构，不可直接插入文字。叶值仅接受非 null 字符串、布尔值和标准有限数值；Java 对象的属性规则见[上文](#java-对象绑定)。调用方自定义容器、getter 及 Reader 是可信代码，不受脚本沙箱保护。大数只接受精确 BigInteger／BigDecimal 类，拒绝子类。

`${customer.name}` 是唯一插值语法。路径使用 ASCII 标识符及点，最多 256 个 UTF-16 单元。条件／循环属性直接写路径，不加 `${}`。所有分支的语法都会编译检查，只有选中分支执行数据查找。数据中的 `<p>`、`${x}` 等内容作为普通文本插入，不再次解析为 XML 或表达式。

根显式 `literal-text="true"` 时，标题／作者、正文、替代文字和外链按原文处理，`${...}` 及未闭合 `${` 不插值；默认 false 保持现有行为。if／each／rows 的控制数据路径继续读取所传数据。静态字段目标仍须满足 ID 语法，资源名称／样式属性仍静态校验；该模式不关闭安全、预算或类型检查。保存已有模型时 writer 自动启用它，编写动态模板时通常使用默认模式。

p、heading、bullet、numbered、caption、cross-reference、content、table、rows、page-break 可选 id。显式 ID 匹配 `[A-Za-z_][A-Za-z_0-9-]{0,127}`，不能插值或含 `@`，在两分支和循环原型之间也须唯一；note 的必填 ID 也参与避让。省略时生成 `xml-N` 并避开全部显式 ID；循环渲染附加 `@0` 等索引。

## 比较条件与多分支

`if` 的 `operator` 默认为 `TRUE`，旧布尔模板保持原有行为。支持 `TRUE`／`FALSE`、`EQ`／`NE`、`GT`／`GE`／`LT`／`LE` 和 `CONTAINS`。布尔运算要求布尔数据及空比较值；大小比较要求数字，包含比较要求字符串。相等比较按实际数据类型解释字面的 `value`：字符串逐字比较，布尔值只接受 `true`／`false`，数字采用精确十进制比较。`value` 不使用 JSON 字符串引号，也不执行插值或代码；最多 256 个 UTF-16 单元，数值指数最多四位。

下面将 `status` 的 1、2、3 分别映射到三个分支，其余值进入 other：

```xml
<if test="status" operator="EQ" value="1">
  <then><p>分支 1</p></then>
  <else>
    <if test="status" operator="EQ" value="2">
      <then><p>分支 2</p></then>
      <else>
        <if test="status" operator="EQ" value="3">
          <then><p>分支 3</p></then>
          <else><p>other</p></else>
        </if>
      </else>
    </if>
  </else>
</if>
```

条件按声明顺序执行，首个命中后不再读取后续分支的数据路径；最后一个 `else` 为兜底。各分支可继续嵌套条件。缺失字段和不匹配的数据类型仍分别返回 `MISSING_VALUE`／`TYPE_MISMATCH`，不会自动当作 other。所有分支的结构、静态 ID 和表达式始终在编译时检查。条件链消耗既有 XML／绑定深度和工作预算，不提高默认上限。

Java 使用 `DocumentTemplate.When(path, TemplateCondition.Operator.EQ, "1", yes, no)` 或 `Nodes`／`Builder.when(path, operator, value, yes, no)`。旧三参 `When` 和旧 `when(path, yes, no)` 保持布尔 TRUE 默认；绑定后得到普通语义文档，后端不执行条件。

## 样式、表格与图片

p、heading、bullet、numbered 支持 `size`、`line-height`、`align`、`keep-together`、`space-before`、`space-after`。长度均为 point；align 为 LEFT／CENTER／RIGHT／JUSTIFY；布尔值只接受 true／false。bodyFormat 配置段落／列表默认值，标题使用既有 Heading 默认格式。显式设置 size 且不设置 line-height 时采用字号的 1.5 倍；否则保留对应默认行距。

段落／标题／列表还支持 `first-indent`、`subsequent-indent`（非负 pt）、`line-break`（STANDARD／CJK_STRICT）、`keep-with-next`、`page-break-before`、`min-lines-before`／`min-lines-after`（正整数）。未声明项沿用当前完整格式；这些属性映射到既有 ParagraphFormat／PaginationPolicy，布局能力边界不变。

`p`、`heading`、`bullet`、`numbered`、`caption`、`table`、`rows` 与行内 `image` 可声明 `rotation`（顺时针角度，`-180` 至 `180`）。绘制会将旋转后的内容等比适配到原有排版框，不改变换行或分页；跨页表格的每个片段分别旋转。PDF／SVG／PNG 使用变换后的显示列表；其他格式需按目标适配器的损失策略处理，不保证角度可保留。

bullet／numbered 的 `marker-role`、`marker-size`、`marker-color`、`marker-shift`、`marker-underline`、`marker-strike` 可分别覆盖标记的完整样式，未声明项沿用所在块默认文字外观，正文 span 不影响标记。marker-shift 单位为 pt，正值下移；自定义 bullet 须非空白、无控制字符、最多 8 个 Unicode 码点。

`<span role="bold" color="#224488" size="12" underline="true" strike="false">文字</span>` 只容纳文字。属性均可省略；未声明的字号、角色和颜色继承当前块外观，无额外配置时才为黑色、空角色且不加装饰。role 只选择调用方字体组里的真实角色，不加载或合成字体。

span 和四类字段另支持 `baseline-shift`，单位为 pt，正值下移；image 也支持该属性，默认 0。固定行框必须容纳字号／图片及位移，不自动缩小。

~~~xml
<list items="items" as="item">
  <bullet>${item.name}：${item.result}</bullet>
</list>

<rows items="records" as="record" row-split="true">
  <columns><column width="72"/><column weight="1"/></columns>
  <header><cell>编号</cell><cell>说明</cell></header>
  <row><cell>${record.code}</cell><cell>${record.notes}</cell></row>
</rows>
~~~

column 恰好指定 width（正且有限的固定 pt）、weight（正且有限的比例），或成对 min-width／max-width（有界 Auto 的 pt 下／上限）；三种形式互斥，边界调用既有 ColumnWidth.Auto 校验。Auto 不放宽含块格表格的布局限制。每个 header／row 经 column-span／row-span 解析后必须完整覆盖网格，真实 cell 只在锚点行声明。cell 支持 size、line-height、align、line-break、column-span、row-span，以及文字、span、image、link 和四类行内字段。table／rows 可显式指定 padding-top／right／bottom／left、space-before／after（非负 pt），未声明项沿用主题值。普通行内 table／rows 可选 `row-split="true"`，默认 false；它调用既有语义表格分页，表头逐页重复，显式拆行按完整文字行续页，纵向／递归边界见对应指南。

图片先由调用方有界解码为 ImageResource，再通过 `.image("logo", resource)` 注册。模板只写 `<image ref="logo" width="12" height="12" alt="标记"/>`。ref 不可插值，名字使用 ASCII 标识符。width、height 为正 point；alt 可插值。图片可用于 p／cell／heading／bullet／numbered，固定行框须容纳图像，否则由布局明确失败。编译器不解码图片、不扫描字体、不访问文件和网络。

## 单元格条件样式

行内 `cell` 可声明空节点 `style-if`，条件编译为 `DocumentTemplate.CellRule` 和 `CellStyleRule`，在每次绑定该格时按当前词法作用域执行，最后成为普通 `CellFormat`／行内外观。规则不会传给布局或输出后端，静态模型导出也不会携带可执行条件。

```xml
<rows items="records" as="record">
  <columns><column weight="1"/><column weight="1"/></columns>
  <header><cell>名称</cell><cell>分数</cell></header>
  <row>
    <cell>${record.name}</cell>
    <cell>${record.score}<style-if test="record.score" operator="GE" value="90" color="#C0392B" role="bold"/></cell>
  </row>
</rows>
```

`test` 为必填点路径，不加 `${}`。`operator` 默认为 `TRUE`，支持 `TRUE`／`FALSE`（数据须为布尔值，不接受 value）、`EQ`／`NE`（按实际字符串、布尔或数值类型比较）、`GT`／`GE`／`LT`／`LE`（数值）及 `CONTAINS`（字符串）。数值使用十进制精确比较，不转成浮点数；比较值最多 256 个 UTF-16 单元，数字指数最多四位。缺值及不匹配的类型分别返回绑定诊断，不当成条件未命中。

至少指定一个外观覆盖：`size`、`line-height`、`align`、`line-break`、`role`、`color`、`underline`、`strike`。未声明项保留原格式；指定 size 但不指定 line-height 时行高为字号的 1.5 倍。命中规则按 XML 顺序覆盖，保留原链接、行内图片、字段及跨度；字体角色仍须由调用方提供真实字体。规则每格至多 64 条，每次执行计入模板工作预算，未选中的条件分支也检查规则语法。块格不允许条件样式，不支持格背景、边框或任意表达式。Java 调用可通过 `DocumentTemplate.Builder.cellRules` 关联确切原型格，`toBuilder` 保留关联；数值相同的不同原型格互不影响。

## 多段单元格与原子内表

`cell` 支持直接有序 `p`／静态 `table`／`p`，生成既有 `TableCell.blocks`，初始切面见[阶段二十八验收](verification/phase-28-xml-block-cells.md)，后续已扩展到含根表最多 16 层的[递归表格](block-cells-api.md)。完整可读示例、默认格式和复制来源见[XML 块格指南](xml-block-cells-api.md)。

~~~xml
<table id="report">
  <columns><column weight="1"/></columns>
  <row>
    <cell size="10" line-height="16">
      <p id="summary">${summary}</p>
      <table id="details">
        <columns><column weight="1"/></columns>
        <row><cell>${detail}</cell></row>
      </table>
      <p id="conclusion" size="11" line-height="18">明细见第 <page-reference target="details" width="24"/> 页。</p>
    </cell>
  </row>
</table>
~~~

上例须放在 `document` 或合法外层控制节点内。直接格内 `p` 从所在格继承字号、行距、对齐和断行策略，段间距默认为 0；`p` 显式属性优先。内表单元格重新使用编译器 `cellFormat`，不继承外格局部文字设置。

未声明 `content`／`scope` 的普通静态块格，直接出现任一 `p`／`table` 即进入块模式，只允许这两类节点及结构空白。行内文字、span、图片、字段和 link 须放进 `p`，不能与块平级混用。此模式不接受格内 if／each／rows、标题、列表或换页；外层已有 each／rows 可以深复制完整子树，并重定位同一词法复制范围内的静态字段目标。

正文格声明 `content`／`scope` 后采用独立的源格模式，可在该范围内使用源节点、条件、循环和动态表格；上述静态块格的控制节点限制不适用于它。展开结果仍须符合既有块单元格的段落／内表、深度和分页约束，不接纳任意块类型。源格同样禁止 `style-if` 及重复表头中的块内容，完整配置与例子见[源内容块指南](content-blocks-api.md#正文单元格中的源)。

默认块格及父连通行组整体移页／移区；显式 `row-split="true"` 支持递归段落／内表及纵向 owner 续排，各层开关独立。重复父表头中的块格仍拒绝，普通行内父表头保持。所有条件分支均验证几何、深度和内容分支。语义表深最多 16 层，见[块格 API](block-cells-api.md)。

## 最终字段、编号与外链

四种页码／编号字段都是空元素，可放在 p／cell／heading／bullet／numbered 中；每个字段占一个 U+FFFC 原文位置，并须显式预留正且有限的 width（point，不超过 Float.MAX_VALUE）。字段也支持 span 的 role、color、size、underline、strike 属性，默认采用所在块字号、角色和颜色；不支持值、任意指令、自动缩小或缓存文字。正文注释标记使用下述独立 note-marker。

| 元素 | 最终值与额外属性 |
| --- | --- |
| `page-number` | 本次呈现的显示页码；不接受 target |
| `page-count` | 最终物理总页数，含目录前置页；不接受 target |
| `page-reference` | 必填 target，解析目标块所在的显示页码；支持数据表达式 |
| `number-reference` | 必填 target，解析目标 NumberedItem／Caption 的编号标签；支持数据表达式 |

静态 target 使用与显式 ID 相同的语法；`${record.target}` 等动态 target 在编译时检查表达式，绑定后视为最终完整 ID，不自动添加 include 前缀或 each 后缀。编译检查语法、宽度和样式，包括未选中的 if 分支；目标是否存在、是否有编号在最终文档布局时检查。循环内静态字段引用同一词法复制作用域声明的目标时，重定位到当前副本，例如 `loop` 对应 `loop@0`；内层循环可引用当前外层副本，循环外的静态目标保持原 ID。条件分支也参与声明收集，但未选中的目标仍不存在，最终布局明确失败；循环外引用循环原型 ID 不会猜测某次迭代。值放不进预留框时由既有布局诊断明确失败。

`numbered` 映射到现有 NumberedItem。list-id 必填，采用静态 ID 语法；同 list-id 的项目在全文档顺序中继续编号。level 为静态整数1～9，省略为1。restart 默认为0（继续），正值重设当前级，更新后清空全部更深级；只接受非负int。实际展开后的编号必须有完整父级，缺级和递增溢出在既有语义布局／DOCX导出阶段失败，编译或render不提前推测动态父计数。完整点分引用、循环／片段列表身份及九级边界见[多级编号指南](xml-numbering-api.md)。numbered／heading／bullet 保留图片、静态矢量、页码／编号字段及外链，不接受嵌套块；标题不接受脚注标记。静态路径编码见[行内矢量指南](inline-vectors-api.md)。

~~~xml
<numbered id="check" list-id="checks" restart="3">复核记录</numbered>
<p>本页 <page-number width="24"/>／<page-count width="24"/>，参见第 <page-reference target="check" width="24"/> 页、第 <number-reference target="check" width="24"/> 项。</p>
<p><link href="https://example.com/report?a=1&amp;b=2">${label}<span role="bold" underline="true">详情</span><image ref="logo" width="12" height="12" alt="详情入口"/></link></p>
~~~

`link` 用于 p／cell／heading／bullet／numbered，必填 href，内容为普通文字、span、已注册 image 或静态 vector。链接内图片仍通过资源白名单选取；href 从不成为图片来源。href 可为静态地址或 `${record.url}` 等纯数据表达式，在当前词法范围绑定，每个副本独立解析。最终地址复用 ExternalDestination：只接受 HTTP、HTTPS、mailto，检查长度、控制字符、主机及用户信息。非法动态地址以脱敏 `BindingException.Code.INVALID_VALUE` 失败，不携带含原地址的 cause；缺值、类型、预算和取消仍按各自错误处理。没有隐式 URL 编码或外联。XML 中的 `&` 写为 `&amp;`。不支持嵌套链接、链接内字段、空 link 或点击脚本。

## 独立交叉引用块

```xml
<cross-reference id="page-ref" kind="PAGE" target="figure">参见第 </cross-reference>
<caption id="figure" kind="Figure">检查结果</caption>
<cross-reference id="number-ref" kind="NUMBER" target="figure">参见 </cross-reference>
```

`cross-reference` 映射既有 `CrossReference`，与行内固定宽度字段分别保留。正文仅为前缀文字，允许空前缀和数据表达式；kind 为静态 PAGE／NUMBER，不允许表达式。支持完整段落格式及 `TextAppearance`，从当前正文／词法范围继承默认值，局部 `role`／`color` 分别显式覆盖；前缀与最终引用采用同一外观。不支持 span、图片、字段或 width。仅允许正文块位置，包括分节、if／each 和 include；页区、图层与表格格内仍拒绝。

静态 target 遵循同一 ID 语法，片段局部目标附加 include 前缀，each 内目标重定位到当前副本。含表达式的 target 绑定为完整最终 ID，不再自动添加片段／循环前缀；可显式指向另一个副本。literal-text 模式关闭前缀和目标插值。ID、目标、前缀与展开共享预算及取消。

编译和绑定保留引用声明；完整目标关系由语义编辑／统一转换及最终布局检查。PAGE 使用目标所在节的显示页码，NUMBER 指向 NumberedItem／Caption 的完整编号标签；最终分页才生成文字和内部跳转，不把缓存值存回 XML。缺失或不兼容目标明确失败，不能通过警告／忽略策略绕过。较长前缀复用既有有界多行预留，保存功能不扩大其布局边界。保存、重开和改写目标见[阶段八十一](verification/phase-81-xml-cross-reference-saving.md)。

## 注释与题注

```xml
<document version="1">
  <notes>
    <note id="n1" paragraph="summary" kind="FOOTNOTE">${noteText}</note>
    <note id="n2" paragraph="figure" kind="ENDNOTE">附注正文</note>
  </notes>
  <p id="summary">正文<note-marker target="n1" width="12" size="8" baseline-shift="-3"/>后续文字</p>
  <caption id="figure" kind="Figure">原始题注文字</caption>
  <p>参见 <number-reference target="figure" width="64"/>。</p>
</document>
```

notes 仅允许主根声明，位置在可选 page／全部页区后、正文或 section 前，不进入片段、分节、if／each 或单元格。note 必填静态 id、paragraph 和 FOOTNOTE／ENDNOTE 种类；内容仅文字，在根数据范围绑定。顺序决定注释编号；不推测循环副本、动态 ID 或每次迭代的注释。paragraph 须指向实际展开后的顶层正文段落、列表或 Caption。

使用 `var bound = template.renderComplete(data)` 同时获取分节文档与 notes，再用 `DocumentConversion.from(bound.document(), bound.notes())` 或显式引擎 notes 入口导出。旧三个 render 入口遇到非空注释声明明确拒绝。note-marker 可用于普通正文 p、bullet 和 numbered，复用行内字段的宽度、样式和 UTF-16 契约；须唯一匹配锚定同一段落或列表项的 Note。未显式标记时保留旧段末标记。表格／页区／标题内仍不允许注释字段。最终关系错误抛出 IllegalArgumentException，不能由损失策略绕过；没有 XML 行列映射。

Caption 只包含原始文字及必填非空 kind，使用完整 ParagraphFormat 与 `TextAppearance`；角色和颜色继承当前正文／词法默认值，可用局部 `role`／`color` 显式覆盖，编号与正文使用同一外观。不接受 span、图片或字段。kind 和正文都可插值，literal-text 模式保持原文；每个 kind 的计数和编号引用仍由既有布局解析。支持 include／each 的 ID 复制及同副本编号引用，不把已生成编号拼回普通文字。注释访问、ID／锚点及正文计入共享绑定预算；所有新语法同样受安全解析、取消和源码预算约束。见[阶段八十](verification/phase-80-xml-semantic-saving.md)。

编译与数据绑定只保存被动链接，不访问目的地址。字体、UTF-16 原文位置、最终链接矩形和字段值仍由既有模型及布局处理。字段替换不会改变行宽、换行或分页；表头逐次呈现的页码仍遵守语义表格契约。DOCX 重复表头 PAGE 不能保留逐次呈现语义，仍须明确拒绝；静态 SVG／PNG 后端仍拒绝非空交互数据，不能无提示丢弃链接。

## 预算与错误

`XmlTemplate.Limits(maxInputCharacters, maxElements, maxDepth, maxTextCodePoints)` 默认分别为 1,000,000、20,000、32、1,000,000。输入为主源加全部登记源的 UTF-16 总量；解析累计元素／文字与逐次展开累计元素／文字分别使用同一额度，重复引用不能免除展开成本。元素包含根和 include 工作，text 包括结构空白，不计属性；属性由输入总长度约束。根深度为 1，最终深度最大可配置 64，输入树另有 65 层硬上限。Reader 最多读取扣除全部登记源后的余额加 1 个单元；未登记片段时保持原长度契约。

`.bindingLimits(DocumentTemplate.Limits)` 独立控制快照／展开访问次数、块、行、码点和深度。文字累计计入 Map 键、数据字符串及全部生成文字，包括静态链接地址、图片 alt 和字段 target；模板 literal 和替换值在追加前计费。每次展开的字段／文字／图片均计入行内访问工作，链接包装不形成第二套绑定器；单段图片与字段还分别受既有模型的 1,024 个上限约束。循环、单元格、路径与文字扫描都有执行检查点，可放在 `ExecutionContext.execute(options, ...)` 中使用取消／超时。编译和渲染本身不写文件。

| 阶段 | 诊断 |
| --- | --- |
| XML 编译 | TemplateException.code／line／column 及可选 fragmentName；位置一基，message 不含登记名、源文本、值或资源路径 |
| 数据绑定 | DocumentTemplate.BindingException.code／path；路径可能为安全截断定位，不提供 XML 行列映射 |
| 布局与导出 | 既有布局、字体、资源、后端及执行诊断 |

未知元素／属性、错序结构、重复 ID、非法尺寸、缺失资源和不合法表达式立即失败。DTD、自定义或外部实体、命名空间及声明、处理指令和脚本无条件拒绝；允许 XML 预定义／数值实体。include 不加载路径或 URL，只接受显式登记的字符串。没有静默降级或返回部分结果的模式。

展开后的内容仍须通过语义模型校验。例如 image 的 alt 插值后超过 4,096 个 UTF-16 单元或含控制字符时，由既有 InlineImage 抛出 IllegalArgumentException；它不属于表达式错误，也没有 XML 行列映射。

## 支持边界

cell 可用固定正整数 column-span／row-span 声明语义矩形合并；静态表格按二维网格验证，空 header／row 仅在被上行完全覆盖时合法。动态单行原型支持列合并，首批拒绝纵向跨度，避免循环实例跨数据行占用。见[列合并指南](column-spans-api.md)与[跨行指南](row-spans-api.md)。这是一种自主定义的声明式子集。Markdown 使用独立入口，HTML/CSS、动态注释声明及组件网格不属于 XML 子集。不承诺任意 XML／Word 输入无损、PDF 与 Word 同分页、流式布局或可访问性标准合规。DOCX／SVG 输出依旧遵守各自支持矩阵。

运行 `:examples:xmlTemplates` 生成原有 PDF、DOCX 和 SVG；独立检查使用 `scripts/verify_xml_templates.py`。新字段／外链按上述后端边界另外验收，不能由旧样例推断通过。本模块与自研样例采用 Apache-2.0，仅使用 JDK XML 和既有模型，不新增第三方运行依赖。设计依据见 [ADR-0025](adr/0025-safe-declarative-templates.md)及 [ADR-0029](adr/0029-xml-fields-and-links.md)。

字段与图文外链的完整例子见 [references.xml](../examples/src/main/resources/templates/references.xml)、[原生 Word 字段模板](../examples/src/main/resources/templates/references-word.xml)及 [XmlReferencesExample](../examples/src/main/java/com/mirakyux/export4j/examples/XmlReferencesExample.java)。运行 `:examples:xmlReferences` 与 `python scripts/verify_xml_references.py`，检查目录偏移、四次实际表头值、静态编号目标、被动链接矩形及原生 OOXML；证据见[阶段二十二](verification/phase-22-text-and-adapters.md)。

页区还支持同类静态共享来源 `source-id`／`source-ref`，用于保留跨节、变体和多位置复用关系；详见[共享来源](xml-page-regions-api.md#共享来源)及[模型保存](xml-model-saving-api.md)。

显式 `Syntax` 复用、配置／预算重验及制品消费见[架构优化验收](verification/architecture-convergence.md)。
