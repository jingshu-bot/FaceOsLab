"""Download official checkpoints and export REAL models. Python 3.11/3.12, CPU is sufficient.
Run from project root: python tools/prepare_models.py --accept-research-license
No third-party ready-made ONNX with uncertain preprocessing is used.
"""
from pathlib import Path
import argparse, hashlib, json, subprocess, sys, urllib.request, zipfile
import numpy as np
import onnx
from onnx import helper, TensorProto
import onnxruntime as ort
import torch

ROOT = Path(__file__).resolve().parents[1]
CACHE = ROOT / 'tools/cache'
VENDOR = ROOT / 'tools/vendor'
OUT = ROOT / 'app/src/main/assets/models'


def download(url, dest):
    dest = Path(dest); dest.parent.mkdir(parents=True, exist_ok=True)
    if dest.exists() and dest.stat().st_size > 0:
        return dest
    part = dest.with_suffix(dest.suffix + '.part')
    print('Downloading', url, flush=True)
    with urllib.request.urlopen(url, timeout=120) as response, part.open('wb') as f:
        while chunk := response.read(1024 * 1024):
            f.write(chunk)
    part.replace(dest)
    return dest


def repository(name, url, branch):
    """Archive rather than git clone, so Windows does not need Git for this step."""
    folder = VENDOR / name
    if folder.exists():
        return folder
    archive = download(f'{url}/archive/refs/heads/{branch}.zip', CACHE / f'{name}.zip')
    with zipfile.ZipFile(archive) as z:
        # Only expected repository paths; do not accept absolute/parent traversal entries.
        top = z.namelist()[0].split('/')[0]
        for item in z.infolist():
            rel = Path(item.filename)
            if rel.is_absolute() or '..' in rel.parts:
                raise ValueError('Unsafe archive path')
        z.extractall(VENDOR)
    (VENDOR / top).rename(folder)
    return folder


