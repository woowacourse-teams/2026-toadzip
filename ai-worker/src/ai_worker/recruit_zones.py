"""모집권역으로 거주지역을 제한하는 공고(LH 든든전세)의 신청 가능 지역을 공고문 글에서 찾는다.

공고문은 '거주하고 있는 모집권역에 한하여 신청 가능'이라 적고 전국의 권역 목록(❶서울·인천·경기 … ❽강원)을 그대로 싣는다. 이 공고가
모집하는 권역은 공고 제목의 지역본부로만 알 수 있다. 목록의 지역을 모두 신청 가능 지역으로 읽으면 전국 누구나 거주 요건을 충족한다.
"""

import re
from collections.abc import Collection, Mapping
from dataclasses import dataclass

_WHITESPACE = re.compile(r"\s+")
_NUMBER = r"[❶-❿①-⑳]"
_NAMES = r"[가-힣·ㆍ・‧,]+"
# 공백을 뺀 글에서 찾는다: '모집권역구분:❶서울·인천·경기❷대전·세종·충남'
_ZONE_LIST = re.compile(rf"모집권역구분[:：]?((?:{_NUMBER}{_NAMES}){{2,}})")
_NAME_SEPARATOR = re.compile(r"[·ㆍ・‧,]")
# 첫 쪽의 공고 제목: '경남지역본부 든든전세주택 입주자 모집공고'
_HEADQUARTERS = re.compile(r"([가-힣]+)지역본부(?=[^\n]{0,40}모집\s*공고)")


@dataclass(frozen=True)
class RecruitZones:
    # 공고문이 나눈 권역마다의 지역 이름
    zones: tuple[tuple[str, ...], ...]
    # 이 공고가 모집하는 권역의 지역 이름. 제목에서 하나로 정하지 못하면 비어 있다.
    recruited: tuple[str, ...]

    def limits(self, text: str, regions: Collection[str]) -> bool:
        """거주 요건(문구와 지역)이 모집권역을 말하는지. 문구에 그 말이 없어도 지역이 두 권역에 걸치면 권역 목록을 옮긴 것이다."""
        touched = [zone for zone in self.zones if any(name in region for name in zone for region in regions)]
        return "모집권역" in _WHITESPACE.sub("", text) or len(touched) > 1


def read(texts: Mapping[int, str]) -> RecruitZones | None:
    """texts는 원본 쪽 번호 → 글이다. 권역 목록이 없는 공고면 None이다."""
    found = next((match for text in texts.values() if (match := _ZONE_LIST.search(_WHITESPACE.sub("", text)))), None)
    if found is None:
        return None
    zones = tuple(tuple(name for name in _NAME_SEPARATOR.split(names) if name) for names in re.findall(rf"{_NUMBER}({_NAMES})", found[1]))
    headquarters = set(_HEADQUARTERS.findall(texts[min(texts)]))
    # 지역본부 이름은 지역 이름을 이어 적거나(부산울산·광주전남) 나눠 적는다(경기남부).
    recruited = [zone for zone in zones if any(name in title for name in zone for title in headquarters)]
    return RecruitZones(zones, recruited[0] if len(recruited) == 1 else ())
