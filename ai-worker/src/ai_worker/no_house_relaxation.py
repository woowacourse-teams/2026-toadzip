"""집이 있는 사람의 신청도 받는다고 적은 문구(무주택 요건 완화)를 공고문 글에서 찾는다.

완화 모집 공고는 두 가지 집을 허용한다. 둘을 한 문장에 적기도 하고 따로 적기도 한다.
- 다른 지역의 집: '해당지역 또는 연접지역에 주택이 없을 경우 허용', '주택건설지역 또는 연접지역에 주택이 없을 것'
- 작고 싼 집: '소형·저가주택은 무주택 간주', '소형·저가주택 허용'

같은 말이 있어도 완화가 아닌 문장은 뺀다. 받지 않는다는 문장('무주택으로 간주하지 않습니다')과, 앞선 완화 모집으로 들어온 입주자의
재계약 안내다. 잘못 찾으면 집이 있는 사람을 거르지 못하고, 놓치면 신청할 수 있는 사람을 미충족으로 판정한다.
"""

import re
from collections.abc import Collection, Mapping
from dataclasses import dataclass

# 모두 공백을 뺀 글에서 찾는다. 한 문장 안에서만 잇는다(마침표와 항목 기호를 넘지 않는다).
_IN_SENTENCE = r"[^.※•▪■]"
# '분양권은 주택으로 간주하지 않음'은 무엇을 집으로 세는지에 대한 말이라 보지 않는다.
_ACCEPTED = r"(?:허용|(?<!(?<!무)주택으로)간주)"
# 받는다는 말 바로 뒤에서 뒤집는 문장. '허용하며 소득요건은 적용하지 않음'처럼 다른 내용으로 넘어가면 더 보지 않는다.
_NOT_REFUSED = (rf"(?!(?:(?!{_ACCEPTED}){_IN_SENTENCE}){{0,130}}{_ACCEPTED}(?:되나,|되지만,)?"
                r"(?:(?!하며|하고|하되)[가-힣]){0,30}?(?:않|아니|아닙|안됨|안되|안함|수없|제외|불가|폐지|미적용))")
# '소형·저가주택(전용 60㎡ 이하이고, … 1억원(수도권 1억 6천만원) 이하인 주택)은 "무주택으로 간주"'처럼 설명 괄호가 끼기도 한다.
_EXPLANATION = r"(?:\([^()]{1,90}(?:\([^()]{1,40}\)[^()]{0,90})?\))?"
_SMALL_HOUSE = (rf"소형[^가-힣]?저가주택{_NOT_REFUSED}\*?{_EXPLANATION}(?:은|도|인경우)?[\"'“‘]?"
                r"(?:무주택(?:으로|자로)?간주|허용)[\"'”’]?")
_HOUSE_ELSEWHERE = (r"(?:(?:해당|주택건설)?지역(?:\([^()]{1,40}\))?(?:또는|및|과|와))?"
                    r"연접지역\*?(?:\([^()]{1,90}\))?에주택(?:또는분양권등?)?[이을]없(?:을경우|는경우|을것|거나|으면)" + _NOT_REFUSED)
_STATEMENT = re.compile(
    rf"(?:{_SMALL_HOUSE}{_IN_SENTENCE}{{0,40}}?)?(?P<elsewhere>{_HOUSE_ELSEWHERE})"
    rf"(?:\([^()]{{0,130}}?{_ACCEPTED}\)|{_IN_SENTENCE}{{0,130}}?{_ACCEPTED}(?:[,및]?{_SMALL_HOUSE})?)?"
    rf"|{_SMALL_HOUSE}")
_SMALL_HOUSE_WORDS = re.compile(r"저가주택|60㎡이하")
_RENEWAL = re.compile(r"재계약|갱신")
# 재계약 안내표는 머리글('재계약 요건 | 모집 시 | 1회차 재계약')이 문구보다 이만큼 앞에 있기도 하다. 그 사이에 새 항목이 시작되면
# 앞 항목의 재계약 안내이므로 보지 않는다.
_RENEWAL_REACH = 150
_ITEM_START = re.compile(r"[■▪•]")
# '군산시 또는 연접지역(…)'의 앞부분. 공백을 뺀 글에서는 지역 이름이 어디서 시작하는지 알 수 없어 원문에서 찾는다.
_PLACE_BEFORE = re.compile(r"[가-힣]+[시군구]\s*(?:또는|및|과|와)\s*$")
_PLACE_REACH = 30


@dataclass(frozen=True)
class Statement:
    # 원문 표기. 줄바꿈만 공백으로 바꾼다.
    text: str
    # 다른 지역의 집과 작고 싼 집을 모두 적었는지
    complete: bool


def statements(text: str) -> list[Statement]:
    """text가 이번 모집의 무주택 요건을 완화한다고 적은 문구들. 적힌 순서대로다."""
    kept = [index for index, letter in enumerate(text) if not letter.isspace()]
    compact = "".join(text[index] for index in kept)
    found = []
    for match in _STATEMENT.finditer(compact):
        before = _ITEM_START.split(compact[max(0, match.start() - _RENEWAL_REACH):match.start()])[-1]
        if _RENEWAL.search(before + match[0]):
            continue
        start, end = kept[match.start()], kept[match.end() - 1] + 1
        place = _PLACE_BEFORE.search(text[max(0, start - _PLACE_REACH):start])
        if place and match[0].startswith("연접지역"):
            start -= len(place[0])
        complete = bool(match["elsewhere"] and _SMALL_HOUSE_WORDS.search(match[0]))
        found.append(Statement(" ".join(text[start:end].split()), complete))
    return found


def clearest(page_texts: Mapping[int, str], preferred: Collection[int]) -> tuple[int, str] | None:
    """공고문 전체 쪽(쪽 번호 → 글)에서 완화 조건을 가장 잘 적은 (쪽, 문구). 없으면 None이다.
    두 가지 집을 모두 적은 문구가 먼저다. 하나만 적은 문구를 보이면 나머지 집이 있는 사람이 신청할 수 없다고 읽는다. 그다음이
    preferred 쪽의 문구다. 그래도 여럿이면 모두 적은 것은 짧은 쪽(긴 것은 옆 칸 글자가 섞인 것이다), 하나만 적은 것은 긴 쪽이다."""
    found = [(statement, page) for page, text in page_texts.items() for statement in statements(text)]
    if not found:
        return None
    statement, page = max(found, key=lambda item: (item[0].complete, item[1] in preferred,
                                                   len(item[0].text) * (-1 if item[0].complete else 1)))
    return page, statement.text
