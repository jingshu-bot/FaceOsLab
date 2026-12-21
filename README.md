# 光栈 Face OS Lab · 操作系统综合实验 v1.8.0

原生 Kotlin 与 XML Android 工程，对应操作系统综合实验：前摄 SCRFD 检测、五点对齐、MiniFASNetV2 活体、EdgeFace XXS 本地身份匹配、真实进程线程与Semaphore实验。

从「人员」录入正脸和左右侧脸，到「核验」完成单人身份确认，再到「设备」申请、使用和归还共享设备。「记录」可导出 PDF 和 CSV；「系统」可查看进程、线程、任务耗时和对照实验。

**[实验报告与数据索引（E1–E5）](docs/FINAL_REPORT.md)** · [设备使用说明](docs/EQUIPMENT.md) · [模型与第三方来源](THIRD_PARTY_NOTICES.md)

GitHub 源码不包含模型权重。克隆后请先按第 5 节生成模型；课程提交包已包含运行模型。实验使用小米 14，固定图与真人前摄分开统计。历史实验记录中的 `output/` 指本地采集目录。

## 课程验收与复测

v1.8.0 [算法与调度联合实验](docs/PHONE_STUDY_180.md)和[进程隔离对照](docs/PROCESS_ISOLATION_MI14.md)记录了输入尺寸、帧调度、通信及故障恢复的实测结果。v1.7.2 的[基线与压力测试](docs/PEER_MI14.md)和[选帧策略对照](docs/PHONE_SCHEDULING_172.md)补充了线程数、在途上限与等待时间。各历史报告保留原实验编号，答辩分组见上方数据索引。

v1.6.1 的[小米 14 真机补测与复现步骤](docs/PHONE_STUDY_161.md)包含单人前摄复测、同轮调度轨迹、1/2/4 线程与容量对照、档案查询优化、多人逐脸识别和双尺度活体实验。

v1.5.4 的[逐页审查与实验报告](docs/OS_ACCEPTANCE_20261216.md)包含六组对照、实际样本量、已知误判和待补真机项目。快速演示不计入三轮采集进度。前摄实验优先保留有效的三轮结果，每轮 CSV 独立保存。

## 最新界面

v1.5.5 的设备排队申请可填写任务截止时间。系统按申请结束后的余量自动分级，队列显示计算依据，老化策略显示等待加分。新安装默认按优先级排队，升级保留各设备已有策略。详见[设备与调度操作说明](docs/EQUIPMENT.md)。

「记录」保留申请、核验、使用三页。核验顶部按北京时间统计当天全部结果，姓名搜索和结果筛选只影响下方最近 500 条的时间轴，每次展开 30 条。点记录查看本次详情、关联申请与已保存的任务时间线，右上角可选 PDF 报告或完整 CSV。申请与使用页可按姓名、设备、申请号查找，显示申请核验、上机与归还三个节点。申请核验时间取自关联记录，缺失时显示未记录。

v1.5.3 更新「核验」页。开始前检查单人、距离和光线，采集时依次提示画面检查、活体检测和身份匹配。单次通过后显示登记头像、本轮时间与用时，保存成功后可直接查看该条记录。连续模式通过后仍等待换人，可随时停止。

注册按人脸和姓名查重。正脸采集后先比对，保存前将三个角度与库内所有模板复核，任一对余弦相似度达到 0.60 即阻止新建。查重阈值独立于实验设置。每个档案仍有三份角度特征，旧单模板也参与查重；不自动合并历史重复档案。相似度可能误判，需用真人验证。

v1.5.2 更新「设备」页。通过箭头或设备卡切换三组浅色模拟点云，横向拖动可旋转。设备状态决定上机、申请、查看队列和归还入口。申请倒计时、使用计时和电子使用单均读取本机设备记录。见 [设备与调度演示](docs/EQUIPMENT.md)。

v1.5.1 更新「人员 → 新增人员」。填写姓名并勾选本机保存同意项后，跟随圆形取景框的提示依次采集正脸、画面左侧和右侧。完成页可直接开始独立核验或返回人员列表。只有核验产生核验记录。

