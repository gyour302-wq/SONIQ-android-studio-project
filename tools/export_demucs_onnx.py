#!/usr/bin/env python3
"""
Export a time-domain Demucs model to ONNX for SONIQ's offline separation module.

STATUS: UNTESTED. Written against the public `demucs` package API; I could not run PyTorch/Demucs where this
project was generated. If the export fails, the error will be in torch.onnx.export - please report it.

Use a TIME-DOMAIN model. Good choices: "demucs", "demucs_extra", "demucs48_hq" (4 stems: drums, bass, other, vocals).
Hybrid models (htdemucs, htdemucs_ft, hdemucs_mmi, mdx*) contain an STFT/iSTFT branch that does not export to a plain
ONNX graph and are not supported by SONIQ's DemucsSeparator.

    pip install demucs torch onnx
    python export_demucs_onnx.py --name demucs --out demucs.onnx

Then copy demucs.onnx and demucs.onnx.json to the phone and pick them in SONIQ > Studio > AI separation.
Note: Demucs weights are released under the MIT licence by Meta; check the licence of the specific model you use.
"""
import argparse
import json

import torch
from demucs.pretrained import get_model


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--name", default="demucs")
    ap.add_argument("--out", default="demucs.onnx")
    ap.add_argument("--seconds", type=float, default=10.0, help="fixed segment length baked into the graph")
    args = ap.parse_args()

    model = get_model(args.name)
    # `get_model` may return a BagOfModels; use its first member for single-model checkpoints.
    inner = model.models[0] if hasattr(model, "models") else model
    inner.eval()

    rate = int(inner.samplerate)
    seg = int(inner.valid_length(int(rate * args.seconds))) if hasattr(inner, "valid_length") else int(rate * args.seconds)
    print(f"samplerate={rate} segment={seg} sources={inner.sources}")
    if rate != 44100:
        raise SystemExit("SONIQ feeds 44.1 kHz audio; this model uses %d Hz" % rate)

    dummy = torch.zeros(1, 2, seg)
    torch.onnx.export(
        inner, dummy, args.out,
        input_names=["mix"], output_names=["stems"],
        opset_version=17, do_constant_folding=True,
    )
    with open(args.out + ".json", "w") as f:
        json.dump({"sources": list(inner.sources), "samplerate": rate, "segment": seg}, f)
    print("wrote", args.out, "and", args.out + ".json")


if __name__ == "__main__":
    main()
