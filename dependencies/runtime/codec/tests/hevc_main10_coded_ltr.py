"""Move the first P picture's sole reference to an SPS LTR in x265 Main10.

Input must be the closed-GOP, one-active-reference, no-B/no-temporal-MVP
x265 fixture documented in graphics-validation.md. CABAC payloads are kept.
"""
import re
import subprocess
import sys
from pathlib import Path

from hevc_main10_ltr_scaling_fixture import escape, unescape


def trace(source):
    result = subprocess.run([
        "ffmpeg", "-v", "info", "-f", "hevc", "-i", source,
        "-c", "copy", "-bsf:v", "trace_headers", "-f", "null", "-"
    ], capture_output=True, text=True, check=True)
    groups = []
    current = None
    for line in result.stderr.splitlines():
        line = re.sub(r"^.*?\[trace_headers @ [^]]+\]\s*", "", line)
        if line in ("Sequence Parameter Set", "Slice Segment Header"):
            current = {}
            groups.append(current)
        elif line and not line[0].isdigit():
            current = None
        elif current is not None:
            match = re.fullmatch(r"(\d+)\s+(\S+)\s+([01]+)\s+=\s+(-?\d+)", line)
            if match:
                pos, name, bits, value = match.groups()
                current[name] = (int(pos), bits, int(value))
    return groups


def transform(source, target):
    groups = trace(source)
    sps = next(g for g in groups if "long_term_ref_pics_present_flag" in g)
    slices = iter(g for g in groups if "slice_type" in g)
    nals = re.split(rb"\x00\x00(?:\x00)?\x01", Path(source).read_bytes())
    output = []
    changed = 0
    for nal in filter(None, nals):
        kind = (nal[0] >> 1) & 63
        bits = "".join(f"{b:08b}" for b in nal[:2] + unescape(nal[2:]))
        if kind == 33:
            pos, old, value = sps["long_term_ref_pics_present_flag"]
            assert value == 0 and old == bits[pos:pos+1]
            bits = bits[:pos] + "1010" + "000000001" + bits[pos+1:].rstrip("0")
            bits += "0" * (-len(bits) % 8)
        elif kind <= 31:
            fields = next(slices)
            if kind in (19, 20):
                output.append(nal)
                continue
            assert fields["slice_type"][2] == 1
            assert fields["short_term_ref_pic_set_sps_flag"][2] == 0
            refs = [entry for name, entry in fields.items()
                    if name.startswith("used_by_curr_pic_s0_flag")]
            assert refs and fields["num_positive_pics"][2] == 0
            end = max(pos + len(code) for pos, code, _ in refs)
            alignment = fields["alignment_bit_equal_to_one"][0]
            assert bits[alignment] == "1" and end <= alignment
            if fields["slice_pic_order_cnt_lsb"][2] == 1:
                assert fields["num_negative_pics"][2] == 1 and refs[0][2] == 1
                begin = fields["num_negative_pics"][0]
                header = bits[:begin] + "11" + "01010" + bits[end:alignment]
                changed += 1
            else:
                header = bits[:end] + "11" + bits[end:alignment]
            header += "1"
            bits = header + "0" * (-len(header) % 8) + bits[(alignment+8)//8*8:]
        else:
            output.append(nal)
            continue
        raw = int(bits, 2).to_bytes(len(bits)//8, "big")
        output.append(raw[:2] + escape(raw[2:]))
    assert changed and next(slices, None) is None
    Path(target).write_bytes(b"".join(b"\0\0\0\1" + nal for nal in output))


if __name__ == "__main__":
    transform(*sys.argv[1:])
