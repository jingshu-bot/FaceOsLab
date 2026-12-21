"""Derive a fixed 480 SCRFD test asset. Original graph nodes and weights stay intact."""
from pathlib import Path
import onnx

root = Path(__file__).resolve().parents[1]
model = onnx.load(root / 'app/src/main/assets/models/scrfd_500m_kps.onnx')
g = model.graph
dims = g.input[0].type.tensor_type.shape.dim
if [d.dim_value for d in dims] != [1, 3, 640, 640]:
    raise ValueError("Expected fixed 640x640 SCRFD")
dims[2].dim_value = dims[3].dim_value = 480
del g.value_info[:]
expected = {f'{name}_{stride}': [2*(480//stride)**2, width]
            for stride in (8, 16, 32) for name, width in [('scores',1),('boxes',4),('kps',10)]}
if set(expected) != {v.name for v in g.output}:
    raise ValueError("Unexpected SCRFD heads")
for v in g.output:
    for d, n in zip(v.type.tensor_type.shape.dim, expected[v.name], strict=True):
        d.dim_value = n
onnx.checker.check_model(model, full_check=True)
path = root / 'output/study-assets/models/scrfd_500m_kps_480.onnx'
path.parent.mkdir(parents=True, exist_ok=True)
onnx.save(model, path)
print(path)
