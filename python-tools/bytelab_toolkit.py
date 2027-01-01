#!/usr/bin/env python3
"""ByteLab Python Companion Toolkit (zero third-party dependencies).

Subcommands:
  godot-report <apk_or_dir> [--markdown]     Decode project.binary (ECFG) & audit Godot exports
  apk-diff <old.apk> <new.apk>               Zero-decompression CRC32/size diff between two archives
  media-audit <apk_or_dir>                   Hex magic-byte scanner (.import, mismatches, GST2/RSRC)
  pyc-info <file.pyc>                        Inspect & disassemble CPython .pyc files
  fast-export <source.apk> <out_dir> [--media-only]  Safe streaming archive extractor
"""

from __future__ import annotations

import argparse
import dis
import importlib.util
import json
import marshal
import os
import re
import struct
import sys
import zipfile
from pathlib import Path
from typing import Any, Dict, List, Optional, Tuple

MAX_EXPANSION_RATIO = 200
MAX_EXTRACT_BYTES = 128 * 1024 * 1024
COPY_CHUNK = 128 * 1024

PY_MAGIC_RANGES = [
    (62200, 62220, "Python 2.7"),
    (3300, 3320, "Python 3.4"),
    (3340, 3360, "Python 3.5"),
    (3361, 3385, "Python 3.6"),
    (3390, 3405, "Python 3.7"),
    (3406, 3420, "Python 3.8"),
    (3421, 3435, "Python 3.9"),
    (3436, 3455, "Python 3.10"),
    (3456, 3505, "Python 3.11"),
    (3506, 3550, "Python 3.12"),
    (3551, 3599, "Python 3.13"),
    (3600, 3649, "Python 3.14"),
    (3650, 3720, "Python 3.15"),
    (3721, 9999, "Python 3.16+"),
]


def sanitize_zip_path(raw: str) -> Optional[str]:
    if "\x00" in raw:
        return None
    norm = raw.replace("\\", "/").lstrip("/")
    if not norm or any(seg == ".." for seg in norm.split("/")):
        return None
    return norm


def strip_import_suffix(name: str) -> str:
    cur = name
    while True:
        low = cur.lower()
        if low.endswith(".import"):
            cur = cur[:-7]
        elif low.endswith(".remap"):
            cur = cur[:-6]
        else:
            break
    return cur or name


def find_embedded_media(data: bytes, start: int = 4, limit: int = 65536) -> Optional[Tuple[int, str, str]]:
    end = min(len(data), limit)
    for i in range(start, max(start, end - 8)):
        b = data[i]
        if b == 0x89 and data[i : i + 8] == b"\x89PNG\r\n\x1a\n":
            return i, "png", "IMAGE"
        if b == ord("R") and i + 12 <= len(data) and data[i : i + 4] == b"RIFF":
            kind = data[i + 8 : i + 12]
            if kind == b"WEBP":
                return i, "webp", "IMAGE"
            if kind == b"WAVE":
                return i, "wav", "AUDIO"
        if b == 0xFF and data[i : i + 3] == b"\xff\xd8\xff":
            return i, "jpg", "IMAGE"
        if b == ord("O") and i + 14 <= len(data) and data[i : i + 4] == b"OggS" and data[i + 4] == 0:
            probe = data[i : min(len(data), i + 512)]
            if b"\x80theora" in probe:
                return i, "ogv", "VIDEO"
            if b"OpusHead" in probe:
                return i, "opus", "AUDIO"
            return i, "ogg", "AUDIO"
    return None


