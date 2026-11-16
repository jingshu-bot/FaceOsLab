# 模型目录
运行 tools/setup_models.ps1 或 tools/prepare_models.py 生成四个真实ONNX和 manifest.json。
预处理协议固定为 SCRFD RGB (x-127.5)/128；EdgeFace RGB (x-127.5)/127.5；MiniFAS BGR原值0..255。
不要用同名但不同归一化协议的第三方ONNX替换。图优化版仅为 MiniFASNet 的 ORT BASIC 图优化，不是量化。
