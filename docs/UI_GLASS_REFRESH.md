# Face OS Lab：玻璃与悬浮界面更新

按素材包中的 01_app_screens_concept.png 调整页面结构与白底、淡紫、冰蓝风格。

## 页面与入口

- 首页：欢迎栏、离线人脸核验主卡、两列功能入口、最近记录。
- 核验：采集 / 核验 / 结果三阶段展示，实时相机预览，叠放的半透明操作面板。
- 记录：姓名搜索、全部 / 已识别 / 未确认筛选；无结果时展示空状态。
- 系统：真实进程 PID、原运行详情、实验配置、CSV 导出与故障实验。
- 人员：展示已有模板姓名，并连接原注册、删除操作。
- 四项悬浮导航：首页 / 核验 / 记录 / 系统。

记录来自现有 MetricsRecorder 中本次运行的 recognized / live_fail 事件，排除注册提示并去重，最多展示最近 30 条。只做已有事件的显示，不新增历史记录数据库、不生成示例人员或判定。搜索仅支持现有姓名，未增加不存在的人员编号。
人员页从原服务状态读取模板姓名。配置对话框、注册与删除对话框继续调用已有行为。

## 改动边界

MainActivity 仅增加页面控制器、页面恢复、界面入口跳转。新增 GlassUiController 和 GlassBackdropView 负责展示与导航。
startPipeline、stopPipeline、handleEvent、display、tick 与配置/存储/导出方法经备份逐段对比保持一致。
CameraController、FrameProducer、AI 引擎、活体/识别模型、IPC/AIDL、并发与队列机制、Manifest 均保持原样。

为确保首页启动后相机 TextureView 能创建预览表面，核验视图在后台保持挂载并设为透明，移除其无障碍与键盘焦点；切回核验时恢复显示。相机生命周期仍沿用原实现。
横竖屏核验页面使用不同布局，关闭其容器自动保存状态，由控制器保存当前页面，避免不同容器类型互相恢复状态。
玻璃观感由原生透明渐变、描边、高光与阴影组成，未实现实时背景模糊。主卡插画使用素材包实际提供的图片，与概念图中的设备造型存在差异。

## 验证与交付

- :app:assembleDebug 离线构建成功。
- Android 35 模拟器验证首页、核验、记录筛选、人员页和原注册/配置对话框。
- 首次启动后进入核验，相机成功出图，检测结果更新为“没有检测到人脸”，运行页可见检测帧完成计数。
- 横屏再恢复竖屏、字体比例 1.5、720×1280 小屏滚动显示已检查，本轮无崩溃记录。
- 核验截图是模拟器的测试画面。本轮为界面验证，未将模拟器画面作为真实人脸或活体识别精度测试。

安装包：output/ui/glass/FaceOsLab-glass-debug.apk，已同步更新 prebuilt/FaceOsLab-debug.apk。
预览：output/ui/glass/preview.png。原生逐页截图及层级：output/ui/glass/screenshots/。
校验：output/ui/glass/verification.json。上一版备份：output/ui/glass/before-glass.zip、previous-white-blue-debug.apk。
素材与图标来源见 docs/IMAGE_CREDITS.md、THIRD_PARTY_NOTICES.md。
