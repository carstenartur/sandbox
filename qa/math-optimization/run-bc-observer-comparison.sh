#!/usr/bin/env bash
# Run after the pinned upstream qualification. Each of the six possible variant orders occurs once.
set -euo pipefail

if [[ $# != 4 ]]; then
    echo "Usage: $0 EXACT_EXPORT OBSERVER_EXPORT DEPENDENCY_CLASSPATH_FILE NEW_OUTPUT_DIRECTORY" >&2
    exit 2
fi
exact=$(realpath "$1")
observed=$(realpath "$2")
deps=$(cat "$3")
qa=$(cd "$(dirname "$0")" && pwd)
mkdir "$4"
out=$(cd "$4" && pwd)
mkdir "$out/runtime-exact" "$out/runtime-observation"
# Maven may rebuild target/classes during an unrelated test. Freeze the harness used by every fork.
cp -R "$qa/target/classes" "$out/harness"
classpath="$out/harness:$deps"
orders=('original observation exact' 'exact original observation' 'observation exact original'
        'observation original exact' 'exact observation original' 'original exact observation')
for workload in hashToCurve32 sign32; do
    mkdir "$out/$workload"
    round=0
    for order in "${orders[@]}"; do
        ((round += 1))
        for arm in $order; do
            export_dir=$observed
            method=generated
            evidence_dir="$out/runtime-observation"
            if [[ $arm == exact ]]; then export_dir=$exact; evidence_dir="$out/runtime-exact"; fi
            if [[ $arm == original ]]; then method=original; fi
            digest=$(sha256sum "$export_dir/root-qualification.properties" | cut -d' ' -f1)
            base="$out/$workload/$round-$arm"
            java -XX:ActiveProcessorCount=2 -cp "$classpath" org.openjdk.jmh.Main \
                "^org\.sandbox\.math\.qa\.GuardedRootBenchmark\.${method}$" \
                -p "workload=$workload" -p "exportDirectory=$export_dir" -p "qualificationSha256=$digest" \
                -p "binaryEvidenceDirectory=$evidence_dir" \
                -f 1 -wi 6 -w 1s -i 6 -r 1s -t 1 -jvmArgsAppend '-XX:ActiveProcessorCount=2' \
                -foe true -prof gc -rf json -rff "$base.json" > "$base.log"
        done
    done
done
