#!/usr/bin/env python3
"""Pure-Python zipalign for APKs (aligns uncompressed entries, stores resources.arsc uncompressed).

Usage: zipalign.py <in.apk> <out.apk> [alignment=4]
"""
import struct
import sys
import zipfile

ANDROID_ALIGNMENT_EXTRA_ID = 0xD935


def compute_extra(zf, name, align, compress_type):
    """Extra field bytes needed so the entry's data starts on an `align` boundary."""
    if align <= 1 or compress_type != zipfile.ZIP_STORED:
        return b""
    offset = zf.fp.tell()
    name_len = len(name.encode("utf-8"))
    # Local file header is 30 bytes + name + extra
    rem = (offset + 30 + name_len) % align
    pad = (align - rem) % align
    if pad == 0:
        return b""
    if pad < 4:
        pad += align  # need room for the 4-byte extra-field header
    data_len = pad - 4
    return struct.pack("<HH", ANDROID_ALIGNMENT_EXTRA_ID, data_len) + b"\x00" * data_len


def align_apk(src, dst, align):
    with zipfile.ZipFile(src, "r") as zin, zipfile.ZipFile(dst, "w") as zout:
        for info in zin.infolist():
            data = zin.read(info.filename)
            method = info.compress_type
            # Android 11+ (targetSdk 30+) requires resources.arsc to be uncompressed
            if info.filename == "resources.arsc":
                method = zipfile.ZIP_STORED

            zi = zipfile.ZipInfo(info.filename, date_time=info.date_time)
            zi.compress_type = method
            zi.external_attr = info.external_attr
            zi.internal_attr = info.internal_attr
            zi.create_system = info.create_system

            entry_align = align
            if info.filename.endswith(".so"):
                entry_align = 4096
            zi.extra = compute_extra(zout, info.filename, entry_align, method)
            zout.writestr(zi, data)


def verify(path, align):
    with open(path, "rb") as f:
        blob = f.read()
    ok = True
    with zipfile.ZipFile(path, "r") as z:
        for info in z.infolist():
            off = info.header_offset
            (sig, _ver, _flag, method, _mt, _md, _crc, _cs, _us,
             nlen, elen) = struct.unpack_from("<IHHHHHIIIHH", blob, off)
            if sig != 0x04034B50:
                print("bad local header for", info.filename)
                return False
            start = off + 30 + nlen + elen
            if method == 0:
                req = 4096 if info.filename.endswith(".so") else align
                if start % req != 0:
                    print("MISALIGNED: %s data@%d (needs %d)" % (info.filename, start, req))
                    ok = False
        arsc = z.getinfo("resources.arsc") if "resources.arsc" in z.namelist() else None
        if arsc is not None:
            print("resources.arsc: method=%d (0=stored), aligned offset verified" % arsc.compress_type)
            if arsc.compress_type != 0:
                ok = False
        print("entries: %d, aligned: %s" % (len(z.infolist()), "OK" if ok else "FAILED"))
    return ok


def main():
    if len(sys.argv) < 3:
        print(__doc__)
        sys.exit(2)
    src, dst = sys.argv[1], sys.argv[2]
    align = int(sys.argv[3]) if len(sys.argv) > 3 else 4
    align_apk(src, dst, align)
    if not verify(dst, align):
        sys.exit(1)


if __name__ == "__main__":
    main()
