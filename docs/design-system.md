# MycNotes 设计规范

MycNotes 使用 Android Views 和 XML，视觉结合 iOS 的分组界面、ColorOS 的圆角控件和 MIUI 笔记的暖色操作。主题从 `Theme.MaterialComponents.DayNight.NoActionBar` 继承，以支持现有控件。新界面使用自定义样式，禁用 Material 3、Material You 和系统壁纸配色。

| 资源 | 用途 |
| --- | --- |
| `design_canvas`、`design_card` | 浅色采用 #F2F2F7 画布和白色卡片。深色使用 #101011 画布和 #1C1C1E 卡片，纯黑模式使用 #000000 画布。 |
| `design_field`、`design_separator` | 灰色输入框和筛选底板。分组内使用 `design_hairline` 的 1 像素分隔线。 |
| `design_accent`、`design_action` | #FF9F0A 用于圆形新建按钮、选中标记和开关。文字操作在浅色模式用较深的琥珀色保持可读性。 |
| `design_group_radius`、`design_dialog_radius`、`design_field_radius` | 分别为 18dp、20dp 和 12dp。列表卡片与工具栏保持平整，底部面板只圆化顶角。 |
| `design_inset`、`design_gap` | 16dp 水平内缩和 8dp 相邻间距。 |
| `DesignText.LargeTitle`、`DesignText.Title`、`DesignText.Body`、`DesignText.Small` | 系统无衬线字体，大标题 32sp 加粗，小标题 19sp 加粗，正文 16sp，辅助文字 13sp。 |

复用 `values/themes.xml` 的组件默认样式和 `values/styles_design.xml` 的自定义样式。设置页使用带细分隔线的内缩分组，普通导航行显示箭头，布尔设置可通过开关直接操作。搜索使用灰色圆角输入框，筛选保留原有单选逻辑。笔记列表将自选颜色轻柔混入卡片底色，编辑器继续显示用户保存的颜色。

## 首页

底部使用 68dp 高的通栏导航，三个入口等宽，图标在上、文字在下。待办用青绿（`design_tasks`），笔记沿用主题强调色（默认琥珀色），全部用靛蓝（`design_all`）。标题图标、选中背景、分组圆点和新建按钮随页面切换。新建按钮位于导航栏上方，全部页保留两个按钮。

卡片采用 18dp 圆角和轻微阴影。待办最多预览三项，已完成项淡化并加删除线，底部显示进度条。笔记最多预览四行正文。全部页用左上角的清单或文档图标区分类型。预览仍遵循用户设置的较小上限。