def detect_media_bytes(data: bytes, filename: str) -> Dict[str, Any]:
    stripped = strip_import_suffix(os.path.basename(filename))
    eff_ext = stripped.rsplit(".", 1)[1].lower() if "." in stripped else ""
    magic_hex = " ".join(f"{x:02X}" for x in data[:12])
    is_import = filename.lower().endswith(".import")
    is_remap = filename.lower().endswith(".remap")

    fmt, cat, ext, emb_off, confirmed = "unknown", "UNKNOWN", eff_ext, 0, False

    if data[:4] in (b"GST2", b"GDST"):
        emb = find_embedded_media(data)
        confirmed, cat = True, "IMAGE"
        if emb:
            emb_off, ext, _ = emb
            fmt = f"godot_ctex_{ext}"
        else:
            fmt, ext = "godot_ctex", "ctex"
    elif data[:4] in (b"RSRC", b"RSCC") or eff_ext in ("oggvorbisstr", "oggstr", "sample", "ctex", "stex"):
        emb = find_embedded_media(data)
        if emb:
            emb_off, ext, cat = emb
            fmt, confirmed = f"godot_{ext}", True
        elif data[:4] in (b"RSRC", b"RSCC"):
            fmt, cat, ext, confirmed = "godot_res", "GAME_ASSET", "res", True
    elif data.startswith(b"\x89PNG\r\n\x1a\n"):
        fmt, cat, ext, confirmed = "png", "IMAGE", "png", True
    elif data.startswith(b"\xff\xd8\xff"):
        fmt, cat, ext, confirmed = "jpeg", "IMAGE", "jpg", True
    elif data.startswith((b"GIF87a", b"GIF89a")):
        fmt, cat, ext, confirmed = "gif", "IMAGE", "gif", True
    elif len(data) >= 12 and data[:4] == b"RIFF" and data[8:12] == b"WEBP":
        fmt, cat, ext, confirmed = "webp", "IMAGE", "webp", True
    elif len(data) >= 12 and data[:4] == b"RIFF" and data[8:12] == b"WAVE":
        fmt, cat, ext, confirmed = "wav", "AUDIO", "wav", True
    elif data.startswith(b"OggS"):
        confirmed = True
        if b"\x80theora" in data[:4096] or eff_ext in ("ogv", "ogm"):
            fmt, cat, ext = "ogv", "VIDEO", "ogv"
        elif b"OpusHead" in data[:4096]:
            fmt, cat, ext = "opus", "AUDIO", "opus"
        else:
            fmt, cat, ext = "ogg", "AUDIO", "ogg"
    elif len(data) >= 12 and data[4:8] == b"ftyp":
        brand = data[8:12].decode("ascii", errors="ignore").lower()
        confirmed = True
        if brand.startswith(("avif", "avis")):
            fmt, cat, ext = "avif", "IMAGE", "avif"
        elif brand.startswith(("m4a", "m4b")):
            fmt, cat, ext = "m4a", "AUDIO", "m4a"
        else:
            fmt, cat, ext = "mp4", "VIDEO", "mp4"
    elif data.startswith(b"\x1a\x45\xdf\xa3"):
        confirmed = True
        if b"webm" in data[:4096]:
            fmt, cat, ext = "webm", "VIDEO", "webm"
        else:
            fmt, cat, ext = "mkv", "VIDEO", "mkv"
    elif data.startswith(b"fLaC"):
        fmt, cat, ext, confirmed = "flac", "AUDIO", "flac", True
    elif data.startswith((b"ID3", b"\xff\xfb", b"\xff\xf3", b"\xff\xf2")):
        fmt, cat, ext, confirmed = "mp3", "AUDIO", "mp3", True
    elif data.startswith(b"GDPC"):
        fmt, cat, ext, confirmed = "godot_pck", "GAME_ASSET", "pck", True
    elif data.startswith(b"GDSC"):
        fmt, cat, ext, confirmed = "godot_gdc", "GAME_ASSET", "gdc", True
    elif data.startswith((b"UnityFS", b"UnityRaw", b"UnityWeb")):
        fmt, cat, ext, confirmed = "unity_bundle", "GAME_ASSET", "bundle", True

    mismatch = bool(
        confirmed
        and eff_ext
        and ext
        and not ({eff_ext, ext} <= {"jpg", "jpeg"})
        and eff_ext != ext
        and not is_remap
        and emb_off == 0
    )
    return {
        "file": filename,
        "format": fmt,
        "category": cat,
        "suggested_extension": ext,
        "effective_extension": eff_ext,
        "is_import_wrapped": is_import,
        "is_remap_stub": is_remap,
        "embedded_payload_offset": emb_off,
        "extension_mismatch": mismatch,
        "header_confirmed": confirmed,
        "magic_hex": magic_hex,
    }


