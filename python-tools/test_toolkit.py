import json
import py_compile
import struct
import subprocess
import sys
import tempfile
import unittest
import zipfile
from pathlib import Path

TOOLKIT = Path(__file__).with_name("bytelab_toolkit.py")


def build_ecfg() -> bytes:
    buf = bytearray(b"ECFG")
    buf += struct.pack("<I", 2)
    for k, v in [("application/config/name", "DemoGame"), ("autoload/SaveManager", "*res://scripts/save.gd")]:
        kb = k.encode("utf-8")
        vb = v.encode("utf-8")
        buf += struct.pack("<I", len(kb)) + kb
        buf += struct.pack("<I", 8 + len(vb))
        buf += struct.pack("<II", 4, len(vb)) + vb
    return bytes(buf)


def run_cli(*args: str) -> subprocess.CompletedProcess:
    return subprocess.run([sys.executable, str(TOOLKIT), *args], capture_output=True, text=True, check=True)


class ByteLabToolkitTests(unittest.TestCase):
    def test_godot_report_decodes_project_binary_and_remaps(self):
        with tempfile.TemporaryDirectory() as td:
            apk = Path(td) / "game.apk"
            with zipfile.ZipFile(apk, "w") as zf:
                zf.writestr("assets/project.binary", build_ecfg())
                zf.writestr("assets/save.gd.remap", '[remap]\npath="res://save.gdc"\n')
                zf.writestr("assets/save.gdc", b"GDSC\x65\x00\x00\x00")
            res = run_cli("godot-report", str(apk))
            data = json.loads(res.stdout)
            self.assertTrue(data["decoded_project_binary"])
            self.assertEqual(data["app_name"], "DemoGame")
            self.assertEqual(data["counts"]["gdc"], 1)
            self.assertEqual(data["counts"]["remap"], 1)

    def test_apk_diff_and_media_audit_and_fast_export(self):
        with tempfile.TemporaryDirectory() as td:
            left = Path(td) / "v1.apk"
            right = Path(td) / "v2.apk"
            out = Path(td) / "extracted"
            png = b"\x89PNG\r\n\x1a\n" + b"\x00" * 16
            with zipfile.ZipFile(left, "w") as zf:
                zf.writestr("same.txt", b"hello")
                zf.writestr("icon.png.import", png)
            with zipfile.ZipFile(right, "w") as zf:
                zf.writestr("same.txt", b"hello")
                zf.writestr("added.txt", b"new!")
                zf.writestr("icon.png.import", png)
                zf.writestr("../evil.txt", b"bad")

            diff = json.loads(run_cli("apk-diff", str(left), str(right)).stdout)
            self.assertEqual(diff["unchanged_count"], 2)
            self.assertEqual(len(diff["added"]), 1)

            audit = json.loads(run_cli("media-audit", str(right)).stdout)
            self.assertEqual(audit["import_wrapped"], 1)
            self.assertEqual(audit["items"][0]["format"], "png")

            exp = json.loads(run_cli("fast-export", str(right), str(out), "--media-only").stdout)
            self.assertEqual(exp["extracted"], 1)
            self.assertFalse((Path(td) / "evil.txt").exists())

    def test_pyc_info_parses_live_compiled_pyc(self):
        with tempfile.TemporaryDirectory() as td:
            src = Path(td) / "sample.py"
            pyc = Path(td) / "sample.pyc"
            src.write_text("def greet(name):\n    return f'hi {name}'\n", encoding="utf-8")
            py_compile.compile(str(src), cfile=str(pyc), doraise=True)
            info = json.loads(run_cli("pyc-info", str(pyc)).stdout)
            self.assertTrue(info["ok"])
            self.assertIn("greet", info.get("names", []))

    def test_pyc_info_handles_python_314_magic_header(self):
        with tempfile.TemporaryDirectory() as td:
            pyc = Path(td) / "future314.pyc"
            # Construct a minimal Python 3.14-header .pyc (magic=3627, 16-byte header)
            raw = struct.pack("<H2sIII", 3627, b"\r\n", 0, 0, 0) + b"\x00" * 16
            pyc.write_bytes(raw)
            info = json.loads(run_cli("pyc-info", str(pyc)).stdout)
            self.assertTrue(info["ok"])
            self.assertEqual(info["python_version"], "Python 3.14")
            self.assertEqual(info["header_size"], 16)
            self.assertEqual(info["payload_bytes"], 16)

    def test_version_flag_reports_0_0_4(self):
        res = run_cli("--version")
        self.assertIn("0.0.4", res.stdout)


if __name__ == "__main__":
    unittest.main()
