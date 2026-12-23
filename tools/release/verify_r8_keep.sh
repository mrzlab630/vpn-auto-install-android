#!/usr/bin/env bash
set -euo pipefail

if [[ $# != 1 || ! -f $1 || ! -r $1 ]]; then
    echo "Usage: $0 path/to/release/mapping.txt" >&2
    exit 2
fi

mapping=$1
missing="$(dirname -- "$mapping")/missing_rules.txt"
if [[ -s $missing ]]; then
    echo "R8 reported missing rules: $missing" >&2
    exit 1
fi

classes=(
    com.jcraft.jsch.bc.XDH
    com.jcraft.jsch.bc.SignatureEd25519
    com.jcraft.jsch.jce.Random
    com.jcraft.jsch.UserAuthKeyboardInteractive
    com.jcraft.jsch.DHGEX256
)

# Only count the class's own no-arg constructor, not an inline frame, a
# parameterized overload, or a constructor from the following class.
LC_ALL=C awk -v required="${classes[*]}" '
    BEGIN {
        count = split(required, names, " ")
        for (i = 1; i <= count; i++) wanted[names[i]] = 1
    }
    /^[^#[:space:]]/ {
        current = ""
        if ($1 in wanted && $0 == $1 " -> " $1 ":") {
            current = $1
            kept[current] = 1
        }
    }
    current && /^[[:space:]]+([0-9]+:[0-9]+:)?void <init>\(\)(:[0-9]+(:[0-9]+)?)? -> <init>$/ {
        ctor[current] = 1
    }
    END {
        for (i = 1; i <= count; i++) {
            name = names[i]
            if (!kept[name] || !ctor[name]) {
                print name ": " (kept[name] ? "missing no-arg constructor" : "missing or renamed") > "/dev/stderr"
                failed = 1
            }
        }
        if (failed) exit 1
        print "R8: verified " count " JSch class names and no-arg constructors"
    }
' < "$mapping"
