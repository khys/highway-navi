#!/usr/bin/env python3
import json, math, collections, re, gzip
d = json.load(open("data/extract.json"))
coords = {int(k): v for k, v in d["coords"].items()}
ways = d["ways"]

def hav(a, b):
    R = 6371000.0
    la1, lo1 = map(math.radians, a); la2, lo2 = map(math.radians, b)
    x = math.sin((la2-la1)/2)**2 + math.cos(la1)*math.cos(la2)*math.sin((lo2-lo1)/2)**2
    return 2*R*math.asin(math.sqrt(x))

# motorway node grid for proximity
grid = collections.defaultdict(list)
for w in ways.values():
    if w["hw"] not in ("motorway", "motorway_link"):
        continue
    for n in w["nodes"]:
        if n in coords:
            c = coords[n]
            grid[(round(c[0]/0.01), round(c[1]/0.01))].append(c)

def near_motorway(pt, radius=1000):
    gy, gx = round(pt[0]/0.01), round(pt[1]/0.01)
    for dy in (-1, 0, 1):
        for dx in (-1, 0, 1):
            for c in grid.get((gy+dy, gx+dx), []):
                if hav(pt, c) < radius:
                    return True
    return False

svc = []
for s in d["services_ways"]:
    pts = [coords[n] for n in s["nodes"] if n in coords]
    if pts:
        svc.append((s["name"], (sum(p[0] for p in pts)/len(pts), sum(p[1] for p in pts)/len(pts))))
for s in d["services_nodes"]:
    svc.append((s["name"], (s["lat"], s["lon"])))
print("services total", len(svc))
cats = collections.Counter()
near = []
for name, pt in svc:
    is_near = near_motorway(pt)
    if is_near:
        near.append((name, pt))
    if "道の駅" in name: cats["道の駅"] += 1
    elif re.search(r"SA|サービスエリア", name): cats["SA系"] += 1
    elif re.search(r"PA|パーキング", name): cats["PA系"] += 1
    elif not name: cats["無名"] += 1
    else: cats["その他"] += 1
print("by name category:", dict(cats))
print("within 1km of motorway/link node:", len(near))
nc = collections.Counter()
for name, pt in near:
    if "道の駅" in name: nc["道の駅"] += 1
    elif re.search(r"SA|サービスエリア", name): nc["SA系"] += 1
    elif re.search(r"PA|パーキング", name): nc["PA系"] += 1
    elif not name: nc["無名"] += 1
    else: nc["その他"] += 1
print("near-motorway by category:", dict(nc))
sapa = [(n, p) for n, p in near if re.search(r"SA|PA|サービスエリア|パーキング", n) and "道の駅" not in n]
print("near + SA/PA name:", len(sapa))
ud = [n for n, p in sapa if ("上り" in n or "下り" in n)]
print(f"  上り/下り in name: {len(ud)}/{len(sapa)} = {len(ud)/len(sapa)*100:.1f}%")
print("  samples no-direction:", [n for n, p in sapa if "上り" not in n and "下り" not in n][:15])
print("  samples other-near:", [n for n, p in near if not re.search(r"SA|PA|サービスエリア|パーキング|道の駅", n)][:15])

# unique name/ref dictionary size for motorway ways
names = sorted({w["name"] for w in ways.values() if w["hw"] in ("motorway", "motorway_link") and w["name"]})
refs = sorted({w["ref"] for w in ways.values() if w["hw"] in ("motorway", "motorway_link") and w["ref"]})
blob = "\n".join(names + refs).encode()
print(f"unique way names={len(names)} refs={len(refs)} dict bytes={len(blob)} gzip={len(gzip.compress(blob,9))}")
jn = sorted({j["name"] for j in d["junctions"] if j["name"]})
blob2 = "\n".join(jn).encode()
print(f"unique junction names={len(jn)} bytes={len(blob2)} gzip={len(gzip.compress(blob2,9))}")
# motorway way name samples for 首都高
c1 = [w for w in ways.values() if w["ref"] == "C1"]
print("ways ref=C1:", len(c1), collections.Counter(w["name"] for w in c1).most_common(5))
c2 = [w for w in ways.values() if w["ref"] == "C2"]
print("ways ref=C2:", len(c2), collections.Counter(w["name"] for w in c2).most_common(5))
