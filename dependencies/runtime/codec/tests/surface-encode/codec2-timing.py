"""Single-session AVC Codec2 timing. Requires perfetto protobufs and a compact sched trace."""
import argparse
import csv
import re
from bisect import bisect_left
from collections import Counter, defaultdict, namedtuple
from itertools import accumulate
from pathlib import Path
from statistics import mean, median

from perfetto.protos.perfetto.trace.perfetto_trace_pb2 import Trace

parser = argparse.ArgumentParser()
parser.add_argument("trace", type=Path)
parser.add_argument("--host", type=Path, help="raw ASL-VENC lines from the same session")
parser.add_argument("--surface", action="store_true",
                    help="Surface input exposes completions without per-PTS queue events")
parser.add_argument("--timeline", type=Path, help="per-frame queue and clock events, monotonic ns")
pool = parser.add_mutually_exclusive_group()
pool.add_argument("--input-map", type=Path, help="4K120 FFmpeg log from va-input-map.patch")
pool.add_argument("--pool-order", choices=("blocks", "blocks-idr", "permute"),
                    help="group release intervals by the next BorrowEncode input at 120 Hz")
parser.add_argument("--block-reuse", action="store_true",
                    help="compare repeated inputs in complete blocks-idr runs (120-frame GOP)")
parser.add_argument("--task-stat", type=Path, help="uptime + Codec2 /proc/PID/task/*/stat samples")
parser.add_argument("--service-stat", type=Path, help="uptime + /proc/PID/stat samples (requires --service-pid)")
parser.add_argument("--service-pid", type=int)
parser.add_argument("--clk-tck", type=int, default=100, help="device getconf CLK_TCK")
args = parser.parse_args()
if args.clk_tck <= 0 or (args.service_stat is None) != (args.service_pid is None):
    parser.error("use positive CLK_TCK and supply --service-stat and --service-pid together")
if args.block_reuse and (args.surface or args.pool_order != "blocks-idr"):
    parser.error("--block-reuse requires --pool-order blocks-idr and per-PTS queue events")
inputs = {}
maps = defaultdict(list)
page_maps = defaultdict(list)
if args.input_map:
    if args.surface:
        parser.error("--input-map requires per-PTS queue events")
    for line in args.input_map.read_text().splitlines():
        match = re.fullmatch(r"qa-map ino=(\d+) ns=(\d+)", line)
        if match:
            ino, ns = map(int, match.groups())
            maps[ino].append(ns)
        match = re.fullmatch(r"qa-page ino=(\d+) tail=([01]) ns=(\d+)", line)
        if match:
            ino, tail, ns = map(int, match.groups())
            page_maps[ino, tail].append(ns)
        match = re.fullmatch(r"qa-in pts=(\d+) ino=(\d+)", line)
        if match:
            pts, ino = map(int, match.groups())
            if pts in inputs:
                raise SystemExit("duplicate input PTS, isolate one encode session")
            inputs[pts] = ino
    if not inputs or not maps:
        raise SystemExit("missing per-input mapping samples")
if args.timeline and args.surface:
    parser.error("--timeline requires queue events")
if args.surface and args.host:
    parser.error("--host requires per-PTS queue events")
trace = Trace.FromString(args.trace.read_bytes())
clocks = next({c.clock_id: c.timestamp for c in p.clock_snapshot.clocks}
              for p in trace.packet if p.HasField("clock_snapshot"))
offset = clocks[6] - clocks[3]  # BOOTTIME minus MONOTONIC, screen awake throughout
frames = defaultdict(dict)
spans = defaultdict(list)
wakes, runs, names = defaultdict(list), defaultdict(list), {}
pattern = re.compile(r"::(queue|onWorkDone)\(c2\.xring\.avc\.encoder#\d+@ts=(\d+)\)")
cpu_runs = defaultdict(list)
rates = defaultdict(Counter)
vote_drops = []
vote_changes = []
ddr_samples = []
for name in sorted({n for p in trace.packet for n in p.ftrace_stats.failed_ftrace_events}):
    print("not enabled", name)
