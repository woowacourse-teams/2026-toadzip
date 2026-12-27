"""Import the KRIC urban rail station export (XLSX) into the backend station catalog, without dependencies.

Usage: python3 scripts/stations/import_catalog.py /path/to/전체_도시철도역사정보_20260630.xlsx
Download: https://data.kric.go.kr/rips/M_01_01/detail.do?id=32 (linked from https://www.data.go.kr/data/15013205/standard.do)
"""
import csv
import hashlib
import json
import math
from pathlib import Path
import re
import sys
import xml.etree.ElementTree as ET
import zipfile

ROOT = Path(__file__).resolve().parents[2]
REGIONS = ROOT / 'backend/src/main/resources/region'
TARGET = ROOT / 'backend/src/main/resources/station'
BOUNDARY_INDEX = ROOT / 'frontend/src/housing/regionBoundaryIndex.json'
ACQUIRED_AT = '2026-12-27'
NS = {'s': 'http://schemas.openxmlformats.org/spreadsheetml/2006/main'}
HEADER = ['역번호', '역사명', '노선번호', '노선명', '영문역사명', '한자역사명', '환승역구분', '환승노선번호', '환승노선명',
          '역위도', '역경도', '운영기관명', '역사도로명주소', '역사전화번호', '데이터기준일자']

# 원천의 노선명은 기관마다 '도시철도 7호선', '경부선'처럼 달라, 역과 노선도에 적힌 이름으로 맞춘다.
LINES = {
    'I1101': '1호선', 'I1103': '3호선', 'I1104': '4호선', 'I11D1': '신분당선', 'I26K6': '동해선', 'I27K7': '대경선',
    'I28A1': '공항철도', 'I28K1': '수인분당선', 'I4101': '1호선', 'I4102': '1호선', 'I4103': '4호선', 'I4104': '4호선',
    'I4105': '수인분당선', 'I4106': '3호선', 'I4108': '경의중앙선', 'I41K2': '경춘선', 'I41K5': '경강선',
    'I41WS': '서해선', 'I4401': '1호선', 'L11SL': '신림선', 'L11UI': '우이신설선', 'L2604': '부산 4호선',
    'L41E1': '에버라인', 'L41G1': '김포골드라인', 'L41U1': '의정부경전철', 'L48B1': '부산김해경전철',
    'S1102': '2호선', 'S1105': '5호선', 'S1106': '6호선', 'S1107': '7호선', 'S1108': '8호선', 'S1109': '9호선',
    'S1121': '2호선', 'S1122': '2호선', 'S2601': '부산 1호선', 'S2602': '부산 2호선', 'S2603': '부산 3호선',
    'S2701': '대구 1호선', 'S2702': '대구 2호선', 'S2703': '대구 3호선', 'S2801': '인천 1호선', 'S2802': '인천 2호선',
    'S28M1': '자기부상철도', 'S2901': '광주 1호선', 'S3001': '대전 1호선', 'S4108': '8호선',
}
# 경원선 가운데 용산~왕십리는 1호선이 아니라 경의중앙선 열차가 선다.
GYEONGUI_JUNGANG_ON_GYEONGWON = {'용산', '이촌', '서빙고', '한남', '옥수', '응봉', '왕십리'}
# 그 노선의 행에는 빠졌지만 같은 원천의 다른 행 '환승노선명'에 적힌 정차 노선. (역, 노선, 환승노선명에 있어야 하는 말)
LINES_ONLY_IN_TRANSFER_COLUMN = [
    ('까치산', '2호선', '2호선'), ('청량리', '수인분당선', '분당선'), ('청량리', '경춘선', '경춘'), ('회기', '경춘선', '경춘'),
    ('서울', 'GTX-A', 'GTX'), ('수서', 'GTX-A', 'GTX'), ('성남', 'GTX-A', 'GTX'), ('구성', 'GTX-A', 'GTX'),
    ('대곡', 'GTX-A', 'GTX'),
]
# 괄호 안이 다른 이름이 아니라 같은 이름의 역을 가르는 말인 경우.
NOT_ALTERNATIVE_NAMES = {'지하', '경의선', '분당', '연제'}
# 이름이 같은 역은 이 거리(m) 안에 있으면 환승역 하나로, 멀면 다른 역으로 본다. 서울역이 430m, 신촌 두 역이 700m다.
SAME_STATION_METERS = 500
KOREA = (33.0, 38.7, 124.5, 131.0)


