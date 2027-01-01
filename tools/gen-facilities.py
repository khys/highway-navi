#!/usr/bin/env python3
"""Generate Facilities.java from OSM + Overture facility-coverage data.

Inputs:
  ~/workspace/highway-navi/data/facility-coverage.json
      (OSM; produced by ~/workspace/highway-navi/scripts/facility_coverage.py;
       see ~/workspace/highway-navi/osm-facility-coverage-report.md)
  ~/workspace/highway-navi/data/overture-facility-coverage.json
      (Overture Maps Places; produced by
       ~/workspace/highway-navi/scripts/overture_facility_coverage.py;
       see ~/workspace/highway-navi/overture-facility-coverage-report.md)
Output: app/src/main/java/io/github/khys/highwaynavi/Facilities.java

Regeneration (from a fresh checkout of both repos):
  1. Re-run the two coverage scripts above to refresh the JSON inputs
     (OSM: Geofabrik Japan PBF; Overture: monthly Places release).
  2. python3 tools/gen-facilities.py

Only SA/PA on the built-in sample routes are embedded. A category is
listed when EITHER source has it registered (OR union). Labels are
positive-only: absence of a label does NOT mean the facility does not
exist (union coverage measured 2026-12-27: food 88.3% of SA / 46.1%
of PA, toilets 61.1% / 56.9%).

Shop names (detail screen) come from OSM only: Overture names for the
same SA/PA contain opposite-direction contamination and many spelling
variants of the same shop (checked 2027-01-01), which would mislead
more than help. OSM names are sparser but cleaner. Positive-only
applies here too: an unlisted shop may still exist.

Attribution: © OpenStreetMap contributors (ODbL); Overture Maps
Foundation Places data under CDLA Permissive 2.0 / Apache 2.0
(Foursquare) / CC0-1.0 (AllThePlaces) depending on source. License
texts ship in app/src/main/res/raw/licenses.txt.
"""
import json
import pathlib
import sys

DATA = pathlib.Path.home() / "workspace/highway-navi/data"
OSM_SRC = DATA / "facility-coverage.json"
OVERTURE_SRC = DATA / "overture-facility-coverage.json"
OUT = (pathlib.Path(__file__).resolve().parent.parent
       / "app/src/main/java/io/github/khys/highwaynavi/Facilities.java")

# Sample-route SA/PA point names (SampleRoutes.java) -> name in coverage data.
# 高坂SA has no direction suffix in the coverage data.
POINTS = {
    "三芳PA（下り）": "三芳PA (下り)",
    "高坂SA（下り）": "高坂SA",
    "海老名SA（下り）": "海老名SA (下り)",
    "中井PA（下り）": "中井PA (下り)",
    "足柄SA（下り）": "足柄SA (下り)",
    "駿河湾沼津SA（下り）": "駿河湾沼津SA (下り)",
}

# Display order = priority order. Parking is near-universal, skip it.
# Vending machines are not a planning signal, skip them too.
LABELS = [
    ("food", "食事"),
    ("fuel", "給油"),
    ("charging", "充電"),
    ("convenience", "コンビニ"),
    ("shop_other", "売店"),
    ("toilets", "トイレ"),
    ("atm_bank", "ATM"),
    ("shower", "シャワー"),
    ("lodging", "宿泊"),
]

# Car list rows already carry distance + kind + route name, so cap the
# facility part at 7 items (lowest-priority categories drop off first).
MAX_LABELS = 7

# Categories whose registered names are worth showing as shop names.
SHOP_CATEGORIES = ("food", "convenience", "shop_other", "fuel")
# Generic / non-shop names that appear in OSM for these SA/PA.
SHOP_NAME_EXCLUDE = {"レストラン", "Nakai"}


def categories_by_name(path):
    data = json.loads(path.read_text(encoding="utf-8"))
    return ({s["name"]: {f[0] for f in s["facilities"]}
             for s in data["sas"]},
            {s["name"]: len(s["facilities"]) for s in data["sas"]},
            data.get("release"))


def shop_names_by_name(path):
    """OSM registered shop names per SA/PA, de-duplicated, source order."""
    data = json.loads(path.read_text(encoding="utf-8"))
    result = {}
    for s in data["sas"]:
        names = []
        for fac in s["facilities"]:
            cat, name = fac[0], fac[1].strip()
            if (cat in SHOP_CATEGORIES and name
                    and name not in SHOP_NAME_EXCLUDE
                    and name not in names):
                names.append(name)
        result[s["name"]] = names
    return result


def java_string(value):
    return '"' + value.replace("\\", "\\\\").replace('"', '\\"') + '"'


