"""Sanitize modes for the Android app.

Every mode is built from the engine's own code: the desktop's Sanitize
(tfcore.lab.sanitize) and its Rebuild/roundtrip chain (tfcore.rebuild.rebuild).
Nothing here re-implements a rule, and nothing here writes metadata: the output
carries no camera, device, timestamp, owner or tool name.
"""
import json
import os

from PIL import Image

from tfcore.analyze import analyze_file
from tfcore.lab import sanitize as _engine_sanitize
from tfcore.rebuild import rebuild as _engine_rebuild

MODES = {
    "strip_metadata": {
        "label": "Strip metadata",
        "detail": ("Drops every EXIF, XMP, C2PA and PNG text field. The pixels are "
                   "re-wrapped losslessly as PNG, so the picture itself is unchanged."),
        "pixels_changed": False,
    },
    "reencode": {
        "label": "Re-encode",
        "detail": ("Writes the pixels through one JPEG generation at quality 92 with "
                   "4:2:0 chroma subsampling. The compression artifacts change and the "
                   "metadata is not carried over."),
        "pixels_changed": True,
    },
    "roundtrip": {
        "label": "Roundtrip",
        "detail": ("The desktop Roundtrip Lab path: downscale to 50% with Lanczos and "
                   "back up. This changes the pixels, not only the file."),
        "pixels_changed": True,
    },
    "reset": {
        "label": "Reset",
        "detail": ("Everything in order: the roundtrip transform, then the metadata "
                   "strip, then a JPEG re-encode. This changes the pixels and the file."),
        "pixels_changed": True,
    },
}

PIXEL_WARNING = ("This mode changes the pixels, not only the file. It destroys evidence: "
                 "our own detector reports a resampling trace on the result, and the "
                 "original detail does not come back.")


def _summary(report):
    head = report.get("headline") or {}
    verdict = report.get("verdict") or {}
    return {
        "generated_pct": head.get("generated_pct"),
        "authentic_pct": head.get("authentic_pct"),
        "basis_layers": head.get("basis_layers"),
        "verdict": verdict.get("label"),
        "confidence": verdict.get("confidence"),
    }


def _stem(path):
    return os.path.splitext(os.path.basename(path))[0][:50] or "image"


def _reencode_jpeg(path, out_dir):
    out_path = os.path.join(out_dir, "%s-reencoded.jpg" % _stem(path))
    with Image.open(path) as im:
        im.convert("RGB").save(out_path, "JPEG", quality=92, subsampling=2)
    return out_path


def apply(path, out_dir, mode):
    """Run one sanitize mode and say exactly what was done."""
    if mode not in MODES:
        raise ValueError("unknown mode: %s" % mode)
    spec = MODES[mode]
    os.makedirs(out_dir, exist_ok=True)

    before = analyze_file(path, artifact_dir=out_dir)
    steps = []
    removed = []
    visual = None

    if mode == "strip_metadata":
        result = _engine_sanitize(path, out_dir)
        out_path = result["output"]
        removed = result["removed"]
        steps.append({
            "action": "Strip metadata",
            "detail": "Dropped every metadata field and re-wrapped the pixels losslessly as PNG.",
        })

    elif mode == "reencode":
        out_path = _reencode_jpeg(path, out_dir)
        removed.append("Metadata is not carried into the new file.")
        steps.append({
            "action": "Re-encode",
            "detail": "One JPEG generation at quality 92, 4:2:0 chroma subsampling.",
        })

    elif mode == "roundtrip":
        result = _engine_rebuild(path, out_dir, transform="roundtrip_resize")
        out_path = result["output"]
        removed = list(result.get("removed_metadata") or [])
        visual = result.get("visual")
        for entry in result["chain"]:
            steps.append({"action": entry["action"].replace("_", " ").capitalize(),
                          "detail": entry["detail"]})

    else:  # reset
        first = _engine_rebuild(path, out_dir, transform="roundtrip_resize")
        steps.append({"action": "Roundtrip",
                      "detail": "Downscale to 50% with Lanczos and back, which loses the fine detail."})
        removed.extend(first.get("removed_metadata") or [])
        second = _engine_sanitize(first["output"], out_dir)
        steps.append({"action": "Strip metadata",
                      "detail": "Dropped every metadata field from the roundtripped image."})
        for item in second["removed"]:
            if item not in removed:
                removed.append(item)
        out_path = _reencode_jpeg(second["output"], out_dir)
        steps.append({"action": "Re-encode",
                      "detail": "Final JPEG at quality 92, 4:2:0, so the saved file carries nothing else."})
        visual = first.get("visual")

    # The engine says this when there was nothing to strip; it is a statement, not a removed item.
    placeholder = "No metadata was present to remove"
    removed = [item for item in removed if not str(item).startswith(placeholder)]

    after = analyze_file(out_path, artifact_dir=out_dir)

    note = ("Metadata removal changes what the file declares about itself. It does not make "
            "the image original, and it does not remove a watermark or a learned detector's "
            "opinion, and it is not a claim that the result is undetectable.")
    if spec["pixels_changed"]:
        note = PIXEL_WARNING + " " + note

    return {
        "mode": mode,
        "label": spec["label"],
        "detail": spec["detail"],
        "output": out_path,
        "output_name": os.path.basename(out_path),
        "steps": steps,
        "removed": removed,
        "pixels_changed": spec["pixels_changed"],
        "visual": visual,
        "before": _summary(before),
        "after": _summary(after),
        "note": note,
    }


def apply_json(path, out_dir, mode):
    return json.dumps(apply(path, out_dir, mode))
