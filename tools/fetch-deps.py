#!/usr/bin/env python3
"""Fetch Car App Library AARs/JARs and their transitive dependencies.

Gradle cannot reach Maven through this environment's proxy (Java's CONNECT
handling fails), so dependencies are resolved here with curl, which can.
Downloads land in libs/ (not committed); build-manual.sh consumes them.

Resolution is intentionally simple: breadth-first over POM compile/runtime
dependencies, newest version wins, test/provided/optional skipped.
Run: python3 tools/fetch-deps.py
"""
import os
import re
import subprocess
import sys
import xml.etree.ElementTree as ET

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..")
LIBS = os.path.join(ROOT, "libs")
REPOS = [
    "https://dl.google.com/dl/android/maven2",
    "https://repo.maven.apache.org/maven2",
]
# Car App Library 1.8.0 (latest stable); 1.4.0 hung at session start
# on the current Android Auto host (real-car ANR 2026-12-20).
ROOT_DEPS = [
    ("androidx.car.app", "app", "1.8.0"),
    ("androidx.car.app", "app-projected", "1.8.0"),
    # Modern transitive versions (2026-12-20): the library POM only
    # declares 2021-era minimums (core 1.7.0, activity 1.2.0,
    # lifecycle 2.3.x); official samples resolve much newer ones via
    # appcompat/material. Pin sample-era versions explicitly.
    ("androidx.core", "core", "1.15.0"),
    ("androidx.activity", "activity", "1.9.3"),
    ("androidx.lifecycle", "lifecycle-common", "2.8.7"),
    ("androidx.lifecycle", "lifecycle-runtime", "2.8.7"),
    ("androidx.lifecycle", "lifecycle-viewmodel", "2.8.7"),
    ("androidx.lifecycle", "lifecycle-livedata-core", "2.8.7"),
    ("androidx.savedstate", "savedstate", "1.2.1"),
    ("androidx.collection", "collection", "1.4.4"),
    ("androidx.concurrent", "concurrent-futures", "1.2.0"),
    ("androidx.tracing", "tracing", "1.2.0"),
]
# Superseded by lifecycle-common-jvm 2.8.7 (duplicate class otherwise);
# Gradle variant resolution would drop it, our POM walk cannot.
EXCLUDE = {("androidx.lifecycle", "lifecycle-common-java8")}
NS = {"m": "http://maven.apache.org/POM/4.0.0"}


def fetch(url):
    r = subprocess.run(["curl", "-sfL", url], capture_output=True)
    return r.stdout if r.returncode == 0 else None


def path_of(group, artifact, version, filename):
    return f"{group.replace('.', '/')}/{artifact}/{version}/{filename}"


def fetch_artifact_file(group, artifact, version, filename):
    for repo in REPOS:
        data = fetch(f"{repo}/{path_of(group, artifact, version, filename)}")
        if data:
            return data
    return None


def text(el, tag):
    child = el.find(f"m:{tag}", NS)
    return child.text.strip() if child is not None and child.text else None


def resolve_props(value, props):
    if value is None:
        return None
    def sub(m):
        return props.get(m.group(1), m.group(0))
    return re.sub(r"\$\{([^}]+)\}", sub, value)


def parse_pom(group, artifact, version, depth=0):
    """Return (packaging, [(g,a,v), ...]) for one artifact."""
    data = fetch_artifact_file(group, artifact, version,
                               f"{artifact}-{version}.pom")
    if data is None:
        raise SystemExit(f"POM not found: {group}:{artifact}:{version}")
    pom = ET.fromstring(data)

    props = {"project.groupId": group, "project.artifactId": artifact,
             "project.version": version, "pom.groupId": group,
             "pom.version": version}
    managed = {}

    parent = pom.find("m:parent", NS)
    if parent is not None and depth < 5:
        pg, pa, pv = text(parent, "groupId"), text(parent, "artifactId"), \
            text(parent, "version")
        _, _, parent_props, parent_managed = parse_pom_full(pg, pa, pv, depth + 1)
        props.update(parent_props)
        managed.update(parent_managed)

    props_el = pom.find("m:properties", NS)
    if props_el is not None:
        for child in props_el:
            tag = child.tag.split("}")[-1]
            if child.text:
                props[tag] = child.text.strip()

    dm = pom.find("m:dependencyManagement/m:dependencies", NS)
    if dm is not None:
        for dep in dm.findall("m:dependency", NS):
            g = resolve_props(text(dep, "groupId"), props)
            a = resolve_props(text(dep, "artifactId"), props)
            v = resolve_props(text(dep, "version"), props)
            scope = text(dep, "scope")
            if scope == "import" and text(dep, "type") == "pom" and v:
                _, _, _, imported = parse_pom_full(g, a, v, depth + 1)
                managed.update(imported)
            elif g and a and v:
                managed[(g, a)] = v

    packaging = text(pom, "packaging") or "jar"
    deps = []
    deps_el = pom.find("m:dependencies", NS)
    if deps_el is not None:
        for dep in deps_el.findall("m:dependency", NS):
            scope = text(dep, "scope") or "compile"
            if scope in ("test", "provided", "system"):
                continue
            if text(dep, "optional") == "true":
                continue
            g = resolve_props(text(dep, "groupId"), props)
            a = resolve_props(text(dep, "artifactId"), props)
            v = resolve_props(text(dep, "version"), props) or managed.get((g, a))
            if not (g and a and v):
                print(f"  skip unresolved dep {g}:{a}:{v}", file=sys.stderr)
                continue
            v = v.strip("[]")  # exact-version ranges like [1.7.0]
            deps.append((g, a, v))
    return packaging, deps, props, managed


def parse_pom_full(group, artifact, version, depth=0):
    return parse_pom(group, artifact, version, depth)


def version_key(v):
    parts = re.split(r"[.\-]", v)
    key = []
    for p in parts:
        key.append((0, int(p)) if p.isdigit() else (1, p))
    return key


def main():
    os.makedirs(LIBS, exist_ok=True)
    chosen = {}   # (g,a) -> version
    queue = list(ROOT_DEPS)
    packaging = {}
    while queue:
        g, a, v = queue.pop(0)
        if (g, a) in EXCLUDE:
            continue
        current = chosen.get((g, a))
        if current is not None and version_key(current) >= version_key(v):
            continue
        chosen[(g, a)] = v
        pkg, deps, _, _ = parse_pom(g, a, v)
        packaging[(g, a)] = pkg
        queue.extend(deps)

    manifest_lines = []
    for (g, a), v in sorted(chosen.items()):
        ext = "aar" if packaging[(g, a)] == "aar" else "jar"
        filename = f"{a}-{v}.{ext}"
        dest = os.path.join(LIBS, filename)
        if not os.path.exists(dest):
            data = fetch_artifact_file(g, a, v, filename)
            if data is None:
                raise SystemExit(f"download failed: {g}:{a}:{v} ({filename})")
            with open(dest, "wb") as f:
                f.write(data)
            print(f"fetched {g}:{a}:{v}")
        manifest_lines.append(f"{g}:{a}:{v} {filename}")
    with open(os.path.join(LIBS, "deps.txt"), "w") as f:
        f.write("\n".join(manifest_lines) + "\n")
    print(f"{len(chosen)} dependencies in libs/")


if __name__ == "__main__":
    main()
