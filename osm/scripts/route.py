#!/usr/bin/env python3
"""Sample Dijkstra routing on extracted motorway graph."""
import json, math, collections, heapq, sys

data = json.load(open(sys.argv[1] if len(sys.argv) > 1 else "data/extract.json"))
ways = data["ways"]; coords = {int(k): v for k, v in data["coords"].items()}
rels = data["relations"]

def hav(a, b):
    R = 6371000.0
    la1, lo1 = map(math.radians, a); la2, lo2 = map(math.radians, b)
    d = math.sin((la2-la1)/2)**2 + math.cos(la1)*math.cos(la2)*math.sin((lo2-lo1)/2)**2
    return 2*R*math.asin(math.sqrt(d))

sel = {wid: w for wid, w in ways.items() if w["hw"] in ("motorway", "motorway_link")}
adj = collections.defaultdict(list)
for wid, w in sel.items():
    ns = [n for n in w["nodes"] if n in coords]
    pairs = list(zip(ns, ns[1:]))
    if w["oneway"] == "-1":
        pairs = [(b, a) for a, b in pairs]
    elif w["oneway"] != "yes":
        pairs = pairs + [(b, a) for a, b in pairs]
    for a, b in pairs:
        adj[a].append((b, hav(coords[a], coords[b]), wid))

def snap(lat, lon):
    best, bd = None, 1e18
    for n, c in coords.items():
        if n not in adj: continue
        d = hav((lat, lon), c)
        if d < bd: bd, best = d, n
    return best, bd

def dijkstra(src, dst):
    dist = {src: 0.0}; prev = {}
    pq = [(0.0, src)]
    while pq:
        d, u = heapq.heappop(pq)
        if d > dist.get(u, 1e18): continue
        if u == dst: break
        for v, wlen, wid in adj[u]:
            nd = d + wlen
            if nd < dist.get(v, 1e18):
                dist[v] = nd; prev[v] = (u, wid, wlen)
                heapq.heappush(pq, (nd, v))
    if dst not in dist: return None
    path = []; u = dst
    while u != src:
        p, wid, wlen = prev[u]
        path.append((p, u, wid, wlen)); u = p
    return list(reversed(path)), dist[dst]

def label(wid):
    w = sel[wid]
    for r in w["rels"]:
        rel = rels.get(str(r), {})
        if rel.get("name") or rel.get("ref"):
            return f"{rel.get('name','')}({rel.get('ref','')})" if rel.get("ref") else rel.get("name", "")
    if w["ref"] or w["name"]:
        return f"{w['name']}({w['ref']})" if w["ref"] else w["name"]
    return f"[{w['hw']}]"

# 大鳥居付近(羽田線入口想定) -> 大橋JCT付近(C2) -> 板橋JCT付近(5号) -> 関越道・大泉JCT以遠
points = [
    ("羽田入口付近(大鳥居近傍)", 35.553657, 139.746147),
    ("高坂SA付近(関越道)", 35.98615, 139.38468),
]
snapped = []
for name, la, lo in points:
    n, d = snap(la, lo)
    snapped.append(n)
    print(f"snap {name}: node={n} at {coords[n]} dist={d:.0f}m")

full = []
total = 0.0
for i in range(len(snapped)-1):
    res = dijkstra(snapped[i], snapped[i+1])
    if not res:
        print(f"leg {i}: NO ROUTE"); sys.exit(1)
    path, d = res
    print(f"leg {points[i][0]} -> {points[i+1][0]}: {d/1000:.1f} km, {len(path)} segments")
    full += path; total += d
print(f"TOTAL {total/1000:.1f} km")

print("\n=== route-name sequence (smoothed) ===")
seq = []
for a, b, wid, wlen in full:
    lab = label(wid)
    if seq and seq[-1][0] == lab:
        seq[-1][1] += wlen
    else:
        seq.append([lab, wlen])
for lab, d in seq:
    print(f"  {lab or '(無名)'}: {d/1000:.2f} km")

route_nodes = [full[0][0]] + [b for _, b, _, _ in full]
cum = [0.0]
for _, _, _, wlen in full:
    cum.append(cum[-1] + wlen)

print("\n=== junctions near route (<400m from a route node) ===")
seen = set()
for j in data["junctions"]:
    if not j["name"]: continue
    for rn, c in zip(route_nodes, cum):
        if hav((j["lat"], j["lon"]), coords[rn]) < 400:
            key = (j["name"], round(c/2000))
            if key not in seen:
                seen.add(key)
                print(f"  {c/1000:6.1f} km  {j['name']} ref={j['ref']}")
            break

print("\n=== SA/PA near route (<600m) ===")
def centroid(nodes):
    pts = [coords[n] for n in nodes if n in coords]
    if not pts: return None
    return (sum(p[0] for p in pts)/len(pts), sum(p[1] for p in pts)/len(pts))
svc = [(s["name"], centroid(s["nodes"])) for s in data["services_ways"]]
svc += [(s["name"], (s["lat"], s["lon"])) for s in data["services_nodes"]]
for name, cpt in svc:
    if not cpt: continue
    for rn, c in zip(route_nodes, cum):
        if hav(cpt, coords[rn]) < 600:
            print(f"  {c/1000:6.1f} km  {name or '(無名services)'}")
            break
