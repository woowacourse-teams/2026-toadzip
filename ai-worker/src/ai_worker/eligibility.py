"""신청자격 단계의 모델 응답을 서버가 읽는 계약(data.eligibility와 그 근거)으로 바꾼다.

모델은 요건을 한 번씩만 쓰고 신청 경로가 id로 가리키는 간결한 형식으로 답한다(출력 토큰이 추출 시간을 좌우한다).
이 모듈이 그것을 모든 경로의 공통 요건(common)과 경로별 요건(targets)으로 펼친다. 요건의 text는 원문 표기(asWritten)이자 근거 인용이다.

근거는 원문에서 찾은 것만 붙인다. text의 낱말이 모두 신청자격 쪽 한 곳에 있어야 그 쪽과 인용이 근거로 붙는다. 무주택 요건을
완화한 공고의 완화 조건만 전체 쪽에서 찾는다(_Source.relaxed_no_house).
근거가 없는 요건은 숫자를 비우고, 서버가 판정에 쓰지 않고 목록으로만 보인다.
근거가 있는 요건도 숫자를 원문과 대조해 맞는지 확정하지 못하면 숫자를 비우고 숫자 확인 필요 경고를 남긴다. 보정을 적용하면 관리자 확인 없이
곧바로 공개되므로, 잘못 옮긴 숫자로 판정하기보다 목록으로 보이는 쪽을 택했다. 모델이 읽은 숫자는 경고에 남는다.
대조 기준: 주 숫자(나이·비율·금액·혼인기간)는 그 text 안에, 보조 숫자(가구원 수별 비율, 거주 개월)는 text나 근거 쪽 글에 단위와 함께 있어야 한다.
가구원 수 가산은 기준표의 다른 줄에 따로 적히기도 해서, 신청자격 쪽 어디든 '1인 20%p'처럼 가구원 수와 가산값이 짝으로 적혀 있어도 인정한다.
금액은 문구에 금액이 둘 이상이면 그 요건의 낱말(총자산, 자동차) 바로 뒤 금액이어야 하고, 근거 쪽에서 더 큰 금액의 일부가 아니어야 한다.
숫자로 읽을 수 없는 값(숫자가 아닌 값, 원으로 바꾸지 못한 금액, 정하지 못한 기준 연도, 기본 비율이 없는 가구원 수별 비율)이 하나라도 있으면
그 요건의 숫자를 모두 비운다. 나이 한쪽만 남기면 서버가 빈 쪽을 제한 없음으로 읽어 판정이 넓어지기 때문이다.
금액은 원 단위(maximumKrw)로, 소득 기준 연도는 원문 표현(전년도)을 모집공고일 기준 연도(incomeBaseYear)로 코드가 바꾼다.
경로 요약(summary)은 공급대상 신청 조건(applicationCondition)에 합칠 수 있게 target·condition 목록으로도 돌려준다.
"""

import copy
import re
from dataclasses import dataclass, field, replace
from functools import cached_property

from ai_worker import checks, eligibility_exceptions, no_house_relaxation, recruit_zones, target_groups

KINDS = frozenset({"AGE", "NO_HOUSE", "INCOME", "ASSETS", "CAR_VALUE", "NO_CAR", "RESIDENCE", "MARRIAGE_PERIOD",
                   "FAMILY_TYPE", "UNIVERSITY_STUDENT", "JOB_SEEKER", "ANY_OF", "OTHER"})
SCOPES = frozenset({"APPLICANT", "HOUSEHOLD", "APPLICANT_AND_PARENTS", "YOUNGEST_CHILD"})
INCOME_STANDARDS = frozenset({"URBAN_WORKER_MONTHLY_INCOME", "STANDARD_MEDIAN_INCOME"})
FAMILY_TYPES = ("UNMARRIED", "SINGLE_PARENT", "COUPLE_OR_ENGAGED")
ADJUSTMENTS = frozenset({"CHILDBIRTH", "DUAL_INCOME", "DISABILITY", "OTHER"})
# 요건 경고 머리의 종류 이름. 자산·자동차처럼 같은 원문 문구를 쓰는 요건도 관리자 화면이 경고를 제 조건에만 붙이게 한다.
_KIND_NAMES = {"AGE": "나이", "NO_HOUSE": "무주택", "INCOME": "소득", "ASSETS": "자산", "CAR_VALUE": "자동차가액",
               "NO_CAR": "자동차 미보유", "RESIDENCE": "거주", "MARRIAGE_PERIOD": "혼인기간", "FAMILY_TYPE": "가족 형태",
               "UNIVERSITY_STUDENT": "대학생", "JOB_SEEKER": "취업준비생", "ANY_OF": "선택 요건", "OTHER": "기타"}
_TEXT_LIMIT = 500
_NUMBERS = ("minimum", "maximum", "percent", "householdSizeExtraPercent", "maximumKrw", "minimumMonths")
_SPACES = re.compile(r"\s+")


def _amount_pattern(number: str) -> str:
    """원으로 끝나는 금액 표기. 만 단위 안과 만 아래의 수는 숫자로만 적거나('24,500', '345백') 천·백·십을 한글로 적는다('4천5백')."""
    below_man = rf"(?:{number}천)?(?:{number}백)?(?:{number}십)?{number}?"
    return rf"(?:{number}억)?(?:(?=\d){below_man}만)?{below_man}원"


_AMOUNT = re.compile(_amount_pattern(r"(\d+)"))
# 더 큰 금액의 중간이 아닌 자리. 10,800만원 안의 800만원, 2억4천5백만원 안의 5백만원은 따로 적힌 금액이 아니다.
_AMOUNT_START = r"(?<![\d,억만천백십])"
# 글 안의 금액 표기
_AMOUNT_IN_TEXT = re.compile(_AMOUNT_START + _amount_pattern(r"(?:\d[\d,]*)"))
_LIMIT_SUFFIX = re.compile(r"(?:이하|미만|이내|까지)$")
# 금액 열의 단위를 표 머리글에만 적은 표('총자산가액(만원)', '자동차가액(만원)'). 칸에는 '34,500 이하'처럼 숫자만 있다.
# 머리글 줄은 '금융자산(만원)'처럼 다른 금액 열도 함께 세어야 값의 자리가 맞는다. 어느 요건의 열인지는 머리글 끝의 낱말로 가린다.
_UNIT_COLUMN = re.compile(r"([가-힣·]{1,20})\((백만원|만원|천원|원)\)")
_UNIT_COLUMN_KIND = re.compile(r"(총자산|자동차)[가-힣]{0,4}$")
_BARE_LIMIT = re.compile(r"(?<![\d,.])(\d[\d,]*)(?:이하|미만)")
# 머리글 줄과 그 아래 첫 값 사이에 올 수 있는 줄 이름('기본')의 길이
_ROW_LABEL_LENGTH = 6
# 민법상 성년(만 19세)은 원문이 나이를 숫자로 적지 않는다.
_ADULT = re.compile(r"(?<!미)성년")
_PREVIOUS_YEAR = re.compile(r"전년도|전년|직전\s*연도|직전년도")
_THIS_YEAR = re.compile(r"당해\s*[연년]도|금년도|올해|해당\s*[연년]도")
# 원문이 소득 기준 연도를 붙여 적는 기준 낱말. 모델이 연도를 비우면 원문에서 이 낱말 앞뒤의 연도 표기를 찾는다.
_STANDARD_WORDS = {"STANDARD_MEDIAN_INCOME": "중위소득", "URBAN_WORKER_MONTHLY_INCOME": "도시근로자"}
# 기준 낱말 앞뒤로 연도를 찾는 거리(글자). '기준 중위소득 (보건복지부 고시 제2025-135호, 2026년 기준 금액)'의 연도까지 닿는다.
_YEAR_REACH = 60
# 연도 뒤에 와서 날짜('2026년 10월')나 출생 시점('2024년 이후 출생', '2001년생')임을 알려 주는 말. 이런 연도는 기준 연도가 아니다.
_NOT_A_DATE = r"(?!\s*(?:\d+\s*월|생|이후|이전|부터|까지))"
# 원문의 연도 표기. 고시 번호('제2025-135호')와 쪽 머리말의 공고 연도('2026년 재개발임대주택 입주자 모집공고')는 기준 연도가 아니다.
# 기준 연도 뒤에 이어 적은 '모집공고일 현재'는 머리말이 아니다.
_YEAR_IN_SOURCE = re.compile(
    rf"(?<!\d)20\d{{2}}\s*년{_NOT_A_DATE}(?!(?:(?!도시근로자|소득|공고일).){{0,40}}모집\s?공고(?!일))"
    rf"|{_PREVIOUS_YEAR.pattern}|{_THIS_YEAR.pattern}")
# 신청자격 쪽에 소득 기준 연도가 적혀 있을 수 있는 자리와 표기. 어느 기준의 연도인지 확정하지는 못해도, 이런 표기가 있으면 다른 쪽에서 찾지 않는다.
_ANY_INCOME_WORD = r"도시근로자|중위소득|월평균\s?소득"
_ANY_YEAR = re.compile(
    rf"{_YEAR_IN_SOURCE.pattern}|(?<!\d)\d{{2}}\s*년도|['’‘]\d{{2}}\s*년{_NOT_A_DATE}|\[\s*20\d{{2}}\s*\]")
