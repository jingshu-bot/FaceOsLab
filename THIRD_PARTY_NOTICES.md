# 第三方来源与用途

本工程用于《操作系统》课程的非商业教学与研究。模型的许可与应用源码的许可分开判断。

- SCRFD 500M KPS：deepinsight/insightface 官方 buffalo_sc.zip 中的 det_500m.onnx，固定输入640并为输出增加Identity命名节点。官方代码采用MIT；官方预训练模型说明限非商业研究。保留该限制，禁止将本课程包直接用于商业部署。来源：https://github.com/deepinsight/insightface/releases/tag/v0.7 和 https://github.com/deepinsight/insightface#license 。
- EdgeFace XXS：otroshi/edgeface 的官方 checkpoint，按照官方实现导出为ONNX。源码与模型项目的BSD 3-Clause许可见 docs/licenses/EdgeFace-BSD-3-Clause.txt。来源：https://github.com/otroshi/edgeface 与其 hubconf.py 中的 Idiap 权重链接。
- MiniFASNetV2：minivision-ai/Silent-Face-Anti-Spoofing 官方2.7_80x80权重，导出原始logits；另有ORT BASIC图优化版本。Apache-2.0许可见 docs/licenses/MiniFASNet-Apache-2.0.txt。来源：https://github.com/minivision-ai/Silent-Face-Anti-Spoofing 。Kotlin裁剪规则、预处理和解码依据官方源码重新实现。
- Gradle Wrapper JAR：Gradle 8.9.0 官方仓库，Apache-2.0。来源：https://github.com/gradle/gradle/tree/v8.9.0/gradle/wrapper 。构建依赖由Gradle下载并遵循各自许可。
- 文档配图中的 camera_alt、face、memory 图标：Google Material Design Icons，Apache-2.0。未修改图标。来源和完整许可见 docs/IMAGE_CREDITS.md 与 docs/licenses/Material-Icons-Apache-2.0.txt。
- 本工程原创流程图与说明：允许用于本课程学习和改编；流程图不是实际运行截图。

模型下载与转换脚本会记录SHA-256。上游许可页未来可能更新，重新获取权重时请保留当时的许可文本和来源记录。

- UI assets: user-supplied FaceOsLab UI kit; Microsoft Fluent UI System Icons (MIT). See docs/licenses/Fluent-Icons-MIT.txt and fluent_sources.json. Generated illustrations are decorative assets, not real application screenshots.
- Public portrait examples: NASA / Eileen Collins and James S. Davis / U.S. Navy / Grace Hopper, public domain. Sources, credits and bundled hashes: docs/licenses/Public-Portrait-Sources.md and app/src/main/assets/public_faces/sources.json.
