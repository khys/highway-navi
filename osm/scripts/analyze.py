#!/usr/bin/env python3
"""Analyze extract.json: coverage stats + compact graph size estimates."""
import json, math, collections, gzip, struct, re, sys

data = json.load(open(sys.argv[1] if len(sys.argv) > 1 else "data/extract.json"))
ways = data["ways"]; coords = {int(k): v for k, v in data["coords"].items()}
rels = data["relations"]

def hav(a, b):
    R = 6371000.0
    la1, lo1 = map(math.radians, a); la2, lo2 = map(math.radians, b)
    d = math.sin((la2-la1)/2)**2 + math.cos(la1)*math.cos(la2)*math.sin((lo2-lo1)/2)**2
    return 2*R*math.asin(math.sqrt(d))

def way_len(w):
    pts = [coords[n] for n in w["nodes"] if n in coords]
    return sum(hav(pts[i], pts[i+1]) for i in range(len(pts)-1))

print("=== ways by highway type ===")
by_hw = collections.defaultdict(lambda: [0, 0.0, 0])  # count, length km, node refs
for w in ways.values():
    e = by_hw[w["hw"]]; e[0] += 1; e[1] += way_len(w)/1000; e[2] += len(w["nodes"])
for hw, (c, km, nr) in sorted(by_hw.items()):
    print(f"{hw}: ways={c} length={km:.0f}km node_refs={nr}")

print("\n=== name/ref/relation coverage (motorway+motorway_link) ===")
for hws in [("motorway",), ("motorway_link",), ("motorway", "motorway_link"), ("trunk",), ("trunk_link",)]:
    sel = [w for w in ways.values() if w["hw"] in hws]
    if not sel: continue
    tot_km = sum(way_len(w) for w in sel)/1000
    def rate(pred):
        c = sum(1 for w in sel if pred(w))
        km = sum(way_len(w) for w in sel if pred(w))/1000
        return f"{c}/{len(sel)}={c/len(sel)*100:.1f}% (len {km/tot_km*100:.1f}%)" if tot_km else "-"
    print("+".join(hws), f"ways={len(sel)} km={tot_km:.0f}")
    print("  ref   :", rate(lambda w: bool(w["ref"])))
    print("  name  :", rate(lambda w: bool(w["name"])))
    print("  in rel:", rate(lambda w: bool(w["rels"])))
    print("  ref|name|rel:", rate(lambda w: bool(w["ref"] or w["name"] or w["rels"])))
    print("  maxspeed:", rate(lambda w: bool(w["maxspeed"])))
    print("  oneway tag:", rate(lambda w: bool(w["oneway"])))

print("\n=== trunk: expressway-like? ===")
trunk = [w for w in ways.values() if w["hw"] in ("trunk", "trunk_link")]
def exp_like(w):
    return ("高速" in w["name"] or "自動車道" in w["name"] or
            any(rels.get(str(r), {}).get("network", "") == "JP:E" or "高速" in rels.get(str(r), {}).get("network", "") for r in w["rels"]))
print(f"trunk+trunk_link ways={len(trunk)} expressway-like={sum(1 for w in trunk if exp_like(w))}")
names = collections.Counter(w["name"] for w in trunk if w["name"])
print("top trunk names:", names.most_common(15))

print("\n=== relations kept ===")
print("count:", len(rels))
by_net = collections.Counter(r["network"] for r in rels.values())
print("by network:", by_net.most_common(20))
for pat in [r"^C1$", r"^C2$", r"^5$", r"^E1$", r"^E\d+$"]:
    hit = [(r["ref"], r["name"], r["network"], len(r["members"])) for r in rels.values() if re.match(pat, r["ref"])]
    print(f"ref {pat}: {len(hit)} relations", hit[:8])
shuto = [(r["ref"], r["name"], len(r["members"])) for r in rels.values() if "首都高速" in r["network"]]
print("首都高速道路 network relations:", len(shuto))
for s in sorted(shuto): print("  ", s)

print("\n=== SA/PA (highway=services) ===")
sw = data["services_ways"]; sn = data["services_nodes"]
print(f"services ways(polygons)={len(sw)} nodes={len(sn)} total={len(sw)+len(sn)}")
all_svc = [(s["name"],) for s in sw] + [(s["name"],) for s in sn]
named = [n for (n,) in all_svc if n]
print(f"named: {len(named)}/{len(all_svc)} = {len(named)/len(all_svc)*100:.1f}%")
updown = [n for n in named if ("上り" in n or "下り" in n or "上線" in n or "下線" in n)]
print(f"上り/下り in name: {len(updown)}/{len(named)} = {len(updown)/len(named)*100:.1f}% of named")
sa = [n for n in named if "サービスエリア" in n or re.search(r"\bSA\b|SA[（(上・下）)]|SA$", n)]
pa = [n for n in named if "パーキングエリア" in n or re.search(r"\bPA\b|PA[（(上・下）)]|PA$", n)]
print(f"name suggests SA: {len(sa)}, PA: {len(pa)}, neither: {len(named)-len(set(sa)|set(pa))}")
print("sample names:", named[:15])
print("unnamed sample count:", len(all_svc)-len(named))

