"""Verify model byte hashes, input/output protocol and actual ORT execution before Gradle build."""
from pathlib import Path
import hashlib, json
import numpy as np
import onnxruntime as ort


def check():
    root=Path(__file__).resolve().parents[1]/'app/src/main/assets/models'
    required={'scrfd_500m_kps.onnx':(640,9),'edgeface_xxs.onnx':(112,1),'minifasnetv2.onnx':(80,1),'minifasnetv2_optimized.onnx':(80,1)}
    manifest=json.loads((root/'manifest.json').read_text(encoding='utf-8'))
    for name,(size,count) in required.items():
        p=root/name;assert p.exists(),f'Missing {p}'
        assert hashlib.sha256(p.read_bytes()).hexdigest()==manifest['models'][name]['sha256'], f'Hash mismatch {name}'
        s=ort.InferenceSession(str(p),providers=['CPUExecutionProvider'])
        x=np.zeros((1,3,size,size),np.float32)
        outputs=s.run(None,{s.get_inputs()[0].name:x})
        assert len(outputs)==count and all(np.isfinite(a).all() for a in outputs)
        if size==112: assert outputs[0].size==512
        if size==80: assert outputs[0].size==3
        print('PASS',name,[a.shape for a in outputs])

if __name__=='__main__': check()
