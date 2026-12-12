"""Export YOLO11 and YOLOv8 weights to ONNX and copy them into the Android assets folder.

Usage:  pip install -U ultralytics onnx onnxslim
        python scripts/export_models.py            # nano models (yolo11n + yolov8n)
        python scripts/export_models.py n s        # nano + small

Model Duel needs one yolo11*.onnx and one yolov8*.onnx. The app's decoder also understands the
NMS-free [1, 300, 6] layout (YOLO26), so you can drop a yolo26*.onnx into assets if you ever want it.
For a custom-trained model, export it yourself (imgsz=640, opset=12) and copy the .onnx into
app/src/main/assets/. Add a text file with the same base name (one class name per line, in class-index
order), e.g. my_road_model.onnx + my_road_model.txt.
"""
import shutil
import sys
from pathlib import Path

from ultralytics import YOLO

sizes = sys.argv[1:] or ["n"]
assets = Path(__file__).resolve().parent.parent / "app/src/main/assets"
assets.mkdir(parents=True, exist_ok=True)

failed = []
for family in ("yolo11", "yolov8"):
    for size in sizes:
        name = f"{family}{size}"
        try:
            out = YOLO(f"{name}.pt").export(format="onnx", imgsz=640, opset=12, simplify=False, dynamic=False)
            shutil.copy(out, assets / f"{name}.onnx")
            print("copied", name)
        except Exception as e:
            failed.append(name)
            print("SKIPPED", name, "->", e)

if not list(assets.glob("*.onnx")):
    raise SystemExit("No models were exported")
print("failed/skipped:", failed or "none")
