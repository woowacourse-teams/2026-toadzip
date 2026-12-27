"""Derive one map point inside every neighborhood from the VWorld legal boundary snapshot, without dependencies.

Usage: python3 scripts/regions/import_neighborhood_points.py /path/to/AL_D001_00_20261109.zip
Download: https://www.vworld.kr/dtmk/dtmk_ntads_s002.do?svcCde=NA&dsId=21 (전국 SHP 전체데이터)
"""
import csv
import hashlib
import io
import json
import math
from pathlib import Path
import re
import struct
import sys
import zipfile

ROOT = Path(__file__).resolve().parents[2]
TARGET = ROOT / 'backend/src/main/resources/region'
ACQUIRED_AT = '2026-12-27'
POLYGON = 5
# EPSG:5186 (GRS80, 중부원점). 원본 .prj의 수치가 이와 다르면 멈춘다.
PROJECTION = {'SPHEROID': 6378137.0, 'central_meridian': 127.0, 'latitude_of_origin': 38.0,
              'scale_factor': 1.0, 'false_easting': 200000.0, 'false_northing': 600000.0}
INVERSE_FLATTENING = 298.257222101


def read_layer(path):
    with zipfile.ZipFile(path) as outer:
        names = [name for name in outer.namelist() if name.endswith('(EMD).zip')]
        if len(names) != 1:
            raise ValueError(f'Unexpected ZIP: {path}')
        with zipfile.ZipFile(io.BytesIO(outer.read(names[0]))) as layer:
            return {name[-3:]: layer.read(name) for name in layer.namelist()}


def check_projection(prj):
    for name, expected in PROJECTION.items():
        pattern = r'SPHEROID\["[^"]+", *([\d.]+)' if name == 'SPHEROID' else rf'"{name}", *([\d.]+)'
        found = re.search(pattern, prj, re.I)
        if found is None or float(found.group(1)) != expected:
            raise ValueError(f'Unexpected projection {name}')
    if str(INVERSE_FLATTENING) not in prj:
        raise ValueError('Unexpected ellipsoid')


def read_codes(dbf):
    count, header_length, row_length = struct.unpack('<IHH', dbf[4:12])
    offset, fields, cursor = 1, {}, 32
    while dbf[cursor] != 0x0D:
        name = dbf[cursor:cursor + 11].split(b'\0')[0].decode('ascii')
        fields[name] = (offset, offset + dbf[cursor + 16])
        offset = fields[name][1]
        cursor += 32
    codes = []
    for index in range(count):
        row = dbf[header_length + index * row_length:header_length + (index + 1) * row_length]
        if row[:1] != b' ':
            raise ValueError(f'Deleted row: {index}')
        codes.append(row[slice(*fields['A1'])].decode('cp949').strip() + '00')
    return codes


def read_polygons(shp):
    cursor = 100
    while cursor < len(shp):
        length = struct.unpack('>I', shp[cursor + 4:cursor + 8])[0] * 2
        body = shp[cursor + 8:cursor + 8 + length]
        shape_type, part_count, point_count = struct.unpack('<i32xii', body[:44])
        if shape_type != POLYGON:
            raise ValueError(f'Unexpected shape type: {shape_type}')
        starts = [*struct.unpack(f'<{part_count}i', body[44:44 + part_count * 4]), point_count]
        values = struct.unpack(f'<{point_count * 2}d', body[44 + part_count * 4:44 + part_count * 4 + point_count * 16])
        points = list(zip(values[::2], values[1::2]))
        rings = [points[start:end] for start, end in zip(starts, starts[1:])]
        if any(len(ring) < 4 or ring[0] != ring[-1] for ring in rings) or not all(map(math.isfinite, values)):
            raise ValueError('Broken ring')
        yield rings
        cursor += 8 + length


def area_and_centroid(ring):
    """부호 있는 넓이와 무게중심. 큰 좌표끼리의 뺄셈 오차를 줄이려고 첫 점을 원점으로 삼는다."""
    x0, y0 = ring[0]
    doubled = cx = cy = 0.0
    for (xa, ya), (xb, yb) in zip(ring, ring[1:]):
        xa, ya, xb, yb = xa - x0, ya - y0, xb - x0, yb - y0
        cross = xa * yb - xb * ya
        doubled += cross
        cx += (xa + xb) * cross
        cy += (ya + yb) * cross
    if doubled == 0:
        return 0.0, None
    return doubled / 2, (x0 + cx / (3 * doubled), y0 + cy / (3 * doubled))


def crossings(rings, y):
    return sorted(xa + (y - ya) * (xb - xa) / (yb - ya)
                  for ring in rings for (xa, ya), (xb, yb) in zip(ring, ring[1:]) if (ya > y) != (yb > y))


def contains(rings, point):
    return sum(x > point[0] for x in crossings(rings, point[1])) % 2 == 1