def _read_u32(buf: bytes, pos: int) -> Tuple[int, int]:
    return struct.unpack_from("<I", buf, pos)[0], pos + 4


def _escape_godot_str(s: str) -> str:
    return s.replace("\\", "\\\\").replace('"', '\\"').replace("\n", "\\n")


def _format_variant(data: bytes, offset: int) -> str:
    if len(data) < 4:
        return "null"
    vtype = struct.unpack_from("<I", data, offset)[0] & 0xFFFF
    pos = offset + 4
    if vtype == 0:
        return "null"
    if vtype == 1 and pos + 4 <= len(data):
        return "true" if struct.unpack_from("<I", data, pos)[0] != 0 else "false"
    if vtype == 2 and pos + 4 <= len(data):
        return str(struct.unpack_from("<i", data, pos)[0])
    if vtype == 3 and pos + 4 <= len(data):
        return repr(struct.unpack_from("<f", data, pos)[0])
    if vtype in (4, 21) and pos + 4 <= len(data):
        slen, pos = _read_u32(data, pos)
        if pos + slen <= len(data):
            text = data[pos : pos + slen].decode("utf-8", errors="replace").rstrip("\x00")
            return f'"{_escape_godot_str(text)}"'
    if vtype == 34 and pos + 4 <= len(data):  # PackedStringArray
        count, pos = _read_u32(data, pos)
        items = []
        for _ in range(min(count, 256)):
            if pos + 4 > len(data):
                break
            slen, pos = _read_u32(data, pos)
            if pos + slen > len(data):
                break
            items.append(f'"{_escape_godot_str(data[pos:pos+slen].decode("utf-8", errors="replace").rstrip(chr(0)))}"')
            pos += (slen + 3) & ~3
        return f"PackedStringArray({', '.join(items)})"
    return f"null # variant_type={vtype}"


def decode_project_binary(data: bytes) -> Dict[str, Any]:
    if len(data) < 8 or data[:4] != b"ECFG":
        return {"ok": False, "error": "Missing ECFG magic header"}
    count, pos = _read_u32(data, 4)
    sections: Dict[str, List[Tuple[str, str]]] = {}
    autoloads: List[str] = []
    app_name = ""
    main_scene = ""
    for _ in range(min(count, 4096)):
        if pos + 4 > len(data):
            break
        klen, pos = _read_u32(data, pos)
        if pos + klen + 4 > len(data):
            break
        key = data[pos : pos + klen].decode("utf-8", errors="replace").rstrip("\x00")
        pos += klen
        vlen, pos = _read_u32(data, pos)
        if pos + vlen > len(data):
            break
        val_bytes = data[pos : pos + vlen]
        pos += vlen
        val_str = _format_variant(val_bytes, 0)
        if "/" in key:
            section, prop = key.split("/", 1)
        else:
            section, prop = "", key
        sections.setdefault(section, []).append((prop, val_str))
        if key == "application/config/name":
            app_name = val_str.strip('"')
        elif key == "application/run/main_scene":
            main_scene = val_str.strip('"')
        elif section == "autoload":
            autoloads.append(f"{prop}={val_str}")

    lines = ["; Reconstructed by ByteLab Python Toolkit from project.binary (ECFG)", "config_version=5", ""]
    for sec in sorted(sections.keys()):
        if sec:
            lines.append(f"[{sec}]")
        for prop, val in sections[sec]:
            lines.append(f"{prop}={val}")
        lines.append("")
    return {
        "ok": True,
        "entry_count": count,
        "app_name": app_name,
        "main_scene": main_scene,
        "autoloads": autoloads,
        "project_godot": "\n".join(lines).strip() + "\n",
    }


