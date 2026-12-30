"""Generate the original satellite variants in public/models using standard-library Python."""

import json
import math
import struct
from pathlib import Path


MATERIALS = {
    "foil": ((0.86, 0.55, 0.16), 0.55, 0.35),
    "gold seam": ((0.37, 0.19, 0.05), 0.55, 0.5),
    "porcelain": ((0.89, 0.90, 0.86), 0.26, 0.63),
    "aluminum": ((0.57, 0.66, 0.72), 0.67, 0.37),
    "graphite": ((0.12, 0.16, 0.22), 0.48, 0.62),
    "cell": ((0.037, 0.15, 0.40), 0.34, 0.32),
    "cell alternate": ((0.061, 0.23, 0.51), 0.33, 0.38),
    "cell grid": ((0.42, 0.64, 0.81), 0.54, 0.44),
    "copper": ((0.62, 0.24, 0.078), 0.46, 0.46),
    "glass": ((0.065, 0.34, 0.39), 0.32, 0.22),
}


class Part:
    def __init__(self, name, origin=(0, 0, 0)):
        self.name = name
        self.origin = origin
        self.meshes = {}

    def face(self, material, *vertices):
        positions, normals, indices = self.meshes.setdefault(material, ([], [], []))
        u = [b - a for a, b in zip(vertices[0], vertices[1])]
        v = [b - a for a, b in zip(vertices[0], vertices[2])]
        normal = [u[1] * v[2] - u[2] * v[1], u[2] * v[0] - u[0] * v[2], u[0] * v[1] - u[1] * v[0]]
        length = math.sqrt(sum(component * component for component in normal))
        if not length:
            return
        index = len(positions)
        positions.extend(vertices)
        normals.extend([tuple(axis / length for axis in normal)] * len(vertices))
        for i in range(1, len(vertices) - 1):
            indices.extend([index, index + i, index + i + 1])

    def box(self, material, center, size):
        x, y, z = center
        a, b, c = (dimension / 2 for dimension in size)
        points = [
            (x-a, y-b, z-c), (x+a, y-b, z-c), (x+a, y+b, z-c), (x-a, y+b, z-c),
            (x-a, y-b, z+c), (x+a, y-b, z+c), (x+a, y+b, z+c), (x-a, y+b, z+c),
        ]
        for indices in [(3, 2, 1, 0), (4, 5, 6, 7), (0, 1, 5, 4), (3, 7, 6, 2), (0, 4, 7, 3), (1, 2, 6, 5)]:
            self.face(material, *(points[i] for i in indices))

    def revolve(self, material, center, profile, segments=24):
        x, y, z = center
        rings = [[(x + r * math.cos(t), y + r * math.sin(t), z + h)
                  for t in (index * 2 * math.pi / segments for index in range(segments))]
                 for r, h in profile]
        for bottom, top in zip(rings, rings[1:]):
            for i in range(segments):
                j = (i + 1) % segments
                if bottom[i] == bottom[j]:
                    self.face(material, bottom[i], top[j], top[i])
                elif top[i] == top[j]:
                    self.face(material, bottom[i], bottom[j], top[i])
                else:
                    self.face(material, bottom[i], bottom[j], top[j], top[i])

    def cylinder(self, material, center, radius, depth, segments=24):
        self.revolve(material, center, [(0, -depth/2), (radius, -depth/2), (radius, depth/2), (0, depth/2)], segments)


def chassis(body, width, height, depth, material):
    body.box(material, (0, 0, 0), (width, height, depth))
    for x in (-width/2, width/2):
        for y in (-height/2, height/2):
            body.box("aluminum", (x, y, 0), (0.09, 0.09, depth + 0.09))
    for z in (-depth/2, depth/2):
        for y in (-height/2, height/2):
            body.box("graphite", (0, y, z), (width + 0.08, 0.085, 0.09))
    # Raised access plates, fasteners and the seams in the multilayer insulation.
    for x in (-width * 0.26, width * 0.26):
        body.box("gold seam" if material == "foil" else "graphite", (x, -height*0.29, depth/2), (width*0.36, height*0.26, 0.04))
        body.box(material, (x, -height*0.29, depth/2 + 0.025), (width*0.32, height*0.22, 0.045))
        for dx in (-width*0.132, width*0.132):
            body.cylinder("aluminum", (x + dx, -height*0.29, depth/2 + 0.05), 0.028, 0.02, 10)
    body.box("graphite", (0, 0, -depth/2-0.018), (width*0.66, height*0.68, 0.04))
    for i in range(7):
        body.box("aluminum", ((i-3)*width*0.083, 0, -depth/2-0.046), (width*0.052, height*0.59, 0.038))
    for y in (-height*0.33, height*0.33):
        body.box("copper", (0, y, -depth/2-0.044), (width*0.59, 0.03, 0.046))