v1.5.0 在「系统 → 实验中心」加入六组前摄实验、独立采集与综合 PDF。在原任务监控查看帧率、CPU、内存、慢帧和时间线，在系统页执行调试版服务恢复自检。见[升级内容与验收范围](docs/OS_DEVELOPMENT_PLAN.md)。

v1.4.0 支持空闲设备立即使用、本人申请及归还、两分钟叫号、四种实际设备调度策略、实时资源统计和独立单人演示。见 [改造与验收计划](docs/EQUIPMENT_PLAN.md) 和 [演示步骤与使用说明](docs/EQUIPMENT.md)。

v1.2.2 移除设备检修状态、切换入口及相关限制，设备数据库升级时清理旧检修标记，保留申请和使用记录。AI 服务故障与重连实验继续保留。

v1.2.1 按设备、核验、记录、人员、系统五个入口组织页面，默认设备工作台。移除培训资格，明确上机申请与排队规则，新增申请详情、上机结果、使用与归还页面。核验历史新增用途和关联申请，记录分申请、核验、使用。设备检修与模拟调度移到系统，旧数据兼容保留，见 [操作说明](docs/EQUIPMENT.md)。

v1.2.0 引入三维扫描仪、3D 打印机和数字显微镜的本机模拟设备业务。v1.2.1 在此基础上整理流程并移除培训资格。

v1.1.3 收敛核验主流程：默认单次核验，本轮通过、未通过或超时后停止采集，再次点击才开始下一轮；主动停止不记失败。连续换人模式保留为核验页上的主动选择，只有通过后才继续等待换人。录入、记录与系统实验的职责见 [项目主流程](docs/WORKFLOW.md)。

v1.1.2 新增核验汇总、单次核验详情、选定实验组三类 PDF 报告。支持日期/结果/姓名筛选、录入头像、完整核验时间、匹配身份、统计图表及可选任务时间线，生成 A4 分页预览后保存或分享。原有 CSV 保留。入口与数据口径见 [PDF 报告使用说明](docs/PDF_REPORTS.md)。

v1.1.1 将实验中心更新为实验工作台和独立对照结果页，使用数据集卡片、实验类型、单一对照变量、重复轮次和运行进度组织操作；结果按实验组展示方案卡片、真实耗时条形图与指标表。保留三角度录入、质量检查、多帧确认和评测功能。活体阈值仍为 0.7，身份阈值仍为 0.6。操作和测量边界详见 [v1.1 使用说明](docs/FEATURES_1_1.md)。

底部「系统」→「任务监控」可查看三个阶段的实际执行与排队任务、最近任务与耗时；点击单帧查看时间线和 PID/TID。「暂停刷新」只冻结观察，核验继续运行。日常核验使用 FIFO 与信号量限流，使用说明见 docs/TASK_MONITOR.md。

「系统」→「实验中心」→「前摄实验」→「帧调度对照实验」提供原有限流、最新帧优先和固定双线程三种策略。固定图与单人前摄均可对照。固定图可选高、中、低、突发负载，查看按时完成数、P95、CPU 并导出逐帧数据。详见[实验设计与结果](docs/ADAPTIVE_SCHEDULING.md)。

