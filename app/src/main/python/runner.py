"""The bridge between the Android UI and the TrustFrame engine.

The engine modules are the desktop's own tfcore package, copied into the app at build
time. Nothing here re-implements a rule.
"""
import json
import os

from tfcore import ENGINE_VERSION
from tfcore.analyze import analyze_file


def analyze_json(path, artifact_dir):
    return json.dumps(analyze_file(path, artifact_dir=artifact_dir))


def _line(text=""):
    return text


def analyze_text(path, artifact_dir):
    """A full report as plain text, for the phone screen and the log."""
    report = analyze_file(path, artifact_dir=artifact_dir)
    head = report["headline"]
    verdict = report["verdict"]
    decay = report.get("decay") or {}
    file_info = report["file"]

    out = []
    out.append("TrustFrame %s" % report["engine_version"])
    out.append("%s  %sx%s  %s" % (file_info.get("name", ""), file_info.get("width"),
                                  file_info.get("height"), file_info.get("format")))
    out.append("")
    out.append("AI-generated %d%%  ·  authentic %d%%"
               % (head["generated_pct"], head["authentic_pct"]))
    out.append(verdict["label"])
    out.append("Confidence: %s" % verdict["confidence"])
    out.append(head["sentence"])
    out.append("")
    out.append("Evidence decay %d%%: %s" % (decay.get("remaining_pct", 0), decay.get("sentence", "")))
    out.append("")

    for layer in report["layers"]:
        score = layer.get("score")
        out.append("== %s — %s" % (layer["name"],
                                   "not scored" if score is None else "%d/100" % score))
        if layer.get("summary"):
            out.append("   %s" % layer["summary"])
        for finding in layer.get("findings", []):
            points = "" if not finding.get("points") else " (%+d)" % finding["points"]
            out.append("   · %s%s" % (finding["title"], points))
            if finding.get("detail"):
                out.append("     %s" % finding["detail"])
        out.append("")

    out.append("What this report cannot tell you")
    for item in report.get("limitations", []):
        out.append("  - %s" % item)
    out.append("")
    out.append("SHA-256 %s" % (file_info.get("sha256") or ""))
    out.append("Analysis ran on this device. Nothing was uploaded.")
    return "\n".join(out)


def sanitize_json(path, out_dir, mode):
    """Run one Sanitize mode on the device and return what it did, as JSON."""
    import sanitize_modes
    return sanitize_modes.apply_json(path, out_dir, mode)


def rebuild_json(path, out_dir, transform):
    """The desktop's own rebuild chain, run on the device and returned as JSON."""
    from tfcore.rebuild import rebuild
    return json.dumps(rebuild(path, out_dir, transform))


def version():
    return ENGINE_VERSION
