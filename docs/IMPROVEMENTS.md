# 后续改进按文件定位

|目标|先改哪里|完成判据|
|---|---|---|
|人脸框和关键点偏移|ScrfdDetector.kt OverlayView.kt CameraController.kt|旋转与前摄镜像对齐 PC参考一致|
|注册质量与多模板|MainActivity.kt AiEngine.kt FaceStore.kt|拒绝模糊或太小人脸 支持多角度模板 删除完整|
|阈值校准|LabConfig.kt AiEngine.kt FaceStore.kt|独立验证集选择阈值 报FAR FRR|
|活体稳定和域适配|MiniFasLiveness.kt ImageOps.kt AiEngine.kt|同一真人 打印 回放测试集混淆矩阵|
|绑定跨帧身份|FrameProducer.kt AiServiceClient.kt MainActivity.kt|跟踪ID贯穿请求和回包 换人不沿用旧结果|
|线程 背压与延迟|StageExecutor.kt LabConfig.kt FrameProducer.kt|单变量重复测P50 P95 FPS 队列等待|
|IPC负载|IAiService.aidl AiServiceClient.kt AiEngine.kt|对比裁剪字节量或两段式传输 不阻塞Binder|
|模型INT8和其他后端|prepare_models.py OrtModel.kt LabConfig.kt|校准 兼容性 数值一致性 真机速度与精度|
|转换和内存分配|ImageOps.kt OrtModel.kt FrameProducer.kt|GC与PSS下降 图像数值一致|
|状态页与交互|activity_main.xml MainActivity.kt styles.xml|小屏横屏可用 操作和错误提示清楚|
|性能统计|MetricsRecorder.kt summarize_metrics.py|按会话和轮次统计 去预热 保存原始数据|

先跑通再扩展。每次改动提交Git并保留同条件回归，不能同时改模型和线程后直接宣称是某一项的收益。