def cmd_godot_report(target: str, markdown: bool) -> int:
    p = Path(target)
    counts = {"gd": 0, "gdc": 0, "gdshader": 0, "remap": 0, "import": 0, "pck": 0, "sparsepck": 0}
    has_project_godot = False
    project_cfg: Optional[Dict[str, Any]] = None
    remap_links: List[Dict[str, Any]] = []
    remap_pat = re.compile(r'path\s*=\s*"res://([^"]+)"')

    if p.is_file() and zipfile.is_zipfile(p):
        with zipfile.ZipFile(p) as zf:
            names = set(zf.namelist())
            for name in sorted(names):
                low = name.lower()
                if low.endswith("project.godot"):
                    has_project_godot = True
                if low.endswith("project.binary") and project_cfg is None:
                    project_cfg = decode_project_binary(zf.read(name))
                for ext in counts:
                    if low.endswith(f".{ext}"):
                        counts[ext] += 1
                if low.endswith(".remap") and len(remap_links) < 40:
                    text = zf.read(name)[:4096].decode("utf-8", errors="ignore")
                    m = remap_pat.search(text)
                    target_res = m.group(1) if m else None
                    resolved = None
                    if target_res:
                        for cand in (target_res, f"assets/{target_res}"):
                            if cand in names:
                                resolved = cand
                                break
                    remap_links.append({"remap": name, "target": target_res, "resolved_in_apk": resolved})
    elif p.is_dir():
        all_rel = set()
        for root, _, files in os.walk(p):
            for fn in files:
                rel = os.path.relpath(os.path.join(root, fn), p).replace("\\", "/")
                all_rel.add(rel)
                low = rel.lower()
                if low.endswith("project.godot"):
                    has_project_godot = True
                if low.endswith("project.binary") and project_cfg is None:
                    project_cfg = decode_project_binary(Path(root, fn).read_bytes())
                for ext in counts:
                    if low.endswith(f".{ext}"):
                        counts[ext] += 1
        for rel in sorted(x for x in all_rel if x.lower().endswith(".remap"))[:40]:
            text = (p / rel).read_bytes()[:4096].decode("utf-8", errors="ignore")
            m = remap_pat.search(text)
            target_res = m.group(1) if m else None
            remap_links.append({"remap": rel, "target": target_res, "resolved_in_dir": target_res in all_rel if target_res else False})
    else:
        print(f"error: not a ZIP/APK or directory: {target}", file=sys.stderr)
        return 1

    report = {
        "target": target,
        "has_project_godot": has_project_godot,
        "decoded_project_binary": bool(project_cfg and project_cfg.get("ok")),
        "app_name": project_cfg.get("app_name") if project_cfg else "",
        "main_scene": project_cfg.get("main_scene") if project_cfg else "",
        "autoloads": project_cfg.get("autoloads", []) if project_cfg else [],
        "counts": counts,
        "sample_remaps": remap_links,
    }
    if markdown:
        print(f"# ByteLab Godot Report: {p.name}")
        print(f"- Plaintext `project.godot`: **{'Yes' if has_project_godot else 'No'}**")
        print(f"- Decoded `project.binary` (ECFG): **{'Yes' if report['decoded_project_binary'] else 'No'}**")
        if report["app_name"]:
            print(f"- App Name: `{report['app_name']}`")
        if report["main_scene"]:
            print(f"- Main Scene: `{report['main_scene']}`")
        print(f"- Counts: `{json.dumps(counts)}`")
        if project_cfg and project_cfg.get("ok"):
            print("\n## Reconstructed `project.godot`\n```ini")
            print(project_cfg["project_godot"].strip())
            print("```")
    else:
        print(json.dumps(report, indent=2))
    return 0


