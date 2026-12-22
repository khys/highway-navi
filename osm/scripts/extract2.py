#!/usr/bin/env python3
"""Extract expressway network using C++-side filtering (fast)."""
import json, sys, collections, re
import osmium
from osmium.filter import TagFilter

PBF = sys.argv[1] if len(sys.argv) > 1 else "data/japan-latest.osm.pbf"
OUT = sys.argv[2] if len(sys.argv) > 2 else "data/extract.json"
HIGHWAYS = {"motorway", "motorway_link", "trunk", "trunk_link"}

# Pass A: route relations
rels = {}
network_counter = collections.Counter()
route_counter = collections.Counter()
fp = osmium.FileProcessor(PBF, osmium.osm.RELATION).with_filter(TagFilter(("type", "route")))
for r in fp:
    t = r.tags
    route = t.get("route", ""); network = t.get("network", "")
    route_counter[route] += 1
    if route == "road":
        network_counter[network] += 1
    keep = False
    if route == "road":
        if network == "JP:E" or "高速" in network:
            keep = True
        elif re.match(r"^E\d", t.get("ref", "")):
            keep = True
        elif re.match(r"^[A-Z]?\d+$", t.get("ref", "")) and ("高速" in t.get("name", "") or "自動車道" in t.get("name", "")):
            keep = True
    if keep:
        rels[r.id] = {"name": t.get("name", ""), "ref": t.get("ref", ""),
                      "network": network,
                      "members": [m.ref for m in r.members if m.type == "w"]}
print("route relations by route=:", dict(route_counter), flush=True)
print("road networks top30:", network_counter.most_common(30), flush=True)
print("kept relations:", len(rels), flush=True)
way_to_rels = collections.defaultdict(list)
for rid, rel in rels.items():
    for wid in rel["members"]:
        way_to_rels[wid].append(rid)
print("ways in kept relations:", len(way_to_rels), flush=True)

# Pass B: ways + junction/services nodes, with locations
ways = {}; services_ways = []; junctions = []; services_nodes = []
coords = {}
hw_counter = collections.Counter()
filt = TagFilter(*[("highway", h) for h in
                   ["motorway", "motorway_link", "trunk", "trunk_link", "services", "motorway_junction"]])
fp = osmium.FileProcessor(PBF).with_locations("sparse_file_array,data/nodecache").with_filter(filt)
for obj in fp:
    if obj.is_node():
        t = obj.tags; hw = t.get("highway", "")
        if hw == "motorway_junction":
            junctions.append({"id": obj.id, "name": t.get("name", ""), "ref": t.get("ref", ""),
                              "exit_to": t.get("exit_to", ""),
                              "lat": obj.location.lat, "lon": obj.location.lon})
        elif hw == "services":
            services_nodes.append({"id": obj.id, "name": t.get("name", ""),
                                   "lat": obj.location.lat, "lon": obj.location.lon})
    elif obj.is_way():
        t = obj.tags; hw = t.get("highway", "")
        nodes = []
        for n in obj.nodes:
            nodes.append(n.ref)
            if n.location.valid():
                coords[n.ref] = [round(n.location.lat, 6), round(n.location.lon, 6)]
        if hw in HIGHWAYS:
            hw_counter[hw] += 1
            ways[obj.id] = {"hw": hw, "name": t.get("name", ""), "ref": t.get("ref", ""),
                            "oneway": t.get("oneway", ""), "junction": t.get("junction", ""),
                            "maxspeed": t.get("maxspeed", ""), "nodes": nodes,
                            "rels": way_to_rels.get(obj.id, [])}
        elif hw == "services":
            services_ways.append({"id": obj.id, "name": t.get("name", ""), "nodes": nodes,
                                  "tags": {k: v for k, v in t if k in ("operator", "brand", "amenity")}})
print("highway ways:", dict(hw_counter), flush=True)
print("services ways:", len(services_ways), "services nodes:", len(services_nodes), flush=True)
print("junction nodes:", len(junctions), flush=True)
print("coords:", len(coords), flush=True)

data = {"relations": {str(k): v for k, v in rels.items()},
        "ways": {str(k): v for k, v in ways.items()},
        "services_ways": services_ways, "services_nodes": services_nodes,
        "junctions": junctions,
        "coords": {str(k): v for k, v in coords.items()}}
with open(OUT, "w") as f:
    json.dump(data, f, ensure_ascii=False)
print("wrote", OUT, flush=True)