# 가구원 수별 비율만 적은 원문에서 기본 비율로 볼 수 있는 가장 작은 가구원 수('3인 이상')
_BASE_HOUSEHOLD_SIZE = 3
# 가산값 짝('1인 10%p')이 무엇의 수인지 알려 주는 앞쪽 낱말. 출산자녀 수 가산은 가구원 수 가산이 아니다.
_EXTRA_LABEL = re.compile(r"세대원|가구원|자녀|출산|출생")
_EXTRA_LABEL_REACH = 80
# '출산자녀 1인 가구 20%', '출산자녀(태아 포함) 1인 가구 20%'처럼 '가구'가 적힌 짝이라도 자녀 낱말 바로 뒤나 거기서 이어진 짝이면 출산자녀 수 가산이다.
_CHILD_COUNT_PAIR = re.compile(
    r"(?:자녀|출산|출생)(?:가|수(?:에따라|별)?)?(?:\([^()]{0,10}\))?[(:]?"
    r"(?:\d인(?:이상)?가구[은는]?[(:]?\d+%(?:[pP]|포인트)?(?:가산)?\)?[,·]?)*$")
# 가산값 뒤에 오는 말(공백을 뺀 글). '%p'가 없으면 바로 뒤나 이어 적은 짝들 끝의 '가산'이 있어야 가산값이다. 없으면 최종 비율일 수 있다.
_EXTRA_UNIT = r"%(?:[pP]|포인트|(?:[,·]?\d인(?:가구)?[은는]?\d+%)*가산)"
# 요건 문구에 단위와 함께 적힌 비율. 가산값('20%p', '20%포인트')은 비율이 아니다.
_LISTED_PERCENT = re.compile(r"(?<!\d)(\d{1,3})\s*(?:%|퍼센트)(?![pP]|\s*포인트)")
# 모집 순위 한정 문구에 적힌 순위 숫자('1순위', '1·2순위', '1순위 및 2순위')와 한정하는 말
_RANKS_WRITTEN = re.compile(r"\d(?:\s*(?:[·ㆍ,/~]|및|와|과|또는)\s*\d)*\s*순위")
_RANK_LIMITING = re.compile(r"에\s*한\s*(?:합니다|하여|하며|함|해|정)|만\s*(?:을\s*)?(?:신청|모집|접수|공급|받)")
# 금액이 여럿 적힌 문구에서 그 요건의 금액 앞에 오는 낱말
_AMOUNT_WORDS = {"ASSETS": ("총자산", "자산"), "CAR_VALUE": ("자동차", "차량")}
# 소득 기준표 제목에 붙는 출산가구 표시('월평균 소득(‘23년 3월 28일 이후 출생한 자녀가 있는 가구)'). 자산 표에도 같은 말이 있어
# 소득 낱말 바로 뒤 괄호 안에 있을 때만 소득의 출산자녀 가산으로 본다.
_CHILDBIRTH_INCOME = re.compile(r"월평균\s*소득\s*\([^)]{0,40}?(?:출생|출산)한?\s*자녀가?\s*있는\s*가구")
# 완화 모집 공고가 참고로 적는 일반요건 괄호('[일반요건 : …]', '(일반요건: …)')와 그 괄호가 달린 번호 항목(① ② … 또는 ➀ ➁ …).
# 항목 머리가 그 기준을 배제한다고 적었으면 괄호 안 문구는 이번 모집의 요건이 아니다. 모두 공백을 뺀 글에서 찾는다.
_GENERAL_RULE = re.compile(r"[\[(]일반요건:")
_ITEM_MARK = re.compile(r"[①-⑳➀-➉]")
_WAIVED = {"INCOME": "소득요건배제", "ASSETS": "자산요건배제"}
# 판정에 쓸 요건을 잃은 자리에 두는 판단 보류 요건(kind UNRESOLVED). 서버는 세세한 요건(OTHER)은 판정을 막지 않는 목록으로만
# 보이지만, 이 요건은 판정을 막는다. 요건을 그냥 빼거나 목록으로 돌리면 남은 요건만으로 지원 가능이 된다.
UNRESOLVED = "UNRESOLVED"
_WITH_PARENTS = "APPLICANT_AND_PARENTS"
# 원문에서 찾아 넣는 소득·자산 검증 예외의 요건 id. 모델이 쓰는 id(r1, r2 …)와 겹치지 않는다.
_NOT_REVIEWED_ID = "not-reviewed"
_MISSING_REQUIREMENT = "모델 응답에서 빠진 요건이 있습니다. 공고문에서 신청자격을 확인해 주세요."
_PER_ROUTE_REQUIREMENT = "신청 대상마다 다른 요건이 있습니다. 공고문에서 신청자격을 확인해 주세요."
# 영구임대·국민임대 순위 표의 목에서 나온 경로 이름의 목 기호('사. 65세 이상 직계존속 부양자')
_ITEM_NAME = re.compile(r"^([가-하])\s*\.\s*")


@dataclass(frozen=True)
class Extracted:
    """data는 결과의 data.eligibility, evidence는 그 경로의 근거(원본 쪽 번호)다. conditions·condition_evidence는 applicationCondition 합치기용이다."""

    data: dict | None
    evidence: list[dict] = field(default_factory=list)
    conditions: list[dict] = field(default_factory=list)
    condition_evidence: list[dict] = field(default_factory=list)
    warnings: list[str] = field(default_factory=list)
    # data.targets의 순번 → 그 경로가 함께 속한 공급대상 이름들. 소득에 따라 임대조건이 갈리는 경로(가군 또는 나군)에만 있고,
    # 없는 경로는 supplyTarget 하나에 속한다.
    split_targets: dict[int, list[str]] = field(default_factory=dict)


@dataclass(frozen=True)
class SupplyGroups:
    """순위 표의 임대조건 칸이 적은, 한 목이 신청하는 공급표 신청자 묶음. 소득에 따라 갈리면 이름이 둘이다."""

    names: list[str]
    text: str
    page: int


def normalize(reply: dict, posted_date: object, source_pages: list[int], page_texts: dict[int, str],
              supply_groups: dict[str, SupplyGroups] | None = None) -> Extracted:
    """reply는 신청자격 단계 응답(requirements, qualifications, routes, rankLimit, exclusions)이다.
    posted_date는 모집공고일(YYYY-MM-DD), source_pages는 첨부 순서대로의 원본 쪽 번호, page_texts는 원본 쪽 번호 → 글(전체 쪽)이다.
    supply_groups는 순위 표의 목 글자 → 그 목의 신청자 묶음이다. 있으면 모델이 앞쪽 문장으로 고른 소속 대상보다 먼저 쓴다."""
    if not isinstance(reply.get("requirements"), list) or not isinstance(reply.get("routes"), list):
        return failed("AI 모델 응답의 신청자격 형식이 맞지 않습니다.")
    source = _Source(source_pages, page_texts, _posted_year(posted_date))
    warnings: list[str] = []
    reply = _with_parents_assets(_without_waived_general_rules(reply, source, warnings), source, warnings)
    reply = _with_not_reviewed(reply, source, warnings)
    answer = _Answer(reply, source, warnings)
    written = _routes(reply)
    routes = _recruited(written, reply.get("rankLimit"), source, warnings)
    named = [route for route in routes if route.name]
    evidence: list[dict] = []
    shared: list[str] = []
    if len(routes) == 1 and not named:
        # 대상별로 갈리지 않는 공고다. 요건·자격·요약이 모두 공고 전체에 적용된다.
        common = answer.group("eligibility.common", routes[0].requires, routes[0].qualifications, routes[0].summary, evidence)
    else:
        if len(named) < len(routes):
            warnings.append(f"신청자격: 이름이 없는 신청 경로 {len(routes) - len(named)}개를 뺐습니다.")
        # 경로가 둘 이상이면 모든 경로가 가리키는 요건이 공고 전체 요건이다. 경로가 하나면 그 대상의 요건으로 둔다(공급표에
        # 다른 대상이 있으면 서버가 그 대상을 '경로 없음'으로 알린다). 경로가 없으면 응답의 요건·자격 전부를 공고 전체로 본다.
        # 이름 없는 경로만 있으면 대상으로 나눌 수 없어, 그 경로들이 모두 가리킨 요건만 공고 전체 요건으로 둔다.
        if len(named) != 1:
            basis = named or routes
            shared = [name for name in answer.requirement_ids(basis) if all(name in route.requires for route in basis)]
        common = answer.group("eligibility.common", shared, [] if routes else answer.qualification_ids(), None, evidence)
        if not named and any(route.qualifications or set(route.requires) - set(shared) for route in routes):
            # 이름 없는 경로들의 서로 다른 요건은 실을 곳이 없다. 공통 요건만으로 충족되지 않게 판단 보류(UNRESOLVED)를 둔다.
            common["requirements"].append({"kind": UNRESOLVED, "asWritten": _PER_ROUTE_REQUIREMENT})
    # 경로 분류는 경로 이름이 먼저다(주거약자용 신혼부부의 소속 대상이 '신혼부부·한부모가족'이어도 주거약자다). 이름으로 정하지 못하면
    # 그 경로가 속한 공급대상 이름으로 정한다(1순위 → 가군). 서버는 이 분류로 경로를 공급대상에 잇는다.
    grouped = [(supply_groups or {}).get(_item_letter(route.name)) for route in named]
    named = [replace(route, supply_target=group.names[0]) if group else route for route, group in zip(named, grouped)]
    targets = [{"target": route.name, "supplyTarget": route.supply_target or route.name,
                "groups": target_groups.groups(route.name) or target_groups.groups(route.supply_target),
                **answer.group(f"eligibility.targets[{index}]", [name for name in route.requires if name not in shared],
                               route.qualifications, route.summary, evidence)}
               for index, route in enumerate(named)]
    split_targets = {index: group.names for index, group in enumerate(grouped) if group and len(group.names) > 1}
    for index in split_targets:
        # 어느 군의 임대조건이 적용되는지는 신청자의 소득에 달려 있다. 판정하지 않고 원문 그대로 목록에 보인다.
        requirements = targets[index]["requirements"]
        evidence.append({"path": f"eligibility.targets[{index}].requirements[{len(requirements)}]",
                         "page": grouped[index].page, "quote": grouped[index].text})
        requirements.append({"kind": "OTHER", "asWritten": grouped[index].text})
    answer.warn_unused(written)
    exclusions = []
    for item in checks.objects(reply.get("exclusions")):
        title = _limited(item.get("title"))
        if not title:
            continue
        body = _limited(item.get("body"))
        page = source.page_with(item, body or title)
        if page is not None:
            evidence.append({"path": f"eligibility.exclusions[{len(exclusions)}]", "page": page, "quote": body or title})
        exclusions.append({"title": title, "body": body})
    data = {"common": common, "targets": targets, "exclusions": exclusions}
    conditions, condition_evidence = _conditions(data, evidence, split_targets)
    return Extracted(data, evidence, conditions, condition_evidence, list(dict.fromkeys(warnings)), split_targets)