for name in sorted({n for p in trace.packet for n in p.ftrace_stats.unknown_ftrace_events}):
    print("unavailable", name)
for packet in trace.packet:
    bundle = packet.ftrace_events
    for event in bundle.event:
        if event.HasField("clock_set_rate"):
            rate = event.clock_set_rate
            if rate.name == "ddr cur":
                ddr_samples.append((event.timestamp - offset, rate.state))
            if rate.name == "ddr_vote_dev_min_ch12":
                vote_changes.append((event.timestamp - offset, rate.state, event.pid))
                if rate.state == 0:
                    vote_drops.append(event.timestamp - offset)
            if re.search(r"ddr|venc|vdec|vpu|bcl limited|cluster[0-9]+ t-limit|power supply", rate.name, re.I):
                rates[rate.name][rate.state] += 1
        if not event.HasField("print"):
            continue
        match = pattern.search(event.print.buf)
        if event.print.buf.startswith("B|"):
            spans[event.pid].append((event.timestamp, True, int(match[2]) if match and match[1] == "queue" else None))
        elif event.print.buf.rstrip().split("|", 1)[0] == "E":
            spans[event.pid].append((event.timestamp, False, None))
        if match:
            key, pts = match.groups()
            row = frames[int(pts)]
            if key in row:
                raise SystemExit("duplicate PTS, isolate one encode session")
            row[key] = event.timestamp - offset
    sched = bundle.compact_sched
    for t, tid in zip(accumulate(sched.waking_timestamp), sched.waking_pid):
        wakes[tid].append(t)
    for t, tid, idx in zip(accumulate(sched.switch_timestamp), sched.switch_next_pid,
                           sched.switch_next_comm_index):
        names[tid] = sched.intern_table[idx]
        runs[tid].append(t)
        cpu_runs[bundle.cpu].append((t, tid))

# Pair adjacent switches on each CPU across ftrace bundle boundaries.
# No duration is assigned to the last open slice of each CPU.
runtime = defaultdict(Counter)
for cpu, switches in cpu_runs.items():
    switches.sort()
    for (start, tid), (end, _) in zip(switches, switches[1:]):
        if names.get(tid) in ("ASL-encode", "ing.avc.encoder", "ng.hevc.decoder", "XRingCodec:proc"):
            runtime[tid][cpu] += end - start
for tid, times in runtime.items():
    print("scheduled ms", names[tid], {cpu: round(t/1e6, 2) for cpu,t in sorted(times.items())})

if args.host:
    for line in args.host.read_text().splitlines():
        if line.startswith("pts="):
            data = {k: int(v) for k, v in re.findall(r"(\w+)=(\d+)", line)}
            if data["pts"] in frames:
                frames[data["pts"]].update(data)

# Ftrace packets are grouped per CPU. Reassemble by TID across migrations
# before matching nested ATrace queue and ToAidl spans.
for events in spans.values():
    stack = []
    for timestamp, begin, pts in sorted(events, key=lambda x: x[0]):
        if begin:
            stack.append(pts)
        elif stack:
            queued = stack.pop()
            if queued is not None:
                frames[queued]["queue_end"] = timestamp - offset

def report(label, values):
    ms = sorted(v / 1e6 for v in values)
    if not ms or ms[0] < 0:
        raise SystemExit(f"missing samples or clock mismatch: {label}")
    print(label, len(ms), *(round(x, 3) for x in
          (mean(ms), median(ms), ms[int(len(ms)*.95)], max(ms))))


Cycle = namedtuple("Cycle", "index cpu interval before_vote unmaps")


