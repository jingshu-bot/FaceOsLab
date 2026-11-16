# 原方案可行性评审

结论：项目选题、三模型与原生Android方案符合课程方向。两份Markdown是开发计划，不能当成已完成程序。采用Kotlin XML CameraX ORT与Binder可完成，主要成本在预处理一致性、设备适配及实验取证。

## 不应误当作课程硬性规定的内容

课程PDF要求区分UI、相机分析和推理线程，并未要求每个模型必须独占一套队列、线程池和Semaphore。本工程保留三套执行器是为了测量和教学清楚，不把这个设计选择宣传成额外采分标准。也不能预先断言识别池加线程无收益或某款手机CPU一定实时，须用本机实验判断。

NNAPI弃用不代表不能作为课程可选对照，是否可用取决于设备和后端；本包只交付ORT CPU主线，没有已接入XNNPACK、NNAPI或NPU的承诺。

## 修正内容

1. 保留主进程SCRFD检测与独立服务MiniFAS/EdgeFace，三个阶段分别使用命名线程池、队列与线程级Semaphore。普通Semaphore不跨进程共享。
2. 将同步analyzeLive和CountDownLatch等待改为oneway submit与事件回调。Binder仅入队；检测线程不等待活体，且不占Binder线程等待native模型。
3. 许可归任务所有。UI超时只停止接收结果；任务真正退出finally才归还许可。若中断线程不能终止native推理，不提前释放session或许可。
4. 一次复制并旋转ImageProxy后马上close，消费者只持有自己拥有的Bitmap。删除原计划里生产者与消费者都close同一ImageProxy的重复所有权。
5. MiniFAS依官方functional.py的NumPy路径，BGR float0..255，不除255，live类别索引1；区分logits和概率。保留2.7扩边，无对齐。
6. EdgeFace_xxs_q.pt是PyTorch动态量化权重，不能直接换后缀给ORT。先做可复现的MiniFAS图优化对照，不把它宣传成INT8。
7. 单/双进程使用同一Service实现，Manifest声明本地与:ai两个服务，运行时只绑定一个，保证比较的模型与控制逻辑一致。
8. 处理旋转、cropRect和前摄镜像，而非靠锁定竖屏宣称解决旋转。用CameraX共享ViewPort与FIT_CENTER映射，旋转后重建会话并过滤旧结果。
9. Binder约1MB是进程共享事务缓冲区，不是每个56KB请求都有独占保障。继续限制在途请求并处理RemoteException。
10. 不根据模型FLOPs承诺手机帧率或断定瓶颈。SCRFD500M约500MFLOPs，并不满足“三个都小于100MFLOPs”的原文概括；实际耗时受转换、排队、CPU核与内存影响。
11. 原规格提到Binder线程上限16不应作为所有设备的硬保证；本实现无需依赖该数字，也不阻塞等待活体。
12. 较深队列基线仍有限额8，配合CameraX最新帧策略，比较额度与排队影响；不伪称已实现无限排队实验。

## 要求映射

|课程要求|实现位置|验收证据|
|---|---|---|
|三项真实端侧模型|ai目录与assets/models|真机三阶段结果及阶段耗时|
|前摄 权限 旋转 生命周期|CameraController FrameProducer MainActivity|相机与旋转场景录像|
|注册 删除 未知拒识|FaceStore AiEngine MainActivity|模板操作与非本人测试|
|活体及连续帧稳定|MiniFasLiveness MainActivity|真人 打印 回放和误判案例|
|双进程与IPC|Manifest IAiService AiServiceClient|两PID IPC日志 故障重连|
|单/双进程配置|LocalInferenceService与AiInferenceService|同条件CSV和PSS比较|
|线程与CPU调度|StageExecutor 三实例 Trace|Profiler或Perfetto证据|
|Semaphore与有界队列|StageExecutor.submit|动态许可和异常测试|
|I/O链|Events FrameProducer Trace|应用时序及系统Trace|
|优化实验|原始与图优化MiniFAS 在途额度和线程配置|真机重复对照与精度指标|

## 已知未完成的课程工作

本包完成了代码与PC模型检查。仍需你的设备完成：首次安装与前摄对齐；真人、照片、回放精度；阈值校准；三轮以上固定条件性能测量；CPU与jank系统证据；服务终止重连录像；实验报告、PPT与Git过程记录。App已经提供这些实验的入口和数据导出，但入口不等于实验结论。
