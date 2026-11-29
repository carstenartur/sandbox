#!/usr/bin/env python3
# Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0
"""Replay the recorded fork schedule for the exploratory method-layout comparison."""

import argparse
import csv
import hashlib
import shutil
import subprocess
from pathlib import Path


HERE = Path(__file__).resolve().parent
HOT_BLOCK_HASH = "7870db5217bde324c28ac76daedecbd5fe1812b337ca01218ec2139e383b901b"
RELATIVE_PACKAGE = Path("com/backblaze/erasure")


def pilot_source(source):
    fast = "            if (tableSafe) {"
    start = source.index(fast) + len(fast)
    end = source.index("\n            } else {", start)
    body = source[start:end]
    if hashlib.sha256(body.encode()).hexdigest() != HOT_BLOCK_HASH:
        raise ValueError("Expected the previously measured inline Java kernel")
    args = "table, matrixRows, inputs, inputCount, outputs, outputCount, offset, tableEnd"
    call = f"\n                interchangeKernel({args});"
    wrapper = source[:start] + call + source[end:]
    final_brace = wrapper.rindex("}")
    signature = ("\n    private static void interchangeKernel(byte[][] table, byte[][] matrixRows, "
                 "byte[][] inputs, int inputCount, byte[][] outputs, int outputCount, "
                 "int offset, int tableEnd) {")
    return wrapper[:final_brace] + signature + body + "\n    }\n" + wrapper[final_brace:]


def prepare(args):
    baseline = HERE.parents[2] / "baseline" / "ReedSolomonEncodingBaseline.java"
    overlay = args.output / "previous-apply"
    shutil.copytree(args.upstream, overlay, ignore=shutil.ignore_patterns(".git"))
    patch = HERE.parent.parent / "interchange" / "generated.patch"
    subprocess.run(["git", "apply", "--no-index", str(patch)], cwd=overlay, check=True)
    for mode in ["original", "inline", "helper"]:
        work = args.output / mode
        sources = work / "src"
        base = args.upstream if mode == "original" else overlay
        shutil.copytree(base / "src/main/java", sources)
        if mode == "helper":
            changed = 0
            for candidate in (sources / RELATIVE_PACKAGE).glob("*.java"):
                source = candidate.read_text()
                if "            if (tableSafe) {" in source:
                    candidate.write_text(pilot_source(source))
                    changed += 1
            if changed != 4:
                raise ValueError(f"Expected four guarded sources, found {changed}")
        driver = baseline.read_text()
        (sources / baseline.name).write_text(driver)
        long = driver.replace("ReedSolomonEncodingBaseline", "LongWarmupBaseline")
        (sources / "LongWarmupBaseline.java").write_text(
            long.replace("window == 0 ? 400 : 250", "window == 0 ? 3000 : 250"))
        classes = work / "classes"
        classes.mkdir()
        subprocess.run([args.java_home / "bin/javac", "--release", "21", "-d", classes,
                        *sorted(sources.rglob("*.java"))], check=True)


def run_forks(args):
    with (HERE / "forks.csv").open() as original, (args.output / "windows.csv").open("w") as output:
        records = csv.DictReader(original)
        writer = csv.writer(output)
        writer.writerow(["seq", "warmup_ms", "replicate", "variant", "arm", "window",
                         "operations", "elapsed_ns", "thread_allocated_bytes"])
        for row in records:
            profile = row["warmup_ms"]
            driver = "ReedSolomonEncodingBaseline" if profile == "400" else "LongWarmupBaseline"
            name = row["variant"] + "TableCodingLoop"
            classes = args.output / row["arm"] / "classes"
            result = subprocess.run(["taskset", "-c", args.cpus, args.java_home / "bin/java",
                                     "-XX:ActiveProcessorCount=2", "-Xms512m", "-Xmx512m",
                                     "-cp", classes, driver, name, "17", "3", "200000", "0"],
                                    capture_output=True, text=True, check=True)
            windows = list(csv.reader(result.stdout.splitlines()))
            if [window[0] for window in windows] != ["1", "2", "3"]:
                raise ValueError(f"Missing benchmark windows from fork {row['seq']}")
            for window in windows:
                writer.writerow([row["seq"], profile, row["replicate"], row["variant"], row["arm"], *window])
            output.flush()


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--java-home", type=Path, required=True)
    parser.add_argument("--upstream", type=Path, required=True, help="the pinned Backblaze checkout")
    parser.add_argument("--cpus", default="7,8", help="CPU list available to Linux taskset")
    parser.add_argument("--output", type=Path, required=True, help="a new directory")
    arguments = parser.parse_args()
    arguments.output.mkdir()
    prepare(arguments)
    run_forks(arguments)