def report_reuse(blocks):
    # A complete run needs 24 consecutive release intervals and matching PTS.
    slots = defaultdict(list)
    for block, run in blocks.items():
        if len(run) == 24 and run[-1].index == run[0].index + 23:
            slots[block % 8].append(run)
    if not slots:
        raise SystemExit("no complete pre-queued non-key blocks-idr runs")
    print("reuse slot, blocks, worker CPU ms (1, 2, 3-23, 24), then for positions 3-23:",
          "mean completion gap ms, single votes, mean pre-vote CPU ms, releases with one nested IOVA unmap / n")
    for slot, runs in [*sorted(slots.items()), ("all", sum(slots.values(), []))]:
        cpu = [mean(c.cpu for c in column) for column in zip(*runs)]
        repeats = [c for run in runs for c in run[2:-1]]
        before = [c.before_vote for c in repeats if c.before_vote is not None]
        durations = (cpu[0], cpu[1], mean(cpu[2:-1]), cpu[-1], mean(c.interval for c in repeats))
        print("reuse", slot, len(runs), *(round(ns/1e6, 3) for ns in durations),
              len(before), round(mean(before)/1e6, 3) if before else "-",
              f"{sum(c.unmaps == 1 for c in repeats)}/{len(repeats)}")


print("stage n mean median p95 max (ms)")
for tid, name in names.items():
    if name not in ("ASL-encode", "ing.avc.encoder"):
        continue
    times = sorted(runs[tid])
    delays = []
    for t in wakes[tid]:
        pos = bisect_left(times, t)
        if pos < len(times):
            delays.append(times[pos]-t)
    if delays:
        report(f"wake:{name}:{tid}", delays)

stages = ["onWorkDone"] if args.surface else ["queue", "onWorkDone"]
if args.host:
    stages = ["entered", "acquired", "queue", "submitted", "onWorkDone", "output", "done"]
rows = [r for _, r in sorted(frames.items()) if all(k in r for k in stages)]
for a, b in zip(stages, stages[1:]):
    report(f"{a}->{b}", [r[b]-r[a] for r in rows])
ends = sorted(r["onWorkDone"] for r in rows)
report("completion interval", [b-a for a,b in zip(ends, ends[1:])])
print("boottime (s)", (ends[0]+offset)/1e9, (ends[-1]+offset)/1e9)
# Channel ownership is vendor-specific. Count transitions, not VPU idle time.
# Separate identically named service threads by the thread issuing DDR votes.
voters = Counter(tid for _, value, tid in vote_changes if value)
for tid, times in sorted(runtime.items()):
    if names[tid] != "XRingCodec:proc":
        continue
    starts = sorted(runs[tid])
    delays = []
    for wake in wakes[tid]:
        idx = bisect_left(starts, wake)
        if 0 < idx < len(starts):
            delays.append(starts[idx] - wake)
    print("worker", tid, "votes", voters[tid], "cpu_ms/frame", round(sum(times.values()) / len(ends) / 1e6, 3),
          "wake_ms/frame", round(sum(delays) / len(ends) / 1e6, 3), "cores", sorted(times))