def read_export(path):
    with zipfile.ZipFile(path) as workbook:
        strings = [''.join(node.text or '' for node in item.iter(f'{{{NS["s"]}}}t'))
                   for item in ET.fromstring(workbook.read('xl/sharedStrings.xml')).findall('s:si', NS)]
        result = []
        for row in ET.fromstring(workbook.read('xl/worksheets/sheet1.xml')).iterfind('.//s:row', NS):
            values = [''] * len(HEADER)
            for cell in row:
                value = cell.find('s:v', NS)
                index = ord(re.match('[A-Z]+', cell.get('r')).group()) - ord('A')
                if value is None or index >= len(HEADER):
                    continue
                values[index] = (strings[int(value.text)] if cell.get('t') == 's' else value.text).strip()
            if any(values):
                result.append(values)
    if result[0] != HEADER:
        raise ValueError(f'Unexpected export header: {result[0]}')
    return [dict(zip(HEADER, values)) for values in result[1:]]


def names(raw):
    """'총신대입구(이수)역' -> ('총신대입구', '이수')"""
    text = re.sub(r'\s+', ' ', raw).replace('․', '·').replace('∙', '·').replace(', ', '·')
    alternative = ''.join(re.findall(r'\((.*?)\)', text))
    name = re.sub(r'\(.*?\)', '', text).strip()
    if len(name) > 2 and name.endswith('역'):
        name = name[:-1]
    if alternative in NOT_ALTERNATIVE_NAMES:
        alternative = ''
    return name, alternative


def meters(a, b):
    return math.hypot((a['latitude'] - b['latitude']) * 111_000,
                      (a['longitude'] - b['longitude']) * 111_000 * math.cos(math.radians(a['latitude'])))


def station_row(row):
    code = row['노선번호']
    if code not in LINES:
        raise ValueError(f'Unknown line; review LINES: {code} {row["노선명"]}')
    name, alternative = names(row['역사명'])
    line = LINES[code]
    if row['노선명'] == '경춘선':
        line = '경춘선'
    elif code == 'I4102' and name in GYEONGUI_JUNGANG_ON_GYEONGWON:
        line = '경의중앙선'
    latitude, longitude = float(row['역위도']), float(row['역경도'])
    if not (KOREA[0] < latitude < KOREA[1] and KOREA[2] < longitude < KOREA[3]):
        raise ValueError(f'Coordinate outside Korea: {row}')
    return dict(id=f'{code}-{row["역번호"]}', name=name, alternative=alternative, line=line,
                latitude=latitude, longitude=longitude, address=row['역사도로명주소'], transfer=row['환승노선명'])


def with_transfer_lines(rows):
    added = []
    for name, line, evidence in LINES_ONLY_IN_TRANSFER_COLUMN:
        row = next((row for row in rows if row['name'] == name and evidence in row['transfer']), None)
        if row is None:
            raise ValueError(f'Transfer line is no longer in the export: {name} {line}')
        added.append(dict(row, line=line))
    return rows + added


def merge_same_platform_names(rows):
    """원천이 한 역을 '이수'와 '총신대입구(이수)'로 두 번 적었으면 괄호 이름까지 있는 쪽만 남긴다."""
    return [row for row in rows if not any(
        other is not row and other['line'] == row['line'] and other['alternative'] == row['name']
        and meters(other, row) < 50 for other in rows)]


def group_stations(rows):
    groups = []
    for row in rows:
        near = [group for group in groups if group[0]['name'] == row['name']
                and any(meters(member, row) < SAME_STATION_METERS for member in group)]
        merged = [member for group in near for member in group] + [row]
        groups = [group for group in groups if group not in near] + [merged]
    return groups


def contains(polygon, longitude, latitude):
    inside = False
    for ring in polygon:
        for (x1, y1), (x2, y2) in zip(ring, ring[1:]):
            if (y1 > latitude) != (y2 > latitude) and longitude < (x2 - x1) * (latitude - y1) / (y2 - y1) + x1:
                inside = not inside
    return inside


