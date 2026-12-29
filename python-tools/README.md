# ByteLab Python Companion Toolkit

Zero-dependency Python 3 CLI utilities mirroring ByteLab's Rust core for desktop scripting, CI checks, and batch analysis.

## Commands

```bash
# Decode Godot project.binary (ECFG), count .gd/.gdc/.remap/.sparsepck, check .remap links
python3 python-tools/bytelab_toolkit.py godot-report path/to/game.apk --markdown

# Fast zero-decompression APK/ZIP diff by CRC32 and size
python3 python-tools/bytelab_toolkit.py apk-diff old.apk new.apk

# Magic-byte hex media audit (.import wrappers, mismatches, GST2/RSRC embedded payloads)
python3 python-tools/bytelab_toolkit.py media-audit path/to/game.apk

# Inspect and disassemble CPython .pyc bytecode
python3 python-tools/bytelab_toolkit.py pyc-info path/to/module.pyc

# Safe streaming archive extractor with zip-slip & zip-bomb guards
python3 python-tools/bytelab_toolkit.py fast-export path/to/game.apk out_dir --media-only
```

## Run tests

```bash
python3 -m unittest python-tools/test_toolkit.py -v
```
