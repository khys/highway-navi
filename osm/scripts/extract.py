#!/usr/bin/env python3
"""Extract expressway network from Geofabrik Japan PBF and measure stats.

Outputs data/extract.json with ways/nodes/relations subset + stats printed.
"""
import json, sys, collections, re
import osmium

PBF = sys.argv[1] if len(sys.argv) > 1 else "data/japan-latest.osm.pbf"
OUT = sys.argv[2] if len(sys.argv) > 2 else "data/extract.json"

HIGHWAYS = {"motorway", "motorway_link", "trunk", "trunk_link"}

# ---- Pass 1: route relations ----
class RelHandler(osmium.SimpleHandler):
    def __init__(self):
        super().__init__()
        self.rels = {}          # rel_id -> {name, ref, network, members:[way_id]}
        self.network_counter = collections.Counter()
        self.route_counter = collections.Counter()
    def relation(self, r):
        t = r.tags
        if t.get("type") != "route":
            return
        route = t.get("route", "")
        network = t.get("network", "")
        self.route_counter[route] += 1
        if route == "road":
            self.network_counter[network] += 1
        # keep road routes that look like expressway / national expressway network
        keep = False
        if route == "road":
            if network == "JP:E" or "高速" in network:
                keep = True
            elif re.match(r"^E\d", t.get("ref", "")):
                keep = True
            elif re.match(r"^[A-Z]?\d+$", t.get("ref", "")) and ("高速" in t.get("name", "") or "自動車道" in t.get("name", "")):
                keep = True
        if keep:
            members = [m.ref for m in r.members if m.type == "w"]
            self.rels[r.id] = {
                "name": t.get("name", ""), "ref": t.get("ref", ""),
                "network": network, "members": members,
            }

rh = RelHandler()
rh.apply_file(PBF)
print("route relations by route=:", dict(rh.route_counter))
print("road route networks (top30):", rh.network_counter.most_common(30))
print("kept relations:", len(rh.rels))
way_to_rels = collections.defaultdict(list)
for rid, rel in rh.rels.items():
    for wid in rel["members"]:
        way_to_rels[wid].append(rid)
print("ways referenced by kept relations:", len(way_to_rels))

# ---- Pass 2: ways ----
class WayHandler(osmium.SimpleHandler):
    def __init__(self):
        super().__init__()
        self.ways = {}            # id -> dict
        self.services_ways = []
        self.hw_counter = collections.Counter()
        self.needed_nodes = set()
    def way(self, w):
        t = w.tags
        hw = t.get("highway", "")
        if hw in HIGHWAYS:
            self.hw_counter[hw] += 1
            nodes = [n.ref for n in w.nodes]
            self.ways[w.id] = {
                "hw": hw, "name": t.get("name", ""), "ref": t.get("ref", ""),
                "oneway": t.get("oneway", ""), "junction": t.get("junction", ""),
                "maxspeed": t.get("maxspeed", ""), "nodes": nodes,
                "rels": way_to_rels.get(w.id, []),
            }
            self.needed_nodes.update(nodes)
        elif hw == "services":
            nodes = [n.ref for n in w.nodes]
            self.services_ways.append({
                "id": w.id, "name": t.get("name", ""), "nodes": nodes,
                "tags": {k: v for k, v in t if k in ("operator", "brand", "fuel:diesel", "amenity")},
            })
            self.needed_nodes.update(nodes)

wh = WayHandler()
wh.apply_file(PBF)
print("highway ways:", dict(wh.hw_counter))
print("services ways:", len(wh.services_ways))
print("needed nodes:", len(wh.needed_nodes))

# ---- Pass 3: nodes ----
class NodeHandler(osmium.SimpleHandler):
    def __init__(self, needed):
        super().__init__()
        self.needed = needed
        self.coords = {}          # id -> [lat, lon]
        self.junctions = []       # motorway_junction nodes
        self.services_nodes = []
    def node(self, n):
        t = n.tags
        hw = t.get("highway", "")
        if hw == "motorway_junction":
            self.junctions.append({
                "id": n.id, "name": t.get("name", ""), "ref": t.get("ref", ""),
                "exit_to": t.get("exit_to", ""), "lat": n.location.lat, "lon": n.location.lon,
            })
        elif hw == "services":
            self.services_nodes.append({
                "id": n.id, "name": t.get("name", ""), "lat": n.location.lat, "lon": n.location.lon,
            })
        if n.id in self.needed:
            self.coords[n.id] = [round(n.location.lat, 6), round(n.location.lon, 6)]

nh = NodeHandler(wh.needed_nodes)
nh.apply_file(PBF)
print("coords collected:", len(nh.coords))
print("motorway_junction nodes:", len(nh.junctions))
print("services nodes:", len(nh.services_nodes))

data = {
    "relations": {str(k): v for k, v in rh.rels.items()},
    "ways": {str(k): v for k, v in wh.ways.items()},
    "services_ways": wh.services_ways,
    "services_nodes": nh.services_nodes,
    "junctions": nh.junctions,
    "coords": {str(k): v for k, v in nh.coords.items()},
}
with open(OUT, "w") as f:
    json.dump(data, f, ensure_ascii=False)
print("wrote", OUT)