print("\n=== JCT/IC (motorway_junction nodes) ===")
j = data["junctions"]
jn = [x for x in j if x["name"]]
print(f"junction nodes={len(j)} named={len(jn)} ({len(jn)/len(j)*100:.1f}%) ref={sum(1 for x in j if x['ref'])} exit_to={sum(1 for x in j if x['exit_to'])}")
# dedupe: same name within ~1.5km grid cluster (rough)
cells = collections.defaultdict(list)
for x in jn:
    cells[(x["name"], round(x["lat"]/0.015), round(x["lon"]/0.015))].append(x)
print(f"named deduped by (name, ~1.5km cell): {len(cells)}")
print("sample:", [(x["name"], x["ref"]) for x in jn[:15]])
ic = [x for x in jn if "インターチェンジ" in x["name"] or x["name"].endswith("IC")]
jct = [x for x in jn if "ジャンクション" in x["name"] or x["name"].endswith("JCT")]
print(f"name suggests IC: {len(ic)}, JCT: {len(jct)}")

print("\n=== graph size estimates (motorway+motorway_link only) ===")
sel = {wid: w for wid, w in ways.items() if w["hw"] in ("motorway", "motorway_link")}
node_ids = sorted({n for w in sel.values() for n in w["nodes"] if n in coords})
idx = {n: i for i, n in enumerate(node_ids)}
print(f"graph nodes (all shape points): {len(node_ids)}")
seg = 0; directed = 0
for w in sel.values():
    ns = [n for n in w["nodes"] if n in coords]
    seg += max(0, len(ns)-1)
    directed += max(0, len(ns)-1) * (1 if w["oneway"] in ("yes", "-1") else 2)
print(f"segments={seg} directed edges (oneway respected)={directed}")

# binary: coords int32 lat/lon x1e6 sorted by id, delta varint would shrink more; raw first
raw_coords = b"".join(struct.pack("<ii", int(round(coords[n][0]*1e6)), int(round(coords[n][1]*1e6))) for n in node_ids)
print(f"coords raw int32x2: {len(raw_coords)/1e6:.2f} MB, gzip: {len(gzip.compress(raw_coords,9))/1e6:.2f} MB")
# delta-encoded coords (zigzag varint) in id order
def varint(v):
    out = bytearray()
    v = (v << 1) ^ (v >> 63) if v < 0 else v << 1
    while True:
        b = v & 0x7f; v >>= 7
        if v: out.append(b | 0x80)
        else: out.append(b); break
    return bytes(out)
prev = (0, 0); blob = bytearray()
for n in node_ids:
    la, lo = int(round(coords[n][0]*1e6)), int(round(coords[n][1]*1e6))
    blob += varint(la-prev[0]) + varint(lo-prev[1]); prev = (la, lo)
print(f"coords delta-varint: {len(blob)/1e6:.2f} MB, gzip: {len(gzip.compress(bytes(blob),9))/1e6:.2f} MB")
# way node sequences as delta varint of indices
blob2 = bytearray()
for w in sel.values():
    ns = [idx[n] for n in w["nodes"] if n in coords]
    blob2 += varint(len(ns))
    p = 0
    for i in ns:
        blob2 += varint(i-p); p = i
print(f"way node seqs delta-varint: {len(blob2)/1e6:.2f} MB, gzip: {len(gzip.compress(bytes(blob2),9))/1e6:.2f} MB")
# minimal JSON
mini = {"n": [[coords[n][0], coords[n][1]] for n in node_ids],
        "w": [[idx[n] for n in w["nodes"] if n in coords] for w in sel.values()]}
jb = json.dumps(mini, separators=(",", ":")).encode()
print(f"minimal JSON: {len(jb)/1e6:.2f} MB, gzip: {len(gzip.compress(jb,9))/1e6:.2f} MB")
print(f"binary total (coords dv + seqs dv) gzip-ish: {(len(gzip.compress(bytes(blob),9))+len(gzip.compress(bytes(blob2),9)))/1e6:.2f} MB (tags/names excluded)")

# routing-only graph: collapse degree-2 chains
deg = collections.Counter()
adj = collections.defaultdict(list)
for wid, w in sel.items():
    ns = [n for n in w["nodes"] if n in coords]
    for a, b in zip(ns, ns[1:]):
        adj[a].append((b, wid)); adj[b].append((a, wid))
        deg[a] += 1; deg[b] += 1
branch = [n for n in node_ids if deg[n] != 2]
print(f"branch/end nodes (degree!=2): {len(branch)}")
