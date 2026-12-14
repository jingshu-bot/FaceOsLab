# 公开活体/攻击样本离线检查（2026-12-11）

用户暂不连接手机，先检查公开样本。本次在隔离 Android 15/API35 x86_64 模拟器运行真实 SCRFD、FaceQuality、MiniFASNetV2，主 APK 与 v1.1.3 哈希一致，不改模型或活体阈值 0.7。

输入为两个开源仓库发布的全部 5 张未标注文字的真假 demo 图：[Silent-Face-Anti-Spoofing](https://github.com/minivision-ai/Silent-Face-Anti-Spoofing) 的 image_T1/F1/F2，及 [Faceplugin Open Source Face Liveness Detection SDK](https://github.com/Faceplugin-ltd/Open-Source-Face-Liveness-Detection-SDK) 的 input/real.jpg、input/fake.jpg。使用发布者真/假标签，不独立推断普通照片的活体标签。上游许可分别为 Apache-2.0 与 MIT-0；精确 commit、原始图像和哈希随本地材料包保留。

| 样本 | 发布者标签 | 活体分数 | 模型判断 | 当前采集条件 |
| --- | --- | --- | --- | --- |
| image_T1 | 真脸 | 0.999809 | 通过 | 合格 |
| image_F1 | 攻击 | 0.009065 | 拒绝 | 朝向不合格 |
| image_F2 | 攻击 | 0.001454 | 拒绝 | 朝向不合格 |
| faceplugin_real | 真脸 | 0.999838 | 通过 | 合格 |
| faceplugin_fake | 攻击 | 0.996375 | **误放行** | 合格 |

image_F1、F2 在正式流程中会先被质量检查挡住，其低活体分数仅是独立模型诊断，不冒充正式活体拒绝。F2 有平板屏幕，但静态图无法证明展示的是视频，因此不记为视频回放测试。

faceplugin_fake 通过采集条件后，实际 AiEngine.submit 输出 live_pass，继续执行身份匹配，结果为未知身份。只调用引擎，没有在 MainActivity 创建三帧核验会话，也没有录入该人模板或新增正式通过记录；活体漏拦不等于完整身份核验通过。

每张图重复三次判断一致，优化版与原模型最大分数差约 3.73e-9，未改变判定。重复同图不是额外独立样本或独立帧。人员库和核验历史前后不变，应用 crash 缓冲无 FATAL EXCEPTION。

这 5 张是 demo 样例，三张还来自当前模型上游，另一项目的采集标签未独立审计；不能估计真实攻击错误率，也不能替代真人、打印、屏幕重拍和视频回放的现场验收。失败样例分数很高，不能仅凭本次数据提高阈值来宣称问题解决。三帧一致确认也不会自动修复持续发生的同类活体误判。

完整原始结果、裁剪图、来源标签说明、报告与 ZIP 位于 `output/benchmarks/public-pad-2026-12-11/`。测试入口为 `app/src/androidTest/java/com/faceoslab/app/PublicPadChecks.kt`，仅存在于测试包，生产 App 未新增接口。