def failed(reason: str) -> Extracted:
    return Extracted(None, warnings=[f"신청자격을 읽지 못했습니다: {reason}"])


@dataclass(frozen=True)
class _Source:
    # 신청자격 단계에 보낸 원본 쪽 번호(첨부 순서). 요건의 근거는 이 쪽에서만 찾는다.
    pages: list[int]
    # 원본 쪽 번호 → 글. 보내지 않은 쪽도 있다.
    texts: dict[int, str]
    posted_year: int | None

    def page_with(self, item: dict, text: str) -> int | None:
        """text의 낱말이 모두 있는 원본 쪽 번호. 항목이 가리킨 첨부 쪽을 먼저 보고, 거기 없으면 나머지 쪽을 앞에서부터 본다.
        모델은 첨부 순번 대신 원본 쪽 번호를 적기도 한다. 문구가 원문에 있는지가 근거이고 쪽 번호는 찾아갈 곳일 뿐이라, 문구가 실제로 있는 쪽을 근거 쪽으로 쓴다.
        낱말마다 찾는 기준은 마지막 근거 검사(checks.missing_words)와 같다."""
        if not text.split():
            return None
        attached = item.get("page")
        cited = [self.pages[attached - 1]] if _whole(attached) and 1 <= attached <= len(self.pages) else []
        for page in [*cited, *(page for page in self.pages if page not in cited)]:
            if not checks.missing_words(text, self.texts.get(page, "")):
                return page
        return None

    def states_size_extra(self, size: int, extra: int, base: int) -> bool:
        """신청자격 쪽 어디든 '1인 20%p', '1인 가구 20%p', '1인가구(20%p↑)', '1인 가구 20%, 2인 가구 10% 가산'처럼 가구원 수와
        가산값이 짝으로 적혀 있는지. '2인 이상 20%p', 출산자녀 줄의 '1인 10%p'(출산자녀 수 가산)는 가구원 수 가산이 아니라 맞추지 않는다.
        가산 뒤 최종 비율은 기본 비율(base)보다 작을 수 없어, 기본 비율 이상인 값은 최종 비율을 잘못 옮긴 것으로 보고 맞추지 않는다."""
        if extra >= base:
            return False
        # 소득 기준표 머리글은 '1인가구(20%p↑)'처럼 괄호 안에 적기도 한다.
        pattern = re.compile(rf"(?<!\d){size}인(가구)?[은는]?[(:]?{extra}{_EXTRA_UNIT}")
        for page in self.pages:
            compact = checks.compact_text(self.texts.get(page, ""))
            for match in pattern.finditer(compact):
                # '1인 10%p'는 출산자녀 줄에도 있다. 짝에 '가구'가 없으면 바로 앞 낱말이 세대원·가구원일 때만 가구원 수 가산이다.
                before = compact[max(0, match.start() - _EXTRA_LABEL_REACH):match.start()]
                labels = _EXTRA_LABEL.findall(before)
                if (not _CHILD_COUNT_PAIR.search(before) if match[1] else labels and labels[-1] in ("세대원", "가구원")):
                    return True
        return False

    def only_in_waived_general_rule(self, kind: str, text: str) -> bool:
        """text가 신청자격 쪽에서 일반요건 괄호 안에만 적혀 있고, 그 괄호 가운데 그 기준(kind)을 배제한다고 적은 번호 항목에 달린 것이
        있는지. '③ 소득요건 배제' 아래 '[일반요건 : … 100% 이하 …]'의 문구가 그렇다. 괄호 밖에도 같은 문구가 있거나, 문구가 원문에
        이어진 글로 없으면 아니다.
        항목 머리와 괄호가 쪽을 넘겨 적히기도 해서 신청자격 쪽을 이어 붙여 본다. 쪽 글에는 같은 내용이 두 번(쪽 전체 글과 모델이 본 글)
        들어 있어, 쪽을 넘긴 괄호는 그중 한 번만 머리 바로 뒤에 온다. 그래서 문구가 있는 괄호가 모두 배제 항목의 것이기까지는 요구하지 않는다."""
        needle = checks.compact_text(text)
        whole = "".join(checks.compact_text(self.texts.get(page, "")) for page in self.pages)
        rules = _general_rules(whole, _WAIVED[kind])
        found = [match.start() for match in re.finditer(re.escape(needle), whole)] if needle else []
        waived = [next((waived for start, end, waived in rules if start <= at and at + len(needle) <= end), None) for at in found]
        return None not in waived and any(waived)

    @cached_property
    def recruit_zones(self) -> recruit_zones.RecruitZones | None:
        return recruit_zones.read(self.texts)

    @cached_property
    def minors_accepted(self) -> str | None:
        return next(filter(None, (eligibility_exceptions.minors_accepted(self.texts.get(page, "")) for page in self.pages)), None)

    @cached_property
    def not_reviewed(self) -> eligibility_exceptions.NotReviewed | None:
        return next(filter(None, (eligibility_exceptions.not_reviewed(self.texts.get(page, "")) for page in self.pages)), None)

    @cached_property
    def counts_parents_assets(self) -> bool:
        return any(eligibility_exceptions.counts_parents_assets(self.texts.get(page, "")) for page in self.pages)

    @cached_property
    def relaxed_no_house(self) -> dict | None:
        """무주택 요건을 완화한다고 적은 문구의 근거 {page, quote}. 없으면 None이다. 신청자격 절은 '무주택세대구성원'이라고만 쓰고 완화
        조건은 첫 쪽 요약표에만 적는 공고가 있어(양산 행복주택) 신청자격 쪽이 아닌 쪽에서도 찾는다."""
        found = no_house_relaxation.clearest(self.texts, self.pages)
        return {"page": found[0], "quote": found[1]} if found else None


@dataclass(frozen=True)
class _Route:
    name: str
    supply_target: str
    rank: int | None
    requires: list[str]
    qualifications: list[str]
    summary: str | None


def _routes(reply: dict) -> list[_Route]:
    return [_Route(_limited(item.get("name")), _limited(item.get("supplyTarget")),
                   item.get("rank") if _whole(item.get("rank")) else None,
                   _names(item.get("requires")), _names(item.get("anyOfQualifications")),
                   _limited(item.get("summary")) or None)
            for item in checks.objects(reply.get("routes"))]


