# Demonstration and screenshots

## Current v0.14

![Actual native API tree](../media/v0.14/native-gui-api-tree.png)

![Actual native API report](../media/v0.14/native-api-dashboard.png)

See [current fresh qualification, screenshot gallery and evidence](../project/QUALIFICATION.md). The original video below is historical.

## Historical standalone demonstration (v0.5)

[Watch or download the 49-second demo video (MP4)](../media/jmeter-mcp-demo.mp4)

![Actual MCP run: authentication and runtime discovery, rendered from recorded output](../media/mcp-discovery.png)

This demonstration is captured from an actual **local** Apache JMeter 5.6.3 / Java 21 / Feather Wand 4.1.1 overlay run. The video is a silent, time-compressed transcript replay with genuine Chromium screenshots of the native JMeter report, not a live GUI recording or a simulated result. At historical v0.5 the isolated virtual display could not start; current native macOS GUI evidence is above. The generated JMeter HTML report is a real native report, not a redesigned dashboard.

## What happened in the demonstration

| Step | Verified observation |
| --- | --- |
| Authenticate / initialize | 25 MCP tools discovered; 13 revision-guarded tools; 15 installed extension JARs |
| Inspect native plan | Thread group, quoted CSV, named transaction controllers |
| Execute | 16/16 samples passed (10 HTTP requests and 6 transaction samples) |
| Edit | Two users reduced to one; revision advanced from 2 to 3 |
| Reject stale operation | Obsolete second property update returned `stale_revision`, no change made |
| Save | Native JMX saved; revision 4 and clean state |
| Native CLI round trip | 8/8 JTL samples including transactions, native report Total 5 HTTP requests / 0 errors |

![Native JMeter test tree excerpt, rendered from actual MCP output](../media/mcp-tree.png)

![Actual stale revision error, rendered from the transcript](../media/mcp-stale-guard.png)

![Apache JMeter's actual browser-rendered dashboard](../media/jmeter-native-dashboard.png)

![Native report statistics table](../media/jmeter-native-statistics.png)

These are small, localhost business-validation fixtures, **not performance benchmarks**. In this report the Total row excludes aggregate transaction samples; individual transaction rows remain visible. See [full dashboard screenshot](../media/jmeter-native-dashboard-full.png), [recorded event data](../media/demo-events-v0.5.json), and [native report statistics](../media/demo-native-statistics-v0.5.json).

## Reproduce the demo

Follow the [README setup](../../README.md) to install the verified JMeter and Feather Wand dependencies and compile the extension. Run the local-only demo from the repository root:

```sh
bash scripts/build.sh
python3 examples/demo.py --jmeter-home "$JMETER_HOME" \
  --feather-wand-jar "$FEATHER_WAND_JAR" \
  --output ./demo-output
```

The output directory must not already exist. The script prints the actual steps, records sanitized event summaries, and produces a native HTML report in `demo-output/report/index.html`. Test credentials and bearer tokens are not shown. It uses the synthetic local API and a temporary plan, not your installed production test plans or a remote site.

To regenerate the demonstration media on Linux, install Pillow, Playwright, FFmpeg, DejaVu fonts and a verified Chrome for Testing/headless Chromium executable. The renderer only uses the generated local report:

```sh
python3 examples/demo_media.py --run ./demo-output \
  --chrome /absolute/path/to/chrome-headless-shell \
  --output ./demo-media
```

The same tool can regenerate the transcript cards, screenshots and silent MP4 from a new actual run. It will fail if the complete demo results are missing. `examples/demo.py` itself does not require Pillow, Playwright or FFmpeg; they are only for documentation media.
