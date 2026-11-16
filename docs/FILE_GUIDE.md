# 文件与函数导读

以下为手写源码及随包配置。build目录由Gradle生成，不需要手改。计数按源码显式fun与Python def声明，包含本地函数、接口实现和同文件多个类；不包含构造器、属性getter、init及Lambda。AIDL计接口方法，配置文件0。

## app/src/main/java/com/faceoslab/app/LabConfig.kt

实现：保存实验变量 将配置转换成Bundle 在主进程和服务间传递。

函数或接口声明数：3。关键函数或声明：`bundle, label, from`。

## app/src/main/java/com/faceoslab/app/ai/AiEngine.kt

实现：活体与识别的独立执行器 有期限的串级任务 本地模板操作。

函数或接口声明数：6。关键函数或声明：`valid, event, submit, status, delete, close`。

## app/src/main/java/com/faceoslab/app/ai/AiInferenceService.kt

实现：Binder服务入口 独立进程服务和同实现的本进程服务 debug故障入口。

函数或接口声明数：7。关键函数或声明：`send, submit, status, deleteTemplate, crashForTest, onBind, onDestroy`。

## app/src/main/java/com/faceoslab/app/ai/EdgeFaceRecognizer.kt

实现：112 RGB归一化 512维特征与L2归一化。

函数或接口声明数：2。关键函数或声明：`embed, close`。

## app/src/main/java/com/faceoslab/app/ai/FaceAlign.kt

实现：五点最小二乘相似变换 对齐到112像素模板。

函数或接口声明数：2。关键函数或声明：`coefficients, align`。

## app/src/main/java/com/faceoslab/app/ai/ImageOps.kt

实现：RGB/BGR字节与NCHW转换 活体2.7扩边裁剪。

函数或接口声明数：4。关键函数或声明：`tensor, bytes, nchw, liveCrop`。

## app/src/main/java/com/faceoslab/app/ai/MiniFasLiveness.kt

实现：BGR原值输入 推理softmax真人类索引1。

函数或接口声明数：2。关键函数或声明：`score, close`。

## app/src/main/java/com/faceoslab/app/ai/OrtModel.kt

实现：加载真实ONNX 复用线程缓冲 管理tensor result session生命周期。

函数或接口声明数：2。关键函数或声明：`run, close`。

## app/src/main/java/com/faceoslab/app/ai/ScrfdDetector.kt

实现：640补边 输入归一化 九输出距离解码 NMS与坐标还原。

函数或接口声明数：3。关键函数或声明：`detect, close, iou`。

## app/src/main/java/com/faceoslab/app/camera/CameraController.kt

实现：CameraX前摄与生命周期 共享ViewPort KEEP_ONLY_LATEST背压。

函数或接口声明数：2。关键函数或声明：`start, close`。

## app/src/main/java/com/faceoslab/app/camera/FrameProducer.kt

实现：摄像头帧复制旋转 ImageProxy关闭 检测入队 裁剪并发起AI请求。

函数或接口声明数：3。关键函数或声明：`analyze, snapshot, close`。

## app/src/main/java/com/faceoslab/app/data/FaceStore.kt

实现：私有目录AtomicFile保存特征 拒绝重名 余弦匹配与删除。

函数或接口声明数：6。关键函数或声明：`read, save, enroll, delete, names, match`。

## app/src/main/java/com/faceoslab/app/ipc/AiServiceClient.kt

实现：绑定与死亡监听 异步请求回调 客户端超时和重连。

函数或接口声明数：14。关键函数或声明：`deliver, onEvent, onServiceConnected, onServiceDisconnected, onBindingDied, onNullBinding, disconnected, rebind, bind, submit, poll, delete, crash, close`。

## app/src/main/java/com/faceoslab/app/perf/Events.kt

实现：统一单调时间 记录PID TID 生成事件 配对Trace切片。

函数或接口声明数：4。关键函数或声明：`now, make, log, trace`。

## app/src/main/java/com/faceoslab/app/perf/MetricsRecorder.kt

实现：保留最多20000条事件 计算端到端统计 导出原始CSV。

函数或接口声明数：6。关键函数或声明：`record, summary, pct, snapshot, export, esc`。

## app/src/main/java/com/faceoslab/app/perf/ProcInfo.kt

实现：读取本进程PID 线程数 PSS和累计CPU时间。