def _without_waived_general_rules(reply: dict, source: _Source, warnings: list[str]) -> dict:
    """완화 모집 공고는 '③ 소득요건 배제' 아래에 '[일반요건 : … 100% 이하 …]'처럼 이번에 적용하지 않는 일반요건을 참고로 적는다.
    모델이 그 괄호 안 문구를 요건으로 옮기기도 한다(완주 행복주택 실측: 소득요건을 배제한 청년 계층의 경로에 소득 100% 요건이 붙어,
    받을 수 있는 사람이 미충족으로 판정됐다. 문구도 숫자도 원문에 있어 대조로는 걸러지지 않는다). 문구가 그런 괄호 안에만 있는
    소득·자산 요건은 응답에서 빼고 경로가 가리키지 않게 한 뒤 뺀 것을 알린다.
    자동차가액은 빼지 않는다. 같은 괄호에 적혀 있어도 '총자산요건 배제(단, 자동차가액은 … 이하)'로 남긴 기준이다.
    다른 요건의 선택지(ANY_OF의 options)는 빼면 남은 선택지만으로 판정돼 건드리지 않는다."""
    requirements = checks.objects(reply["requirements"])
    options = {name for item in requirements if item.get("kind") == "ANY_OF" for name in _names(item.get("options"))}
    kept, waived = [], set()
    for item in requirements:
        kind, text = item.get("kind"), _limited(item.get("text"))
        if kind in _WAIVED and item.get("id") not in options and source.only_in_waived_general_rule(kind, text):
            waived.add(item.get("id"))
            warnings.append(f"신청자격: 이번 모집에 적용하지 않는다고 적은 기준의 일반요건 문구를 옮긴 {_KIND_NAMES[kind]} 요건을"
                            f" 뺐습니다('{_short(text)}').")
        else:
            kept.append(item)
    if not waived:
        return reply
    routes = [{**route, "requires": [name for name in _names(route.get("requires")) if name not in waived]}
              for route in checks.objects(reply["routes"])]
    return {**reply, "requirements": kept, "routes": routes}


def _with_not_reviewed(reply: dict, source: _Source, warnings: list[str]) -> dict:
    """수급자 등은 소득·자산을 검증하지 않는다고 적은 문장을 모델이 빠뜨렸으면, 그 기준이 붙은 경로에 판정하지 않는 요건으로 넣는다.
    기준은 그대로 판정한다. 누가 수급자인지 입력받지 않아, 기준을 풀면 기준을 넘은 사람이 모두 지원 가능으로 나온다."""
    found, requirements = source.not_reviewed, checks.objects(reply["requirements"])
    if not found or any(eligibility_exceptions.not_reviewed(_limited(item.get("text"))) for item in requirements):
        return reply
    limited = {item.get("id") for item in requirements if item.get("kind") in found.kinds}
    limited |= {item.get("id") for item in requirements if item.get("kind") == "ANY_OF" and limited.intersection(_names(item.get("options")))}
    routes = checks.objects(reply["routes"])
    used = [bool(limited.intersection(_names(route.get("requires")))) for route in routes]
    # 어느 경로도 쓰지 않는 기준은 결과에 남지 않는다. 경로가 없는 공고는 요건을 모두 공통으로 싣는다.
    if not limited or (routes and not any(used)):
        return reply
    warnings.append(f"신청자격: 모델이 빠뜨린 소득·자산 검증 예외를 원문에서 찾아 목록에 넣었습니다('{_short(found.text)}').")
    routes = [{**route, "requires": [*_names(route.get("requires")), _NOT_REVIEWED_ID]} if applies else route
              for route, applies in zip(routes, used, strict=True)]
    return {**reply, "requirements": [*requirements, {"id": _NOT_REVIEWED_ID, "kind": "OTHER", "text": found.text}], "routes": routes}


def _with_parents_assets(reply: dict, source: _Source, warnings: list[str]) -> dict:
    """순위표는 '본인과 부모의 자산이 … 자산기준을 충족'이라 하고 금액은 다른 표에 적은 공고에서, 모델은 금액 줄만 보고 세대 자산으로
    옮긴다(LH 청년 매입임대 2순위 실측). 부모와 따로 사는 청년은 부모 자산을 모른 채 충족으로 나온다. 소득을 부모까지 합쳐 보는 경로의
    자산·자동차가액을 본인과 부모의 것으로 바로잡는다. 서버는 부모 자산을 입력받지 않아 이 요건을 판정하지 않고 목록에 둔다.
    부모 소득을 보지 않는 경로도 같은 요건을 직접이나 선택지로 가리키면 그 경로에는 모델이 옮긴 요건을 그대로 둔다."""
    requirements, routes = checks.objects(reply["requirements"]), checks.objects(reply["routes"])
    incomes = {item.get("id") for item in requirements if item.get("kind") == "INCOME" and item.get("scope") == _WITH_PARENTS}
    if not incomes or not source.counts_parents_assets:
        return reply
    wanted = [_names(route.get("requires")) for route in routes]
    counting = [bool(incomes.intersection(names)) for names in wanted]
    options = {name for item in requirements if item.get("kind") == "ANY_OF" for name in _names(item.get("options"))}
    corrected, renamed = [], {}
    for item in requirements:
        name, text = item.get("id"), _limited(item.get("text"))
        used = [counts for counts, names in zip(counting, wanted, strict=True) if name in names]
        own = item.get("scope") == "APPLICANT" and "본인" in text and "부모" not in text
        # 경로가 없는 공고는 요건을 모두 공통으로 싣는다.
        if item.get("kind") not in ("ASSETS", "CAR_VALUE") or item.get("scope") == _WITH_PARENTS or own or (routes and not any(used)):
            corrected.append(item)
            continue
        warnings.append(f"{_warning_label(text, item['kind'])}: 공고문이 본인과 부모의 자산을 함께 본다고 적어"
                        " 부모 소득까지 보는 대상에서는 판정하지 않고 목록으로 남깁니다.")
        if not routes or (all(used) and name not in options):
            corrected.append({**item, "scope": _WITH_PARENTS})
        else:
            renamed[name] = f"{name}-parents"
            corrected += [item, {**item, "id": renamed[name], "scope": _WITH_PARENTS}]
    routes = [{**route, "requires": [renamed.get(name, name) for name in names]} if counts else route
              for route, names, counts in zip(routes, wanted, counting, strict=True)]
    return {**reply, "requirements": corrected, "routes": routes}


def _general_rules(whole: str, waived: str) -> list[tuple[int, int, bool]]:
    """공백을 뺀 글 whole의 일반요건 괄호마다 (시작, 끝, 그 괄호가 달린 번호 항목의 머리에 waived('소득요건배제')가 적혀 있는지).
    괄호가 다음 번호 항목 전에 닫히지 않으면 어디까지가 일반요건인지 알 수 없어 세지 않는다."""
    rules = []
    for opened in _GENERAL_RULE.finditer(whole):
        marks = [mark.start() for mark in _ITEM_MARK.finditer(whole, 0, opened.start())]
        following = _ITEM_MARK.search(whole, opened.end())
        end = _bracket_end(whole, opened.start(), following.start() if following else len(whole))
        if end is not None:
            rules.append((opened.start(), end, bool(marks) and waived in whole[marks[-1]:opened.start()]))
    return rules


def _bracket_end(text: str, start: int, limit: int) -> int | None:
    """start에서 열린 괄호가 닫힌 바로 뒤 자리. limit 전에 닫히지 않으면 None이다. 둥근 괄호는 안에 든 괄호의 짝을 센다."""
    if text[start] == "[":
        closed = text.find("]", start, limit)
        return closed + 1 if closed >= 0 else None
    depth = 0
    for index in range(start, limit):
        depth += {"(": 1, ")": -1}.get(text[index], 0)
        if depth == 0:
            return index + 1
    return None


def _recruited(routes: list[_Route], limit: object, source: _Source, warnings: list[str]) -> list[_Route]:
    """이번 모집이 받지 않는 순위의 경로를 뺀다. 한정 문구가 원문 쪽에 있고, 그 문구에 적힌 순위가 ranks와 같고,
    한정하는 말('…에 한합니다', '…만 신청')이 있을 때만 뺀다. 순위 설명 문장이나 더 많은 순위를 받는다는 문장으로는 빼지 않는다.
    모델이 한정을 잘못 읽으면 정상 경로가 빠지므로, 확인하지 못하면 경로를 모두 남기고 경고한다."""
    if not isinstance(limit, dict):
        return routes
    ranks = [rank for rank in limit.get("ranks") or [] if _whole(rank)] if isinstance(limit.get("ranks"), list) else []
    text = _limited(limit.get("text"))
    written = {int(digit) for match in _RANKS_WRITTEN.finditer(text) for digit in re.findall(r"\d", match.group())}
    stated = bool(ranks) and written == set(ranks) and _RANK_LIMITING.search(text)
    if not stated or source.page_with(limit, text) is None:
        warnings.append("신청자격: 모집 순위 한정 문구를 원문에서 확인하지 못해 모든 순위의 신청 경로를 남겼습니다.")
        return routes
    kept = [route for route in routes if route.rank is None or route.rank in ranks]
    # 순위가 붙은 경로가 하나도 남지 않으면 모델이 경로의 순위를 잘못 붙인 것이다.
    if len(kept) < len(routes) and not any(route.rank is not None for route in kept):
        warnings.append("신청자격: 모집 순위 한정에 맞는 신청 경로가 없어 모든 순위의 경로를 남겼습니다.")
        return routes
    dropped = [route.name or "이름 없는 경로" for route in routes if route not in kept]
    if dropped:
        warnings.append(f"신청자격: 이번 모집은 {'·'.join(str(rank) for rank in ranks)}순위만 받아 다른 순위 경로를 뺐습니다"
                        f"({', '.join(dropped)}).")
    return kept


