#!/bin/sh
# Builds the Hebrew episode: Hebrew voices, video, upload.
set -e
cd "$(dirname "$0")"
apt-get update -qq && apt-get install -y -qq ffmpeg libfribidi0 libraqm0 >/dev/null 2>&1 || apt-get install -y -qq ffmpeg libfribidi0 >/dev/null
pip install -q numpy scipy soundfile pillow praat-parselmouth phonikud-onnx piper-onnx huggingface_hub "phonikud @ git+https://github.com/thewh1teagle/phonikud@2b148a0ef81dfb40be27151089a5ec8ea8919eee"
mkdir -p models
python - <<'PY'
from huggingface_hub import hf_hub_download as d
import shutil
shutil.copy(d("thewh1teagle/phonikud-onnx", "phonikud-1.0.int8.onnx"), "models/phonikud-1.0.int8.onnx")
for f in ["model.onnx", "shaul.onnx", "michael.onnx", "model.config.json"]:
    shutil.copy(d("Phonikud/phonikud-tts-checkpoints", f), "models/" + f)
PY
python gen_he.py
OUT="Agents Only - Episode 1 (Hebrew).mp4" python render.py
echo RENDER_DONE