函数或接口声明数：1。关键函数或声明：`summary`。

## app/src/main/java/com/faceoslab/app/sched/StageExecutor.kt

实现：三个阶段分别实例化 有界线程池与Semaphore 保证真实任务退出后释放许可。

函数或接口声明数：4。关键函数或声明：`submit, snapshot, shutdown, awaitDrained`。

## app/src/main/java/com/faceoslab/app/ui/MainActivity.kt

实现：按钮与权限 注册删除 配置与状态显示 epoch序号期限过滤和样本保留。

函数或接口声明数：16。关键函数或声明：`onCreate, onStart, onStop, onDestroy, startPipeline, stopPipeline, handleEvent, display, run, inputName, settings, field, readConfig, export, get, reset`。

## app/src/main/java/com/faceoslab/app/ui/OverlayView.kt

实现：绘制人脸框 五点 置信度 检测耗时及前摄镜像映射。

函数或接口声明数：3。关键函数或声明：`onDraw, xx, yy`。

## app/src/test/java/com/faceoslab/app/AlignmentTest.kt

实现：验证五点恒等变换 缩放平移还原。

函数或接口声明数：2。关键函数或声明：`fivePointIdentity, recoversScaleAndTranslation`。

## app/src/test/java/com/faceoslab/app/ConcurrencyTest.kt

实现：验证运行加排队额度 异常释放 关闭拒绝以及调用方超时仍占许可。

函数或接口声明数：4。关键函数或声明：`capacityCountsRunningAndQueuedTogether, exceptionReturnsPermit, submissionAfterShutdownReturnsPermit, uiTimeoutDoesNotReleaseRunningTask`。

## tools/capture_trace.ps1

实现：推送配置 采集15秒系统Trace 拉回本机。

函数或接口声明数：0。关键函数或声明：`顺序执行脚本 无单独函数`。

## tools/check_models.py

实现：核对四模型字节哈希 执行ORT 检查张量形状和有限值。

函数或接口声明数：1。关键函数或声明：`check`。

## tools/collect_evidence.ps1

实现：从真机收集PID 线程 内存 日志和导出CSV。

函数或接口声明数：0。关键函数或声明：`顺序执行脚本 无单独函数`。

## tools/prepare_models.py

实现：获取官方权重 固定检测输出 导出与数值对比 生成图优化版与SHA清单。

函数或接口声明数：8。关键函数或声明：`download, repository, scrfd, export_checked, edgeface, minifas, optimize, main`。

## tools/setup_models.ps1

实现：Windows可选一键CPU环境与模型重建 现成模型可跳过。

函数或接口声明数：0。关键函数或声明：`顺序执行脚本 无单独函数`。

## tools/summarize_metrics.py

实现：读取真实CSV 去掉预热行 分配置统计均值P50 P95及阶段延迟。

函数或接口声明数：3。关键函数或声明：`percentile, summarize, main`。

## settings.gradle

实现：确定工程名 app模块与插件依赖仓库。

函数或接口声明数：0。关键函数或声明：`Gradle DSL pluginManagement include`。

## build.gradle

实现：固定AGP8.7.3和Kotlin2.0.21版本。

函数或接口声明数：0。关键函数或声明：`plugins`。

## app/build.gradle

实现：SDK35 min26 Java17 AIDL ABI与CameraX ORT依赖。

函数或接口声明数：0。关键函数或声明：`android dependencies`。

## gradle.properties

实现：Gradle内存 AndroidX Kotlin格式设置。

函数或接口声明数：0。关键函数或声明：`配置键值 无函数`。

## gradlew

实现：Linux与Windows调用固定Gradle Wrapper。

函数或接口声明数：0。关键函数或声明：`启动GradleWrapperMain`。

## gradlew.bat

实现：Linux与Windows调用固定Gradle Wrapper。

函数或接口声明数：0。关键函数或声明：`启动GradleWrapperMain`。

## gradle/wrapper/gradle-wrapper.properties

实现：固定Gradle8.9分发地址和超时。

函数或接口声明数：0。关键函数或声明：`配置键值 无函数`。

## gradle/wrapper/gradle-wrapper.jar

实现：Gradle官方二进制启动器。

函数或接口声明数：0。关键函数或声明：`第三方GradleWrapperMain`。

## app/src/main/AndroidManifest.xml

实现：声明相机权限 启动Activity 和两个Service 独立服务process为:ai。

