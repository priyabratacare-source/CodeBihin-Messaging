#!/usr/bin/env python3
"""
Generate a bit-exact CBPD1 gzip binary delta patch between two signed APKs.
Unchanged ZIP entries (native .so libraries, resources, assets) are copied
directly from the user's already-installed APK on-device, so only changed
file bytes (typically classes.dex + manifest/signature) are downloaded.

Usage:
  python3 scripts/build_apk_delta.py \
    --base prev.apk --base-code 14 --base-label v2.8.3 \
    --target new.apk --target-code 15 --target-label v2.8.4 \
    --out CodeBihin-patch-v2.8.3-to-v2.8.4.cbpd.gz \
    --meta delta-meta.json
"""
import argparse, gzip, hashlib, json, os, struct, zipfile

BLK = 1024


def sha256_file(path: str) -> str:
    h = hashlib.sha256()
    with open(path, "rb") as f:
        while True:
            b = f.read(65536)
            if not b:
                break
            h.update(b)
    return h.hexdigest()


def build_delta(old_b: bytes, new_b: bytes) -> tuple[bytes, int, int]:
    idx = {}
    for off in range(0, len(old_b) - BLK + 1, BLK):
        chunk = old_b[off:off + BLK]
        if chunk not in idx:
            idx[chunk] = off

    raw = bytearray(b"CBPD1")
    raw += struct.pack(">II", len(old_b), len(new_b))
    i = 0
    lit = bytearray()
    copy_bytes = 0
    data_bytes = 0

    def flush_lit():
        nonlocal raw, data_bytes
        if lit:
            raw.append(2)
            raw += struct.pack(">I", len(lit))
            raw += lit
            data_bytes += len(lit)
            lit.clear()

    while i < len(new_b):
        if i + BLK <= len(new_b):
            chunk = new_b[i:i + BLK]
            if chunk in idx:
                flush_lit()
                old_off = idx[chunk]
                ln = BLK
                while (
                    i + ln < len(new_b)
                    and old_off + ln < len(old_b)
                    and new_b[i + ln] == old_b[old_off + ln]
                ):
                    ln += 1
                raw.append(1)
                raw += struct.pack(">II", old_off, ln)
                copy_bytes += ln
                i += ln
                continue
        lit.append(new_b[i])
        i += 1
    flush_lit()
    return bytes(raw), copy_bytes, data_bytes


def verify_delta(old_b: bytes, gz_bytes: bytes, expected_sha: str) -> None:
    dec = gzip.decompress(gz_bytes)
    assert dec[:5] == b"CBPD1", "Bad CBPD1 magic"
    base_len, new_len = struct.unpack(">II", dec[5:13])
    assert base_len == len(old_b), f"Base len mismatch: {base_len} vs {len(old_b)}"
    pos = 13
    out = bytearray()
    while pos < len(dec):
        op = dec[pos]
        pos += 1
        if op == 1:
            off, ln = struct.unpack(">II", dec[pos:pos + 8])
            pos += 8
            out += old_b[off:off + ln]
        elif op == 2:
            ln = struct.unpack(">I", dec[pos:pos + 4])[0]
            pos += 4
            out += dec[pos:pos + ln]
            pos += ln
        else:
            raise ValueError(f"Unknown CBPD1 op: {op}")
    assert len(out) == new_len, f"Output len mismatch: {len(out)} vs {new_len}"
    got = hashlib.sha256(out).hexdigest()
    assert got == expected_sha, f"SHA mismatch after patch: {got} vs {expected_sha}"


def main():
    p = argparse.ArgumentParser()
    p.add_argument("--base", required=True)
    p.add_argument("--base-code", type=int, required=True)
    p.add_argument("--base-label", required=True)
    p.add_argument("--target", required=True)
    p.add_argument("--target-code", type=int, required=True)
    p.add_argument("--target-label", required=True)
    p.add_argument("--out", required=True)
    p.add_argument("--meta", required=True)
    p.add_argument("--patch-url", default="")
    args = p.parse_args()

    old_b = open(args.base, "rb").read()
    new_b = open(args.target, "rb").read()
    base_sha = hashlib.sha256(old_b).hexdigest()
    target_sha = hashlib.sha256(new_b).hexdigest()

    with zipfile.ZipFile(args.base) as z1, zipfile.ZipFile(args.target) as z2:
        m1 = {i.filename: (i.CRC, i.compress_size, i.file_size) for i in z1.infolist()}
        m2 = {i.filename: (i.CRC, i.compress_size, i.file_size) for i in z2.infolist()}
        changed = sorted(f for f in m2 if m1.get(f) != m2[f])
        unchanged_count = len(m2) - len(changed)
        total_count = len(m2)

    raw_patch, copy_bytes, data_bytes = build_delta(old_b, new_b)
    gz_patch = gzip.compress(raw_patch, compresslevel=9)
    verify_delta(old_b, gz_patch, target_sha)

    with open(args.out, "wb") as f:
        f.write(gz_patch)

    saved_pct = round(100.0 * (1.0 - len(gz_patch) / max(1, len(new_b))), 1)
    meta = {
        "base_version_code": args.base_code,
        "base_version_label": args.base_label,
        "base_sha256": base_sha,
        "target_version_code": args.target_code,
        "target_version_label": args.target_label,
        "target_sha256": target_sha,
        "target_size_bytes": len(new_b),
        "patch_file": os.path.basename(args.out),
        "patch_url": args.patch_url,
        "patch_size_bytes": len(gz_patch),
        "copy_bytes": copy_bytes,
        "literal_bytes": data_bytes,
        "saved_pct": saved_pct,
        "changed_files": changed[:40],
        "changed_entries_count": len(changed),
        "unchanged_entries_count": unchanged_count,
        "total_entries_count": total_count,
    }
    with open(args.meta, "w") as f:
        json.dump(meta, f, indent=2)

    print(
        f"CBPD1 VERIFIED: {args.base_label} ({args.base_code}) -> {args.target_label} ({args.target_code}) | "
        f"patch={len(gz_patch):,} B vs full={len(new_b):,} B ({saved_pct}% saved) | "
        f"changed={len(changed)} unchanged={unchanged_count}/{total_count}"
    )


if __name__ == "__main__":
    main()
