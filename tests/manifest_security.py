from pathlib import Path
from xml.etree import ElementTree as ET
root = Path(__file__).resolve().parents[1] / "app/src/main"
a = "{http://schemas.android.com/apk/res/android}"
manifest = ET.parse(root / "AndroidManifest.xml").getroot()
app = manifest.find("application")
permissions = {p.get(a+"name") for p in manifest.findall("uses-permission")}
assert not permissions & {"android.permission.INTERNET", "android.permission.MANAGE_EXTERNAL_STORAGE", "android.permission.QUERY_ALL_PACKAGES"}
assert app.get(a+"allowBackup") == "false"
assert app.get(a+"usesCleartextTraffic") == "false"
assert app.get(a+"debuggable") == "false"
assert app.get(a+"dataExtractionRules") == "@xml/data_extraction_rules"
assert app.get(a+"fullBackupContent") == "@xml/backup_rules"
for component in list(app):
    if component.tag in {"activity","service","receiver","provider"} and component.get(a+"exported") == "true":
        assert (component.tag == "activity" and component.get(a+"name") == ".MainActivity") or (component.tag == "service" and component.get(a+"permission") == "android.permission.BIND_JOB_SERVICE")
rules = ET.parse(root/"res/xml/data_extraction_rules.xml").getroot()
for mode in ("cloud-backup","device-transfer"):
    assert {"root","file","database","sharedpref","external","device_root","device_file","device_database","device_sharedpref"} <= {x.get("domain") for x in rules.find(mode).findall("exclude") if x.get("path")=="."}
print("PASS: manifest security and backup policy")
