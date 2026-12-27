"""영구임대 순위 표의 '임대조건' 칸에서 목(가~타)마다 적용되는 신청자 묶음(가군·나군)을 읽는다.

공고 앞쪽의 「가」군 해당자 문장은 '가목~라목'으로 줄여 적어 순위 표와 다르다(65세 이상 직계존속을 부양하는 사목도 가군이고,
국가유공자 등 여러 목은 소득에 따라 가군이나 나군이다). 임대조건 칸은 여러 목에 걸쳐 병합돼 글만 이으면 어느 목의 표기인지
알 수 없으므로, 목과 표기의 세로 위치로 짝짓는다. 하나라도 확실하지 않으면 빈 결과를 돌려 앞쪽 문장으로 이은 결과를 그대로 쓰게 한다.
"""

import re
from dataclasses import dataclass

import pymupdf

from ai_worker import page_text

_ITEMS = "가나다라마바사아자차카타파하"
_ITEM = re.compile(rf"^([{_ITEMS}])\s*\.")
_GROUP = re.compile(rf"([{_ITEMS}])\W{{0,3}}군")
# '생계·의료급여수급자 선정기준액 이하인 자 : 「가」군'처럼 조건을 단 표기는 '그 외 : 「나」군' 줄에서 끝난다.
_CONDITION = re.compile(r"^\W*생계|이하인|선정기준")
_OTHERWISE = re.compile(r"그\s*외")
# 목과 표기가 이만큼(pt)은 겹쳐야 같은 줄이다. 줄 사이가 5pt 안팎이라 닿기만 한 이웃 줄을 가른다.
_OVERLAP = 3


@dataclass(frozen=True)
class RentGroup:
    # 군 글자. 소득에 따라 갈리면 둘이다(가군 또는 나군).
    groups: tuple[str, ...]
    # 임대조건 칸의 원문
    text: str
    # 원본 쪽 번호
    page: int


@dataclass(frozen=True)
class _Line:
    x0: float
    x1: float
    top: float
    bottom: float
    text: str


def read(page: pymupdf.Page, number: int) -> dict[str, RentGroup]:
    """목 글자 → 그 목의 신청자 묶음. 이 쪽에 임대조건 칸이 있는 순위 표가 없거나 확실히 읽지 못하면 비어 있다."""
    lines = _lines(page)
    head = next(((qualification, rent) for rent in lines if _plain(rent.text) == "임대조건"
                 for qualification in lines if _plain(qualification.text) == "입주자격"
                 and qualification.x1 < rent.x0 and _overlap(qualification, rent) > 0), None)
    if head is None:
        return {}
    qualification, rent = head
    below = [line for line in lines if line.top >= rent.bottom]
    # 임대조건 칸의 글은 입주자격 칸의 글과 가로로 겹치지 않는다. 칸의 왼쪽 끝은 군 표기 줄 가운데 가장 왼쪽이다.
    column = [line for line in below if line.x0 > qualification.x1 and line.x1 > rent.x0 and line.x0 < rent.x1]
    statements = _statements(column, number)
    items = [(match[1], line) for line in below if line.x0 < qualification.x0 and (match := _ITEM.match(line.text))]
    if not statements or not items or "".join(name for name, _ in items) != _ITEMS[:len(items)]:
        return {}
    ends = [line.top for _, line in items[1:]] + [max(statements[-1][0].bottom, items[-1][1].bottom)]
    found = {}
    for (name, line), end in zip(items, ends):
        beside = [group for span, group in statements
                  if min(span.bottom, end) - max(span.top, line.top) >= _OVERLAP]
        if len(beside) != 1:
            return {}
        found[name] = beside[0]
    return found if len({id(group) for group in found.values()}) == len(statements) else {}


def _statements(column: list[_Line], number: int) -> list[tuple[_Line, RentGroup]]:
    """임대조건 칸의 줄을 군 표기 단위로 묶는다. 조건 없는 「가」군은 한 줄이고, 조건을 단 표기는 '그 외' 줄까지다.
    끝나지 않은 표기가 남으면 빈 목록이다."""
    statements, pending = [], []
    for line in column:
        if not pending and not _CONDITION.search(line.text) and not _GROUP.search(line.text):
            # 순위 표가 끝난 뒤의 글이다.
            break
        pending.append(line)
        text = " ".join(item.text for item in pending)
        conditional = bool(_CONDITION.search(text))
        if not _GROUP.search(line.text) or conditional and not _OTHERWISE.search(text):
            continue
        groups = tuple(dict.fromkeys(_GROUP.findall(text)))
        span = _Line(0, 0, pending[0].top, pending[-1].bottom, text)
        statements.append((span, RentGroup(groups, text, number)))
        pending = []
    return [] if pending else statements


def _lines(page: pymupdf.Page) -> list[_Line]:
    """위에서 아래로 놓은 쪽의 줄."""
    grouped: dict[tuple[int, int], list] = {}
    for word in page_text.words(page):
        grouped.setdefault((word[5], word[6]), []).append(word)
    lines = [_Line(min(word[0] for word in words), max(word[2] for word in words), min(word[1] for word in words),
                   max(word[3] for word in words), " ".join(word[4] for word in sorted(words, key=lambda word: word[0])))
             for words in grouped.values()]
    return sorted(lines, key=lambda line: (line.top, line.x0))


def _overlap(one: _Line, other: _Line) -> float:
    return min(one.bottom, other.bottom) - max(one.top, other.top)


def _plain(text: str) -> str:
    return re.sub(r"\s", "", text)
