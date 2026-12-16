"""Print a compact summary of failing JUnit tests (CI helper)."""
import glob
import xml.etree.ElementTree as ET

for path in sorted(glob.glob("mathengine/build/test-results/test/*.xml")):
    try:
        root = ET.parse(path).getroot()
    except Exception:
        continue
    for case in root.iter("testcase"):
        for failure in case.findall("failure"):
            message = (failure.get("message") or "").replace("\n", " ")[:300]
            print(f"{case.get('classname')}.{case.get('name')} -> {message}")
