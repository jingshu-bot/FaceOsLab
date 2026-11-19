# Face OS Lab

原生 Kotlin 与 XML Android 工程，对应操作系统综合实验：前摄 SCRFD 检测、五点对齐、MiniFASNetV2 活体、EdgeFace XXS 本地身份匹配、真实进程线程与Semaphore实验。

这份代码实现了完整链路，包含四个已在PC执行校验的真实ONNX模型。手机效果、准确率、性能和故障恢复仍须用你的真机验收。不能将PC转换一致性当成手机准确率。

## 最新界面

v1.0.3 将活体通过阈值更新为 0.7；首次升级启动自动更新已有设置，之后仍可在实验配置中手动调整。

核验采用单次确认：点击“开始核验”，同一个人核验完成后只新增一条结果，界面保留该结果并低频等待换人；点击“再次核验”可让当前人重新核验。另一身份连续两次识别一致后自动新增一条。等待换人时相机仍开启，活体与身份请求间隔至少 900 毫秒；带方形图标的“停止核验”则关闭采集。页面切换、旋转与前后台切换保留状态；新增人员录入会主动开始采集。未注册人员使用临时特征区分，不将所有“未知身份”合并为一人。

采用白底、淡紫与冰蓝配色，包含首页、独立身份核验、记录筛选、人员管理和系统实验页面，配有四项悬浮导航。此次更新只调整界面展示与页面切换，沿用原有检测、活体、识别及系统实验机制。记录页展示本次运行的真实事件，未新增持久化历史记录数据库。

![新版界面实际运行截图](docs/figures/glass-ui-preview.png)

截图来自 Android 35 模拟器，核验窗口是模拟器测试画面。改动与验证说明见 [界面更新说明](docs/UI_GLASS_REFRESH.md)。

从 GitHub 克隆项目后，模型权重和本地安装包不会由 Git 自动下载。请按下文“模型复现与检查”准备模型，再构建运行；完整课程包中的模型与安装包仍可直接使用。

## 0 先安装现成APK