def load_boundaries():
    result = []
    for region in json.loads(BOUNDARY_INDEX.read_text())['regions']:
        geometry = json.loads((ROOT / f'frontend/public{region["path"]}').read_text())['geometry']
        polygons = geometry['coordinates'] if geometry['type'] == 'MultiPolygon' else [geometry['coordinates']]
        result.append((region['regionCode'], region['bounds'], polygons))
    return result


def read_catalog(name):
    with (REGIONS / name).open() as source:
        return list(csv.DictReader(line for line in source if not line.startswith('#')))


def region_code(station, boundaries, districts):
    """옛 구 이름이 섞인 원천 주소 대신 좌표가 들어가는 현행 시·군·구를 쓴다."""
    latitude, longitude = station['latitude'], station['longitude']
    found = [code for code, bounds, polygons in boundaries
             if bounds['southWestLat'] <= latitude <= bounds['northEastLat']
             and bounds['southWestLng'] <= longitude <= bounds['northEastLng']
             and any(contains(polygon, longitude, latitude) for polygon in polygons)]
    if found:
        # 수원시와 수원시 팔달구가 함께 걸리면 더 좁은 팔달구를 쓴다.
        return max(found, key=lambda code: len(districts[code]['name']))
    # 경계 원본이 깨져 도형이 없는 부산·대구 남구만 주소로 정한다.
    for code, province in (('26290', '부산'), ('27200', '대구')):
        if station['line'].startswith(province) and '남구' in station['address']:
            return code
    raise ValueError(f'No region for station: {station}')


def build(source):
    exported = read_export(source)
    rows = with_transfer_lines(merge_same_platform_names([station_row(row) for row in exported]))
    boundaries = load_boundaries()
    districts = {row['regionCode']: row for row in read_catalog('regions.csv')}
    order = {row['regionCode']: row['sortKey'] for row in read_catalog('display-order.csv')}
    stations = []
    for group in group_stations(rows):
        # 승강장마다 다른 좌표를 평균 내지 않고, 다른 승강장들과 가장 가까운 실제 좌표를 쓴다.
        center = min(group, key=lambda row: sum(meters(row, other) for other in group))
        code = region_code(center, boundaries, districts)
        alternatives = sorted({row['alternative'] for row in group if row['alternative']},
                              key=lambda name: (len(name), '.' in name, name))
        lines = sorted({row['line'] for row in group}, key=lambda line: (not line[0].isdigit(), line))
        stations.append((order[code], dict(
            stationId=min(row['id'] for row in group), name=center['name'],
            alternativeName=alternatives[0] if alternatives else '', lines='|'.join(lines),
            regionName=districts[code]['name'], latitude=f'{center["latitude"]:.6f}',
            longitude=f'{center["longitude"]:.6f}')))
    stations.sort(key=lambda item: (item[0], item[1]['name'], item[1]['stationId']))
    stations = [station for _, station in stations]
    if len({station['stationId'] for station in stations}) != len(stations):
        raise ValueError('Duplicate station id')
    TARGET.mkdir(exist_ok=True)
    with (TARGET / 'stations.csv').open('w', newline='') as output:
        writer = csv.DictWriter(output, fieldnames=list(stations[0]), lineterminator='\n')
        writer.writeheader()
        writer.writerows(stations)
    provenance = dict(
        acquiredAt=ACQUIRED_AT, dataset='https://www.data.go.kr/data/15013205/standard.do',
        source='https://data.kric.go.kr/rips/M_01_01/detail.do?id=32', provider='국가철도공단', license='이용허락범위 제한 없음',
        boundaryVersion=json.loads(BOUNDARY_INDEX.read_text())['version'], sourceRows=len(exported),
        stations=len(stations), sha256={source.name: hashlib.sha256(source.read_bytes()).hexdigest()})
    (TARGET / 'catalog-provenance.json').write_text(json.dumps(provenance, ensure_ascii=False, indent=2) + '\n')
    print(f'{len(exported)} rows, {len(stations)} stations')


if __name__ == '__main__':
    build(Path(sys.argv[1]))
