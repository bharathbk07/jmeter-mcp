#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
: "${JMETER_HOME:?Set JMETER_HOME to verified JMeter 5.6.3}"
: "${FEATHER_WAND_JAR:?Set FEATHER_WAND_JAR to official v4.1.1 JAR}"
python3 - "$FEATHER_WAND_JAR" <<'PY'
import hashlib,sys
with open(sys.argv[1],'rb') as f:
    assert hashlib.file_digest(f,'sha256').hexdigest()=='1ac86dd1259aec6a7d54c7981ae91ea1394fab38c3f2355406ddae08858227a3', 'Unexpected Feather Wand binary'
PY
mkdir -p classes
javac --release 17 -proc:none -cp "$FEATHER_WAND_JAR:$JMETER_HOME/lib/*:$JMETER_HOME/lib/ext/*" -d classes $(find src -name '*.java')