- 点击“开始核验”开启一轮，最多等待 12 秒。单帧活体失败只作为过程提示，不立即生成最终失败记录。
- 每轮仅生成一条最终记录：核验通过、身份未确认、活体未通过或采集超时；手动停止是取消，不计作失败。
- 默认成功后显示“核验通过 · 本轮已结束”并停止相机。主动选择连续模式时才显示“上一位已通过”并保持低频身份检查：同一人不重复记录，另一身份连续两次确认后只触发新一轮，新轮仍须三帧确认。
- 身份未知或超时会结束采集，显示“重新核验”。失败后不自动循环重试。
- 人员录入与核验分开：正脸、预览左侧、预览右侧依次采样，三步完成后保存三个模板。录入完成、同名或 60 秒超时后结束采集，不生成核验结果。进入人员管理会暂停核验。
- 先检查单人、距离、粗略朝向、清晰度与亮度；核验需三帧一致，不再用首次单帧身份结果立即结束。条件和多模板阈值仍需真机校准。
- 点击核验记录查看当时分数、有效帧、阈值与关联任务时间线；旧版记录保留，未保存的详情不补造。
- 系统 → 实验中心 → 离线图片评测：选择独立录入/测试照片，可运行单/双进程、线程数和容量对照，保存并导出逐图及轮次统计。离线评测不运行活体，不写正式人员库。
- 最终记录保存在本机 SQLite 数据库，关闭重开及同签名覆盖安装仍保留。界面展示最近 500 条，可导出全部核验历史 CSV。旧版已经丢失的内存记录无法恢复；卸载或清除数据会删除本地数据。
- 人员列表显示新录入人员的本地头像；旧模板使用默认图标。可查看并导入 Eileen Collins 和 Grace Hopper 的公有领域图片，导入不生成核验记录，也不跳过活体检查。来源见 docs/licenses/Public-Portrait-Sources.md。
- 系统 → 实验中心提供演示与验收指南，完整操作见 docs/DEMO_CASES.md。
- 页面旋转保留已经完成的结果；未完成普通核验重开一轮，未完成录入则中断并提示重新录入。

底部导航包含设备、核验、记录、人员、系统五项。保留原有检测、活体和特征匹配模型，核验由明确的流程状态驱动。记录页展示本机持久化的最终结果。

![新版界面实际运行截图](docs/figures/glass-ui-preview.png)

截图来自 Android 35 模拟器，核验窗口是模拟器测试画面。改动与验证说明见 [界面更新说明](docs/UI_GLASS_REFRESH.md)。

从 GitHub 克隆项目后，模型权重和本地安装包不会由 Git 自动下载。请按下文“模型复现与检查”准备模型，再构建运行；完整课程包中的模型与安装包仍可直接使用。

## 0 先安装现成APK

课程提交包中的 `FaceOsLab-1.8.0-arm64.apk` 是包含模型的 ARM64 调试版，适用于小米 14 等 Android 8.0 及以上的 ARM64 手机。安装后授予相机权限。同签名覆盖安装保留数据，卸载或清除数据会删除本机档案与记录。

## 1 Windows 打开与运行

1. 把整个 FaceOsLab 文件夹解压到 `D:\FaceOsLab`。不要直接在ZIP里打开，不要只复制 `app`。
2. 安装 Android Studio。Welcome → Open，选包含 `settings.gradle` 的 FaceOsLab 根目录；已有窗口用 File → Open。
3. File → Settings → Build, Execution, Deployment → Build Tools → Gradle，Gradle JDK选择 **JDK 17**。代码目标Java17；本次构建若使用JDK21，以验证记录为准。不要选JBR25。
4. Tools → SDK Manager，安装 Android SDK Platform 35、Android SDK Build-Tools 35.0.0、Android SDK Platform-Tools。Gradle自动生成 `local.properties`，不要照抄别人的SDK路径。
5. 等右下角Gradle Sync完成。首次需要联网下载Gradle和Maven依赖；构建完成后App运行不需要联网。
6. 手机Android8.0及以上，打开开发者选项 → USB调试；USB连接电脑，手机选择允许此电脑调试。工具栏选择模块app和你的真机 → Run绿色三角。
7. 允许相机权限。必须使用前摄真机验收；x86_64模拟器仅用于界面排错。无前摄、拒绝权限和模型失败会显示提示。
8. 在人员管理点击新增人员 → 输入姓名 → 确认已获得本人同意。仅单人且活体通过时保存模板；完成或超时后采集结束。录入与正式核验分开。
9. 在核验页点击开始核验。已登记身份匹配后通过；未知身份明确显示未通过。姓名重复不会覆盖，需先删除旧模板。

课程包的运行模型位于 `app/src/main/assets/models/`。Gradle Wrapper 版本为 8.9，AGP 8.7.3，Kotlin 2.0.21，ONNX Runtime Android 1.20.0。

## 2 命令行构建

在 Android Studio 的底部 Terminal 或 PowerShell 执行：