def stat_window(path, pid, label):
    # Each sample starts with /proc/uptime in CLOCK_BOOTTIME seconds.
    # CLOCK_MONOTONIC would place it before the trace after a suspend.
    t = None
    samples = []
    siblings = defaultdict(dict)
    for line in path.read_text().splitlines():
        if re.fullmatch(r"\d+\.\d+ \d+\.\d+", line):
            t = round(float(line.split()[0]) * 1e9) - offset
        elif (t is not None and ends[0] <= t <= ends[-1]
              and line.startswith(f"{pid} (") and ") " in line):
            fields = line.rsplit(") ", 1)[1].split()
            # fields start at state (3). Include starttime to detect reused TIDs.
            samples.append((t, int(fields[11]), int(fields[12]), int(fields[19]), int(fields[7])))
        elif (label == "worker" and t is not None and ends[0] <= t <= ends[-1]
              and " (XRingCodec:proc) " in line):
            tid, fields = line.split(" (XRingCodec:proc) ", 1)
            fields = fields.split()
            siblings[t][tid, fields[19]] = int(fields[12])
    if len(samples) < 2 or len({s[3] for s in samples}) != 1:
        raise SystemExit(f"{label} {pid}: missing or mixed process samples in trace window")
    a, b = samples[0], samples[-1]
    count = bisect_left(ends, b[0]) - bisect_left(ends, a[0])
    if count <= 0 or min(b[1]-a[1], b[2]-a[2], b[4]-a[4]) < 0:
        raise SystemExit(f"{label} {pid}: invalid stat interval")
    scale = 1000 / (count * args.clk_tck)
    print("stat", label, pid, "completions", count, "user/system ms/frame",
          round((b[1]-a[1])*scale, 3), round((b[2]-a[2])*scale, 3),
          "minor faults", b[4]-a[4], "tick ms/frame", round(scale, 4))
    if siblings:
        first, last = siblings[a[0]], siblings[b[0]]
        common = first.keys() & last.keys()
        print("stat other XRingCodec:proc threads", len(common), "combined system ms/frame",
              round(sum(last[k] - first[k] for k in common) * scale, 3))
    return a[0], b[0], count


workers = [tid for tid in runtime if names[tid] == "XRingCodec:proc"]
blocks = defaultdict(list)
if args.service_stat:
    stat_window(args.service_stat, args.service_pid, "service")
if args.task_stat and not workers:
    raise SystemExit("no encoder worker in trace")
