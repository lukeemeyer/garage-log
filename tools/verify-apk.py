#!/usr/bin/env python3
"""Print the signing certificate's SHA-256 of a Glovebox APK and say whether it's the real key.

Usage:  python3 tools/verify-apk.py garage-log.apk

Only needs Python 3 (no Android SDK). It reads the APK Signature Scheme v2/v3 block,
which is what Android checks when it installs an update over the app. If the
fingerprint doesn't match, the APK will NOT install over the existing app.
"""
import hashlib
import struct
import sys

# The one and only Glovebox release key (alias "garagelog").
EXPECTED = "EA:71:43:A9:68:BD:73:F8:52:2C:99:C4:BC:3C:33:6C:1D:A0:7F:24:AF:0F:CB:4C:8F:93:30:82:BB:C2:73:53"

V2_ID = 0x7109871A
V3_ID = 0xF05368C0
MAGIC = b"APK Sig Block 42"


def chunks(buf):
    """Yields each uint32-length-prefixed item in buf."""
    i = 0
    while i < len(buf):
        (n,) = struct.unpack_from("<I", buf, i)
        yield buf[i + 4 : i + 4 + n]
        i += 4 + n


def first(buf):
    return next(chunks(buf))


def signing_block(data):
    eocd = data.rfind(b"PK\x05\x06")
    if eocd < 0:
        sys.exit("Not a zip/APK file.")
    (cd_offset,) = struct.unpack_from("<I", data, eocd + 16)
    if data[cd_offset - 16 : cd_offset] != MAGIC:
        sys.exit("No APK signing block (v2/v3) found: the file isn't signed the way Android needs.")
    (size,) = struct.unpack_from("<Q", data, cd_offset - 24)
    start = cd_offset - (size + 8)
    pairs = data[start + 8 : cd_offset - 24]
    out = {}
    i = 0
    while i < len(pairs):
        (n,) = struct.unpack_from("<Q", pairs, i)
        (pid,) = struct.unpack_from("<I", pairs, i + 8)
        out[pid] = pairs[i + 12 : i + 8 + n]
        i += 8 + n
    return out


def cert_fingerprint(scheme_value):
    signer = first(first(scheme_value))   # signers -> first signer
    signed_data = first(signer)            # signed data: digests, certificates, ...
    digests_len = struct.unpack_from("<I", signed_data, 0)[0]
    certificates = first(signed_data[4 + digests_len :])
    der = first(certificates)
    return ":".join(f"{b:02X}" for b in hashlib.sha256(der).digest())


def main():
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    data = open(sys.argv[1], "rb").read()
    block = signing_block(data)
    value = block.get(V3_ID) or block.get(V2_ID)
    if value is None:
        sys.exit("The signing block has no v2 or v3 signature.")
    try:
        fp = cert_fingerprint(value)
    except Exception:
        # v3 signed data has fixed-size fields after certificates; fall back to v2 if present.
        if V2_ID not in block:
            raise
        fp = cert_fingerprint(block[V2_ID])
    print("Signing certificate SHA-256:")
    print("  " + fp)
    if fp == EXPECTED:
        print("OK: signed with the Glovebox release key. It will install over the existing app.")
    else:
        print("WRONG KEY: this will NOT install over the existing app (Android would refuse it).")
        sys.exit(1)


if __name__ == "__main__":
    main()
