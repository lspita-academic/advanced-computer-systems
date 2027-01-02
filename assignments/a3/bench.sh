#!/usr/bin/env bash
# Run from the project root. `gradle workload` starts and stops the server itself.
set -euo pipefail

out=results.csv
reps=5
clients="1 2 4 8 16 32"

java -version 2>&1 | tee java-version.txt

run() { # mode clients
    local localtest=true output
    [[ $1 == rpc ]] && localtest=false
    if ! output=$(NUM_CLIENTS=$2 gradle -q workload -Plocaltest=$localtest 2>&1); then
        echo "$output" >&2
        exit 1
    fi
    # read the values from the lines that reportMetric already prints
    field() { sed -n "s/^$1: \([0-9.]*\).*/\1/p" <<<"$output"; }
    if [[ $(field Clients) != "$2" ]]; then
        echo "NUM_CLIENTS did not reach the program" >&2
        exit 1
    fi
    # success and customer are percentages
    result="$(field Throughput),$(field 'Approx. latency'),$(field 'Successful runs'),$(field 'Customer interactions')"
}

echo "mode,clients,rep,throughput,latency_ms,success,customer" >"$out"
for rep in $(seq "$reps"); do       # repetitions outermost, to spread out drift
    for n in $clients; do
        for mode in local rpc; do
            run "$mode" "$n"
            echo "$mode,$n,$rep,$result" | tee -a "$out"
        done
    done
done