class _Answer:
    """모델 응답의 요건·자격을 id로 찾아 계약 모양으로 바꾼다. 같은 요건을 여러 경로가 가리켜도 한 번만 바꾼다."""

    def __init__(self, reply: dict, source: _Source, warnings: list[str]):
        self.source, self.warnings = source, warnings
        self.raw_requirements = _by_id(reply.get("requirements"))
        self.raw_qualifications = _by_id(reply.get("qualifications"))
        self.converted: dict[str, tuple[dict, list[dict | None]] | None] = {}

    def requirement_ids(self, routes: list[_Route]) -> list[str]:
        """경로가 가리키는 요건 id를 응답에 적힌 순서로. 경로가 없으면 다른 요건의 선택지가 아닌 요건 전부다."""
        if routes:
            return [name for name in self.raw_requirements if any(name in route.requires for route in routes)]
        return [name for name in self.raw_requirements if name not in self._option_ids()]

    def qualification_ids(self) -> list[str]:
        return list(self.raw_qualifications)

    def group(self, path: str, requirement_ids: list[str], qualification_ids: list[str], summary: str | None,
              evidence: list[dict]) -> dict:
        """묶음(공고 전체나 경로 하나)의 계약 값을 만들고, 원문에서 확인한 항목의 근거를 evidence에 더한다."""
        requirements, qualifications = [], []
        missing = {"kind": UNRESOLVED, "asWritten": _MISSING_REQUIREMENT}
        converted_items: list[tuple[dict, list[dict | None]]] = []
        for name in dict.fromkeys(requirement_ids):
            converted = self._requirement(name)
            if converted is None:
                self.warnings.append(f"신청자격: 경로가 가리킨 요건({name})이 응답에 없어 판단 보류로 남겼습니다.")
                if all(value != missing for value, _ in converted_items):
                    converted_items.append((dict(missing), [None]))
                continue
            value, quotes = converted
            # 같은 요건을 여러 경로가 가리켜도 결과의 묶음마다 따로 둔다(뒤 단계가 한 묶음만 고쳐도 다른 묶음이 바뀌지 않게).
            converted_items.append((copy.deepcopy(value), quotes))
        for value, quotes in _fold_bonus_tiers(converted_items, self.warnings):
            for suffix, quote in zip(["", *(f".options[{index}]" for index in range(len(quotes) - 1))], quotes):
                if quote:
                    evidence.append({"path": f"{path}.requirements[{len(requirements)}]{suffix}", **quote})
            requirements.append(value)
        for name in dict.fromkeys(qualification_ids):
            item = self.raw_qualifications.get(name)
            exact_name = _limited(item.get("name")) if item else ""
            if not exact_name:
                self.warnings.append(f"신청자격: 경로가 가리킨 직접 확인 자격({name})에 이름이 없어 뺐습니다.")
                continue
            text = _limited(item.get("text"))
            page = self.source.page_with(item, text or exact_name)
            if page is not None:
                evidence.append({"path": f"{path}.qualifications[{len(qualifications)}]", "page": page,
                                 "quote": text or exact_name})
            qualifications.append({"exactName": exact_name, "legalBasis": _limited(item.get("law")) or None,
                                   "conditionsAsWritten": text})
        return {"requirements": requirements, "qualifications": qualifications, "summary": summary}

    def warn_unused(self, routes: list[_Route]) -> None:
        """경로가 있는데 어느 경로도 가리키지 않은 요건·자격은 결과에 없다. 모델이 연결을 빠뜨린 것일 수 있어 알린다.
        routes는 모델이 쓴 경로 전부다. 모집하지 않는 순위라 뺀 경로의 요건은 빠뜨린 것이 아니다."""
        if not routes:
            return
        used = {name for route in routes for name in route.requires} | self._option_ids()
        qualified = {name for route in routes for name in route.qualifications}
        for label, key, unused in (
                ("요건", "text", [item for name, item in self.raw_requirements.items() if name not in used]),
                ("직접 확인 자격", "name", [item for name, item in self.raw_qualifications.items() if name not in qualified])):
            if unused:
                written = ", ".join(f"'{_short(item.get(key))}'" for item in unused)
                self.warnings.append(f"신청자격: 어느 신청 경로에도 쓰이지 않은 {label} {len(unused)}개를 뺐습니다({written}).")

    def _option_ids(self) -> set[str]:
        return {name for item in self.raw_requirements.values() if item.get("kind") == "ANY_OF"
                for name in _names(item.get("options"))}

    def _requirement(self, name: str) -> tuple[dict, list[dict | None]] | None:
        """(계약의 요건, [요건 근거, 선택 요건 근거…])를 돌려준다. 근거는 원문에서 확인한 것만 있고 아니면 None이다."""
        if name not in self.converted:
            item = self.raw_requirements.get(name)
            if item is None:
                self.converted[name] = None
            else:
                value, quote = _requirement(item, self.source, self.warnings, nested=False)
                quotes = [quote]
                if value["kind"] == "ANY_OF":
                    options = [self._option(option) for option in _names(item.get("options"))]
                    value["options"] = [option for option, _ in options]
                    quotes += [option_quote for _, option_quote in options]
                    value, quotes = _adult_or_excepted_minor(value, quotes, self.source)
                self.converted[name] = (value, quotes)
        return self.converted[name]

    def _option(self, name: str) -> tuple[dict, dict | None]:
        """응답에 없는 선택 요건은 OTHER로 채운다. 빼면 남은 선택지만으로 판정된다."""
        if name not in self.raw_requirements:
            self.warnings.append(f"신청자격: 선택 요건({name})이 응답에 없어 목록으로 남겼습니다.")
            return {"kind": "OTHER", "asWritten": _MISSING_REQUIREMENT}, None
        return _requirement(self.raw_requirements[name], self.source, self.warnings, nested=True)


def _fold_bonus_tiers(items: list[tuple[dict, list[dict | None]]], warnings: list[str]) -> list[tuple[dict, list[dict | None]]]:
    """모델이 가산 기준표의 줄마다 요건을 따로 내기도 한다(탑석센트럴자이 실측: 자산 '그 밖의 경우 41,700만원'과
    '출생 자녀 1명 45,900만원'·'2명 이상 50,000만원'). 따로 두면 모두 함께 맞아야 하는 조건이 되어, 가산 대상도 기본 기준을
    넘으면 미충족이 된다. 같은 종류·범위에서 가산이 없는 요건이 하나이고 나머지가 모두 가산 요건이면, 나머지의 가산을 기본 요건에
    붙이고 따로 판정하지 않는다."""
    groups: dict[tuple, list[int]] = {}
    for index, (value, _) in enumerate(items):
        if value["kind"] in ("INCOME", "ASSETS", "CAR_VALUE"):
            groups.setdefault((value["kind"], value.get("scope")), []).append(index)
    dropped: set[int] = set()
    for indexes in groups.values():
        bases = [index for index in indexes if not items[index][0]["adjustments"]]
        tiers = [index for index in indexes if items[index][0]["adjustments"]]
        if len(bases) != 1 or not tiers:
            continue
        base = items[bases[0]][0]
        for index in tiers:
            base["adjustments"] += items[index][0]["adjustments"]
        dropped.update(tiers)
        written = ", ".join(f"'{_short(items[index][0]['asWritten'])}'" for index in tiers)
        warnings.append(f"{_warning_label(base['asWritten'], base['kind'])}: 가산 기준 {len(tiers)}개({written})를 따로 판정하지 않고"
                        " 이 요건의 가산으로 붙였습니다.")
    return [item for index, item in enumerate(items) if index not in dropped]


def _is_adult(requirement: dict) -> bool:
    return (requirement["kind"] == "AGE" and requirement["scope"] == "APPLICANT"
            and (requirement["minimum"], requirement["maximum"]) == (19, None))


def _adult_or_excepted_minor(value: dict, quotes: list[dict | None], source: _Source) -> tuple[dict, list[dict | None]]:
    """모델은 '미성년자는 신청할 수 없습니다. 단, … 미성년자도 신청 가능합니다'를 성년 요건 하나로도, 성년이거나 예외에 드는 미성년이라는
    선택 요건으로도 옮긴다(LH 매입임대 같은 공고의 두 답). 선택 요건은 서버가 판정하지 않는 목록으로 두어 나이가 안내에서 빠지므로,
    두 답이 같은 결과가 되게 예외가 붙은 성년 요건으로 바꾼다."""
    adults = [index for index, option in enumerate(value["options"]) if _is_adult(option)]
    others = [option for option in value["options"] if not _is_adult(option)]
    exception = source.minors_accepted or (value["asWritten"] if quotes[0] else None)
    # 문구에 '미성년'만 있어서는 안 된다. '세대주인 미성년자 또는 외국국적동포'처럼 나이와 무관한 길을 함께 적기도 한다.
    minors_only = (eligibility_exceptions.minors_accepted(value["asWritten"])
                   or all("미성년" in option["asWritten"] for option in others))
    if len(adults) != 1 or not others or any(option["kind"] != "OTHER" for option in others) or not minors_only or not exception:
        return value, quotes
    adult = {**value["options"][adults[0]], "adjustments": [{"kind": "OTHER", "asWritten": exception}]}
    return adult, [quotes[adults[0] + 1]]


