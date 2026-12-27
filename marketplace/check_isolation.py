#!/usr/bin/env python3
"""Pre-submission gate: report class overlap; never installs or publishes anything."""
import argparse
import json
import pathlib
import zipfile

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
    report["requires_dependency_review"]=bool(shared)
    print(json.dumps(report,indent=2))
    return 0 if report["isolated_application_namespace"] else 2

if __name__=="__main__":
    raise SystemExit(main())