[GitHub Release 下载新版 APK](https://github.com/jingshu-bot/FaceOsLab/releases/latest)。安装包包含运行所需模型，可直接安装到 Android 手机上。


随包 `prebuilt/FaceOsLab-debug.apk` 是本次构建的调试安装包。可复制到Android手机后安装，或在连接USB调试后运行 `adb install -r prebuilt/FaceOsLab-debug.apk`。后续开发仍需按下一节打开完整工程。安装若提示同包名签名不一致，需要先导出已保存的数据，再卸载旧版后安装；不同电脑会生成不同的debug签名。

## 1 Windows 打开与运行

1. 把整个 FaceOsLab 文件夹解压到 `D:\FaceOsLab`。不要直接在ZIP里打开，不要只复制 `app`。
2. 安装 Android Studio。Welcome → Open，选包含 `settings.gradle` 的 FaceOsLab 根目录；已有窗口用 File → Open。
3. File → Settings → Build, Execution, Deployment → Build Tools → Gradle，Gradle JDK选择 **JDK 17**。代码目标Java17；本次构建若使用JDK21，以验证记录为准。不要选JBR25。
4. Tools → SDK Manager，安装 Android SDK Platform 35、Android SDK Build-Tools 35.0.0、Android SDK Platform-Tools。Gradle自动生成 `local.properties`，不要照抄别人的SDK路径。
5. 等右下角Gradle Sync完成。首次需要联网下载Gradle和Maven依赖；构建完成后App运行不需要联网。
6. 手机Android8.0及以上，打开开发者选项 → USB调试；USB连接电脑，手机选择允许此电脑调试。工具栏选择模块app和你的真机 → Run绿色三角。
7. 允许相机权限。必须使用前摄真机验收；x86_64模拟器仅用于界面排错。无前摄、拒绝权限和模型失败会显示提示。
8. 看到检测框及5个点后，点击注册 → 输入姓名 → 确认已获得本人同意。只有单人且该帧活体分数达到阈值才注册。失败需要重新点击注册。
9. 结果显示身份或未知身份；姓名重复不会覆盖，先用删除功能删除旧模板。状态页可查看已有模板姓名。

模型已随课程包放在 `app/src/main/assets/models/`，一般无需安装Python或下载PyTorch。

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

- 系统状态：显示主PID、服务PID、各阶段线程、队列、许可、在途数量、完成/丢弃、主与服务CPU累计时间和PSS、端到端P50/P95和有效决策FPS。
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
py -3.11 .\tools\summarize_metrics.py .\results\device_files --warmup 5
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

- 本版本没有跨帧人脸跟踪。单次核验完成后保留上次结果并等待另一身份连续两次确认，低频检查存在换人确认延迟；身份判断仍受模型、姿态与阈值影响。后续可绑定跟踪 ID 和质量筛选，不将当前去重策略当作跟踪算法或门禁安全保证。
- 活体历史仅平滑显示；单帧活体阈值决定是否做识别。单模型不是上游双模型融合，真人/打印/回放效果必须重新校准。
- 身份阈值0.6与活体阈值0.7为初始值，必须用本人/非本人和三类活体数据校准；不能当成通用安全阈值。
- CSV为最多20000条事件的环形缓冲，达到上限丢弃最早行；长期测试请定期导出。UI赋值时间不是物理屏幕呈现时间；CameraX内部主动丢帧无法由应用回调直接统计。
- 资源页显示PSS与累计CPU，CPU百分比、jank、内核调度需要Profiler/系统Trace；本版未宣称采集了全部底层IRQ。
- 关闭工程时采用队列自然排空后关闭ORT，避免正在推理时释放native session；不能假设取消Java任务就终止native推理。
- 包含并发与五点变换单元测试；手机采集、旋转坐标、真人活体、性能与重连还需要设备验收。具体构建/测试结果见 `docs/VALIDATION.md`。
- 只有一个注册样本/姓名。后续可做多模板、质量门控、模糊曝光筛选、跟踪、buffer复用、INT8与精度消融。

## 7 文件导航与提交

详细文件作用、函数和后缀见配套Word与 `docs/FILE_GUIDE.md`。`THIRD_PARTY_NOTICES.md` 说明开源和权重来源；SCRFD模型限非商业研究。
课程最终还需：真机运行视频、真实精度/性能实验、8周Git记录、实验报告、15至20页PPT以及组员贡献。源码包不等于课程已经全部验收。

初始化版本记录：`git init` → `git add .` → `git commit -m "Implement three-model Android OS lab"`；`.gitignore`默认不跟踪模型权重，保留合法获取脚本和manifest来源。

## 8 开发与上台材料

`docs/IMPROVEMENTS.md`按功能定位改哪些文件；`docs/REPORT_TEMPLATE.md`解释报告基本构成；`docs/PRESENTATION_PLAN.md`提供18页汇报提纲和3分钟演示顺序。`evidence/`含截图分类、空白开发日志、验收表、精度试次和实验轮次表，实际结果栏需在真机运行后填写。

每轮测量开始时打开实验配置并点击应用，即使配置相同也会导出旧轮并重置指标，再预热与采样。每轮结束立即导出，避免用反复导出的累计CSV当作独立重复。统计脚本按配置与epoch分组，旋转/回前台产生新会话，不把后台时间计入FPS。

新增detect_post/live_post/recog_post与对应start事件，统计脚本输出各段应用队列等待。UI超过1.5秒没有新的活体结果会清空旧身份；尚无trackId，快速换人风险仍需后续解决。

后续本人开发时记录真实Git提交，例如：

```powershell
git init
git add .
git commit -m "Import verified course project"
# 每次完成并验证一项功能再提交
git log --oneline --date=short > evidence/09_git/commits.txt
```

此包不提供虚构的8周提交历史。真机功能、模型精度和性能实验尚待运行。