def _relaxed_no_house(item: dict, text: str, source: _Source) -> dict | None:
    """무주택 요건(text)을 완화한 공고의 완화 조건 근거 {page, quote}. 완화하지 않았으면 None이다.
    요건 문구에 완화 조건이 적혀 있으면 그 문구를 쓴다. '무주택세대구성원'만 옮긴 요건은 그대로 보이면 완화 전 조건으로 읽히므로
    공고의 완화 문구로 바꾼다."""
    page = source.page_with(item, text) if no_house_relaxation.statements(text) else None
    return {"page": page, "quote": text} if page is not None else source.relaxed_no_house


def _requirement(item: dict, source: _Source, warnings: list[str], nested: bool) -> tuple[dict, dict | None]:
    """근거 쪽이 없거나, 읽을 수 없거나 원문과 맞는지 확정하지 못한 숫자가 하나라도 있으면 그 요건의 숫자를 모두 비운다."""
    text = _limited(item.get("text"))
    kind = item.get("kind") if item.get("kind") in KINDS else "OTHER"
    if kind == "ANY_OF" and nested:
        kind = "OTHER"
    relaxed = _relaxed_no_house(item, text, source) if kind == "NO_HOUSE" else None
    if relaxed:
        # 서버의 무주택 조건은 집이 한 채라도 있으면 미충족이다. 회원 정보에는 집의 지역과 가격이 없어 완화 조건은 판정하지 못하므로
        # 판정하지 않는 목록(OTHER)으로 둔다.
        warnings.append(f"신청자격: 무주택 요건을 완화한 공고라 무주택 요건('{_short(text)}')을 판정에 쓰지 않습니다."
                        f" 완화 조건은 공고문 p.{relaxed['page']}의 '{_short(relaxed['quote'])}'입니다.")
        return {"kind": "OTHER", "asWritten": relaxed["quote"]}, dict(relaxed)
    page = source.page_with(item, text)
    page_text = source.texts.get(page, "") if page is not None else ""
    label = _warning_label(text, kind)
    if nested and page is None:
        # 서버는 선택 요건마다 근거를 보지 않는다. 원문에 없는 선택 요건은 조건으로 바꾸지 못하는 OTHER로 두어 ANY_OF 전체가 판정하지 않는 목록이 되게 한다.
        warnings.append(f"{label}: 근거 쪽에서 이 문구를 찾지 못해 판정하지 않고 목록으로 남깁니다.")
        return {"kind": "OTHER", "asWritten": text}, None
    found = _Numbers()
    result = {"kind": kind, "asWritten": text}
    scope = item.get("scope") if item.get("scope") in SCOPES else None
    if kind in ("AGE", "NO_HOUSE", "INCOME", "ASSETS", "CAR_VALUE", "NO_CAR"):
        result["scope"] = scope
    if kind in ("AGE", "MARRIAGE_PERIOD"):
        for name in ("minimum", "maximum") if kind == "AGE" else ("maximum",):
            adult = kind == "AGE" and name == "minimum" and item.get(name) == 19 and _ADULT.search(text)
            result[name] = 19 if adult else _number_in_text(item.get(name), text, found)
    if not nested and _is_adult(result) and source.minors_accepted:
        result["adjustments"] = [{"kind": "OTHER", "asWritten": source.minors_accepted}]
    if kind == "INCOME":
        result["incomeStandard"] = item.get("standard") if item.get("standard") in INCOME_STANDARDS else None
        result["incomeBaseYear"] = _income_year(item.get("year"), source.posted_year, found)
        result["percent"], result["householdSizeExtraPercent"] = _income_percents(item, text, page_text, source, found,
                                                                                 label, warnings)
    if kind in ("INCOME", "ASSETS", "CAR_VALUE"):
        result["adjustments"] = [
            {"kind": adjustment["kind"], "asWritten": _limited(adjustment.get("text"))}
            for adjustment in checks.objects(item.get("adjustments")) if adjustment.get("kind") in ADJUSTMENTS
        ]
    if kind == "INCOME" and not any(item["kind"] == "CHILDBIRTH" for item in result["adjustments"]):
        _childbirth_income(result, label, page, page_text, warnings)
    if kind in ("ASSETS", "CAR_VALUE"):
        written = _text(item.get("amount")).strip()
        result["amountAsWritten"] = written or None
        result["maximumKrw"] = _amount_in_text(written, text, page_text, _AMOUNT_WORDS[kind], found)
    if kind == "RESIDENCE":
        result["regions"] = [region.strip() for region in item.get("regions") or [] if isinstance(region, str) and region.strip()]
        if source.recruit_zones and source.recruit_zones.limits(text, result["regions"]):
            result["regions"] = list(source.recruit_zones.recruited)
            warnings.append(f"{label}: 공고문의 모집권역 목록에서 공고 제목의 지역본부가 속한 권역({'·'.join(result['regions'])})만 거주지역으로 두었습니다."
                            if result["regions"] else
                            f"{label}: 이 공고가 모집하는 권역을 공고 제목에서 정하지 못해 판정하지 않고 목록으로 남깁니다.")
        months = item.get("months")
        result["minimumMonths"] = months if _whole(months) and months >= 0 else None
        if months is not None and result["minimumMonths"] is None:
            found.unreadable.append(f"개월 수가 아닌 거주기간({months})")
        elif result["minimumMonths"] is not None and not _contains_months(months, text, page_text):
            found.unverified.append(f"원문 쪽에 없는 거주기간({months}개월)")
    if kind == "FAMILY_TYPE":
        wanted = item.get("familyTypes") or []
        result["familyTypes"] = [value for value in FAMILY_TYPES if value in wanted]
    if (kind == "INCOME" and not _text(item.get("year")).strip() and result["percent"] is not None
            and page is not None and not found.unreadable and not found.unverified):
        # 서버는 기준 연도가 없으면 소득 기준표를 찾지 못해 소득 요건을 판정에서 말없이 뺀다. 숫자가 남을 요건만 원문에서 연도를 찾는다.
        result["incomeBaseYear"] = _source_year(result["incomeStandard"], source, label, warnings, found)
    if page is None:
        warnings.append(f"{label}: 근거 쪽에서 이 문구를 찾지 못해 판정에 쓰지 않고 목록으로만 남깁니다.")
    if found.unreadable or found.unverified or page is None:
        for name in _NUMBERS:
            if name in result:
                result[name] = [] if name == "householdSizeExtraPercent" else None
        # 거주기간을 비우고 지역만 남기면 서버가 '지역 거주'만 판정해 넓어지므로 지역도 비운다(목록).
        if kind == "RESIDENCE":
            result["regions"] = []
    if found.unreadable:
        warnings.append(f"{label}: 숫자를 읽지 못해 판정하지 않고 목록으로 남깁니다({', '.join(found.unreadable)}).")
    elif found.unverified and page is not None:
        warnings.append(f"{label}: 숫자 확인 필요. 모델이 적은 문구와 원문 p.{page} 글에 대조했지만 이 숫자가 맞는지 확정하지 못해 판정하지 않고"
                        f" 목록으로 남깁니다({', '.join(found.unverified)}).")
    return result, ({"page": page, "quote": text} if page is not None else None)


def _childbirth_income(result: dict, label: str, page: int | None, page_text: str, warnings: list[str]) -> None:
    """모델이 출산자녀 가산을 자산·자동차에만 달고 소득에는 빠뜨리기도 한다(탑석센트럴자이 실측). 가산을 빠뜨리면 받을 수 있는
    사람이 미충족으로 나와, 근거 쪽 소득 기준표 제목에 출산가구 표시가 있으면 그 문구를 원문으로 가산을 붙이고 어떻게 붙였는지 알린다."""
    match = _CHILDBIRTH_INCOME.search(_SPACES.sub(" ", page_text))
    if not match:
        return
    written = _short(_SPACES.sub(" ", match.group()))
    result["adjustments"].append({"kind": "CHILDBIRTH", "asWritten": written})
    warnings.append(f"{label}: 소득 출산자녀 가산을 모델이 빠뜨려, 원문 p.{page}의 소득 기준표 제목 '{written}'을 근거로 붙였습니다.")


@dataclass
class _Numbers:
    """요건 숫자를 읽으며 모은 문제. unreadable은 숫자로 쓸 수 없는 값, unverified는 원문과 맞는지 확인하지 못한 값이다."""

    unreadable: list[str] = field(default_factory=list)
    unverified: list[str] = field(default_factory=list)


