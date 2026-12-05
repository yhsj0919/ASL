"""Derive a Main10 test bitstream from FATE LTRPSPS_A_Qualcomm_1.bit.

Retain the coded slices and their SPS long-term references. Change the base
profile, sample depth and one quantization matrix in the parameter sets.
"""
import hashlib
import re
import sys
from pathlib import Path


def unescape(ebsp):
    return re.sub(rb"(\x00\x00)\x03(?=[\x00-\x03])", rb"\1", ebsp)


def escape(rbsp):
    result = bytearray()
    zeros = 0
    for byte in rbsp:
        if zeros == 2 and byte <= 3:
            result.append(3)
            zeros = 0
        result.append(byte)
        zeros = zeros + 1 if byte == 0 else 0
    return bytes(result)


def change_parameter_set(nal):
    kind = (nal[0] >> 1) & 63
    if kind not in (32, 33):
        return nal
    bits = "".join(f"{b:08b}" for b in nal[:2] + unescape(nal[2:])).rstrip("0")
    profile = 51 if kind == 32 else 27
    patches = [(profile, "00001", "00010"), (profile + 6, "1", "0")]
    if kind == 33:
        # First 4x4 matrix has explicit coefficients of 9. The remaining
        # matrices reference their defaults. +1 is signed Exp-Golomb 010.
        scaling_lists = "1010" + "1" * 15 + "01" * 19
        patches += [(161, "11", "011011"), (200, "0", "11" + scaling_lists)]
    for offset, old, new in sorted(patches, reverse=True):
        if bits[offset:offset + len(old)] != old:
            raise ValueError(f"Unexpected FATE parameter set at bit {offset}")
        bits = bits[:offset] + new + bits[offset + len(old):]
    bits += "0" * (-len(bits) % 8)
    raw = int(bits, 2).to_bytes(len(bits) // 8, "big")
    return raw[:2] + escape(raw[2:])


def main():
    source, output = map(Path, sys.argv[1:])
    data = source.read_bytes()
    if hashlib.sha256(data).hexdigest() != SOURCE_SHA256:
        raise ValueError("Expected the exact FATE LTRPSPS_A_Qualcomm_1.bit fixture")
    nals = re.split(rb"\x00\x00(?:\x00)?\x01", data)
    output.write_bytes(b"".join(b"\0\0\0\1" + change_parameter_set(nal)
                                for nal in nals if nal))


SOURCE_SHA256 = "8f8e50fa408b7e96e76e6936b380fc34c208271efb8c283b15a42cb1f8c78ae7"
if __name__ == "__main__":
    main()
