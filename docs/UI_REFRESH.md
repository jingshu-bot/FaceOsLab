# 白蓝界面更新

采用用户提供的 FaceOsLab UI 素材包，接入 Fluent 图标、3D 插画和原生圆角卡片，并统一为白底冰蓝配色。

## 修改范围

只调整 Android 界面资源及素材许可说明，现有 Kotlin、AIDL、模型文件和 Manifest 均通过修改前后的 SHA-256 对照，未发生变化。

- 竖屏：品牌栏、核验介绍、真实相机／系统状态、识别结果卡片、注册操作、故障入口及固定底部工具栏。
- 横屏：左侧相机／状态，右侧结果和操作；内容可滚动。
- 小屏及大字体：内容可滚动，操作按钮按文字高度扩展。
- 保留相机权限、注册、删除、画面／状态切换、配置、CSV 导出、故障实验七个原有操作。
- 弹窗使用统一蓝色强调色、圆角白底及输入框。
- 不接入素材包中的模拟账号、模拟记录或示例指标。半透明背景与阴影不等于实时背景模糊。

## 验证

最终 APK 构建成功。Android 35 独立模拟器完成竖屏、横屏、1.5 倍字体、360×640 dp 小屏与滚动检查；状态切换、注册／删除／配置弹窗及 CSV 导出可用。未确认注册或删除任何模板。未发现 AndroidRuntime FATAL EXCEPTION。

以上为界面验证，不替代真机人脸识别准确率及活体检测测试。

## 文件

- 最新安装包：prebuilt/FaceOsLab-debug.apk，以及 output/ui/FaceOsLab-white-blue-debug.apk。
- 模拟器截图：output/ui/screenshots/；组合预览：output/ui/preview.png。
- 原界面、原安装包及源码校验值：output/ui/original/。
- 构建记录：output/ui/build-final.log；核对结果：output/ui/verification.json。
- 图标许可：docs/licenses/Fluent-Icons-MIT.txt；逐项来源：fluent_sources.json。