def _income_percents(item: dict, text: str, page_text: str, source: _Source, found: _Numbers,
                     label: str, warnings: list[str]) -> tuple[int | None, list[dict]]:
    """기본 비율과 가구원 수별 가산(기본 비율에 더하는 값)을 돌려준다. 모델은 원문 방식대로 최종 비율(percentBySize)이나
    가산값(extraBySize)을 낸다. 기본 비율 없이 가구원 수별 최종 비율만 있으면 가장 큰 가구원 수('3인 이상')의 비율을 기본으로 본다.
    기본 비율은 text에, 가구원 수별 최종 비율은 text나 근거 쪽 글에 단위와 함께 있어야 한다. 가산값은 최종 비율 대신 신청자격 쪽 어디든
    '가구원 수 + 가산값' 짝('1인 20%p')으로 적혀 있어도 된다(요건 문장과 기준표가 다른 쪽에 있는 공고).
    문구가 비율이 나란한 기준표 머리글이면 모델이 옮긴 기본 비율을 _lowest_listed_base로 다시 맞추고 바로잡은 것을 알린다."""
    finals = {entry["size"]: entry["percent"] for entry in checks.objects(item.get("percentBySize"))
              if _whole(entry.get("size")) and entry["size"] >= 1 and _whole(entry.get("percent"))}
    extras = {entry["size"]: entry["extra"] for entry in checks.objects(item.get("extraBySize"))
              if _whole(entry.get("size")) and entry["size"] >= 1 and _whole(entry.get("extra"))}
    base = item.get("percent")
    if base is None and finals and max(finals) >= _BASE_HOUSEHOLD_SIZE:
        base = finals.pop(max(finals))
    # 기본 비율은 주 숫자라 요건 문구 안에 있어야 한다. 쪽 글의 다른 대상 비율로 맞춰지면 다른 기준을 읽었을 수 있다.
    base = _number_in_text(base, text, found)
    if base is None:
        if finals or extras:
            found.unreadable.append("기본 소득 비율이 없는 가구원 수별 비율")
        return None, []
    lowest = _lowest_listed_base(base, extras, finals, text, source)
    if lowest != base:
        warnings.append(f"{label}: 모델이 기본 소득 비율을 {base}%로 옮겼지만, 문구의 비율이 {lowest}%와 거기에 가구원 수 가산을 더한"
                        f" 비율뿐이라 기본 비율을 {lowest}%로 바로잡았습니다.")
        base = lowest
    by_size = {**{size: base + extra for size, extra in extras.items()}, **finals}
    for size, final in by_size.items():
        added = size not in finals and source.states_size_extra(size, extras[size], base)
        if not added and not _contains_percent(final, text, page_text):
            found.unverified.append(f"원문 쪽에 없는 가구원 수별 소득 비율({size}인 {final}%)")
    return base, [{"householdSize": size, "percent": final - base} for size, final in sorted(by_size.items()) if final != base]


def _lowest_listed_base(base: int, extras: dict[int, int], finals: dict[int, int], text: str, source: _Source) -> int:
    """요건 문구가 비율이 나란히 적힌 기준표 머리글('가구원수 70% 80% 90%')이면 모델이 큰 비율을 기본으로 옮기기도 한다(삼척·정선
    국민임대 실측: 기본 90%에 1인 20%p·2인 10%p 가산을 붙여 1인 가구가 110%로 판정됐다. 90%는 문구에 있어 숫자 대조로는 걸러지지
    않는다). 문구의 비율이 '가장 작은 비율'과 '거기에 가구원 수 가산을 더한 비율'로만 이루어져 있고 그 가산이 모두 원문에 가구원 수
    가산으로 적혀 있으면 가장 작은 비율이 기본이다. 그 밖에는 모델이 옮긴 기본 비율을 그대로 돌려준다.
    가산값이 하나뿐이면 맞추지 않는다. '70% 이하, 전용 50㎡ 미만은 50% 이하 우선공급'처럼 서로 다른 두 기준이 가산값만큼 떨어져
    있을 뿐이어도 맞아떨어져, 맞게 옮긴 기본 70%가 50%로 낮아진다."""
    added = {size: extra for size, extra in extras.items() if extra != 0}  # 0 가산은 기본 비율과 같아 뜻이 없다.
    listed = {int(value) for value in _LISTED_PERCENT.findall(text)}
    if finals or len(set(added.values())) < 2 or min(added.values()) < 0 or base == min(listed, default=base):
        return base
    lowest = min(listed)
    if listed != {lowest} | {lowest + extra for extra in added.values()}:
        return base
    return lowest if all(source.states_size_extra(size, extra, lowest) for size, extra in added.items()) else base


def amount_krw(written: str) -> int | None:
    """원문 금액 표기(10,800만원, 3억 3,700만원, 2억4천5백만원, 37,080천원, 1억원, 국민임대 양식의 ( 345 )백만원, 빈칸 양식의 ( 24,500 )만원)를
    원으로 바꾼다. 읽을 수 없으면 None이다."""
    compact = _LIMIT_SUFFIX.sub("", re.sub(r"[\s,()]", "", written))
    match = _AMOUNT.fullmatch(compact)
    if not match or not any(match.groups()):
        return None
    eok, *man, cheon, baek, sip, won = (int(part) if part else 0 for part in match.groups())
    return eok * 100_000_000 + _below_man(*man) * 10_000 + _below_man(cheon, baek, sip, won)


def _below_man(cheon: int, baek: int, sip: int, ones: int) -> int:
    return cheon * 1_000 + baek * 100 + sip * 10 + ones


def _amount_in_text(written: str, text: str, page_text: str, words: tuple[str, ...], found: _Numbers) -> int | None:
    """금액은 표기가 아니라 값으로 대조한다(24,500만원 = 245,000,000원). 공고문이 빈칸 양식처럼 '( 24,500 )만원'으로 적어도 같은 금액이다.
    단위가 표 머리글에만 있는 금액은 머리글 단위로 읽는다(_header_unit_amount).
    문구에 금액이 둘 이상이면('총자산 …원 및 자동차 …원 이하') words(그 요건의 낱말) 바로 뒤 금액이어야 맞는 것으로 본다.
    page_text(근거 쪽 글)에서 그 표기가 더 큰 금액의 일부('3억 3,700만원'의 '3,700만원')면 맞는 것으로 보지 않는다.
    맞지 않아도 읽은 금액을 돌려주고 확인하지 못한 이유를 남긴다."""
    if not written:
        return None
    value = _header_unit_amount(written, text, page_text, words)
    if value is not None:
        return value
    value = amount_krw(written)
    if value is None:
        found.unreadable.append(f"원 단위로 읽지 못한 금액 표기({written})")
        return None
    problem = _amount_problem(value, text, page_text, words)
    if problem:
        found.unverified.append(f"{problem}({written})")
    return value


def _header_unit_amount(written: str, text: str, page_text: str, words: tuple[str, ...]) -> int | None:
    """단위가 표 머리글에만 있는 금액('총자산가액(만원)' 아래 '34,500 이하')을 원으로 바꾼다. written의 숫자가 문구에 있고,
    근거 쪽에서 머리글 줄 바로 아래 값들 가운데 그 요건 머리글과 같은 자리의 숫자일 때만 돌려준다. 총자산과 자동차 열이 뒤바뀐 금액과
    가산 줄의 금액은 받지 않는다. 모델이 단위를 붙여 답했으면('34,500만원') 그 단위가 머리글 단위와 같아야 한다."""
    match = re.fullmatch(r"(\d[\d,]*)(백만원|만원|천원|원)?", _LIMIT_SUFFIX.sub("", re.sub(r"\s", "", written)))
    if not match or not re.search(rf"(?<![\d,.]){re.escape(match[1])}(?![\d,.])", re.sub(r"\s", "", text)):
        return None
    number, unit = match.groups()
    page = checks.compact_text(page_text)
    for row in _unit_header_rows(page):
        for column, value in zip(row, _values_under(page, row)):
            kind = _UNIT_COLUMN_KIND.search(column[1])
            if kind and kind[1] in words and value[1] == number and unit in (None, column[2]):
                return amount_krw(number + column[2])
    return None


def _unit_header_rows(page: str) -> list[list[re.Match]]:
    """공백을 뺀 쪽 글에서 단위가 붙은 머리글이 사이에 다른 글 없이 이어진 묶음들. 한 묶음이 표의 머리글 한 줄이다."""
    rows: list[list[re.Match]] = []
    for column in _UNIT_COLUMN.finditer(page):
        if rows and rows[-1][-1].end() == column.start():
            rows[-1].append(column)
        else:
            rows.append([column])
    return rows


def _values_under(page: str, row: list[re.Match]) -> list[re.Match]:
    """머리글 줄 바로 아래 첫 줄의 값들을 머리글 차례대로 돌려준다. 값이 머리글에서 멀거나 이어진 값의 수가 머리글 수와 다르면
    어느 값이 어느 열인지 알 수 없어 빈 목록이다. 값을 열 차례로 늘어놓은 글과, 머리글 사이에 각주표가 끼거나 한 머리글에만
    단위가 있어 머리글 줄을 온전히 읽지 못한 표가 그렇다."""
    end = row[-1].end()
    first = _BARE_LIMIT.search(page, end)
    if first is None or first.start() - end > _ROW_LABEL_LENGTH:
        return []
    values = [first]
    while following := _BARE_LIMIT.match(page, values[-1].end()):
        values.append(following)
    return values if len(values) == len(row) else []