def cmd_apk_diff(left: str, right: str) -> int:
    def load_index(path: str) -> Dict[str, Tuple[int, int]]:
        with zipfile.ZipFile(path) as zf:
            out: Dict[str, Tuple[int, int]] = {}
            for info in zf.infolist():
                if info.is_dir():
                    continue
                safe = sanitize_zip_path(info.filename)
                if safe:
                    out[safe] = (info.file_size, info.CRC)
            return out

    lidx, ridx = load_index(left), load_index(right)
    added, removed, modified = [], [], []
    unchanged = 0
    for k, (rsz, rcrc) in ridx.items():
        if k not in lidx:
            added.append({"path": k, "new_size": rsz})
        else:
            lsz, lcrc = lidx[k]
            if lsz != rsz or lcrc != rcrc:
                modified.append({"path": k, "old_size": lsz, "new_size": rsz, "delta": rsz - lsz})
            else:
                unchanged += 1
    for k, (lsz, _) in lidx.items():
        if k not in ridx:
            removed.append({"path": k, "old_size": lsz})
    print(
        json.dumps(
            {
                "left": left,
                "right": right,
                "unchanged_count": unchanged,
                "added": sorted(added, key=lambda x: -x["new_size"]),
                "removed": sorted(removed, key=lambda x: -x["old_size"]),
                "modified": sorted(modified, key=lambda x: -abs(x["delta"])),
            },
            indent=2,
        )
    )
    return 0


def cmd_media_audit(target: str) -> int:
    p = Path(target)
    findings: List[Dict[str, Any]] = []
    if p.is_file() and zipfile.is_zipfile(p):
        with zipfile.ZipFile(p) as zf:
            for info in zf.infolist():
                if info.is_dir():
                    continue
                with zf.open(info) as fh:
                    hdr = fh.read(65536)
                sig = detect_media_bytes(hdr, info.filename)
                if sig["category"] in ("IMAGE", "AUDIO", "VIDEO", "GAME_ASSET") or sig["is_import_wrapped"] or sig["is_remap_stub"]:
                    findings.append(sig)
    elif p.is_dir():
        for root, _, files in os.walk(p):
            for fn in sorted(files):
                full = Path(root, fn)
                with full.open("rb") as fh:
                    hdr = fh.read(65536)
                rel = os.path.relpath(full, p).replace("\\", "/")
                sig = detect_media_bytes(hdr, rel)
                if sig["category"] in ("IMAGE", "AUDIO", "VIDEO", "GAME_ASSET") or sig["is_import_wrapped"] or sig["is_remap_stub"]:
                    findings.append(sig)
    else:
        print(f"error: invalid target: {target}", file=sys.stderr)
        return 1
    mismatches = [f for f in findings if f["extension_mismatch"]]
    imports = [f for f in findings if f["is_import_wrapped"]]
    print(json.dumps({"total_flagged": len(findings), "mismatches": len(mismatches), "import_wrapped": len(imports), "items": findings}, indent=2))
    return 0


def cmd_pyc_info(path: str) -> int:
    data = Path(path).read_bytes()
    if len(data) < 12 or data[2:4] != b"\r\n":
        print(json.dumps({"ok": False, "error": "Not a valid .pyc file"}, indent=2))
        return 1
    magic = struct.unpack_from("<H", data, 0)[0]
    ver = "Unknown Python"
    for lo, hi, label in PY_MAGIC_RANGES:
        if lo <= magic <= hi:
            ver = label
            break
    if data[:4] == importlib.util.MAGIC_NUMBER:
        ver = f"Python {sys.version_info.major}.{sys.version_info.minor}"
    # PEP 552 (Python 3.7+) uses 16-byte headers; Python 3.3-3.6 uses 12; Python 2.7 (magic >= 60000) uses 8.
    if magic >= 60000:
        hdr_size = 8
    elif magic >= 3390:
        hdr_size = 16
    elif magic >= 3200:
        hdr_size = 12
    else:
        hdr_size = 8
    payload = data[hdr_size:]
    out: Dict[str, Any] = {"ok": True, "magic": magic, "python_version": ver, "header_size": hdr_size, "payload_bytes": len(payload)}
    if payload:
        try:
            code_obj = marshal.loads(payload)
            if hasattr(code_obj, "co_name"):
                def collect_codes(co: Any, acc: List[Dict[str, Any]]) -> None:
                    acc.append({
                        "name": co.co_name,
                        "args": co.co_argcount,
                        "locals": list(co.co_varnames),
                        "names": list(co.co_names),
                        "first_line": co.co_firstlineno,
                    })
                    for c in co.co_consts:
                        if hasattr(c, "co_code"):
                            collect_codes(c, acc)

                nested: List[Dict[str, Any]] = []
                collect_codes(code_obj, nested)
                out["name"] = code_obj.co_name
                out["filename"] = code_obj.co_filename
                out["names"] = list(code_obj.co_names)
                out["code_objects"] = nested
                out["disassembly"] = dis.Bytecode(code_obj).dis()
        except Exception as exc:
            out["marshal_note"] = f"Skipped native marshal.loads (version mismatch or corrupt): {exc}"
    print(json.dumps(out, indent=2))
    return 0