def main() -> int:
    osm_cats, osm_counts, _ = categories_by_name(OSM_SRC)
    ov_cats, ov_counts, release = categories_by_name(OVERTURE_SRC)
    osm_shops = shop_names_by_name(OSM_SRC)
    rows = []
    for point, name in POINTS.items():
        if name not in osm_cats and name not in ov_cats:
            print(f"WARNING: {name} not in coverage data", file=sys.stderr)
            continue
        cats = osm_cats.get(name, set()) | ov_cats.get(name, set())
        shown = [jp for key, jp in LABELS if key in cats][:MAX_LABELS]
        label = "・".join(shown)
        shops = osm_shops.get(name, [])
        rows.append((point, label, shops))
        print(point, "->", label or "(none)",
              f"(OSM {osm_counts.get(name, 0)} POIs,"
              f" Overture {ov_counts.get(name, 0)} POIs,"
              f" OSM shop names {len(shops)})")

    lines = [
        "package io.github.khys.highwaynavi;",
        "",
        "import java.util.HashMap;",
        "import java.util.Map;",
        "",
        "/**",
        " * Facility labels for sample-route SA/PA, generated by",
        " * tools/gen-facilities.py from OSM + Overture Maps Places data",
        f" * (union; Overture release {release}, measured 2026-12-27).",
        " * Positive-only: a category appears only when a source has it",
        " * registered; no label does NOT mean no facility. Shop names",
        " * are OSM-registered only (Overture names carry opposite-",
        " * direction contamination and spelling variants); an unlisted",
        " * shop may still exist.",
        " * © OpenStreetMap contributors (ODbL); Overture Maps Foundation",
        " * (CDLA Permissive 2.0 / Apache 2.0 / CC0-1.0 by source).",
        " * License texts: res/raw/licenses.txt.",
        " */",
        "public final class Facilities {",
        "    private Facilities() {",
        "    }",
        "",
        "    private static final Map<String, String> BY_POINT = new HashMap<>();",
        "    private static final Map<String, String[]> SHOPS_BY_POINT =",
        "            new HashMap<>();",
        "",
        "    static {",
    ]
    for point, label, shops in rows:
        if label:
            lines.append(f'        BY_POINT.put("{point}", "{label}");')
        if shops:
            joined = ", ".join(java_string(n) for n in shops)
            lines.append(f'        SHOPS_BY_POINT.put("{point}",'
                         f' new String[]{{{joined}}});')
    lines += [
        "    }",
        "",
        '    /** "食事・給油・充電" style label, or null when nothing registered. */',
        "    public static String labelFor(SampleRoutes.Point point) {",
        '        if (!point.kind.equals("SA") && !point.kind.equals("PA")) {',
        "            return null;",
        "        }",
        "        return BY_POINT.get(point.name);",
        "    }",
        "",
        "    /**",
        "     * First {@code maxItems} categories of the full label, for the car",
        "     * list where a 7-item label wrapped mid-word (DHU check",
        "     * 2026-12-27). The detail screens show the full label.",
        "     */",
        "    public static String topLabelFor(SampleRoutes.Point point,",
        "                                       int maxItems) {",
        "        String label = labelFor(point);",
        "        if (label == null) {",
        "            return null;",
        "        }",
        '        String[] items = label.split("・");',
        "        if (items.length <= maxItems) {",
        "            return label;",
        "        }",
        "        StringBuilder sb = new StringBuilder();",
        "        for (int i = 0; i < maxItems; i++) {",
        "            if (i > 0) {",
        '                sb.append("・");',
        "            }",
        "            sb.append(items[i]);",
        "        }",
        "        return sb.toString();",
        "    }",
        "",
        "    /** OSM-registered shop names, or an empty array when none. */",
        "    public static String[] shopsFor(SampleRoutes.Point point) {",
        '        if (!point.kind.equals("SA") && !point.kind.equals("PA")) {',
        "            return new String[0];",
        "        }",
        "        String[] shops = SHOPS_BY_POINT.get(point.name);",
        "        return shops == null ? new String[0] : shops.clone();",
        "    }",
        "",
        "    /**",
        '     * "店A、店B、ほか3件" style shop summary capped at {@code maxItems},',
        "     * for the car detail pane; null when no shop name is registered.",
        "     */",
        "    public static String shopsSummaryFor(SampleRoutes.Point point,",
        "                                         int maxItems) {",
        "        String[] shops = shopsFor(point);",
        "        if (shops.length == 0) {",
        "            return null;",
        "        }",
        "        int shown = Math.min(maxItems, shops.length);",
        "        StringBuilder sb = new StringBuilder();",
        "        for (int i = 0; i < shown; i++) {",
        "            if (i > 0) {",
        '                sb.append("、");',
        "            }",
        "            sb.append(shops[i]);",
        "        }",
        "        if (shops.length > shown) {",
        '            sb.append("、ほか").append(shops.length - shown).append("件");',
        "        }",
        "        return sb.toString();",
        "    }",
        "}",
        "",
    ]
    OUT.write_text("\n".join(lines), encoding="utf-8")
    print("wrote", OUT)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