def _amount_problem(value: int, text: str, page_text: str, words: tuple[str, ...]) -> str | None:
    compact = re.sub(r"[()\s]", "", text)
    # '세대구성원', '전원'처럼 숫자 없이 '원'으로 끝나는 낱말은 금액이 아니다.
    found = [(start, expression, amount) for start, expression, amount in
             ((match.start(), match.group(), amount_krw(match.group())) for match in _AMOUNT_IN_TEXT.finditer(compact))
             if amount is not None]
    if value not in {amount for _, _, amount in found}:
        return "문구에 없는 금액"
    if len({amount for _, _, amount in found}) > 1:
        after = next((compact.find(word) for word in words if word in compact), None)
        if after is None or next((amount for start, _, amount in found if start > after), None) != value:
            return "문구의 여러 금액 중 이 요건의 금액인지 확인하지 못한 금액"
    page = re.sub(r"[()]", "", checks.compact_text(page_text))
    if page and not any(re.search(_AMOUNT_START + re.escape(expression), page)
                        for _, expression, amount in found if amount == value):
        return "원문 쪽에서 더 큰 금액의 일부인 금액"
    return None


def _contains_percent(value: int, text: str, page: str) -> bool:
    """요건 문구는 숫자만, 쪽 글은 단위가 붙은 비율(120%, 120퍼센트)만 인정한다. 쪽 글의 '1순위' 같은 숫자로 통과하지 않게 한다."""
    return (str(value) in re.findall(r"\d+", text.replace(",", ""))
            or re.search(rf"(?<!\d){value}\s*(?:%|퍼센트)", page) is not None)


def _contains_months(months: int, text: str, page: str) -> bool:
    """거주기간은 'N개월', 'Y년', 'Y년 M개월'처럼 단위가 붙은 형태만 인정한다."""
    years, rest = divmod(months, 12)
    # '1년 6개월'의 '1년'이나 '6개월'만 맞아 12·6개월로 통과하면 기간이 짧아져 판정이 넓어지므로, 합친 표기의 일부는 인정하지 않는다.
    patterns = [rf"(?<!\d)(?<!년)(?<!년 ){months}\s*개월"]
    if years and not rest:
        patterns.append(rf"(?<!\d){years}\s*년(?!\s*\d+\s*개월)")
    if years and rest:
        patterns.append(rf"(?<!\d){years}\s*년\s*{rest}\s*개월")
    return any(re.search(pattern, source) for pattern in patterns for source in (text, page))


def _number_in_text(value: object, text: str, found: _Numbers) -> int | None:
    if value is None:
        return None
    if not _whole(value) or value < 0:
        found.unreadable.append(f"숫자가 아닌 값({value})")
        return None
    if str(value) not in re.findall(r"\d+", text.replace(",", "")):
        found.unverified.append(f"문구에 없는 숫자({value})")
    return value


def _income_year(written: object, posted_year: int | None, found: _Numbers) -> int | None:
    """모델이 적은 기준 연도를 연도 숫자로 바꾼다. 비어 있으면 None이고, 원문에서 찾을지는 요건 정리(_requirement)가 정한다."""
    text = _text(written).strip()
    if not text:
        return None
    year = _year_of(text, posted_year)
    if year is None:
        found.unreadable.append(f"정하지 못한 소득 기준 연도({text})")
    return year


def _source_year(standard: str | None, source: _Source, label: str, warnings: list[str], found: _Numbers) -> int | None:
    """모델이 비운 기준 연도를 원문에서 정한다. 신청자격 쪽을 먼저 보고, 거기 연도가 전혀 없을 때만 나머지 쪽(소득 기준표나 서류 안내)을
    본다. 어느 기준의 연도인지 확정하지 못한 표기('25년도')라도 신청자격 쪽에 있으면 다른 쪽 연도로 바꿔 쓰지 않는다.
    하나로 정하면 근거를 경고로 남기고, 정하지 못하면 공고 게시 연도로 짐작하지 않고(공고마다 전년도·당해 연도 기준이 다르다)
    숫자로 읽지 못한 값으로 둔다."""
    if standard not in _STANDARD_WORDS:
        found.unreadable.append("정하지 못한 소득 기준 종류")
        return None
    word = _STANDARD_WORDS[standard]
    years = _source_years(word, source, source.pages)
    if not years:
        unsettled = next((written for page in source.pages
                          for written in _years_near(_ANY_INCOME_WORD, _ANY_YEAR, source.texts.get(page, ""))), None)
        if unsettled:
            found.unreadable.append(f"확정하지 못한 소득 기준 연도 표기({unsettled})")
            return None
        years = _source_years(word, source, [page for page in sorted(source.texts) if page not in source.pages])
    if len(years) == 1:
        [(year, (page, written))] = years.items()
        warnings.append(f"{label}: 소득 기준 연도를 모델이 비워, 원문 p.{page}의 '{written}' 표기로 {year}년을 기준 연도로 정했습니다.")
        return year
    found.unreadable.append(f"원문에 여럿 적힌 소득 기준 연도({', '.join(f'{year}년' for year in sorted(years))})" if years
                            else "원문에서 찾지 못한 소득 기준 연도")
    return None


def _year_of(text: str, posted_year: int | None) -> int | None:
    digits = re.search(r"(?<!\d)(20\d{2})(?!\d)", text)
    if digits:
        return int(digits.group(1))
    if posted_year is not None and _PREVIOUS_YEAR.search(text):
        return posted_year - 1
    if posted_year is not None and _THIS_YEAR.search(text):
        return posted_year
    return None


def _source_years(word: str, source: _Source, pages: list[int]) -> dict[int, tuple[int, str]]:
    """pages에서 기준 낱말(word) 앞뒤에 적힌 연도 → 처음 찾은 (원본 쪽, 표기)."""
    years: dict[int, tuple[int, str]] = {}
    for page in pages:
        for written in _years_near(word, _YEAR_IN_SOURCE, source.texts.get(page, "")):
            year = _year_of(written, source.posted_year)
            if year is not None:
                years.setdefault(year, (page, written))
    return years


def _years_near(word: str, year: re.Pattern, text: str) -> list[str]:
    """text에서 낱말(word) 앞뒤 _YEAR_REACH 글자 안에 적힌 연도 표기(year)들."""
    text = _SPACES.sub(" ", text)
    written = list(year.finditer(text))
    return [found.group() for match in re.finditer(word, text) for found in written
            if match.start() - _YEAR_REACH <= found.start() and found.end() <= match.end() + _YEAR_REACH]


def _posted_year(posted_date: object) -> int | None:
    match = re.match(r"(20\d{2})-\d{2}-\d{2}$", _text(posted_date))
    return int(match.group(1)) if match else None


def _item_letter(name: str) -> str | None:
    """순위 표의 목에서 나온 경로 이름('사. 65세 이상 직계존속 부양자')의 목 글자."""
    match = _ITEM_NAME.match(name)
    return match[1] if match else None


def _conditions(data: dict, evidence: list[dict], split_targets: dict[int, list[str]]) -> tuple[list[dict], list[dict]]:
    """요약을 applicationCondition 합치기 형식으로 바꾼다. 대상은 그 경로가 속한 공급대상(supplyTarget)이라
    하위 경로(대학생 계층의 취업준비생)의 요약도 공급표 대상(대학생)에 붙는다. 소득에 따라 임대조건이 갈리는 경로는 속한 대상마다 붙는다.
    요약의 근거는 그 묶음 첫 근거다. name은 요약을 다 싣지 못할 때 대신 쓰는 대상 이름이고, 임대조건 칸에서 군을 읽은 공고에만 둔다."""
    groups = [(None, "eligibility.common", data["common"])] + [
        (name, f"eligibility.targets[{index}]", target) for index, target in enumerate(data["targets"])
        for name in split_targets.get(index, [target["supplyTarget"]])]
    conditions, condition_evidence = [], []
    for target, path, group in groups:
        if not group["summary"]:
            continue
        source = next((item for item in evidence if item["path"].startswith(path + ".")), None)
        if source:
            condition_evidence.append({**source, "path": f"applicationConditions[{len(conditions)}]"})
        condition = {"target": target, "condition": group["summary"]}
        if split_targets and target is not None:
            condition["name"] = _ITEM_NAME.sub("", group["target"])
        conditions.append(condition)
    return conditions, condition_evidence


def _by_id(value: object) -> dict[str, dict]:
    return {item["id"]: item for item in checks.objects(value) if isinstance(item.get("id"), str) and item["id"].strip()}


def _names(value: object) -> list[str]:
    return [name for name in value if isinstance(name, str)] if isinstance(value, list) else []


def _whole(value: object) -> bool:
    return isinstance(value, int) and not isinstance(value, bool)


def _text(value: object) -> str:
    return value if isinstance(value, str) else ""


def _limited(value: object) -> str:
    return _SPACES.sub(" ", _text(value)).strip()[:_TEXT_LIMIT]


def _warning_label(text: object, kind: str) -> str:
    """요건 경고의 머리: 신청자격 요건 '<문구 앞 40자>'(<종류>). 관리자 화면이 이 형식으로 경고를 조건에 붙인다(계약 README)."""
    return f"신청자격 요건 '{_short(text)}'({_KIND_NAMES[kind]})"


def _short(value: object) -> str:
    text = _limited(value)
    return text if len(text) <= 40 else text[:40] + "…"