```powershell
cd D:\FaceOsLab
.\gradlew.bat :app:assembleDebug
.\gradlew.bat :app:testDebugUnitTest
```

如果PowerShell找不到java，设置当前终端JAVA_HOME为你安装的JDK17目录，或者在Android Studio配置Gradle JDK后用IDE编译。
APK位置 `app\build\outputs\apk\debug\app-debug.apk`。adb可使用 `%LOCALAPPDATA%\Android\Sdk\platform-tools\adb.exe` 的完整路径。

## 3 系统实验

- 系统状态：显示主PID、服务PID、各阶段线程、队列、许可、在途数量、完成/丢弃、主与服务CPU累计时间和PSS、界面更新延迟 P50/P95、检测和完整分析 FPS。
- 实验配置：单/双进程、检测线程1/2/4、活体线程1/2、每段在途额度1至8、采样间隔、匹配/活体阈值、MiniFAS图优化模型。
- 线程对照时固定容量8，防止容量2把4线程限制成最多2个在途任务。线程池规模与ORT单次图内线程不同；本工程ORT intra-op/inter-op固定1。
- 额度2与8用于有界背压对照。容量8是有安全上限的较深积压配置，不是无限制排队；还保留CameraX KEEP_ONLY_LATEST。若要求完全无界基线，先与老师确认安全测试方法。
- 双进程故障：点击故障实验，独立服务自杀，主界面保留并显示断连/超时，客户端尝试自动重连。该按钮只在debug生效；单进程不会自杀。
- 切换配置前自动导出旧CSV；返回后台停相机并解绑，回前台重新绑定。旋转会重建相机与UI，进程内CSV环形缓冲保留，新会话epoch过滤旧回包。

## 4 调试与数据导出

Android Studio底部Logcat选择真机和应用，输入 `tag:FaceOsLab`。关键断点：

- `FrameProducer.analyze`：帧拷贝、ImageProxy关闭、检测池投递。
- `StageExecutor.submit`：tryAcquire、execute拒绝、finally归还许可。
- `AiServiceClient.submit` / `AiInferenceService` 的 `binder.submit`：请求编号和双进程边界。
- `AiEngine.submit`：livePool → recogPool，只在活体通过后转发。
- `MainActivity.handleEvent`：epoch、序号、期限过滤与UI赋值。

Android Studio一般只能调试当前附加进程。选择 Run → Attach debugger to Android process，显示所有进程，选 `com.faceoslab.app:ai` 可调试独立服务。

点导出CSV后，在Terminal执行：

```powershell
adb devices
powershell -ExecutionPolicy Bypass -File .\tools\collect_evidence.ps1
py -3.11 .\tools\summarize_metrics.py .\results\device_files
powershell -ExecutionPolicy Bypass -File .\tools\capture_trace.ps1
```

若adb不在PATH，脚本加 `-Adb 'C:\Users\你的用户名\AppData\Local\Android\Sdk\platform-tools\adb.exe'`。

CSV在 `/sdcard/Android/data/com.faceoslab.app/files/`，脚本拉到 `results/device_files`。
Perfetto跟踪15秒，前台保持单人画面；打开 https://ui.perfetto.dev 导入文件，搜索 `oslab-det`、`oslab-live`、`oslab-rec` 与 `detect_model/live_model/recog_model`。有些厂商限制sched或camera轨迹，改用Android Studio Profiler的System Trace，记录实际可见内容。应用不实现硬件ISR。

## 5 模型复现与检查

如模型完整可跳过。Python3.11/3.12 64位；无GPU要求，CPU版PyTorch足够。

```powershell
powershell -ExecutionPolicy Bypass -File .\tools\setup_models.ps1
```

脚本自动获取官方仓库与权重、固定SCRFD输出协议、导出EdgeFace/MiniFAS、检查PyTorch与ORT误差、生成图优化版本与SHA-256清单。
网络中断可重跑；成功文件有缓存，`.part`不会当作有效文件。若需重下某文件先删除对应缓存文件。
部分失败可使用：

