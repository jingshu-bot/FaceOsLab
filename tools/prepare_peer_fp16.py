"""Prepare the separate Android test model. Requires onnx, numpy and onnxconverter-common."""
from pathlib import Path
import onnx
from onnxconverter_common.float16 import convert_float_to_float16

root = Path(__file__).resolve().parents[1]
source = root / 'app/src/main/assets/models/minifasnetv2.onnx'
target = root / 'output/peer-assets/peer_fp16.onnx'
target.parent.mkdir(parents=True, exist_ok=True)
model = convert_float_to_float16(onnx.load(source), keep_io_types=True)
# Converters may append boundary casts after their consumers. Restore topological order.
known = {x.name for x in list(model.graph.input) + list(model.graph.initializer)} | {''}
pending = list(model.graph.node)
del model.graph.node[:]
while pending:
    ready = [n for n in pending if set(n.input) <= known]
    if not ready:
        raise ValueError('Unresolved model inputs')
    for node in ready:
        known.update(node.output)
        model.graph.node.append(node)
        pending.remove(node)
onnx.checker.check_model(model)
assert any(x.data_type == onnx.TensorProto.FLOAT16 for x in model.graph.initializer)
onnx.save(model, target)
print(target, target.stat().st_size)