def scrfd():
    # Official buffalo_sc contains the SCRFD 500M KPS detector det_500m.onnx.
    archive = download('https://github.com/deepinsight/insightface/releases/download/v0.7/buffalo_sc.zip', CACHE / 'buffalo_sc.zip')
    with zipfile.ZipFile(archive) as z:
        member = next(n for n in z.namelist() if n.endswith('det_500m.onnx'))
        raw = CACHE / 'det_500m.onnx'; raw.write_bytes(z.read(member))
    model = onnx.load(raw)
    tensor = model.graph.input[0]
    for d, value in zip(tensor.type.tensor_type.shape.dim, [1, 3, 640, 640]):
        d.ClearField('dim_param'); d.dim_value = value
    session = ort.InferenceSession(model.SerializeToString(), providers=['CPUExecutionProvider'])
    outputs = session.run(None, {session.get_inputs()[0].name: np.zeros((1, 3, 640, 640), np.float32)})
    names = [o.name for o in session.get_outputs()]
    # Infer each level from dimensions; then add explicit Identity names for Android.
    original_outputs = list(model.graph.output)
    del model.graph.output[:]
    for kind, width in [('scores', 1), ('boxes', 4), ('kps', 10)]:
        for stride in [8, 16, 32]:
            n = 2 * (640 // stride) ** 2
            candidates = [i for i, a in enumerate(outputs) if a.shape[-1] == width and a.size == n * width]
            if len(candidates) != 1:
                raise RuntimeError(f'Unexpected SCRFD output protocol: {[(n, a.shape) for n,a in zip(names,outputs)]}')
            source = names[candidates[0]]; target = f'{kind}_{stride}'
            model.graph.node.append(helper.make_node('Identity', [source], [target]))
            model.graph.output.append(helper.make_tensor_value_info(target, TensorProto.FLOAT, list(outputs[candidates[0]].shape)))
    onnx.checker.check_model(model)
    onnx.save(model, OUT / 'scrfd_500m_kps.onnx')


def export_checked(model, x, path):
    model.eval()
    with torch.no_grad():
        expected = model(x).detach().cpu().numpy()
        torch.onnx.export(model, x, str(path), input_names=['input'], output_names=['output'],
                          opset_version=17, do_constant_folding=True, dynamo=False)
    onnx.checker.check_model(onnx.load(path))
    session = ort.InferenceSession(str(path), providers=['CPUExecutionProvider'])
    actual = session.run(None, {'input': x.numpy()})[0]
    np.testing.assert_allclose(actual, expected, rtol=2e-3, atol=2e-4)
    return {'max_abs_error': float(np.max(np.abs(actual - expected))), 'shape': list(actual.shape)}


def edgeface():
    folder = repository('edgeface', 'https://github.com/otroshi/edgeface', 'main')
    # Run in a subprocess: both upstream projects use top-level module names.
    weights = download('https://gitlab.idiap.ch/bob/bob.paper.tbiom2023_edgeface/-/raw/master/checkpoints/edgeface_xxs.pt', CACHE / 'edgeface_xxs.pt')
    sys.path.insert(0, str(folder))
    from backbones import get_model
    model = get_model('edgeface_xxs')
    model.load_state_dict(torch.load(weights, map_location='cpu', weights_only=True))
    return export_checked(model, torch.rand(1, 3, 112, 112) * 2 - 1, OUT / 'edgeface_xxs.onnx')


def minifas():
    folder = repository('silent-face', 'https://github.com/minivision-ai/Silent-Face-Anti-Spoofing', 'master')
    sys.path.insert(0, str(folder))
    from src.model_lib.MiniFASNet import MiniFASNetV2
    weights = folder / 'resources/anti_spoof_models/2.7_80x80_MiniFASNetV2.pth'
    if not weights.exists():
        download('https://raw.githubusercontent.com/minivision-ai/Silent-Face-Anti-Spoofing/master/resources/anti_spoof_models/2.7_80x80_MiniFASNetV2.pth', weights)
    state = torch.load(weights, map_location='cpu', weights_only=True)
    state = {k.removeprefix('module.'): v for k, v in state.items()}
    model = MiniFASNetV2(conv6_kernel=(5, 5))
    model.load_state_dict(state)
    return export_checked(model, torch.rand(1, 3, 80, 80) * 255, OUT / 'minifasnetv2.onnx')


def optimize():
    original = OUT / 'minifasnetv2.onnx'; target = OUT / 'minifasnetv2_optimized.onnx'
    options = ort.SessionOptions()
    options.graph_optimization_level = ort.GraphOptimizationLevel.ORT_ENABLE_BASIC
    options.optimized_model_filepath = str(target)
    ort.InferenceSession(str(original), options, providers=['CPUExecutionProvider'])
    # Check several inputs, no measurement is presented as phone performance.
    a = ort.InferenceSession(str(original), providers=['CPUExecutionProvider'])
    b = ort.InferenceSession(str(target), providers=['CPUExecutionProvider'])
    rng = np.random.default_rng(20261104)
    errors = []
    for _ in range(5):
        x = rng.uniform(0,255,(1,3,80,80)).astype(np.float32)
        y = a.run(None,{a.get_inputs()[0].name:x})[0]
        z = b.run(None,{b.get_inputs()[0].name:x})[0]
        np.testing.assert_allclose(y,z,rtol=2e-3,atol=2e-4)
        errors.append(float(np.max(np.abs(y-z))))
    return {'max_abs_error':max(errors), 'method':'ORT_ENABLE_BASIC graph optimization; NOT INT8'}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--accept-research-license', action='store_true')
    parser.add_argument('--only', choices=['scrfd','edgeface','minifas','optimize','all'], default='all')
    args = parser.parse_args()
    if not args.accept_research_license:
        parser.error('Read THIRD_PARTY_NOTICES.md; InsightFace pretrained models are for non-commercial research. Add --accept-research-license for this course project.')
    CACHE.mkdir(parents=True,exist_ok=True); VENDOR.mkdir(parents=True,exist_ok=True);OUT.mkdir(parents=True,exist_ok=True)
    torch.set_num_threads(2);torch.manual_seed(42)
    report = {}
    manifest_path = OUT / 'manifest.json'
    if manifest_path.exists():
        report.update(json.loads(manifest_path.read_text(encoding='utf-8')).get('checks', {}))
    for name, fn in [('scrfd',scrfd),('edgeface',edgeface),('minifas',minifas),('optimize',optimize)]:
        if args.only in ('all',name):
            print('Preparing',name,flush=True);report[name] = fn()
    manifest = {'preprocessing':{'scrfd':'RGB (x-127.5)/128 top-left letterbox640', 'edgeface':'RGB (x-127.5)/127.5 five-point112 L2', 'minifas':'BGR raw float0..255 crop2.7 live_index1 logits'},'checks':report,'versions':{'torch':torch.__version__, 'onnx':onnx.__version__, 'onnxruntime':ort.__version__},'models':{}}
    for path in OUT.glob('*.onnx'):
        manifest['models'][path.name]={'bytes':path.stat().st_size,'sha256':hashlib.sha256(path.read_bytes()).hexdigest()}
    (OUT/'manifest.json').write_text(json.dumps(manifest,indent=2),encoding='utf-8')
    print('Saved',OUT,flush=True)

if __name__ == '__main__':
    main()