if workers:
    # The decoder has the same comm and can be busier than the AVC worker.
    # The isolated AVC stream emits a release marker once per encoded frame.
    releases = Counter(e.pid for p in trace.packet for e in p.ftrace_events.event
                       if e.pid in workers and e.HasField("print")
                       and e.print.buf.strip().endswith("|DmaFreeInner"))
    busiest = max(workers, key=lambda tid: (releases[tid], sum(runtime[tid].values())))
    spans_cpu = sorted((a-offset, b-offset) for switches in cpu_runs.values()
                       for (a, tid), (b, _) in zip(switches, switches[1:]) if tid == busiest)
    starts_cpu = [a for a, _ in spans_cpu]
    def occupied(left, right):
        idx = max(0, bisect_left(starts_cpu, left)-1)
        stop = bisect_left(starts_cpu, right)
        return sum(max(0, min(b,right)-max(a,left)) for a,b in spans_cpu[idx:stop])
    # Pair nested vendor trace sections on the worker, not across the process.
    marks = sorted((e.timestamp-offset, e.print.buf.strip()) for p in trace.packet
                   for e in p.ftrace_events.event if e.pid == busiest and e.HasField("print"))
    stack, frees = [], []
    nested_unmaps = Counter()
    for t, mark in marks:
        if mark.startswith("B|"):
            stack.append((t, mark.split("|", 2)[-1]))
        elif (mark == "E" or mark.startswith("E|")) and stack:
            start, section = stack.pop()
            if section.startswith("DmaFreeInner") and ends[0] <= start < t <= ends[-1]:
                frees.append((start, t))
            if (args.block_reuse and section.startswith("DmabufUnmapIovaInner") and stack
                    and stack[-1][1].startswith("DmaFreeInner")):
                # The trace does not label the DMA-BUF associated with this unmap.
                nested_unmaps[stack[-1][0]] += 1
    if args.task_stat:
        if not frees or abs(len(frees) - len(ends)) > max(3, len(ends) // 20):
            raise SystemExit("worker release markers do not match AVC completions")
        left, right, n = stat_window(args.task_stat, busiest, "worker")
        print("stat worker sched ms/frame", round(occupied(left, right) / n / 1e6, 3))
    if frees:
        scale = (len(ends)-1)*1e6
        free_cpu = sum(occupied(a,b) for a,b in frees)
        total_cpu = occupied(ends[0], ends[-1])
        print("release sections", len(frees), "worker CPU ms/frame inside / outside DmaFreeInner",
              round(free_cpu/scale,3), round((total_cpu-free_cpu)/scale,3))
        # Measure the rest of the same scheduled run after each unmap, capped
        # at the next release so a run spanning two buffers is never counted twice.
        tail_ns = []
        for (_, end), (limit, _) in zip(frees, frees[1:]):
            i = bisect_left(starts_cpu, end)-1
            if i >= 0 and spans_cpu[i][1] >= end:
                tail_ns.append(min(spans_cpu[i][1], limit)-end)
        if tail_ns:
            print("post-free same run", len(tail_ns), "mean/median ms",
                  round(mean(tail_ns)/1e6,3), round(median(tail_ns)/1e6,3))
        # Count contiguous on-CPU stretches without inferring polling from duration.
        print("long runs CPU ms/frame >=2ms", round(sum(min(b,ends[-1])-max(a,ends[0])
              for a,b in spans_cpu if min(b,ends[-1])-max(a,ends[0]) >= 2000000)/scale,3))

        # The request is a software timestamp, not a hardware start interrupt.
        # Only split complete cycles with one positive vote from this worker.
        up = sorted(t for t, value, tid in vote_changes if tid == busiest and value)
        done = sorted((r["onWorkDone"], pts) for pts, r in frames.items() if "onWorkDone" in r)
        done_times = [t for t, _ in done]
        split = []
        groups = defaultdict(list)
        input_cycles = []
        for cycle, ((_, left), (right, _)) in enumerate(zip(frees, frees[1:])):
            i = bisect_left(up, left)
            before = None
            if bisect_left(up, right) == i + 1:
                before = occupied(left, up[i])
                split.append((before, occupied(up[i], right), right-up[i]))
            if args.pool_order or args.input_map:
                j = bisect_left(done_times, left)
                if bisect_left(done_times, right) != j + 1 or j + 1 >= len(done):
                    continue
                # No B frames in this fixture. Skip unmatched or missing PTS.
                frame = round(done[j+1][1]*120/1e6)
                if frame != round(done[j][1]*120/1e6)+1:
                    continue
                if args.input_map:
                    slot = inputs.get(done[j+1][1])
                    if slot not in maps:
                        continue
                else:
                    slot = (frame*3 + frame//8) % 8 if args.pool_order == "permute" else frame//24 % 8
                cpu = occupied(left, right)
                groups[slot].append(cpu)
                if args.input_map:
                    input_cycles.append((frame, cpu))
                # Exclude the entire run containing the periodic key frame.
                if args.block_reuse and frame % 120 >= 24:
                    end, pts = done[j+1]
                    queued = frames[pts].get("queue_end")
                    if pts == frame * 1000000 // 120 and queued is not None and queued <= left:
                        blocks[frame//24].append(Cycle(cycle, cpu, end-done[j][0], before, nested_unmaps[right]))
        if split:
            print("single worker vote", len(split), "CPU before / after / wall after (ms)",
                  *(round(mean(v)/1e6, 3) for v in zip(*split)))
        if args.input_map:
            if not groups:
                raise SystemExit("no matching input DMA-BUFs for completion timestamps")
            print("input inode, cycles, median mmap us, mean worker CPU ms")
            for ino, values in sorted(groups.items()):
                print("input map", ino, len(values), round(median(maps[ino])/1000, 2),
                      round(mean(values)/1e6, 3))
            if page_maps:
                print("input inode, median CPU us mapping one page at head / tail, tail/head")
                for ino in sorted(groups):
                    head, tail = (page_maps[ino, i] for i in (0, 1))
                    if len(head) != 15 or len(tail) != 15 or min(median(head), median(tail)) <= 0:
                        raise SystemExit(f"missing or invalid paired page probes for {ino}")
                    print("input page", ino, round(median(head)/1000, 3),
                          round(median(tail)/1000, 3), round(median(tail)/median(head), 3))
                # Use the same set of cycles for all three offsets. Nearby
                # PTS are a control for misalignment between output and release.
                from statistics import correlation
                relative = {ino: median(page_maps[ino, 1]) / median(page_maps[ino, 0])
                            for ino in groups}
                # Descriptive bins for this fixture only. No driver policy is inferred.
                for label, high in (("<2", False), (">=2", True)):
                    ids = [ino for ino in groups if (relative[ino] >= 2) == high]
                    times = [v for ino in ids for v in groups[ino]]
                    print("page group", label, "buffers", len(ids), "cycles", len(times),
                          "worker ms", round(mean(times)/1e6, 3) if times else "n/a")
                triples = []
                for frame, cpu in input_cycles:
                    ids = [inputs.get(idx * 1000000 // 120) for idx in range(frame-1, frame+2)]
                    if all(i in relative for i in ids):
                        triples.append((cpu, *(relative[i] for i in ids)))
                if len(triples) > 1:
                    cpu_ns, *ratios = zip(*triples)
                    if len(set(cpu_ns)) > 1 and all(len(set(r)) > 1 for r in ratios):
                        print("page ratio vs worker CPU, cycles, r at input offsets -1/0/+1",
                              len(triples), *(round(correlation(cpu_ns, r), 3) for r in ratios))
        elif groups:
            print("next input slot: (cycles, worker CPU ms)",
                  {k: (len(v), round(mean(v)/1e6, 3)) for k, v in sorted(groups.items())})

    changes = sorted(vote_changes)
    windows = [(a,b) for (a,x,_),(b,y,_) in zip(changes, changes[1:])
               if x == 0 and y > 0 and ends[0] <= a < b <= ends[-1]]
    zero_ns = sum(b-a for a,b in windows)
    if zero_ns:
        active = sum(occupied(a,b) for a,b in windows)
        print("busy", busiest, "zero periods", len(windows), "on CPU during zero %",
              round(active*100/zero_ns, 1), "per frame ms during zero / remainder",
              round(active/(len(ends)-1)/1e6, 3),
              round((occupied(ends[0],ends[-1])-active)/(len(ends)-1)/1e6, 3))
if args.block_reuse:
    report_reuse(blocks)
if vote_drops:
    vote_drops.sort()
    vote_changes.sort()
    for state in sorted({v for _, v, _ in vote_changes}):
        callers = Counter(names.get(tid, tid) for _, v, tid in vote_changes if v == state)
        print("vote context", state, callers.most_common(5))
    off_times = [b-a for (a, x, _), (b, y, _) in zip(vote_changes, vote_changes[1:])
                 if x == 0 and y > 0]
    if off_times:
        report("zero to next positive request", off_times)
    intervals = defaultdict(list)
    early = defaultdict(list)
    delays = []
    for left, right in zip(ends, ends[1:]):
        i = bisect_left(vote_drops, left)
        dropped = i < len(vote_drops) and vote_drops[i] < right
        intervals[dropped].append(right - left)
        # Fixed exposure avoids giving longer intervals more chances to match.
        if right - left >= 2_000_000:
            early[dropped and vote_drops[i] - left < 2_000_000].append(right - left)
        if dropped:
            delays.append(vote_drops[i] - left)
    for dropped, samples in intervals.items():
        report("min_ch12 drop" if dropped else "no min_ch12 drop", samples)
    for dropped, samples in early.items():
        report("drop <2ms" if dropped else "no drop <2ms", samples)
    if delays:
        report("vote drop delay", delays)
if not args.surface and (vote_drops or args.timeline):
    # Restrict to consecutive matched PTS. A pending work item does not imply
    # the firmware is running, only that Codec2 has not reported completion.
    ordered = sorted(rows, key=lambda r: r["queue"])
    if [r["onWorkDone"] for r in ordered] != ends:
        raise SystemExit("cannot attribute drops with reordered output")
    ddr_samples.sort()
    downs = [t for (_, prev), (t, cur) in zip(ddr_samples, ddr_samples[1:]) if cur < prev]
    counts = Counter()
    timeline = []
    pts_by_end = {r["onWorkDone"]: pts for pts, r in frames.items() if "onWorkDone" in r}
    for a, b in zip(ordered, ordered[1:]):
        left, right = a["onWorkDone"], b["onWorkDone"]
        if right <= left:
            continue
        lo, hi = bisect_left(vote_drops, left), bisect_left(vote_drops, right)
        if args.timeline:
            j = bisect_left(downs, left)
            timeline.append((pts_by_end[left], pts_by_end[right], left, b["queue"], b.get("queue_end"),
                             vote_drops[lo] if lo < hi else None,
                             downs[j] if j < len(downs) and downs[j] < right else None, right, hi - lo))
        if lo == hi:
            continue
        t = vote_drops[lo]
        finish = b.get("queue_end")
        if finish is None or not b["queue"] <= finish <= right:
            counts["unknown_return"] += 1
        elif finish < left:
            counts["returned_before_completion"] += 1
        elif finish < t:
            counts["returned_before_drop"] += 1
        elif b["queue"] <= t:
            counts["queue_in_progress"] += 1
        if b["queue"] < left:
            state = "already_queued"
        elif b["queue"] < t:
            state = "refilled_before_drop"
        elif b["queue"] == t:
            state = "tied"
        else:
            state = "empty_at_drop"
        counts[state] += 1
        j = bisect_left(downs, left)
        if j < len(downs) and downs[j] < right:
            counts["ddr_sample_before" if downs[j] < t else "ddr_sample_after_or_tied"] += 1
    print("order:", dict(counts))
    if args.timeline:
        with args.timeline.open("w", newline="") as output:
            writer = csv.writer(output)
            writer.writerow(("prev_pts", "pts", "prev_done_ns", "queue_ns", "queue_end_ns",
                             "first_vote_zero_ns", "first_ddr_lower_sample_ns", "done_ns", "zero_count"))
            writer.writerows(timeline)
currents = [p.battery.current_ua for p in trace.packet if p.HasField("battery")
            and p.battery.HasField("current_ua")]
print("power: battery uA range", (min(currents), max(currents)) if currents else None,
      "rail samples", sum(len(p.power_rails.energy_data) for p in trace.packet if p.HasField("power_rails")))
if not args.surface:
    print("in flight at enqueue", Counter(i-bisect_left(ends,r["queue"]) for i,r in enumerate(rows,1)))
    # Only attribute a gap when observed queue and completion order agree.
    ordered = sorted(rows, key=lambda r: r["queue"])
    if [r["onWorkDone"] for r in ordered] == ends:
        gaps = [max(0, b["queue"] - a["onWorkDone"]) for a, b in zip(ordered, ordered[1:])]
        report("no next input at completion", gaps)
        print("uncovered intervals", sum(g > 0 for g in gaps), "of", len(gaps))
        report("completion interval excluding uncovered time",
               [b-a-g for a, b, g in zip(ends, ends[1:], gaps)])
# Delays inside each completion interval are scheduling context, not exclusive hardware time.
for tid, name in names.items():
    if name not in ("ASL-encode", "ing.avc.encoder"):
        continue
    times = sorted(runs[tid])
    boundaries = [t + offset for t in ends]
    totals = [0] * len(rows)
    for t in wakes[tid]:
        pos = bisect_left(times, t)
        index = bisect_left(boundaries, t)
        if 0 < index < len(rows) and pos < len(times):
            totals[index] += min(times[pos], boundaries[index]) - t
    slow = [totals[i] for i in range(1, len(rows))
            if boundaries[i]-boundaries[i-1] > 1000000000/120]
    if slow:
        report(f"wake within >8.33ms gaps:{name}:{tid}", slow)


# Clock events include policy votes. Counts are neither dwell times nor bandwidth.
for name, counts in sorted(rates.items()):
    print("clock events", name, counts.most_common(8))