def solar_wings(hinge, height, span, rows, columns):
    parts = []
    for side, name in [(-1, "SolarWingLeft"), (1, "SolarWingRight")]:
        panel = Part(name, (side * hinge, 0, 0))
        panel.box("aluminum", (side*0.16, 0, 0), (0.44, height*0.28, 0.15))
        panel.box("graphite", (side*(0.34 + span/2), 0, 0), (span, height, 0.085))
        dx, dy = (span - 0.08) / columns, (height - 0.08) / rows
        for c in range(columns):
            for r in range(rows):
                x = side*(0.38 + (c + 0.5)*dx)
                y = -height/2 + 0.04 + (r + 0.5)*dy
                panel.box("cell" if (c+r) % 3 else "cell alternate", (x, y, 0.052), (dx-0.019, dy-0.019, 0.024))
                panel.box("cell grid", (x, y+dy*0.2, 0.065), (dx-0.032, 0.009, 0.003))
        for y in (-height/2, height/2):
            panel.box("aluminum", (side*(0.34+span/2), y, 0.01), (span, 0.033, 0.1))
        for c in range(4):
            panel.box("aluminum", (side*(0.40+span*0.29*c), 0, -0.048), (0.034, height*0.87, 0.019))
        panel.box("aluminum", (side*(0.34+span/2), 0, -0.05), (span*0.96, 0.024, 0.023))
        parts.append(panel)
    return parts


def lens(body, center, size):
    body.cylinder("graphite", center, size, 0.31)
    x, y, z = center
    body.cylinder("aluminum", (x, y, z+0.17), size*0.91, 0.05)
    body.cylinder("graphite", (x, y, z+0.20), size*0.73, 0.05)
    body.cylinder("glass", (x, y, z+0.23), size*0.61, 0.04)


def dish(body, center, radius):
    depth = radius*0.42
    profile = [(radius*i/12, depth*(i/12)**2) for i in range(13)]
    body.revolve("porcelain", center, profile, 40)
    body.revolve("aluminum", center, [(radius*0.98, depth-0.015), (radius*1.015, depth+0.008)], 40)
    x, y, z = center
    body.cylinder("graphite", (x, y, z-0.12), radius*0.37, 0.24)
    body.cylinder("aluminum", (x, y, z+depth*0.63), radius*0.075, depth*1.2)
    body.cylinder("copper", (x, y, z+depth*1.27), radius*0.135, depth*0.2)


def observation():
    body = Part("OpticalBus")
    chassis(body, 1.43, 1.52, 1.04, "foil")
    lens(body, (0, 0.25, 0.69), 0.46)
    lens(body, (-0.50, 0.53, 0.62), 0.103)
    dish(body, (0.45, 0.82, 0.47), 0.29)
    return [body, *solar_wings(0.72, 0.86, 2.0, 5, 10)]


def communications():
    body = Part("RelayBus")
    chassis(body, 1.28, 1.75, 0.98, "porcelain")
    dish(body, (-0.13, 0.48, 0.79), 0.81)
    dish(body, (0.46, -0.61, 0.74), 0.42)
    body.box("foil", (0.29, -0.38, 0.53), (0.40, 0.40, 0.13))
    return [body, *solar_wings(0.64, 1.12, 2.24, 7, 10)]


