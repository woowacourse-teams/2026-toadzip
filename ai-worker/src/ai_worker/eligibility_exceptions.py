"""신청자격 요건에 들지 않아도 신청할 수 있는 사람을 적은 예외 문장을 공고문 글에서 찾는다.

모델은 요건 문장만 옮기고 바로 뒤의 예외 문장을 빼기도 한다. 예외가 빠진 안내를 읽으면 신청할 수 있는 사람이 자신을 뺀다.
"""

import re
from collections.abc import Callable
from dataclasses import dataclass

# 모두 공백을 뺀 글에서 찾는다. 한 문장 안에서만 잇는다(마침표와 항목 기호를 넘지 않는다). 설명 괄호는 한 겹까지 본다.
_IN_SENTENCE = r"(?:[^.()※*•▪■○]|\([^()]{0,40}\))"
_MAY_APPLY = r"신청이?(?:가능(?:합니다|함)?|할수있(?:습니다|음))\.?"
# '단, 아래의 어느 하나에 해당하는 경우에는 미성년자도 공급 신청 가능합니다.' 두 단으로 짠 쪽에서는 옆 단의 글이 끼기도 해서
# 예외 목록을 가리키는 말('아래', '다음')로 시작하는 문장만 본다.
_MINORS_BELOW = rf"(?:단|다만),(?:아래|다음){_IN_SENTENCE}{{0,70}}?미성년자도(?:공급)?{_MAY_APPLY}"
# '성년자(… 형제자매를 부양하여야 하는 세대주인 미성년자를 포함)'와 행복주택에서 그 뒤에 잇는 '단, 대학생, 청년은 성년자가 아닌 경우에도 신청가능합니다.'
_MINORS_AS_ADULTS = (rf"(?<!미)성년자\({_IN_SENTENCE}{{0,120}}?세대주인미성년자{_IN_SENTENCE}{{0,120}}?\)"
                     rf"(?:인무주택세대구성원을말하며단,{_IN_SENTENCE}{{0,60}}?성년자가아닌경우에도{_MAY_APPLY})?")
_MINORS = re.compile(f"{_MINORS_BELOW}|{_MINORS_AS_ADULTS}")
# '수급자, 지원대상 한부모가족, 차상위계층은 소득·자산 검증 불필요(예비신혼부부 제외)'. 증빙서류를 내면 검증을 생략한다는 안내와
# 수급자가 아닌 사람 이야기는 다른 말이다.
_BESIDE_RECIPIENTS = r"(?:(?:(?:지원대상)?한부모가족|차상위계층)(?:\([^()]{0,40}\))?[·ㆍ‧,및]+){0,2}"
_RECIPIENTS = r"(?:기초생활(?:보장)?)?(?:(?:생계|의료|주거|교육)(?:급여)?[·ㆍ‧,및]?){0,4}수급자"
_NOT_REVIEWED = re.compile(
    rf"(?P<papers>(?:제출|증빙|증명)[가-힣]{{0,6}})?{_BESIDE_RECIPIENTS}{_RECIPIENTS}(?:(?!제출|증빙|증명|아닌){_IN_SENTENCE}){{0,50}}?"
    r"[은는](?P<income>소득[·ㆍ‧,/및과와]?)?자산(?:기준)?검증[을은]?(?:불필요|생략|하지않(?:습니다|음))(?:\([^()]{1,30}\))?")
# 청년 매입임대 2순위: '본인과 부모의 자산이 국민임대주택 자산기준을 충족하는 자'. 소득만 부모까지 합치는 공고(행복주택 대학생)에는 없는 말이다.
_PARENTS_ASSETS = re.compile(r"본인[과와및]부모의?(?:총)?자산")


@dataclass(frozen=True)
class NotReviewed:
    """소득·자산을 검증하지 않는 신청자를 적은 문장(원문 표기)과 그 사람들에게 보지 않는 요건 종류"""

    text: str
    kinds: frozenset[str]


def minors_accepted(text: str) -> str | None:
    """성년자만 신청할 수 있다는 공고가 미성년자도 받는다고 적은 문장. 원문 표기에서 줄바꿈만 공백으로 바꾼다."""
    # 쪽 글에는 같은 문장이 두 번(쪽 전체 글과 모델이 본 글) 들어 있기도 하다. 두 단으로 짠 쪽의 전체 글에는 옆 단의 글이 끼어 있어 짧은 것을 고른다.
    found = _find(_MINORS, text, _length)
    return found[1] if found else None


def counts_parents_assets(text: str) -> bool:
    return bool(_PARENTS_ASSETS.search("".join(text.split())))


def not_reviewed(text: str) -> NotReviewed | None:
    # 자산만 면제하는 문장보다 소득까지 면제하는 문장을 먼저 고른다.
    found = _find(_NOT_REVIEWED, text, lambda match: (not match["income"], _length(match)))
    if not found:
        return None
    match, written = found
    return NotReviewed(written, frozenset({"ASSETS", "CAR_VALUE", *(["INCOME"] if match["income"] else [])}))


def _length(match: re.Match) -> int:
    return match.end() - match.start()


def _find(pattern: re.Pattern, text: str, order: Callable[[re.Match], object]) -> tuple[re.Match, str] | None:
    """공백을 뺀 글에서 찾은 것 가운데 order가 가장 작은 것과 그 원문 표기. 서류를 낸 사람 이야기(papers)는 뺀다."""
    kept = [index for index, letter in enumerate(text) if not letter.isspace()]
    matches = pattern.finditer("".join(text[index] for index in kept))
    match = min((match for match in matches if not match.groupdict().get("papers")), key=order, default=None)
    return (match, " ".join(text[kept[match.start()]:kept[match.end() - 1] + 1].split())) if match else None
