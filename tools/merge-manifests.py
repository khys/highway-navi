#!/usr/bin/env python3
"""Merge library AAR manifests into the app manifest (manual build).

Gradle's manifest merger is unavailable here, so this does the subset we
need: uses-permission, queries, and <application> children from each AAR,
deduplicated by (tag, android:name), tools:* attributes stripped,
${applicationId} substituted. App entries win on conflict.
Usage: merge-manifests.py APP_MANIFEST OUT_MANIFEST AAR...
"""
import copy
import sys
import xml.etree.ElementTree as ET
import zipfile

ANDROID = "http://schemas.android.com/apk/res/android"
TOOLS = "http://schemas.android.com/tools"
ET.register_namespace("android", ANDROID)
APP_ID = "io.github.khys.highwaynavi"


def clean(el):
    for key in list(el.attrib):
        if key.startswith(f"{{{TOOLS}}}"):
            del el.attrib[key]
        elif isinstance(el.attrib[key], str):
            el.attrib[key] = el.attrib[key].replace("${applicationId}", APP_ID)
    for child in el:
        clean(child)
    return el


def key_of(el):
    return (el.tag, el.attrib.get(f"{{{ANDROID}}}name", ""))


def main():
    app_path, out_path, aars = sys.argv[1], sys.argv[2], sys.argv[3:]
    tree = ET.parse(app_path)
    root = tree.getroot()
    app_el = root.find("application")

    seen_root = {key_of(el) for el in root}
    seen_app = {key_of(el) for el in app_el}

    for aar in aars:
        with zipfile.ZipFile(aar) as z:
            try:
                data = z.read("AndroidManifest.xml")
            except KeyError:
                continue
        lib = ET.fromstring(data)
        for el in lib:
            tag = el.tag
            if tag in ("uses-sdk", "uses-feature", "supports-screens"):
                continue
            if tag == "application":
                for child in el:
                    child = clean(copy.deepcopy(child))
                    if key_of(child) not in seen_app:
                        app_el.append(child)
                        seen_app.add(key_of(child))
            elif tag in ("uses-permission", "uses-permission-sdk-23", "queries",
                         "permission", "uses-library"):
                el = clean(copy.deepcopy(el))
                if tag == "queries":
                    # Queries merge by union of children; just append whole.
                    root.append(el)
                elif key_of(el) not in seen_root:
                    root.append(el)
                    seen_root.add(key_of(el))
    tree.write(out_path, encoding="utf-8", xml_declaration=True)
    print(f"merged manifest -> {out_path}")


if __name__ == "__main__":
    main()
