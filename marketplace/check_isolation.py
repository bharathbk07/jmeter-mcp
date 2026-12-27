#!/usr/bin/env python3
"""Pre-submission gate: report class overlap; never installs or publishes anything."""
import argparse
import json
import pathlib
import zipfile
import io
import hashlib

def classes(path):
    with zipfile.ZipFile(path) as jar:
        return {name for name in jar.namelist() if name.endswith(".class")}

def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("--candidate",type=pathlib.Path,required=True)
    p.add_argument("--upstream",type=pathlib.Path,required=True)
    args=p.parse_args()
    draft=json.loads(pathlib.Path(__file__).with_name("descriptor.draft.json").read_text())
    candidate=classes(args.candidate)
    shared=candidate & classes(args.upstream)
    upstream_application={c for c in candidate if c.startswith("org/qainsights/jmeter/ai/")}
    marker=draft["markerClass"].replace(".","/")+".class"
    report={
        "shared_class_entries":len(shared),
        "shared_upstream_application_entries":sum(c.startswith("org/qainsights/jmeter/ai/") for c in shared),
        "upstream_application_entries":len(upstream_application),
        "upstream_marketplace_marker_present":"org/qainsights/jmeter/ai/gui/AI.class" in candidate,
        "independent_marker_present":marker in candidate,
    }
    report["isolated_application_namespace"]=not upstream_application and marker in candidate
    with zipfile.ZipFile(args.candidate) as jar:
        embedded='META-INF/jmeter-mcp-private/backend.jar'
        if embedded in jar.namelist():
            raw=jar.read(embedded)
            expected=jar.read('META-INF/jmeter-mcp-private/backend.sha256').decode().strip()
            report["nested_backend_digest_verified"]=hashlib.sha256(raw).hexdigest()==expected
            with zipfile.ZipFile(io.BytesIO(raw)) as nested:
                nested_classes={n for n in nested.namelist() if n.endswith('.class')}
                report["private_nested_shared_entries"]=len(nested_classes & classes(args.upstream))
            assert report["nested_backend_digest_verified"]
        else:report["nested_backend_digest_verified"]=False
    report["requires_runtime_coexistence_test"]=True
    report["globally_visible_class_overlap"]=len(shared)
    print(json.dumps(report,indent=2))
    return 0 if report["isolated_application_namespace"] and report["nested_backend_digest_verified"] and not shared else 2

if __name__=="__main__":
    raise SystemExit(main())