def cmd_fast_export(source_zip: str, out_dir: str, media_only: bool) -> int:
    dest_root = Path(out_dir)
    dest_root.mkdir(parents=True, exist_ok=True)
    extracted = 0
    skipped = 0
    total_bytes = 0
    with zipfile.ZipFile(source_zip) as zf:
        for info in zf.infolist():
            if info.is_dir():
                continue
            safe = sanitize_zip_path(info.filename)
            if not safe:
                skipped += 1
                continue
            with zf.open(info) as src:
                probe = src.read(65536)
                if media_only:
                    sig = detect_media_bytes(probe, safe)
                    if sig["category"] not in ("IMAGE", "AUDIO", "VIDEO"):
                        skipped += 1
                        continue
                    start_off = sig["embedded_payload_offset"] if sig["embedded_payload_offset"] < len(probe) else 0
                else:
                    start_off = 0
                out_path = dest_root / safe
                out_path.parent.mkdir(parents=True, exist_ok=True)
                written = 0
                total_read = len(probe)
                comp_ref = max(info.compress_size, 1)
                with out_path.open("wb") as out:
                    chunk = probe[start_off:]
                    out.write(chunk)
                    written += len(chunk)
                    while True:
                        buf = src.read(COPY_CHUNK)
                        if not buf:
                            break
                        total_read += len(buf)
                        if total_read > MAX_EXTRACT_BYTES or (total_read > 1024 * 1024 and total_read // comp_ref > MAX_EXPANSION_RATIO):
                            out.close()
                            out_path.unlink(missing_ok=True)
                            raise RuntimeError(f"ZIP bomb / size guard triggered on {safe}")
                        out.write(buf)
                        written += len(buf)
                extracted += 1
                total_bytes += written
    print(json.dumps({"ok": True, "extracted": extracted, "skipped": skipped, "bytes_written": total_bytes}, indent=2))
    return 0


def main() -> int:
    parser = argparse.ArgumentParser(description="ByteLab Python Companion Toolkit v0.0.4")
    parser.add_argument("--version", action="version", version="ByteLab Python Toolkit v0.0.4")
    sub = parser.add_subparsers(dest="cmd", required=True)

    p_godot = sub.add_parser("godot-report", help="Decode project.binary (ECFG) and audit Godot exports")
    p_godot.add_argument("target")
    p_godot.add_argument("--markdown", action="store_true")

    p_diff = sub.add_parser("apk-diff", help="Zero-decompression CRC32/size ZIP diff")
    p_diff.add_argument("left")
    p_diff.add_argument("right")

    p_media = sub.add_parser("media-audit", help="Magic-byte media & .import/.remap audit")
    p_media.add_argument("target")

    p_pyc = sub.add_parser("pyc-info", help="Inspect and disassemble CPython .pyc files")
    p_pyc.add_argument("path")

    p_exp = sub.add_parser("fast-export", help="Safe streaming ZIP/APK extractor")
    p_exp.add_argument("source_zip")
    p_exp.add_argument("out_dir")
    p_exp.add_argument("--media-only", action="store_true")

    args = parser.parse_args()
    if args.cmd == "godot-report":
        return cmd_godot_report(args.target, args.markdown)
    if args.cmd == "apk-diff":
        return cmd_apk_diff(args.left, args.right)
    if args.cmd == "media-audit":
        return cmd_media_audit(args.target)
    if args.cmd == "pyc-info":
        return cmd_pyc_info(args.path)
    if args.cmd == "fast-export":
        return cmd_fast_export(args.source_zip, args.out_dir, args.media_only)
    return 2


if __name__ == "__main__":
    raise SystemExit(main())