def inner_point(rings):
    """가장 큰 덩어리의 무게중심. 구부러진 모양이라 밖에 놓이면 같은 높이에서 가장 넓은 안쪽 구간의 가운데를 쓴다."""
    # 셰이프파일의 바깥 고리는 시계 방향이라 넓이가 음수다. 양수인 고리는 구멍이다.
    area, centroid = min((area_and_centroid(ring) for ring in rings), key=lambda found: found[0])
    if area >= 0:
        raise ValueError('No outer ring')
    if contains(rings, centroid):
        return centroid, False
    xs = crossings(rings, centroid[1])
    left, right = max(zip(xs[::2], xs[1::2]), key=lambda span: span[1] - span[0])
    return ((left + right) / 2, centroid[1]), True


def to_wgs84(point):
    """EPSG:5186 평면 좌표를 위도·경도로 바꾼다. (Krüger 급수, 국내에서 1mm 미만 오차)"""
    f = 1 / INVERSE_FLATTENING
    n = f / (2 - f)
    e = math.sqrt(f * (2 - f))
    radius = PROJECTION['SPHEROID'] / (1 + n) * (1 + n ** 2 / 4 + n ** 4 / 64)
    alpha = [n / 2 - 2 * n ** 2 / 3 + 5 * n ** 3 / 16, 13 * n ** 2 / 48 - 3 * n ** 3 / 5, 61 * n ** 3 / 240]
    beta = [n / 2 - 2 * n ** 2 / 3 + 37 * n ** 3 / 96, n ** 2 / 48 + n ** 3 / 15, 17 * n ** 3 / 480]

    def conformal(latitude):
        sine = math.sin(latitude)
        return math.atanh(sine) - e * math.atanh(e * sine)

    xi0 = math.atan(math.sinh(conformal(math.radians(PROJECTION['latitude_of_origin']))))
    origin = radius * (xi0 + sum(a * math.sin(2 * j * xi0) for j, a in enumerate(alpha, 1)))
    xi = (point[1] - PROJECTION['false_northing'] + origin) / radius
    eta = (point[0] - PROJECTION['false_easting']) / radius
    xi1 = xi - sum(b * math.sin(2 * j * xi) * math.cosh(2 * j * eta) for j, b in enumerate(beta, 1))
    eta1 = eta - sum(b * math.cos(2 * j * xi) * math.sinh(2 * j * eta) for j, b in enumerate(beta, 1))
    target = math.asinh(math.sin(xi1) / math.hypot(math.sinh(eta1), math.cos(xi1)))
    latitude = math.atan(math.sinh(target))
    for _ in range(6):
        latitude = math.atan(math.sinh(target + e * math.atanh(e * math.sin(latitude))))
    longitude = PROJECTION['central_meridian'] + math.degrees(math.atan2(math.sinh(eta1), math.cos(xi1)))
    return math.degrees(latitude), longitude


def main(source):
    layer = read_layer(source)
    check_projection(layer['prj'].decode('utf-8'))
    codes = read_codes(layer['dbf'])
    polygons = list(read_polygons(layer['shp']))
    with (TARGET / 'neighborhoods.csv').open() as catalog:
        expected = {row['regionCode'] for row in csv.DictReader(catalog)}
    if len(codes) != len(polygons) or len(codes) != len(set(codes)) or set(codes) != expected:
        raise ValueError(f'Catalog mismatch: missing={sorted(expected - set(codes))} extra={sorted(set(codes) - expected)}')
    rows, moved = [], 0
    for code, rings in zip(codes, polygons):
        point, outside = inner_point(rings)
        if not contains(rings, point):
            raise ValueError(f'Point outside neighborhood: {code}')
        moved += outside
        rows.append([code, *(f'{value:.6f}' for value in to_wgs84(point))])
    with (TARGET / 'neighborhood-points.csv').open('w') as output:
        output.write('regionCode,latitude,longitude\n')
        csv.writer(output, lineterminator='\n').writerows(sorted(rows))
    provenance = dict(acquiredAt=ACQUIRED_AT, source='https://www.vworld.kr/dtmk/dtmk_ntads_s002.do?svcCde=NA&dsId=21',
                      provider='국토교통부/K-Geo플랫폼 (VWorld 법정구역정보)', license='CC BY 2.0 KR',
                      layer='EMD', projection='EPSG:5186', neighborhoods=len(rows), centroidOutside=moved,
                      sha256={Path(source).name: hashlib.sha256(Path(source).read_bytes()).hexdigest()})
    (TARGET / 'neighborhood-points-provenance.json').write_text(json.dumps(provenance, ensure_ascii=False, indent=2) + '\n')
    print(f'{len(rows)} neighborhoods, {moved} centroids outside their neighborhood')


if __name__ == '__main__':
    main(sys.argv[1])