函数或接口声明数：0。关键函数或声明：`XML声明 无函数`。

## app/src/main/res/layout/activity_main.xml

实现：声明实时预览 状态面板 结果文本和操作按钮。

函数或接口声明数：0。关键函数或声明：`XML控件 无函数`。

## app/src/main/res/values/styles.xml

实现：主题 字体 系统栏颜色与强调色。

函数或接口声明数：0。关键函数或声明：`XML样式 无函数`。

## app/src/main/aidl/com/faceoslab/app/ipc/IAiService.aidl

实现：定义单向Binder服务协议 调用即入队。

函数或接口声明数：4。关键函数或声明：`submit status deleteTemplate crashForTest`。

## app/src/main/aidl/com/faceoslab/app/ipc/IAiCallback.aidl

实现：定义单向Bundle事件回调。

函数或接口声明数：1。关键函数或声明：`onEvent`。

## app/src/main/assets/models/edgeface_xxs.onnx

实现：四个真实DNN图与权重 原始三模型和MiniFAS图优化版。

函数或接口声明数：0。关键函数或声明：`由OrtSession.run执行 非源码函数`。

## app/src/main/assets/models/minifasnetv2.onnx

实现：四个真实DNN图与权重 原始三模型和MiniFAS图优化版。

函数或接口声明数：0。关键函数或声明：`由OrtSession.run执行 非源码函数`。

## app/src/main/assets/models/minifasnetv2_optimized.onnx

实现：四个真实DNN图与权重 原始三模型和MiniFAS图优化版。

函数或接口声明数：0。关键函数或声明：`由OrtSession.run执行 非源码函数`。

## app/src/main/assets/models/scrfd_500m_kps.onnx

实现：四个真实DNN图与权重 原始三模型和MiniFAS图优化版。

函数或接口声明数：0。关键函数或声明：`由OrtSession.run执行 非源码函数`。

## app/src/main/assets/models/manifest.json

实现：记录输入协议 数值验证 模型体积和SHA256。

函数或接口声明数：0。关键函数或声明：`结构化数据 无函数`。

## app/src/main/assets/models/README.md

实现：提醒模型文件名 预处理和图优化含义。

函数或接口声明数：0。关键函数或声明：`说明文字 无函数`。

## tools/requirements-models.txt

实现：固定Python模型重建依赖 不参与手机运行。

函数或接口声明数：0。关键函数或声明：`pip依赖清单 无函数`。

## tools/trace_config.pbtxt

实现：配置Perfetto缓冲 调度事件 应用Trace和15秒时长。

函数或接口声明数：0。关键函数或声明：`协议文本配置 无函数`。

## README.md

实现：Windows打开 构建 调试 数据导出 已知限制和提交步骤。

函数或接口声明数：0。关键函数或声明：`说明文字 无函数`。

## THIRD_PARTY_NOTICES.md

实现：声明模型 依赖 图标来源和研究用途限制。

函数或接口声明数：0。关键函数或声明：`许可说明 无函数`。

## docs/FILE_GUIDE.md

实现：逐文件说明实现内容 关键函数和后缀。

函数或接口声明数：0。关键函数或声明：`本文 无函数`。

## docs/SCHEME_REVIEW.md

实现：记录原方案问题 修正理由及课程要求映射。

函数或接口声明数：0。关键函数或声明：`方案评审文字 无函数`。

## docs/VALIDATION.md

实现：记录真实构建 PC检查与尚待真机验证的项目。

函数或接口声明数：0。关键函数或声明：`验证记录 无函数`。

## docs/IMAGE_CREDITS.md

实现：记录开源图标许可和流程图性质。

函数或接口声明数：0。关键函数或声明：`图片署名 无函数`。

## docs/licenses/EdgeFace-BSD-3-Clause.txt

实现：保留上游完整许可证。

函数或接口声明数：0。关键函数或声明：`许可原文 无函数`。

## docs/licenses/Material-Icons-Apache-2.0.txt

实现：保留上游完整许可证。

函数或接口声明数：0。关键函数或声明：`许可原文 无函数`。

## docs/licenses/MiniFASNet-Apache-2.0.txt

实现：保留上游完整许可证。

函数或接口声明数：0。关键函数或声明：`许可原文 无函数`。

## .gitignore

实现：忽略缓存 构建产物 本地环境和权重文件。