def cubesat():
    body = Part("CubeSatFrame")
    chassis(body, 0.86, 1.44, 0.81, "graphite")
    for x in (-0.31, 0.31):
        body.box("copper", (x, 0, 0.43), (0.075, 1.37, 0.07))
        body.box("aluminum", (x, 0.92, -0.12), (0.03, 0.52, 0.03))
    for y in (-0.13, -0.37):
        body.box("cell alternate", (0, y, 0.44), (0.50, 0.17, 0.07))
    lens(body, (0, 0.40, 0.47), 0.24)
    return [body, *solar_wings(0.43, 0.52, 0.84, 3, 4)]


def servicer():
    body = Part("CylindricalBus")
    body.cylinder("aluminum", (0, 0, 0), 0.76, 1.42, 32)
    body.revolve("foil", (0, 0, 0), [(0.76, -0.55), (0.78, -0.51), (0.78, 0.40), (0.76, 0.45)], 32)
    body.revolve("porcelain", (0, 0, 0.65), [(0.72, 0), (0.52, 0.24), (0.52, 0.36), (0.38, 0.36)], 32)
    body.cylinder("graphite", (0, 0, 0.96), 0.38, 0.08)
    for i in range(8):
        a = i * math.pi/4
        body.cylinder("copper", (0.45*math.cos(a), 0.45*math.sin(a), 1.035), 0.036, 0.075, 10)
    for x in (-0.57, 0.57):
        body.cylinder("graphite", (x, -0.6, -0.53), 0.22, 0.43)
        body.revolve("aluminum", (x, -0.6, -0.74), [(0.27, -0.08), (0.20, 0.07)], 16)
    return [body, *solar_wings(0.75, 0.68, 1.6, 4, 8)]


def export_glb(parts, target):
    material_names = list(MATERIALS)
    gltf = {
        "asset": {"version": "2.0", "generator": "Satellite model generator"},
        "scene": 0, "scenes": [{"nodes": list(range(len(parts)))}],
        "nodes": [], "meshes": [], "bufferViews": [], "accessors": [],
        "materials": [{
            "name": name, "doubleSided": True, "pbrMetallicRoughness": {
                "baseColorFactor": [*rgb, 1], "metallicFactor": metal, "roughnessFactor": rough,
            },
        } for name, (rgb, metal, rough) in MATERIALS.items()],
    }
    blob = bytearray()

    def accessor(items, vector, bounds=False):
        while len(blob) % 4:
            blob.append(0)
        offset = len(blob)
        if vector:
            for point in items:
                blob.extend(struct.pack("<3f", *point))
        else:
            blob.extend(struct.pack("<%dI" % len(items), *items))
        gltf["bufferViews"].append({"buffer": 0, "byteOffset": offset, "byteLength": len(blob)-offset,
                                    "target": 34962 if vector else 34963})
        entry = {"bufferView": len(gltf["bufferViews"])-1, "componentType": 5126 if vector else 5125,
                 "count": len(items), "type": "VEC3" if vector else "SCALAR"}
        if bounds:
            entry.update(min=[min(axis) for axis in zip(*items)], max=[max(axis) for axis in zip(*items)])
        gltf["accessors"].append(entry)
        return len(gltf["accessors"])-1

    for part in parts:
        gltf["nodes"].append({"name": part.name, "mesh": len(gltf["meshes"]), "translation": part.origin})
        gltf["meshes"].append({"primitives": [{
            "attributes": {"POSITION": accessor(positions, True, True), "NORMAL": accessor(normals, True)},
            "indices": accessor(indices, False), "material": material_names.index(material),
        } for material, (positions, normals, indices) in part.meshes.items()]})
    gltf["buffers"] = [{"byteLength": len(blob)}]
    metadata = json.dumps(gltf, separators=(",", ":")).encode("utf-8")
    metadata += b" " * (-len(metadata) % 4)
    target.write_bytes(struct.pack("<4sII", b"glTF", 2, 28+len(metadata)+len(blob))
                       + struct.pack("<I4s", len(metadata), b"JSON") + metadata
                       + struct.pack("<I4s", len(blob), b"BIN\0") + blob)


if __name__ == "__main__":
    root = Path(__file__).resolve().parents[1] / "public" / "models"
    for name, build in [("earth-observation", observation), ("communications", communications),
                        ("cubesat", cubesat), ("orbital-servicer", servicer)]:
        export_glb(build(), root / (name + ".glb"))
