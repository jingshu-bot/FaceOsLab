# 验证记录

日期 2026年11月4日

## 本次实际执行

本次使用完整JDK 17.0.13、Gradle 8.9、AGP 8.7.3和SDK 35成功构建Debug APK，6项单元测试全部通过。四个ONNX已重新校验SHA256并在PC用ORT执行；Python工具语法和跨会话统计的已知输入断言通过。真机功能、准确率、性能和重连尚待设备验收。

构建命令任务 `:app:assembleDebug :app:testDebugUnitTest`，结果 `BUILD SUCCESSFUL`。构建输出见BUILD_VERIFICATION.txt。SHA256清单对应APK构建时源码与模型。附带prebuilt/FaceOsLab-debug.apk，包含arm64-v8a与x86_64库，使用Android调试签名。

六项JUnit：运行加排队共同计入容量；异常归还；shutdown拒绝归还；UI超时不提前释放；五点恒等变换；五点缩放平移还原。

本次四模型ORT真实执行通过：SCRFD九输出含五点，EdgeFace输出1×512，MiniFAS原始及优化版输出1×3，所有值有限且字节哈希匹配清单。

统计脚本已验证按epoch分组、预热排除、均值、最近秩P50/P95及有效FPS。工具脚本语法检查通过。

## 随模型保留的导出一致性报告

assets/models/manifest.json保存生成时的PyTorch与ONNX/ORT数值对比。EdgeFace最大绝对误差1.087784767150879e-06；MiniFAS最大绝对误差2.86102294921875e-06；MiniFAS BASIC图优化5组随机输入最大差0。它们是转换一致性记录，不是手机精度与速度实验。本次重新执行的检查见上一节。

## 尚待真机完成

本环境未接入Android前摄真机。前摄镜像、旋转、生命周期、注册、未知拒识、活体真人/照片/回放效果、进程终止重连、FPS、CPU、jank、FAR/FRR和PAD指标均须按evidence/acceptance_cases.csv实测。PC检查和编译成功不能替代这些验收。

有两项非阻断弃用警告：setTargetResolution和Bundle.get。后续可分别迁移ResolutionSelector和类型安全字段读取。

BUILD_VERIFICATION.txt中的expected test exception由异常释放许可用例故意抛出；JUnit的6项失败数和错误数均为0。Android APK签名校验已通过。

## v1.0.1 核验启停（2026-11-17）

离线 assembleDebug、testDebugUnitTest 通过，现有 6 项测试全部通过。Android 35 模拟器实际检查：
首次打开未采集；拒绝相机权限后返回停止状态；点击开始可收到检测结果；点击停止关闭相机与检测，记录事件数停止增长；停止后切换页面、进入后台再返回、横竖屏重建均不自动采集；重新开始与快速反复启停成功；运行中横竖屏恢复成功；720×1280 下操作面板可滚动到达。本轮未出现应用崩溃。
未修改检测/活体/识别算法，验证输入不含真实人脸，不作为精度实验。运行截图见 docs/figures/glass-ui-preview.png。

## v1.0.2 每人一次与换人确认（2026-11-17）

assembleDebug、assembleDebugAndroidTest、testDebugUnitTest 通过；18 项单元测试全部通过，其中新增 12 项核验会话测试，覆盖同人去重、两次换人确认、短暂误判、丢脸、候选过期、手动重验、监测限频、状态恢复、不同未知人员、活体失败去重及特征复制。
在 Android 35 临时模拟器通过独立测试 APK 运行实际 Activity 集成验证：用明确的模拟模型输出检查同一人 21 次回调仅显示 1 条记录、重复同一帧回调不计作两次换人、另一身份连续两次确认后增至 2 条、手动重验仅增加 1 条、旋转后保持完成身份、未知人员用特征区分、手动停止后事件数不增长。该验证不是对真实照片或真人的模型精度测试。
清除测试进程状态后，另行验证普通相机预览、无脸结果、初始不采集、手动启停与空记录页，未出现崩溃。模型文件 SHA-256 与原版本一致。
等待换人时仍保留相机和检测，身份请求间隔至少 900ms；性能实验需说明当前是核验中还是完成后的监测阶段，不能直接把二者平均速度当作同一采样条件。display 事件对应正式显示的决策，不能将其数量当作所有监测请求数。