函数或接口声明数：0。关键函数或声明：`Git匹配规则 无函数`。

## docs/PRESENTATION_PLAN.md

实现：18页汇报提纲 三分钟真机演示 答辩源码定位。

函数或接口声明数：0。关键函数或声明：`说明或记录模板 无源码函数`。

## docs/REPORT_TEMPLATE.md

实现：解释最终实验报告的基本构成 每节需填入的真实材料。

函数或接口声明数：0。关键函数或声明：`说明或记录模板 无源码函数`。

## docs/IMPROVEMENTS.md

实现：按后续功能定位应修改的文件及完成判据。

函数或接口声明数：0。关键函数或声明：`说明或记录模板 无源码函数`。

## docs/SOURCE_SHA256SUMS.txt

实现：APK构建时源码和模型字节哈希 用于复核交付一致性。

函数或接口声明数：0。关键函数或声明：`说明或记录模板 无源码函数`。

## docs/BUILD_VERIFICATION.txt

实现：本次最终Gradle构建和JUnit原始输出。

函数或接口声明数：0。关键函数或声明：`说明或记录模板 无源码函数`。

## prebuilt/FaceOsLab-debug.apk

实现：已构建的调试安装包 可先用ADB安装验证 再从源码运行。

函数或接口声明数：0。关键函数或声明：`说明或记录模板 无源码函数`。

## evidence/README.md

实现：各阶段截图 日志 原始数据和录像的保存位置。

函数或接口声明数：0。关键函数或声明：`说明或记录模板 无源码函数`。

## evidence/development_log.csv

实现：空白开发过程记录 日期 文件 提交 问题 决策和下一步。

函数或接口声明数：0。关键函数或声明：`说明或记录模板 无源码函数`。

## evidence/acceptance_cases.csv

实现：验收用例与预期结果 实际结果留空。

函数或接口声明数：0。关键函数或声明：`说明或记录模板 无源码函数`。

## evidence/accuracy_trials.csv

实现：空白真人 打印 回放与身份精度试次记录。

函数或接口声明数：0。关键函数或声明：`说明或记录模板 无源码函数`。

## evidence/experiment_runs.csv

实现：空白多轮配置 设备 温度 原始数据索引。

函数或接口声明数：0。关键函数或声明：`说明或记录模板 无源码函数`。

## 后缀速查

|后缀|含义|如何打开|
|---|---|---|
|.kt|Kotlin源码|Android Studio|
|.xml|布局 资源与Android清单|Android Studio Code或Design|
|.aidl|Android接口定义语言 自动生成Binder胶水|Android Studio|
|.gradle|Groovy构建脚本|Android Studio|
|.properties|键值配置|文本编辑器|
|.onnx|深度学习模型图和权重|Netron查看结构 ORT执行|
|.json|结构化数据与模型清单|文本编辑器|
|.py|Python脚本|Python解释器或VS Code|
|.ps1|PowerShell脚本|Windows PowerShell|
|.pbtxt|Protocol Buffers的文本配置|文本编辑器 Perfetto读取|
|.md|Markdown说明|VS Code或预览器|
|.txt|文本或依赖许可证|文本编辑器|
|.bat|Windows批处理|PowerShell或CMD调用|
|.jar|Java二进制归档|本项目由Wrapper调用 无需手动双击|
|.csv|实验原始记录表|Excel或统计脚本|
|.apk|Android安装包 构建后产生|ADB或真机安装|
|.perfetto-trace|系统跟踪二进制|ui.perfetto.dev|
|.zip|多个文件组成的压缩包|先完整解压|
|无后缀 gradlew|Shell启动脚本|Linux或macOS终端|

## docs/figures 中的配图文件

architecture.png 和 architecture.dot：进程与模型流程；permit.png 和 permit.dot：许可生命周期流程；io_chain.png 和 io_chain.dot：I O分层事件流程；startup.png 和 startup.dot：启动调试流程。PNG是插图，DOT是Graphviz流程图文本源，均不含程序函数。camera.png、face.png、memory.png为Google Material开源图标，0个源码函数，许可及原地址见IMAGE_CREDITS.md。可将PNG直接插入后续PPT。

## docs/FaceOsLab_项目开发与调试说明.docx

22页图文手册，含方案评审、操作、逐文件函数、后缀、模板构成与后续功能。Word文档不含源码函数。
