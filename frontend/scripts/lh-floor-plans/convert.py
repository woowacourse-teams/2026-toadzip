"""LH '주택 평면도 현황' 원본에서 서비스에 쓸 평면도만 꺼내 줄인다.

원본: https://www.data.go.kr/data/15037046/fileData.do (이용허락범위 제한 없음, 한 번만 공개된 자료)
원본에는 사업지구 이름과 블록만 있어, 어느 단지의 어느 주택형인지는 sources.csv에 적어 둔 것을 따른다.
sources.csv는 전용면적 구성이 원본과 똑같은 분양전환 공공임대 단지가 하나뿐인 곳만 골라 지역까지 확인한 결과다.
다른 주택형의 그림이 들어 있거나 평면도가 아닌 원본은 뺐다.

저장소 루트에서 실행한다. 압축을 푼 원본 폴더를 모두 적는다(Pillow 필요).
    python3 frontend/scripts/lh-floor-plans/convert.py <1부 폴더> <2부 폴더>
"""

import base64
import csv
import hashlib
import io
import re
import sys
import unicodedata
from pathlib import Path

from PIL import Image, ImageChops

ROOT = Path(__file__).resolve().parents[3]
SOURCES = Path(__file__).with_name("sources.csv")
MANIFEST = ROOT / "backend/src/main/resources/floor-plans/lh-public-rental.csv"
IMAGES = ROOT / "frontend/public/floor-plans/lh"
LONGEST_SIDE = 2000
MARGIN = 0.03
NEARLY_WHITE = 24
EMBEDDED = re.compile(r"data:image\\?/[A-Za-z]+;base64,([A-Za-z0-9+/=\\]+)")


def nfc(text):
    return unicodedata.normalize("NFC", text)


def read_image(path):
    encoded = EMBEDDED.search(path.read_text(encoding="utf-8-sig"))[1].replace("\\/", "/")
    image = Image.open(io.BytesIO(base64.b64decode(encoded))).convert("RGBA")
    page = Image.new("RGBA", image.size, "white")
    page.alpha_composite(image)
    return page.convert("RGB")


def trim(image):
    """휴대폰에서 그림이 작아 보이지 않게 둘레의 흰 여백을 잘라낸다."""
    difference = ImageChops.difference(image, Image.new("RGB", image.size, "white")).convert("L")
    left, top, right, bottom = difference.point(lambda value: 255 if value > NEARLY_WHITE else 0).getbbox()
    margin = round(max(right - left, bottom - top) * MARGIN)
    return image.crop((max(left - margin, 0), max(top - margin, 0),
                       min(right + margin, image.width), min(bottom + margin, image.height)))


def to_webp(image, rotate):
    image = trim(image.rotate(rotate, expand=True))
    image.thumbnail((LONGEST_SIDE, LONGEST_SIDE), Image.LANCZOS)
    output = io.BytesIO()
    image.save(output, "WEBP", quality=80, method=6)
    return output.getvalue()


def find_files(roots):
    files = {}
    for root in roots:
        for path in Path(root).rglob("*.json"):
            files.setdefault((nfc(path.parent.name), nfc(path.name)), []).append(path)
    return files


def only(paths):
    if len(paths) != 1:
        raise ValueError(f"원본이 하나로 정해지지 않습니다: {paths}")
    return paths[0]


def main(roots):
    files = find_files(roots)
    IMAGES.mkdir(parents=True, exist_ok=True)
    MANIFEST.parent.mkdir(parents=True, exist_ok=True)
    with SOURCES.open(encoding="utf-8") as sources, MANIFEST.open("w", encoding="utf-8", newline="") as manifest:
        rows = csv.writer(manifest, lineterminator="\n")
        rows.writerow(["road_address", "type_name", "exclusive_area", "image"])
        for source in csv.DictReader(sources):
            image = to_webp(read_image(only(files[source["folder"], source["file"]])), int(source["rotate"]))
            # 단지가 달라도 같은 그림이면 파일 하나를 함께 쓴다.
            name = hashlib.sha256(image).hexdigest()[:16] + ".webp"
            (IMAGES / name).write_bytes(image)
            rows.writerow([source["road_address"], source["type_name"], source["exclusive_area"], name])


if __name__ == "__main__":
    main(sys.argv[1:])
