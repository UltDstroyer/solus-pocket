"""Check pinned OSS dependencies; only public identifiers are sent to OSV."""
import json
import sys
import urllib.request

dependencies = [
    ("llama.cpp b7400", {"commit": "0759b09c90f9e1bb8beebe74882b9f094b91f7bb"}),
    ("whisper.cpp v1.8.2", {"commit": "4979e04f5dcaccb36057e059bbaed8a2f5288315"}),
    ("ECJ 3.38.0", {
        "package": {"name": "org.eclipse.jdt:ecj", "ecosystem": "Maven"},
        "version": "3.38.0",
    }),
]
found = False
for name, query in dependencies:
    request = urllib.request.Request(
        "https://api.osv.dev/v1/query",
        data=json.dumps(query).encode(),
        headers={"Content-Type": "application/json"},
    )
    with urllib.request.urlopen(request, timeout=45) as response:
        result = json.load(response)
    if not isinstance(result, dict) or "next_page_token" in result:
        raise RuntimeError(f"Unexpected or incomplete OSV response for {name}")
    active = [item["id"] for item in result.get("vulns", []) if not item.get("withdrawn")]
    print(f"{name}: {', '.join(active) if active else 'no matching advisories'}")
    found |= bool(active)

sys.exit(1 if found else 0)