```powershell
.\.venv\Scripts\python.exe .\tools\prepare_models.py --accept-research-license --only edgeface
.\.venv\Scripts\python.exe .\tools\prepare_models.py --accept-research-license --only minifas
.\.venv\Scripts\python.exe .\tools\prepare_models.py --accept-research-license --only optimize
.\.venv\Scripts\python.exe .\tools\check_models.py
```

MiniFAS官方NumPy路径是BGR float32 0..255，不能额外除255；输出logits先softmax，真人类别索引1。2.7扩边而非人脸对齐。EdgeFace输入RGB[-1,1]，5点相似变换，512维L2特征。SCRFD top-left补黑，RGB(x-127.5)/128，九输出、两锚点、stride8/16/32、置信度0.5、NMS IoU0.4。

优化项是 **MiniFAS ONNX BASIC图优化**，不是INT8；没有预设手机会加速。PyTorch的 `edgeface_xxs_q.pt` 不是可直接重命名的ONNX，本版未接入该量化权重。

## 6 已知限制和后续

- 本版本没有跨帧人脸跟踪。默认单次核验结束即停止；仅主动选择连续模式时，通过后才等待另一身份连续两次确认，低频检查存在换人确认延迟。身份判断仍受模型、姿态与阈值影响，不将当前去重策略当作跟踪算法或门禁安全保证。
- 单帧活体阈值决定是否做识别，活体失败会清空身份确认帧。单模型不是上游双模型融合，真人/打印/回放效果必须重新校准。
- 身份阈值0.6与活体阈值0.7为初始值，必须用本人/非本人和三类活体数据校准；不能当成通用安全阈值。
- CSV为最多20000条事件的环形缓冲，达到上限丢弃最早行；长期测试请定期导出。UI赋值时间不是物理屏幕呈现时间；CameraX内部主动丢帧无法由应用回调直接统计。
- 任务监控采集进程 PSS、CPU 增量和界面慢帧比例。内核调度证据仍需 Profiler 或系统 Trace，不能把应用回调称为硬件 IRQ。
- 关闭工程时采用队列自然排空后关闭ORT，避免正在推理时释放native session；不能假设取消Java任务就终止native推理。
- 包含并发与五点变换单元测试；手机采集、旋转坐标、真人活体、性能与重连还需要设备验收。具体构建/测试结果见 `docs/VALIDATION.md`。
- 旧人员可继续使用一个模板，新引导录入保存三个模板。当前五点朝向与纹理/亮度规则为粗略质量门控；更稳健跟踪、质量模型、buffer 复用、INT8 与精度消融仍待实现。

## 7 文件导航与提交

工程结构见 [文件说明](docs/FILE_GUIDE.md)。运行与实验模型的用途及来源见 [第三方说明](THIRD_PARTY_NOTICES.md)。另需复现 FP16 和 480 的仪器测试时，请准备 Python、onnx、numpy 和 onnxconverter-common，分别运行 `python tools/prepare_peer_fp16.py` 和 `python tools/prepare_study.py`，再构建测试 APK。

## 8 开发与上台材料

`docs/IMPROVEMENTS.md`按功能定位改哪些文件；`docs/REPORT_TEMPLATE.md`解释报告基本构成；`docs/PRESENTATION_PLAN.md`提供18页汇报提纲和3分钟演示顺序。`evidence/`含截图分类、空白开发日志、验收表、精度试次和实验轮次表，实际结果栏需在真机运行后填写。

每轮测量开始时打开实验配置并点击应用，即使配置相同也会导出旧轮并重置指标，再预热与采样。每轮结束立即导出，避免用反复导出的累计CSV当作独立重复。统计脚本按配置与epoch分组，旋转/回前台产生新会话，不把后台时间计入FPS。

新增detect_post/live_post/recog_post与对应start事件，统计脚本输出各段应用队列等待。UI超过1.5秒没有新的活体结果会清空旧身份；尚无trackId，快速换人风险仍需后续解决。

可用 `git log --oneline --decorate` 查看提交历史。仓库保留复现实验的代码、方法和统计结果，个人档案与真机拍摄画面不随源码分发。
