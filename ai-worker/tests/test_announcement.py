import json
import time
from datetime import date
from types import SimpleNamespace
from uuid import uuid4

import pymupdf

import pytest

from ai_worker import announcement, checks, claude, jev, publication, stage_prompts, supply_sources, tables
from ai_worker.announcement import AnnouncementPdfExtractor
from ai_worker.extraction import ATTEMPT_BUDGET, INCOMPLETE, PermanentError, TransientError
from ai_worker.claude import Reply
from ai_worker.jobs import Job
from conftest import (COVER, sheet_answer, ELIGIBILITY_STAGE, EMPTY_ELIGIBILITY, EMPTY_ELIGIBILITY_DATA, EXTRACTION, NOTICE, RENT, RENT_CELLS, SUPPLY, USAGE,
                      FakeJudge, FakeModel, contract_example, readable,
                      grid_page, text_pdf, two_quantity_tables_pdf)

def pdf(*texts: str) -> bytes:
    document = pymupdf.open()
    for text in texts:
        page = document.new_page()
        if text == SUPPLY:
            draw_grid(page, [
                ["단지명", "공급형", "공급대상", "모집호수", "주거전용", "주거공용"],
                ["Sample Complex", "16A", "청년", "78", "26.37", "13.50"],
                ["Sample Complex", "31A", "고령자", "20", "31.32", "12.60"],
            ])
        else:
            page.insert_text((20, 72), text, fontname="korea", fontsize=6)
    return document.tobytes()


def draw_grid(page: pymupdf.Page, rows: list[list[str]]) -> None:
    xs, ys = [20, 110, 200, 300, 390, 480, 575], [45, 75, 105, 135]
    for x in xs:
        page.draw_line((x, ys[0]), (x, ys[len(rows)]))
    for y in ys[:len(rows) + 1]:
        page.draw_line((xs[0], y), (xs[-1], y))
    for row_index, row in enumerate(rows):
        for column, value in enumerate(row):
            page.insert_text((xs[column] + 2, ys[row_index] + 18), value, fontname="korea", fontsize=6)


def stage_prompt(model, stage):
    marker = "[추출 단계: 공급 표]" if stage == "supply" else "[추출 단계: 공고 본문]"
    return next(prompt for prompt in model.prompts if marker in prompt)


def job(content: bytes, job_input=None, kind=announcement.KIND, request_source="ADMIN") -> Job:
    return Job(id=31, kind=kind, announcement_id=1, request_source=request_source, file_name="notice.pdf", pdf=content,
               pdf_sha256="a" * 64, input=job_input, attempts=1, lease_token=uuid4())


def test_every_stage_prompt_starts_with_its_cached_fixed_head():
    # 모델 호출은 단계의 고정 앞부분에만 캐시 지점을 단다. 프롬프트 조립이 바뀌어 앞부분이 어긋나면 캐시가 조용히 사라진다.
    model = FakeModel()

    AnnouncementPdfExtractor(model).extract(job(pdf(COVER, NOTICE, SUPPLY, RENT)))

    supply, notice, eligibility = stage_prompts.FIXED_HEADS
    prompts = model.prompts + model.eligibility_prompts
    assert len(prompts) == 3
    assert sorted(next(i for i, head in enumerate((supply, notice, eligibility)) if prompt.startswith(head))
                  for prompt in prompts) == [0, 1, 2]


def test_each_stage_is_sent_to_the_model_given_for_it():
    supply, notice, eligibility = FakeModel(), FakeModel(), FakeModel()

    AnnouncementPdfExtractor(supply, notice_model=notice, eligibility_model=eligibility).extract(
        job(pdf(COVER, NOTICE, SUPPLY, RENT)))

    supply_head, notice_head, eligibility_head = stage_prompts.FIXED_HEADS
    assert [len(model.prompts + model.eligibility_prompts) for model in (supply, notice, eligibility)] == [1, 1, 1]
    assert supply.prompts[0].startswith(supply_head) and notice.prompts[0].startswith(notice_head)
    assert eligibility.eligibility_prompts[0].startswith(eligibility_head)


def test_version_is_stable_and_changes_with_column_judge():
    without_judge = AnnouncementPdfExtractor(FakeModel()).version

    assert AnnouncementPdfExtractor(FakeModel()).version == without_judge
    assert AnnouncementPdfExtractor(FakeModel(), column_judge=object()).version != without_judge


def test_result_has_contract_keys_and_original_page_numbers():
    model = FakeModel()

    result = AnnouncementPdfExtractor(model).extract(job(pdf(COVER, NOTICE, SUPPLY, RENT, NOTICE)))

    # INCOMPLETE는 워커가 기록 전에 빼는 내부 표시다.
    assert result.keys() - {INCOMPLETE} == contract_example("result.example.json").keys()
    assert (result["pages"], result["totalPages"], result["usage"]) == (
        [1, 3, 4], 5, {key: value * 3 for key, value in USAGE.items()})
    tree = json.loads(result["json"])
    assert {key: value for key, value in tree["data"].items()
            if key not in ("supplyRows", "unresolvedFields", "eligibility", "supplySheet")} == {
        key: value for key, value in EXTRACTION["data"].items() if key != "supplyRows"}
    # 대상 구분이 없는 주택형은 '전체' 칸 하나다.
    sheet = tree["data"]["supplySheet"]
    assert [(item["key"], item["name"]) for item in sheet["housingTypes"]] == [("h0", "16A")]
    assert sheet["cells"] == [{"housingType": "h0", "target": "t0"}]
    assert sheet["targets"] == [{"key": "t0", "label": "전체", "applicationCondition": None, "groups": []}]
    assert tree["data"]["eligibility"] == EMPTY_ELIGIBILITY_DATA
    # 인식된 원문 표 행은 남지만, 모델 값이 해당 열과 일치하지 않아 값은 두고 미확인으로 남긴다.
    assert sheet["evidence"] and sheet["evidence"][0]["page"] == 3
    assert {item["path"] for item in sheet["unresolvedFields"]} >= {"housingTypes[0].name", "quotas[0].count"}
    # 공급정보는 공급표로만 나간다. 공급행 결과와 그 경로를 가리키던 항목은 결과에 없다.
    assert "supplyRows" not in tree["data"] and "sharedCounts" not in tree
    assert not [item for item in tree["evidence"] + tree["data"]["unresolvedFields"] + tree["notApplicable"]
                if item["path"].startswith("supplyRows")]
    supply_prompt = stage_prompt(model, "supply")
    notice_prompt = stage_prompt(model, "notice")
    # 공급표의 근거는 원본 쪽이 든 행 ID라, 모델이 행 ID에 첨부 순번을 쓰지 않도록 첨부 순번을 적지 않는다.
    assert "[원본 3쪽]" in supply_prompt and "[첨부 " not in supply_prompt
    assert "[첨부 1쪽 / 원본 1쪽]" in notice_prompt
    assert "[추출 단계: 공급 표]" in supply_prompt
    assert "[추출 단계: 공고 본문]" in notice_prompt
    assert "[첨부 1쪽 / 원본 1쪽]" + NOTICE not in notice_prompt
    assert "공급행, 표 안의 모집수·임대조건, 신청자격은 추출하지 마세요" in notice_prompt
    assert len(model.prompts) == 2
    # 신청자격 절 제목이 없는 공고는 신청자격 단계가 본문 단계가 고른 쪽을 따로 한 번 읽는다.
    [eligibility_prompt] = model.eligibility_prompts
    assert [line for line in eligibility_prompt.splitlines() if line.startswith("[첨부 ")] == [
        line for line in notice_prompt.splitlines() if line.startswith("[첨부 ")]
    assert any("같은 의미의 원문 표 열에서 확인되지 않음" in item["reason"]
               for item in sheet["unresolvedFields"])


def supply_sheet(result) -> dict:
    return json.loads(result["json"])["data"]["supplySheet"]


def unresolved(result) -> set[str]:
    return {item["path"] for item in supply_sheet(result)["unresolvedFields"]}


def split_row(housing_type, count, constructed, subtypes=()):
    return {"complexReference": {"sourceComplexName": "대구테크노폴리스4"}, "sourceHousingTypeName": housing_type,
            "totalSupplyHouseholdCount": count, "constructedHouseholdCount": constructed,
            "subtypes": list(subtypes), "targets": [{"target": "일반", "supplyHouseholdCount": None}]}


def test_pdf_rows_stand_on_their_own_when_the_table_has_a_row_per_housing_type():
    # 공급 표는 주택형마다 행을 둔다. 공급행은 PDF가 정한다.
    extraction = dict(EXTRACTION, data=dict(EXTRACTION["data"], supplyRows=[
        split_row("051.9800A", 200, 468), split_row("059.9100A", 25, 183), split_row("059.9300B", 15, 68)]), evidence=[])
    model = FakeModel(json.dumps(extraction, ensure_ascii=False))

    result = AnnouncementPdfExtractor(model).extract(job(pdf(COVER, SUPPLY, RENT)))

    sheet = supply_sheet(result)
    assert [item["name"] for item in sheet["housingTypes"]] == ["051.9800A", "059.9100A", "059.9300B"]
    assert [quota["count"] for quota in sheet["quotas"]] == [200, 25, 15]
    assert any("같은 의미의 원문 표 열에서 확인되지 않음" in item["reason"] for item in sheet["unresolvedFields"])


def test_a_housing_type_the_model_left_out_is_warned_before_saving():
    # 저장은 PDF에 없는 주택형을 지운다. 모델이 공급표의 31A 행을 빠뜨리면 결과에 31A가 없다는 경고가 나야 한다(머리글 행은 형이 아니다).
    compact = {"data": {"rows": [{"rowIds": ["P2:T1:R2"], "complexName": "Sample Complex", "housingType": "16A",
                                  "target": "청년"}]}, "sharedCounts": []}
    notice = {"data": {"announcement": {}, "receptionPlaces": [], "complexes": [], "schedules": [], "unresolvedFields": []},
              "notApplicable": [], "evidence": []}

    result = AnnouncementPdfExtractor(StageReplyModel(compact, notice)).extract(job(pdf(COVER, SUPPLY, RENT)))

    assert [name for name in (item["name"] for item in json.loads(result["json"])["data"]["supplySheet"]["housingTypes"])] == ["16A"]
    assert [warning for warning in result["warnings"] if "추출 결과에 없어" in warning] == [
        "원본 2쪽 공급표의 주택형 31A이(가) 추출 결과에 없어 저장하면 지금 공급표의 그 주택형이 지워질 수 있음"]


def test_shared_count_for_several_types_stays_one_row_without_warning():
    # 공급 표의 한 행이 두 주택타입을 모집수 하나로만 안내하면 주택형 하나에 주택타입(houseTypes)으로 두고 수를 나누거나 복제하지 않는다.
    subtypes = [{"name": "051.9800A", "exclusiveArea": 51.98, "commonArea": None, "constructedHouseholdCount": 468},
                {"name": "059.9100A", "exclusiveArea": 59.91, "commonArea": None, "constructedHouseholdCount": 183}]
    extraction = dict(EXTRACTION, data=dict(EXTRACTION["data"], supplyRows=[split_row("051.9800A/059.9100A", 240, None, subtypes=subtypes)]),
                      evidence=[])

    result = AnnouncementPdfExtractor(FakeModel(json.dumps(extraction, ensure_ascii=False))).extract(
        job(pdf(COVER, SUPPLY, RENT)))

    [housing_type] = supply_sheet(result)["housingTypes"]
    assert len(housing_type["houseTypes"]) == 2
    assert [quota["count"] for quota in supply_sheet(result)["quotas"]] == [240]
    assert "quotas[0].count" in unresolved(result)


def test_whole_document_is_sent_with_warning_when_tables_are_not_found():
    result = AnnouncementPdfExtractor(FakeModel()).extract(job(pdf(COVER, NOTICE, NOTICE)))

    assert result["pages"] == [1, 2, 3]
    assert result["warnings"][0] == "공급표·임대조건표 쪽을 찾지 못해 전체 3쪽을 보냈습니다."


def test_unreadable_pdf_fails_before_paid_call():
    model = FakeModel()

    with pytest.raises(PermanentError):
        AnnouncementPdfExtractor(model).extract(job(b"<html>not a pdf</html>"))

    assert model.prompts == []


def test_other_job_kind_is_not_extracted():
    model = FakeModel()

    with pytest.raises(PermanentError):
        AnnouncementPdfExtractor(model).extract(job(pdf(COVER), kind="OTHER"))

    assert model.prompts == []


def test_model_deadline_counts_from_attempt_start():
    model = FakeModel()
    started = time.monotonic()

    AnnouncementPdfExtractor(model).extract(job(pdf(COVER, SUPPLY, RENT)))

    assert len(model.deadlines) == 2
    budget = ATTEMPT_BUDGET.total_seconds() - claude.READ_TIMEOUT
    assert all(started + budget - 5 < deadline <= time.monotonic() + budget for deadline in model.deadlines)


class StageFailingModel:
    """공급 단계 호출은 일시 오류, 본문·신청자격 단계 호출은 영구 오류로 끝나는 모델."""

    def __init__(self):
        self.prompts = []

    def chat(self, prompt, deadline):
        self.prompts.append(prompt)
        if "[추출 단계: 공급 표]" in prompt:
            raise TransientError("MODEL_TIMEOUT", "공급 단계 호출 시간 초과")
        raise PermanentError("MODEL_REJECTED", "본문 단계 호출 거절")


def test_supply_call_error_is_raised_before_the_notice_call_error():
    # 공급 단계 호출 오류를 본문 단계 호출 오류보다 먼저 알려, 일시 오류인 작업이 재시도 없이 실패하지 않게 한다.
    model = StageFailingModel()

    with pytest.raises(TransientError) as error:
        AnnouncementPdfExtractor(model).extract(job(pdf(COVER, SUPPLY, RENT)))

    assert error.value.code == "MODEL_TIMEOUT"
    assert len(model.prompts) == 3


def test_eligibility_pages_that_cannot_be_read_in_time_keep_the_supply_result_and_warn(monkeypatch):
    """신청자격 쪽을 다시 읽다 시간이 모자라도 공급·본문 결과는 살리고 신청자격 단계만 건너뛴다."""

    def too_slow(*_):
        raise PermanentError("PDF_TOO_SLOW", "PDF 쪽 처리가 오래 걸려 추출을 중단했습니다.")

    monkeypatch.setattr("ai_worker.announcement.eligibility_pages.read", too_slow)
    model = FakeModel()

    result = AnnouncementPdfExtractor(model).extract(job(pdf(COVER, NOTICE, SUPPLY, RENT, NOTICE)))

    tree = json.loads(result["json"])
    assert len(tree["data"]["supplySheet"]["housingTypes"]) == 1 and tree["data"]["eligibility"] is None
    assert "신청자격을 읽지 못했습니다: PDF 쪽 처리가 오래 걸려 추출을 중단했습니다." in result["warnings"]
    assert not any(ELIGIBILITY_STAGE in prompt for prompt in model.prompts)


def test_failed_eligibility_stage_keeps_the_supply_result_and_warns():
    """신청자격은 공급 보정에 없어도 되는 결과라, 그 단계만 실패하면 작업을 실패시키지 않고 경고로 남긴다."""

    class EligibilityFailingModel(FakeModel):
        def chat(self, prompt, deadline):
            if ELIGIBILITY_STAGE in prompt:
                raise PermanentError("MODEL_RESPONSE_TRUNCATED", "AI 모델 응답이 길이 제한으로 잘렸습니다.")
            return super().chat(prompt, deadline)

    result = AnnouncementPdfExtractor(EligibilityFailingModel()).extract(job(pdf(COVER, NOTICE, SUPPLY, RENT, NOTICE)))

    tree = json.loads(result["json"])
    assert len(tree["data"]["supplySheet"]["housingTypes"]) == 1 and tree["data"]["eligibility"] is None
    assert "신청자격을 읽지 못했습니다: AI 모델 응답이 길이 제한으로 잘렸습니다." in result["warnings"]
    assert result["usage"] == {key: value * 2 for key, value in USAGE.items()}


def test_slow_pdf_fails_before_paid_call(monkeypatch):
    monkeypatch.setattr(announcement, "MIN_MODEL_TIME", ATTEMPT_BUDGET.total_seconds() + 1)
    model = FakeModel()

    with pytest.raises(PermanentError) as error:
        AnnouncementPdfExtractor(model).extract(job(pdf(COVER, SUPPLY, RENT)))

    assert error.value.code == "PDF_TOO_SLOW"
    assert model.prompts == []


def test_scanned_pdf_without_any_text_fails_before_paid_call():
    # 광주두암4처럼 쪽마다 글자가 없는 스캔본은 표를 읽을 수 없어 모델을 부르지 않고 관리자에게 직접 입력하라고 알린다.
    document = pymupdf.open()
    for _ in range(3):
        document.new_page().draw_rect(pymupdf.Rect(50, 50, 300, 300))
    model = FakeModel()

    with pytest.raises(PermanentError) as error:
        AnnouncementPdfExtractor(model).extract(job(document.tobytes()))

    assert error.value.code == "PDF_TEXT_MISSING"
    assert "이미지" in str(error.value)
    assert model.prompts == []


def test_unstructured_supply_table_fails_before_paid_call(monkeypatch):
    class BrokenTable:
        def extract(self):
            raise ValueError("table")

    monkeypatch.setattr(pymupdf.Page, "find_tables", lambda page: SimpleNamespace(tables=[BrokenTable()]))
    model = FakeModel()

    with pytest.raises(PermanentError) as error:
        AnnouncementPdfExtractor(model).extract(job(pdf(COVER, SUPPLY, RENT)))

    assert error.value.code == announcement.SUPPLY_TABLE_UNSTRUCTURED
    assert "원본 PDF 2, 3쪽" in error.value.message
    assert model.prompts == []


def test_text_only_supply_fallback_fails_before_paid_call(monkeypatch):
    monkeypatch.setattr(tables, "detected_tables", lambda page: ([], False))
    model = FakeModel()

    with pytest.raises(PermanentError) as error:
        AnnouncementPdfExtractor(model).extract(job(text_pdf(COVER, SUPPLY, RENT)))

    assert error.value.code == announcement.SUPPLY_TABLE_UNSTRUCTURED
    assert "원본 PDF 2, 3쪽" in error.value.message
    assert model.prompts == []


HOMES_ATTACHED = "주택소재지, 면적, 임대조건 등 세부내역은 첨부 “주택내역” 참조"
_RENT_BY_RANK = [["임대조건", "1순위", "2순위", "3순위", "계약기간", "비고"],
                 ["임대보증금", "1,000,000", "2,000,000", "2,000,000", "2년", "시세의40%"]]


def homes_attached_pdf(*tables_in_notice, written=HOMES_ATTACHED):
    """매입임대 공고(전북 청년): 모집하는 집과 금액은 첨부 주택목록에만 있고 공고문에는 자격과 순위별 임대조건 비율만 있다."""
    document = pymupdf.open()
    page = document.new_page()
    page.insert_text((20, 60), "2026년 청년 매입임대주택 입주자 모집공고", fontname="korea", fontsize=8)
    page.insert_text((20, 90), "공급대상 : 청년 58호, 월임대료 100,000 ~ 200,000", fontname="korea", fontsize=8)
    page.insert_text((20, 120), written, fontname="korea", fontsize=8)
    for rows in tables_in_notice:
        grid_page(document, rows)
    return document.tobytes()


@pytest.mark.parametrize("written", [HOMES_ATTACHED, "공급주택별 임대조건은 첨부 “공급주택목록”을 참조하시기 바랍니다.",
                                     "주택소재지, 면적 등은 첨부\n “공급가능주택 목록” 참고"])
def test_a_notice_whose_homes_are_in_an_attached_list_is_read_without_a_supply_stage(written):
    model = FakeModel()

    result = AnnouncementPdfExtractor(model).extract(job(homes_attached_pdf(written=written)))

    assert [prompt for prompt in model.prompts if "[추출 단계: 공급 표]" in prompt] == []
    assert len(model.eligibility_prompts) == 1
    tree = json.loads(result["json"])
    assert tree["data"]["supplySheet"]["housingTypes"] == []
    assert [warning for warning in result["warnings"] if "첨부 주택목록" in warning and checks.holds_publication(warning)]


def test_tables_of_a_notice_whose_homes_are_attached_all_reach_the_notice_and_eligibility_stages():
    # 공급 단계를 부르지 않으므로 '임대보증금' 칸 때문에 공급표로 가린 표도 읽을 단계가 있어야 한다.
    model = FakeModel()

    AnnouncementPdfExtractor(model).extract(job(homes_attached_pdf(_RENT_BY_RANK)))

    assert "시세의40%" in stage_prompt(model, "notice")
    assert "시세의40%" in model.eligibility_prompts[0]


@pytest.mark.parametrize("homes", [
    # SH처럼 집마다 한 줄인 표를 공고문에도 싣는 공고는 그 표를 읽는다.
    [["주소", "호수", "전용면적(㎡)", "임대보증금(원)", "월임대료(원)", "비고"], ["경인로70 도전숙", "604", "49.97", "28,660,000", "295,400", ""]],
    [["주소", "방수", "층", "임대보증금(원)", "월임대료(원)", "비고"], ["경인로70 도전숙", "2", "3", "28,660,000", "295,400", ""]],
    [["단지명", "공급대상", "모집호수", "임대보증금", "월임대료", "비고"], ["경인로70 도전숙", "청년", "20", "28,660,000", "295,400", ""]],
])
def test_a_notice_that_lists_its_homes_still_has_a_supply_stage_when_it_mentions_the_attached_list(homes):
    model = FakeModel()

    AnnouncementPdfExtractor(model).extract(job(homes_attached_pdf(homes)))

    assert "28,660,000" in stage_prompt(model, "supply")


@pytest.mark.parametrize("beside", [[], [["항목", "내용", "비고"], ["문의", "마이홈 콜센터", "평일"]]])
def test_a_supply_list_without_table_lines_stops_the_extraction_even_when_the_notice_mentions_an_attached_list(beside):
    document = pymupdf.open("pdf", homes_attached_pdf())
    page = grid_page(document, beside) if beside else document.new_page()
    for line, text in enumerate(["주택형 전용면적 모집호수 임대보증금 월임대료", "26A 26.44 39 15,878,000 86,000", "36A 36.59 10 25,878,000 126,000"]):
        page.insert_text((20, 300 + 20 * line), text, fontname="korea", fontsize=8)
    model = FakeModel()

    with pytest.raises(PermanentError) as error:
        AnnouncementPdfExtractor(model).extract(job(document.tobytes()))

    assert error.value.code == announcement.SUPPLY_TABLE_UNSTRUCTURED
    assert model.prompts == []


def test_a_broken_supply_table_stops_the_extraction_even_when_the_notice_mentions_an_attached_list(monkeypatch):
    class BrokenTable:
        def extract(self):
            raise ValueError("table")

    monkeypatch.setattr(pymupdf.Page, "find_tables", lambda page: SimpleNamespace(tables=[BrokenTable()]))
    model = FakeModel()

    with pytest.raises(PermanentError) as error:
        AnnouncementPdfExtractor(model).extract(job(homes_attached_pdf(_RENT_BY_RANK)))

    assert error.value.code == announcement.SUPPLY_TABLE_UNSTRUCTURED
    assert model.prompts == []


def test_missing_targets_against_rent_table_is_warning_not_failure(monkeypatch):
    # 표 인식기가 쪽마다 좌표 없는 임대조건표 하나를 찾은 것처럼 한다(쪽 전체가 표 영역).
    monkeypatch.setattr(tables, "detected_tables",
                        lambda page: ([tables.DetectedTable(RENT_CELLS, tuple(page.rect))], False))

    result = AnnouncementPdfExtractor(FakeModel()).extract(job(pdf(COVER, SUPPLY, RENT)))

    assert "공급표: 공급대상 0개가 임대조건표 4줄보다 적어 빠진 대상이 있을 수 있음" in result["warnings"]


def structured_table_pdf():
    document = pymupdf.open()
    page = document.new_page()
    page.insert_text((20, 20), "Sample Notice", fontname="korea", fontsize=9)
    page.insert_text((20, 35), "Address: Test Road; total households 100; parking 30", fontname="korea", fontsize=8)
    xs, ys = [20, 115, 210, 305, 380, 475, 575], [48, 78, 108]
    for x in xs:
        page.draw_line((x, ys[0]), (x, ys[-1]))
    for y in ys:
        page.draw_line((xs[0], y), (xs[-1], y))
    rows = [
        ["단지명", "주택형", "공급대상", "모집호수", "임대보증금(천원)", "월임대료(원)"],
        ["Test", "26A", "청년", "20", "46,920", "178,670"],
    ]
    for row_index, row in enumerate(rows):
        for column, value in enumerate(row):
            page.insert_text((xs[column] + 2, ys[row_index] + 18), value, fontname="korea", fontsize=7)
    return document.tobytes()


def test_two_stage_extract_merges_fields_and_validates_row_ids_against_original_cells():
    supply = {
        "data": {
            "complexes": [{"sourceComplexName": "Test", "totalHouseholdCount": None, "parkingCount": None}],
            "supplyRows": [{
                "complexReference": {"sourceComplexName": "Test"}, "sourceHousingTypeName": "26A",
                "expectedMoveInMonth": None, "totalSupplyHouseholdCount": 20,
                "exclusiveArea": None, "commonArea": None, "supplyArea": None,
                "constructedHouseholdCount": None, "subtypes": [], "targets": [{
                    "target": "청년", "supplyHouseholdCount": None, "reserveCount": None,
                    "rentalDeposit": 46920000, "monthlyRent": 178670, "convertedDeposit": None,
                    "applicationCondition": None,
                }],
            }],
            "unresolvedFields": [],
        },
        "sharedCounts": [], "notApplicable": [],
        "evidence": [
            {"path": "complexes[0]", "page": 1, "quote": "Test"},
            {"path": "supplyRows[0]", "page": 1, "quote": "Test 26A 20"},
            {"path": "supplyRows[0].targets[0]", "page": 1, "quote": "청년 46,920 178,670"},
        ],
        "sourceRows": [
            {"path": "supplyRows[0]", "rowIds": ["P1:T1:R2"]},
            {"path": "supplyRows[0].targets[0]", "rowIds": ["P1:T1:R2"]},
        ],
    }
    notice = {
        "data": {
            "announcement": {"name": "Sample Notice", "postedDate": None, "applicationStartDate": None,
                             "applicationEndDate": None, "winnerAnnouncementDate": None},
            "receptionPlaces": [],
            "complexes": [{"sourceComplexName": "Test", "address": "Test Road", "totalHouseholdCount": 100,
                           "parkingCount": 30}],
            "schedules": [], "unresolvedFields": [],
        },
        "notApplicable": [],
        "evidence": [
            {"path": "announcement.name", "page": 1, "quote": "Sample Notice"},
            {"path": "complexes[0]", "page": 1, "quote": "Test"},
        ],
    }
    model = FakeModel(stage_contents={
        "supply": json.dumps(supply, ensure_ascii=False),
        "notice": json.dumps(notice, ensure_ascii=False),
    })

    result = AnnouncementPdfExtractor(model).extract(job(structured_table_pdf()))

    tree = json.loads(result["json"])
    assert len(model.prompts) == 2
    assert "P1:T1:R2" in stage_prompt(model, "supply")
    assert "Test" in stage_prompt(model, "notice")
    assert tree["data"]["complexes"] == [{
        "sourceComplexName": "Test", "address": "Test Road", "totalHouseholdCount": 100,
        "parkingCount": 30,
    }]
    assert readable(tree["data"]["supplySheet"]) == {
        "cells": ["26A/청년"], "quotas": [("WINNER", 20, ["26A/청년"])], "leaseTerms": [(46920000, 178670, ["26A/청년"])]}
    assert not any("원문 표 행 ID" in warning or "지정한 원문 표 행" in warning for warning in result["warnings"])


def test_supply_table_the_code_can_read_skips_the_supply_model_call():
    notice = {
        "data": {
            "announcement": {"name": "Sample Notice"}, "receptionPlaces": [],
            "complexes": [{"sourceComplexName": "Test", "address": "Test Road", "totalHouseholdCount": 100,
                           "parkingCount": 30}],
            "schedules": [], "unresolvedFields": [],
        },
        "notApplicable": [],
        "evidence": [{"path": "announcement.name", "page": 1, "quote": "Sample Notice"}],
    }
    model = FakeModel(stage_contents={"notice": json.dumps(notice, ensure_ascii=False)})

    result = AnnouncementPdfExtractor(model, FakeJudge()).extract(job(structured_table_pdf()))

    tree = json.loads(result["json"])
    assert len(model.prompts) == 1 and "[추출 단계: 공고 본문]" in model.prompts[0]
    sheet = tree["data"]["supplySheet"]
    assert [(item["complexName"], item["name"]) for item in sheet["housingTypes"]] == [("Test", "26A")]
    assert readable(sheet) == {
        "cells": ["26A/청년"], "quotas": [("WINNER", 20, ["26A/청년"])], "leaseTerms": [(46920000, 178670, ["26A/청년"])]}
    assert {("cells[0]", 1), ("leaseTerms[0]", 1)} <= {(item["path"], item["page"]) for item in sheet["evidence"]}
    # 공급표를 코드로 읽어 공급 단계 호출이 없고, 본문·신청자격 단계 두 번만 부른다.
    assert result["usage"] == {key: value * 2 for key, value in USAGE.items()}


def area_table_pdf():
    document = pymupdf.open()
    grid_page(document, [
        ["단지명", "주택형", "공급대상", "모집호수", "주거전용", "주거공용"],
        ["Test", "26A", "청년", "20", "26.37", "13.07"],
    ]).insert_text((20, 30), "Sample Notice", fontname="korea", fontsize=8)
    return document.tobytes()


def test_code_path_reads_the_area_table_without_the_supply_model():
    model = FakeModel()

    result = AnnouncementPdfExtractor(model, FakeJudge()).extract(job(area_table_pdf()))

    assert len(model.prompts) == 1 and "[추출 단계: 공고 본문]" in model.prompts[0]
    [housing_type] = supply_sheet(result)["housingTypes"]
    assert (housing_type["name"], housing_type["exclusiveArea"]) == ("26A", 26.37)
    assert readable(supply_sheet(result))["quotas"] == [("WINNER", 20, ["26A/청년"])]


def test_one_pdf_row_written_twice_by_the_model_comes_out_once(monkeypatch):
    # 사천벌리1: 공급표 머리글(공급형별·계약면적 > 전용)을 읽지 못해 주택형을 확인하지 못하면, 모델이 같은 표 행을
    # 따로 쓴 항목(26과 26A)이 공급행 두 개로 나왔다. 같은 표 행의 같은 주택형은 공급행 하나다.
    from test_tables import SACHEON_SUPPLY_CELLS
    monkeypatch.setattr(tables, "detected_tables", lambda page: (
        [tables.DetectedTable(SACHEON_SUPPLY_CELLS, tuple(page.rect))] if page.number == 1 else [], False))
    supply = {"data": {"rows": [
        {"rowIds": ["P2:T1:R4"], "housingType": "26", "target": "가군", "exclusiveArea": 26.37},
        {"rowIds": ["P2:T1:R4"], "housingType": "26A", "target": "나군", "exclusiveArea": 26.37},
    ]}, "sharedCounts": []}
    notice = {"data": {"announcement": {}, "receptionPlaces": [], "complexes": [], "schedules": [], "unresolvedFields": []},
              "notApplicable": [], "evidence": []}

    result = AnnouncementPdfExtractor(StageReplyModel(supply, notice)).extract(job(text_pdf(COVER, SUPPLY)))

    sheet = supply_sheet(result)
    [housing_type] = sheet["housingTypes"]
    assert (housing_type["name"], housing_type["exclusiveArea"]) == ("26", 26.37)
    # 이 공급표에는 공급대상 열이 없어 대상 이름은 미확인이고, 모델이 다르게 적은 두 이름은 다른 대상이다.
    assert [(item["label"], item["applicationCondition"]) for item in sheet["targets"]] == [("가군", None), ("나군", None)]
    assert len(sheet["cells"]) == 2 and {"targets[0].label", "targets[1].label"} <= unresolved(result)



def test_targets_named_by_applicant_group_headers_of_the_rent_table_keep_their_names_and_amounts(monkeypatch):
    # 사천벌리1: 임대조건표의 가군·나군은 금액 열 위의 병합 머리글이다. 맞게 읽은 대상 이름과 금액이 모두 비워졌다.
    from test_tables import SACHEON_RENT_CELLS, SACHEON_SUPPLY_CELLS
    cells = {1: SACHEON_SUPPLY_CELLS, 2: SACHEON_RENT_CELLS}
    monkeypatch.setattr(tables, "detected_tables", lambda page: (
        [tables.DetectedTable(cells[page.number], tuple(page.rect))] if page.number in cells else [], False))
    # 모델은 예비 칸 하나를 가군·나군이 함께 쓰는 수량 하나로, 금액 칸은 대상마다 임대조건 하나로 답한다.
    supply = {"data": {
        "housingTypes": [{"key": "h1", "rowIds": ["P2:T1:R4"], "name": "26", "targets": ["t1", "t2"]}],
        "targets": [{"key": "t1", "label": "가군"}, {"key": "t2", "label": "나군"}],
        "quotas": [{"kind": "RESERVE", "count": 110, "members": [["h1"]], "rowIds": ["P2:T1:R4"]}],
        "leaseTerms": [
            {"members": [["h1", "t1"]], "rentalDeposit": 2520000, "monthlyRent": 50160, "rowIds": ["P3:T1:R4"]},
            {"members": [["h1", "t2"]], "rentalDeposit": 7648000, "monthlyRent": 115940, "rowIds": ["P3:T1:R4"]}]}}
    notice = {"data": {"announcement": {}, "receptionPlaces": [], "complexes": [], "schedules": [], "unresolvedFields": []},
              "notApplicable": [], "evidence": []}

    result = AnnouncementPdfExtractor(StageReplyModel(supply, notice)).extract(job(text_pdf(COVER, SUPPLY, RENT), {}))

    # 예비자만 모집하는 표라 예비자 110이 모집수이기도 하다. 두 수 모두 가군·나군이 함께 쓰는 수량이다.
    assert readable(supply_sheet(result)) == {
        "cells": ["26/가군", "26/나군"],
        "quotas": [("WINNER", 110, ["26/가군", "26/나군"]), ("RESERVE", 110, ["26/가군", "26/나군"])],
        "leaseTerms": [(2520000, 50160, ["26/가군"]), (7648000, 115940, ["26/나군"])],
    }
    assert not [path for path in unresolved(result) if path.startswith(("targets[", "cells[", "quotas[", "leaseTerms["))]

def test_announcement_wide_application_condition_reaches_each_target_with_its_evidence(monkeypatch):
    """신청자격 단계의 공고 전체 요약이 원문 대조 검산 뒤에도 모든 대상의 신청 조건과 근거로 남는다."""
    from test_tables import SACHEON_RENT_CELLS, SACHEON_SUPPLY_CELLS
    cells = {1: SACHEON_SUPPLY_CELLS, 2: SACHEON_RENT_CELLS}
    monkeypatch.setattr(tables, "detected_tables", lambda page: (
        [tables.DetectedTable(cells[page.number], tuple(page.rect))] if page.number in cells else [], False))
    supply = {"data": {"rows": [
        {"rowIds": ["P2:T1:R4", "P3:T1:R4"], "housingType": "26", "target": "가군", "reserveCount": 110,
         "rentalDeposit": 2520000, "monthlyRent": 50160},
    ]}, "sharedCounts": []}
    notice = {"data": {"announcement": {}, "receptionPlaces": [], "complexes": [], "schedules": [], "unresolvedFields": []},
              "notApplicable": [], "evidence": []}
    eligibility = {
        "requirements": [{"id": "r1", "kind": "OTHER", "text": "영구임대주택 예비입주자 모집", "page": 1}],
        "routes": [{"requires": ["r1"], "summary": "영구임대 예비입주자 자격"}]}

    result = AnnouncementPdfExtractor(StageReplyModel(supply, notice, eligibility)).extract(
        job(text_pdf(COVER, SUPPLY, RENT), {}))

    tree = json.loads(result["json"])
    sheet = tree["data"]["supplySheet"]
    assert [(item["label"], item["applicationCondition"]) for item in sheet["targets"]] == [("가군", "영구임대 예비입주자 자격")]
    assert {(item["path"], item["page"]) for item in sheet["evidence"] if item["path"].endswith(".applicationCondition")} == {
        ("targets[0].applicationCondition", 1)}
    assert "applicationConditions" not in tree["data"]


def test_eligibility_route_carries_the_keys_of_every_supply_target_with_the_same_label(monkeypatch):
    """신청자격 경로는 표기가 같은 공급표 대상의 키를 신청 조건이 달라도 모두 싣고, 맞는 대상이 없으면 키를 싣지 않는다(계약 README)."""
    from test_tables import SACHEON_RENT_CELLS, SACHEON_SUPPLY_CELLS
    cells = {1: SACHEON_SUPPLY_CELLS, 2: SACHEON_RENT_CELLS}
    monkeypatch.setattr(tables, "detected_tables", lambda page: (
        [tables.DetectedTable(cells[page.number], tuple(page.rect))] if page.number in cells else [], False))
    supply = {"data": {
        "housingTypes": [{"key": "h1", "rowIds": ["P2:T1:R4"], "name": "26", "targets": ["t1", "t2", "t3"]}],
        "targets": [{"key": "t1", "label": "가군", "applicationCondition": "수급자"},
                    {"key": "t2", "label": "가군", "applicationCondition": "차상위"},
                    {"key": "t3", "label": "나군"}],
        "quotas": [{"kind": "RESERVE", "count": 110, "members": [["h1"]], "rowIds": ["P2:T1:R4"]}],
        "leaseTerms": [
            {"members": [["h1", "t1"], ["h1", "t2"]], "rentalDeposit": 2520000, "monthlyRent": 50160, "rowIds": ["P3:T1:R4"]},
            {"members": [["h1", "t3"]], "rentalDeposit": 7648000, "monthlyRent": 115940, "rowIds": ["P3:T1:R4"]}]}}
    notice = {"data": {"announcement": {}, "receptionPlaces": [], "complexes": [], "schedules": [], "unresolvedFields": []},
              "notApplicable": [], "evidence": []}
    eligibility = {
        "requirements": [{"id": "r1", "kind": "OTHER", "text": "영구임대주택 예비입주자 모집", "page": 1}],
        "routes": [{"name": "가군", "supplyTarget": "가군", "requires": ["r1"], "summary": "가군 자격"},
                   {"name": "다군", "supplyTarget": "다군", "requires": ["r1"], "summary": "다군 자격"}]}

    result = AnnouncementPdfExtractor(StageReplyModel(supply, notice, eligibility)).extract(
        job(text_pdf(COVER, SUPPLY, RENT), {}))

    data = json.loads(result["json"])["data"]
    keys = {item["key"]: item["label"] for item in data["supplySheet"]["targets"]}
    linked = [(item["supplyTarget"], [keys[key] for key in item["supplyTargetKeys"]]) for item in data["eligibility"]["targets"]]
    assert linked == [("가군", ["가군", "가군"]), ("다군", [])]
    assert len(set(data["eligibility"]["targets"][0]["supplyTargetKeys"])) == 2


def test_rent_group_column_of_the_rank_table_corrects_the_supply_target_the_model_chose(monkeypatch):
    """모델이 앞쪽 문장만 보고 모두 가군으로 답해도, 순위 표의 임대조건 칸이 소득에 따라 나눈 목은 가군과 나군에 모두 이어진다."""
    from test_rank_groups import GA, SPLIT, _page
    from test_tables import SACHEON_RENT_CELLS, SACHEON_SUPPLY_CELLS
    cells = {1: SACHEON_SUPPLY_CELLS, 2: SACHEON_RENT_CELLS}
    monkeypatch.setattr(tables, "detected_tables", lambda page: (
        [tables.DetectedTable(cells[page.number], tuple(page.rect))] if page.number in cells else [], False))
    rank_page = _page([(140, "가. 생계급여수급자"), (175, "나. 국가유공자")], [(140, GA), (175, SPLIT)])
    rank_page.insert_text((36, 60), "3. 신청자격", fontname="korea", fontsize=10)
    document = pymupdf.open(stream=text_pdf(COVER, SUPPLY, RENT), filetype="pdf")
    document.insert_pdf(rank_page.parent)
    supply = {"data": {
        "housingTypes": [{"key": "h1", "rowIds": ["P2:T1:R4"], "name": "26", "targets": ["t1", "t2"]}],
        "targets": [{"key": "t1", "label": "가군"}, {"key": "t2", "label": "나군"}],
        "quotas": [{"kind": "RESERVE", "count": 110, "members": [["h1"]], "rowIds": ["P2:T1:R4"]}],
        "leaseTerms": [
            {"members": [["h1", "t1"]], "rentalDeposit": 2520000, "monthlyRent": 50160, "rowIds": ["P3:T1:R4"]},
            {"members": [["h1", "t2"]], "rentalDeposit": 7648000, "monthlyRent": 115940, "rowIds": ["P3:T1:R4"]}]}}
    notice = {"data": {"announcement": {}, "receptionPlaces": [], "complexes": [], "schedules": [], "unresolvedFields": []},
              "notApplicable": [], "evidence": []}
    eligibility = {
        "requirements": [{"id": "r1", "kind": "OTHER", "text": "생계급여수급자", "page": 1},
                         {"id": "r2", "kind": "OTHER", "text": "국가유공자", "page": 1}],
        "routes": [{"name": name, "supplyTarget": "가군", "requires": [requirement], "summary": name}
                   for name, requirement in (("가. 생계급여수급자", "r1"), ("나. 국가유공자", "r2"))]}

    result = AnnouncementPdfExtractor(StageReplyModel(supply, notice, eligibility)).extract(job(document.tobytes(), {}))

    data = json.loads(result["json"])["data"]
    labels = {item["key"]: item["label"] for item in data["supplySheet"]["targets"]}
    assert [(item["target"], [labels[key] for key in item["supplyTargetKeys"]]) for item in data["eligibility"]["targets"]] == [
        ("가. 생계급여수급자", ["가군"]), ("나. 국가유공자", ["가군", "나군"])]


def test_supply_table_continued_without_header_and_a_tableless_next_page_reach_the_result():
    document = pymupdf.open()
    grid_page(document, [
        ["단지명", "주택형", "공급대상", "모집호수 예비자", "주거전용", "주거공용"],
        ["Alpha", "26A", "청년", "20", "26.73", "13.07"],
    ])
    # 다음 쪽 표는 머리글이 없고 첫 행 단지명이 빈칸이라 앞 쪽의 열 역할과 단지를 이어받는다.
    grid_page(document, [["", "36A", "고령자", "3", "36.92", "18.06"], ["Beta", "44A", "청년", "4", "44.81", "21.92"]])
    document.new_page().insert_text((20, 72), "주택형 36B 청년 5 36.91 18.05 공급대상", fontname="korea", fontsize=7)
    model = FakeModel()

    judge = FakeJudge()

    result = AnnouncementPdfExtractor(model, judge).extract(job(document.tobytes()))

    sheet = supply_sheet(result)
    assert len(model.prompts) == 1
    assert [(item["complexName"], item["name"], item["exclusiveArea"]) for item in sheet["housingTypes"]] == [
        ("Alpha", "26A", 26.73), ("Alpha", "36A", 36.92), ("Beta", "44A", 44.81)]
    # 이어진 표도 앞 표처럼 예비자만 모집하는 표라, 예비자 수가 모집수다.
    assert readable(sheet)["quotas"] == [("WINNER", 20, ["26A/청년"]), ("RESERVE", 20, ["26A/청년"]),
                                         ("WINNER", 3, ["36A/고령자"]), ("RESERVE", 3, ["36A/고령자"]),
                                         ("WINNER", 4, ["44A/청년"]), ("RESERVE", 4, ["44A/청년"])]
    assert "원본 3쪽의 공급표를 표로 읽지 못해 공급행이 빠졌을 수 있습니다. 원본을 확인해 주세요." in result["warnings"]
    # 머리글 없는 이어짐 표는 앞 표와 같은 열이라 Jev에 다시 묻지 않는다.
    assert len(judge.calls) == 1


@pytest.mark.parametrize("judge", [
    None,
    FakeJudge(choice="existing_waitlist"),
    FakeJudge(probability=0.6),
    FakeJudge(error=jev.JevError("Jev가 요청을 거절했습니다(HTTP 403).")),
], ids=["no-key", "different-meaning", "low-probability", "jev-failed"])
def test_supply_table_goes_to_the_model_unless_jev_confirms_the_count_column(judge):
    model = FakeModel()

    AnnouncementPdfExtractor(model, judge).extract(job(structured_table_pdf()))

    # 이 모델의 답은 표의 금액을 옮기지 않아 공급 단계를 한 번 더 부른다. 여기서는 어느 단계를 부르는지만 본다.
    assert len(set(model.prompts)) == 2 and any("[추출 단계: 공급 표]" in prompt for prompt in model.prompts)


def test_jev_is_asked_about_the_mapped_count_column_with_its_header_and_rows():
    judge = FakeJudge()

    AnnouncementPdfExtractor(FakeModel(), judge).extract(job(structured_table_pdf()))

    (state, headers, reserve_only), = judge.calls
    assert list(headers.values()) == ["모집호수"]
    assert state["table"]["rows"][0]["모집호수"] == "20"
    assert reserve_only is False


def test_one_count_column_judged_differently_sends_the_whole_supply_table_to_the_model():
    model = FakeModel()
    judge = FakeJudge(by_header={"모집호수 예비자": "existing_waitlist"})

    AnnouncementPdfExtractor(model, judge).extract(job(two_quantity_tables_pdf()))

    assert len(judge.calls) == 2
    assert any("[추출 단계: 공급 표]" in prompt for prompt in model.prompts)


def reserve_tables_pdf(first_header):
    document = pymupdf.open()
    page = grid_page(document, [
        ["단지명", "주택형", "공급대상", first_header, "주거전용", "주거공용"],
        ["Alpha", "26A", "청년", "20", "26.73", "13.07"],
    ])
    page.insert_text((20, 30), "2026 예비입주자 추가모집 공고", fontname="korea", fontsize=8)
    return document.tobytes()


def test_reserve_recruitment_notice_confirms_the_reserve_column_without_winner_options():
    model = FakeModel()
    judge = FakeJudge()

    result = AnnouncementPdfExtractor(model, judge).extract(job(reserve_tables_pdf("모집호수 예비자")))

    assert [reserve_only for _, _, reserve_only in judge.calls] == [True]
    assert len(model.prompts) == 1
    assert readable(supply_sheet(result))["quotas"] == [("WINNER", 20, ["26A/청년"]), ("RESERVE", 20, ["26A/청년"])]


def test_winner_count_column_in_a_reserve_recruitment_notice_goes_to_the_model():
    model = FakeModel()
    judge = FakeJudge()

    AnnouncementPdfExtractor(model, judge).extract(job(reserve_tables_pdf("당첨자 수")))

    # 예비자만 모집하는 공고의 당첨자 열은 Jev에 물을 것도 없이 코드가 확정하지 않는다.
    assert judge.calls == []
    assert any("[추출 단계: 공급 표]" in prompt for prompt in model.prompts)


def test_notice_note_path_written_with_empty_brackets_reaches_the_result_readable():
    notice = {
        "data": {
            "announcement": {"name": "Sample Notice"}, "receptionPlaces": [], "complexes": [], "schedules": [],
            "unresolvedFields": [{"path": "complexes[].parkingCount", "reason": "주차대수를 확인하지 못함"}],
        },
        "notApplicable": [], "evidence": [],
    }
    model = FakeModel(stage_contents={"notice": json.dumps(notice, ensure_ascii=False)})

    result = AnnouncementPdfExtractor(model, FakeJudge()).extract(job(structured_table_pdf()))

    paths = [item["path"] for item in json.loads(result["json"])["data"]["unresolvedFields"]]
    assert "complexes[*].parkingCount" in paths and "complexes[].parkingCount" not in paths


def test_several_reception_places_reach_the_result_in_notice_order():
    # 인터넷 접수와 현장 접수처 여러 곳을 한 곳으로 줄이지 않고, 접수처마다의 근거·해당 없음 경로도 그대로 둔다.
    places = [
        {"name": "LH청약플러스", "method": "ONLINE", "address": None, "contact": "1600-1004",
         "url": "https://apply.lh.or.kr", "guidance": "모바일 앱으로도 신청 가능"},
        {"name": "Test 견본주택", "method": "VISIT", "address": "Test Road", "contact": "032-000-0000", "url": None,
         "guidance": "고령자·장애인 등 인터넷 취약계층만 현장 접수"},
        {"name": "거주지 관할 행정복지센터", "method": "VISIT", "address": None, "contact": None, "url": None,
         "guidance": None},
    ]
    notice = {
        "data": {"announcement": {"name": "Sample Notice"}, "receptionPlaces": places, "complexes": [],
                 "schedules": [], "unresolvedFields": []},
        "notApplicable": [{"path": "receptionPlaces[2].address", "reason": "신청자 거주지마다 다름"}],
        "evidence": [{"path": f"receptionPlaces[{index}]", "page": 1, "quote": "Sample Notice"} for index in range(3)],
    }
    model = FakeModel(stage_contents={"notice": json.dumps(notice, ensure_ascii=False)})

    result = AnnouncementPdfExtractor(model, FakeJudge()).extract(job(structured_table_pdf()))

    tree = json.loads(result["json"])
    assert tree["data"]["receptionPlaces"] == places
    assert [item["path"] for item in tree["notApplicable"]] == ["receptionPlaces[2].address"]
    assert [item["path"] for item in tree["evidence"] if item["path"].startswith("receptionPlaces")] == [
        "receptionPlaces[0]", "receptionPlaces[1]", "receptionPlaces[2]"]
    assert not any("receptionPlaces" in warning for warning in result["warnings"])


@pytest.mark.parametrize("reception", [
    {"receptionPlace": {"name": "LH청약플러스", "method": "ONLINE", "address": None, "contact": None, "url": None}},
    {"receptionPlaces": {"name": "LH청약플러스", "method": "ONLINE", "address": None, "contact": None, "url": None,
                         "guidance": None}},
])
def test_notice_reply_without_a_reception_place_list_is_rejected(reception):
    notice = {"data": {"announcement": {"name": "Sample Notice"}, **reception, "complexes": [], "schedules": [],
                       "unresolvedFields": []}, "notApplicable": [], "evidence": []}

    with pytest.raises(PermanentError) as error:
        AnnouncementPdfExtractor(StageReplyModel(None, notice), FakeJudge()).extract(job(structured_table_pdf()))

    assert error.value.code == "MODEL_RESPONSE_INVALID"


class StageReplyModel:
    """단계마다 정해 둔 응답 JSON을 그대로 돌려주는 모델."""

    def __init__(self, supply, notice, eligibility=None):
        self.replies = {"supply": supply, "notice": notice, "eligibility": eligibility or EMPTY_ELIGIBILITY}
        self.eligibility_prompts = []

    def chat(self, prompt, deadline):
        stage = "supply" if "[추출 단계: 공급 표]" in prompt else (
            "eligibility" if ELIGIBILITY_STAGE in prompt else "notice")
        if stage == "eligibility":
            self.eligibility_prompts.append(prompt)
        reply = sheet_answer(self.replies[stage]) if stage == "supply" else self.replies[stage]
        return Reply(json.dumps(reply, ensure_ascii=False), USAGE)


# 공급행 근거 행 ID가 입력 표에 없고(주택형 0), 다른 주택형은 표와 다른 모집수(99)를 냈으며,
# 본문 단계는 같은 단지의 주소를 둘로 내고 범위 밖 근거 쪽(99)을 쓴 공고의 공급 밖 결과(검산을 두 번 하던 때 그대로).
SOURCE_CHECKED_TREE = {
    'data': {'complexes': [{'sourceComplexName': 'Test', 'address': None, 'totalHouseholdCount': 100, 'parkingCount': 30}],
             'unresolvedFields': [{'path': 'complexes[0].address', 'reason': '표·본문 단계의 값이 달라 미확인으로 남김'}]},
    'evidence': [{'path': 'complexes[0]', 'page': 1, 'quote': 'Test\t\t26A\t\t청년\t\t20\t\t46,920\t\t178,670'},
                 {'path': 'announcement.name', 'page': 99, 'quote': 'Sample Notice'}]}

SOURCE_CHECKED_WARNINGS = ['공급표·임대조건표 쪽을 찾지 못해 전체 1쪽을 보냈습니다.',
 'announcement.name: 첨부한 쪽 범위를 벗어난 근거 쪽 번호(99)',
 'complexes[0].address: 표·본문 단계의 값이 달라 미확인으로 남김',
 'Test 26A(원본 1쪽 표 1의 9행): 응답의 원문 표 행 ID가 입력 표와 일치하지 않음',
 'Test 26A(원본 1쪽 표 1의 9행) 청년: 응답의 원문 표 행 ID가 입력 표와 일치하지 않음',
 'announcement.name: 첨부한 쪽 범위를 벗어난 근거 쪽 번호(99)']


def test_source_check_findings_reach_the_result_once():
    supply = {"data": {"rows": [
        {"rowIds": ["P1:T1:R9"], "complexName": "Test", "housingType": "26A", "target": "청년", "reserveCount": 20},
        {"rowIds": ["P1:T1:R2"], "complexName": "Test", "housingType": "26A", "target": "청년",
         "totalSupplyHouseholdCount": 99},
    ]}}
    notice = {
        "data": {"announcement": {"name": "Sample Notice"}, "receptionPlaces": [], "schedules": [], "unresolvedFields": [],
                 "complexes": [
                     {"sourceComplexName": "Test", "address": "A Road", "totalHouseholdCount": 100, "parkingCount": 30},
                     {"sourceComplexName": "Test", "address": "B Road", "totalHouseholdCount": 100, "parkingCount": 30}]},
        "notApplicable": [], "evidence": [{"path": "announcement.name", "page": 99, "quote": "Sample Notice"}],
    }

    result = AnnouncementPdfExtractor(StageReplyModel(supply, notice)).extract(job(structured_table_pdf()))

    tree = json.loads(result["json"])
    sheet = tree["data"].pop("supplySheet")
    # 결과에는 공급행 결과 대신 공급표가 나가고, 공급 밖 항목(단지·공고)은 그대로다.
    assert "supplyRows" not in tree["data"] and "sharedCounts" not in tree
    assert tree["data"]["complexes"] == SOURCE_CHECKED_TREE["data"]["complexes"]
    assert tree["data"]["unresolvedFields"] == [
        item for item in SOURCE_CHECKED_TREE["data"]["unresolvedFields"] if not item["path"].startswith("supplyRows")]
    assert tree["evidence"] == [item for item in SOURCE_CHECKED_TREE["evidence"] if not item["path"].startswith("supplyRows")]
    # 행 ID가 입력 표에 없는 주택형은 값을 그대로 두고 모두 미확인으로 남긴다. 다른 주택형의 대상 모집수는 모델이 빠뜨려 이 주택형만 가리키는
    # 원문 행의 모집호수 칸에서 읽고, 모델이 낸 주택형 모집수(99)는 확인한 20과 맞지 않아 비운다. 금액은 임대조건표의 같은 이름 행에서 채우되
    # 행 ID가 표에 없는 주택형은 채우지 않는다.
    assert [(item["complexName"], item["name"]) for item in sheet["housingTypes"]] == [("Test", "26A"), ("Test", "26A")]
    assert readable(sheet) == {
        "cells": ["26A/청년", "26A/청년"], "leaseTerms": [(46920000, 178670, ["26A/청년"])],
        "quotas": [("RESERVE", 20, ["26A/청년"]), ("WINNER", 20, ["26A/청년"])]}
    assert [(item["path"], item["page"]) for item in sheet["evidence"]] == [
        ("housingTypes[0]", 1), ("cells[0]", 1), ("housingTypes[1]", 1), ("cells[1]", 1), ("quotas[0]", 1), ("quotas[1]", 1),
        ("leaseTerms[0]", 1)]
    # 공급행 결과의 미확인 항목은 공급표에서 그 값이 된 자리(주택형·대상·칸)를 가리킨다.
    assert [item["path"] for item in sheet["unresolvedFields"]] == [
        "housingTypes[0].complexName", "housingTypes[0].name", "targets[0].label", "cells[1].reserve",
        "housingTypes[0]", "housingTypes[0].name", "housingTypes[0].complexName", "cells[0]", "targets[0].label",
        "quotas[0].count", "cells[1].winner"]
    # 원문 대조 검산을 공급 단계 조립에서 한 번만 하므로 그 경고는 본문 쪽 번호·단지 병합 경고보다 앞에 온다.
    # 내용과 개수는 두 번 검산하던 때(SOURCE_CHECKED_WARNINGS)와 같다.
    assert sorted(result["warnings"]) == sorted(SOURCE_CHECKED_WARNINGS)
    assert result["warnings"] == [
        "공급표·임대조건표 쪽을 찾지 못해 전체 1쪽을 보냈습니다.",
        "Test 26A(원본 1쪽 표 1의 9행): 응답의 원문 표 행 ID가 입력 표와 일치하지 않음",
        "Test 26A(원본 1쪽 표 1의 9행) 청년: 응답의 원문 표 행 ID가 입력 표와 일치하지 않음",
        "announcement.name: 첨부한 쪽 범위를 벗어난 근거 쪽 번호(99)",
        "complexes[0].address: 표·본문 단계의 값이 달라 미확인으로 남김",
        "announcement.name: 첨부한 쪽 범위를 벗어난 근거 쪽 번호(99)",
    ]
    # 자동 공개를 보류하는 표시(PdfDefect)는 단계 경고를 모아 내보내는 동안에도 남는다. 원문 행 ID 불일치는 공급표 미확인으로 보류한다.
    assert [warning for warning in result["warnings"] if checks.holds_publication(warning)] == [
        "announcement.name: 첨부한 쪽 범위를 벗어난 근거 쪽 번호(99)",
        "complexes[0].address: 표·본문 단계의 값이 달라 미확인으로 남김",
        "announcement.name: 첨부한 쪽 범위를 벗어난 근거 쪽 번호(99)",
    ]


def address_table_pdf(address_cells: list[str]):
    document = pymupdf.open()
    page = document.new_page()
    page.insert_text((20, 20), "Sample Notice", fontname="korea", fontsize=9)
    xs = [20, 90, 160, 230, 300, 380, 460, 575]
    ys = [48 + 30 * index for index in range(len(address_cells) + 2)]
    for x in xs:
        page.draw_line((x, ys[0]), (x, ys[-1]))
    for y in ys:
        page.draw_line((xs[0], y), (xs[-1], y))
    rows = [["단지명", "주택형", "공급대상", "모집호수", "임대보증금(천원)", "월임대료(원)", "소재지"]]
    rows += [["Test", f"{26 + index}A", "청년", "20", "46,920", "178,670", cell] for index, cell in enumerate(address_cells)]
    for row_index, row in enumerate(rows):
        for column, value in enumerate(row):
            page.insert_text((xs[column] + 2, ys[row_index] + 18), value, fontname="korea", fontsize=5)
    return document.tobytes()


def notice_with_address(address):
    return json.dumps({"data": {
        "announcement": {"name": "Sample Notice"}, "receptionPlaces": [], "schedules": [], "unresolvedFields": [],
        "complexes": [{"sourceComplexName": "Test", "address": address, "totalHouseholdCount": None, "parkingCount": None}],
    }, "notApplicable": [], "evidence": [{"path": "announcement.name", "page": 1, "quote": "Sample Notice"}]}, ensure_ascii=False)


def test_complex_address_is_read_from_the_supply_table_by_code_and_matches_an_abbreviated_notice_address():
    # 소재지 칸은 병합돼 첫 행에만 있고, 본문 단계는 시·도를 줄여 같은 주소를 낸다.
    model = FakeModel(stage_contents={"notice": notice_with_address("서울시 중구 세종대로 110")})

    result = AnnouncementPdfExtractor(model, FakeJudge()).extract(
        job(address_table_pdf(["서울특별시 중구 세종대로 110(태평로1가) 일원", ""])))

    tree = json.loads(result["json"])
    assert tree["data"]["complexes"][0]["address"] == "서울특별시 중구 세종대로 110"
    assert "complexes[0].address" not in {item["path"] for item in tree["data"]["unresolvedFields"]}
    assert any(item["path"] == "complexes[0]" and item["page"] == 1 for item in tree["evidence"])
    assert len(model.prompts) == 1


def test_supply_table_address_differing_from_the_notice_address_stays_unresolved():
    # 본문 단계가 접수처 주소를 단지 주소로 잘못 냈다면 어느 쪽도 고르지 않는다.
    model = FakeModel(stage_contents={"notice": notice_with_address("서울특별시 강남구 테헤란로 1")})

    result = AnnouncementPdfExtractor(model, FakeJudge()).extract(job(address_table_pdf(["서울특별시 중구 세종대로 110", ""])))

    tree = json.loads(result["json"])
    assert tree["data"]["complexes"][0]["address"] is None
    assert "complexes[0].address" in {item["path"] for item in tree["data"]["unresolvedFields"]}


def test_two_different_addresses_for_one_complex_in_the_supply_table_stay_unresolved():
    model = FakeModel(stage_contents={"notice": notice_with_address(None)})

    result = AnnouncementPdfExtractor(model, FakeJudge()).extract(
        job(address_table_pdf(["서울특별시 중구 세종대로 110", "서울특별시 중구 을지로 12"])))

    tree = json.loads(result["json"])
    assert tree["data"]["complexes"][0]["address"] is None
    assert any(item["path"] == "complexes[0].address" and "소재지" in item["reason"]
               for item in tree["data"]["unresolvedFields"])


@pytest.mark.parametrize("names, first_confirmed", [
    # 모델이 블록마다 다른 이름을 냈다. 표 위 가장 가까운 제목이라 확인되고 공급행이 따로 남는다.
    (("광주선운2 A-1블록", "광주선운2 A-3블록"), True),
    # 모델이 두 행 모두 A-1블록으로 냈다. 초안의 단지명이 하나뿐이라 후보가 하나라서 제목 대조를 하지 않는다.
    (("광주선운2 A-1블록", "광주선운2 A-1블록"), False),
    # 한 행에만 이름을 냈다. 이때도 후보가 하나뿐이라 제목 대조를 하지 않는다.
    (("광주선운2 A-1블록", ""), False),
])
def test_block_heading_complex_names_are_checked_against_the_nearest_heading(names, first_confirmed):
    from test_pages import block_heading_tables_pdf
    rows = [{"rowIds": [row_id], "complexName": name, "housingType": "55B-1", "target": "신혼부부", "reserveCount": 20}
            for row_id, name in zip(("P1:T1:R2", "P1:T2:R2"), names)]
    notice = {"data": {"announcement": {}, "receptionPlaces": [], "complexes": [], "schedules": [], "unresolvedFields": []}}

    result = AnnouncementPdfExtractor(StageReplyModel({"data": {"rows": rows}, "sharedCounts": []}, notice)).extract(
        job(block_heading_tables_pdf()))

    sheet = supply_sheet(result)
    assert ("housingTypes[0].complexName" not in unresolved(result)) is first_confirmed
    if first_confirmed:
        assert sheet["housingTypes"][0]["complexName"] == names[0]
    if names == ("광주선운2 A-1블록", "광주선운2 A-3블록"):
        # 두 블록의 55B-1이 주택형 하나로 합쳐지지 않고 블록마다 자기 수(20)로 따로 남는다.
        assert [item["complexName"] for item in sheet["housingTypes"]] == list(names)
        assert [count for _, count, _ in readable(sheet)["quotas"]] == [20] * 4


def with_text_pages(content: bytes, *texts: str) -> bytes:
    document = pymupdf.open(stream=content, filetype="pdf")
    for text in texts:
        document.new_page().insert_text((20, 72), text, fontname="korea", fontsize=6)
    return document.tobytes()


ELIGIBILITY_PAGES = (
    "2. 신청자격\n무주택세대구성원으로서 아래 요건을 모두 갖춘 자",
    "전년도 도시근로자 가구원수별 가구당 월평균소득의 100% 이하\n1인 가구 120%, 2인 가구 110%\n출산자녀 1인 10% 가산\n총자산 3억 3,700만원 이하",
    "소득·자산 산정방법 안내",
    "청년: 만 19세 이상 39세 이하인 사람\n혼인 중이 아닐 것\n입주 전까지 주택청약종합저축 가입\n고령자: 만 65세 이상인 사람",
    "공공임대주택 불법 양도·전대\n적발 후 4년이 지나지 않은 세대구성원은 신청할 수 없음",
)
# 모델은 요건을 한 번씩만 쓰고 경로가 id로 가리킨다. 쪽 번호는 신청자격 단계에 첨부한 순번이다(원본 2~6쪽이 첨부 1~5쪽).
ELIGIBILITY_REPLY = {
    "requirements": [
        {"id": "r1", "kind": "NO_HOUSE", "scope": "HOUSEHOLD", "text": "무주택세대구성원", "page": 1},
        {"id": "r2", "kind": "INCOME", "scope": "HOUSEHOLD", "standard": "URBAN_WORKER_MONTHLY_INCOME", "year": "전년도",
         "percent": 100, "percentBySize": [{"size": 1, "percent": 120}, {"size": 2, "percent": 110}],
         "adjustments": [{"kind": "CHILDBIRTH", "text": "출산자녀 1인 10% 가산"}],
         "text": "전년도 도시근로자 가구원수별 가구당 월평균소득의 100% 이하", "page": 2},
        {"id": "r3", "kind": "ASSETS", "scope": "HOUSEHOLD", "amount": "3억 3,700만원", "text": "총자산 3억 3,700만원 이하", "page": 2},
        {"id": "r4", "kind": "AGE", "scope": "APPLICANT", "minimum": 19, "maximum": 39, "text": "만 19세 이상 39세 이하", "page": 4},
        {"id": "r5", "kind": "FAMILY_TYPE", "familyTypes": ["UNMARRIED"], "text": "혼인 중이 아닐 것", "page": 4},
        {"id": "r6", "kind": "AGE", "scope": "APPLICANT", "minimum": 65, "text": "만 65세 이상", "page": 4},
        {"id": "r7", "kind": "OTHER", "text": "입주 전까지 주택청약종합저축 가입", "page": 4}],
    "routes": [
        {"name": "청년", "supplyTarget": "청년", "requires": ["r1", "r2", "r3", "r4", "r5", "r7"],
         "summary": "무주택세대구성원인 만 19~39세 미혼 청년"},
        {"name": "고령자", "supplyTarget": "고령자", "requires": ["r1", "r2", "r3", "r6"],
         "summary": "무주택세대구성원인 만 65세 이상 고령자"}],
    "exclusions": [{"title": "공공임대주택 불법 양도·전대", "body": "적발 후 4년이 지나지 않은 세대구성원은 신청할 수 없음", "page": 5}],
}
NOTICE_REPLY = {"data": {"announcement": {"name": "Sample Notice", "postedDate": "2026-09-30"}, "receptionPlaces": [],
                         "complexes": [], "schedules": [], "unresolvedFields": []}, "notApplicable": [], "evidence": []}


def test_eligibility_reply_becomes_the_contract_example_through_extract():
    """모델 응답이 extract를 지나 서버가 읽는 계약 예시(result.example.json)의 신청자격·근거와 정확히 같아진다.
    서버 리더는 이름이 틀린 칸을 조용히 비우므로, 칸 이름·파생 값(연도, 원 단위 금액, 공급대상 연결)·근거 쪽이 어긋나면 여기서 잡는다."""
    example = json.loads(contract_example("result.example.json")["json"])
    model = StageReplyModel(None, NOTICE_REPLY, ELIGIBILITY_REPLY)

    result = AnnouncementPdfExtractor(model, FakeJudge()).extract(
        job(with_text_pages(structured_table_pdf(), *ELIGIBILITY_PAGES)))

    tree = json.loads(result["json"])
    assert tree["data"]["eligibility"] == example["data"]["eligibility"]
    assert [item for item in tree["evidence"] if item["path"].startswith("eligibility.")] == [
        item for item in example["evidence"] if item["path"].startswith("eligibility.")]
    assert not [warning for warning in result["warnings"] if "eligibility" in warning or "신청자격" in warning]
    # 경로 요약은 그 경로의 공급대상 신청 조건이 되고, 근거는 그 경로 첫 요건의 원본 쪽이다.
    assert [(item["label"], item["applicationCondition"]) for item in tree["data"]["supplySheet"]["targets"]] == [
        ("청년", "무주택세대구성원인 만 19~39세 미혼 청년")]
    assert [(item["path"], item["page"]) for item in tree["data"]["supplySheet"]["evidence"]
            if item["path"].endswith(".applicationCondition")] == [("targets[0].applicationCondition", 5)]


def test_eligibility_stage_reads_only_the_eligibility_section_pages():
    """신청자격 단계에는 신청자격 절의 쪽만 간다(공급표 쪽과 절 밖의 쪽은 가지 않는다). 첨부 순번은 그 쪽들 안에서 새로 매긴다."""
    model = StageReplyModel(None, NOTICE_REPLY, ELIGIBILITY_REPLY)

    AnnouncementPdfExtractor(model, FakeJudge()).extract(job(with_text_pages(
        structured_table_pdf(), *ELIGIBILITY_PAGES, "3. 신청방법 및 일정\n인터넷 신청", "신청 접수처 안내")))

    [prompt] = model.eligibility_prompts
    assert [line for line in prompt.splitlines() if line.startswith("[첨부 ")] == [
        f"[첨부 {index}쪽 / 원본 {index + 1}쪽]" for index in range(1, 6)]
    assert "Sample Notice" not in prompt and "인터넷 신청" not in prompt and "접수처" not in prompt
    # 응답 형식은 지시문이 설명한다. 관리자 계약의 JSON 스키마는 보내지 않는다.
    assert '"$schema"' not in prompt and '"properties"' not in prompt


def test_income_base_year_is_found_on_a_page_the_eligibility_stage_did_not_receive():
    """신청자격 절에 기준 연도가 없고 다른 절에만 적힌 공고(LH 46번)는 모델이 연도를 비운다. 추출 결과에는 그 쪽에서 찾은 연도가 담긴다."""
    pages = [text.replace("전년도 ", "") for text in ELIGIBILITY_PAGES]
    requirements = [{**item, "year": None, "text": item["text"].replace("전년도 ", "")} if item["kind"] == "INCOME" else item
                    for item in ELIGIBILITY_REPLY["requirements"]]
    model = StageReplyModel(None, NOTICE_REPLY, {**ELIGIBILITY_REPLY, "requirements": requirements})

    result = AnnouncementPdfExtractor(model, FakeJudge()).extract(job(with_text_pages(
        structured_table_pdf(), *pages, "3. 신청방법 및 일정\n2025년도 도시근로자 가구당 월평균소득")))

    assert "2025년도" not in model.eligibility_prompts[0]
    [income] = [item for item in json.loads(result["json"])["data"]["eligibility"]["common"]["requirements"] if item["kind"] == "INCOME"]
    assert (income["incomeBaseYear"], income["percent"]) == (2025, 100)
    assert any("원문 p.7의 '2025년' 표기로" in warning for warning in result["warnings"])


def income_step_rent_pdf():
    """임대조건을 소득 구간으로만 나눠 적은 공고(대구 통합공공임대 모양). 표에 주택형이 없어 코드가 금액을 채우지 못한다."""
    document = pymupdf.open()
    grid_page(document, [["단지명", "주택형", "공급대상", "모집호수", "주거전용", "주거공용"], ["Alpha", "26A", "청년", "20", "26.73", "13.07"]])
    grid_page(document, [["구간", "임대보증금", "계약금", "잔금", "월임대료", "비고"],
                         ["1구간", "12,438,000", "621,900", "11,816,100", "144,360", ""],
                         ["2구간", "14,214,000", "710,700", "13,503,300", "164,990", ""]])
    return document.tobytes()


class SupplyRepliesModel(FakeModel):
    """공급 단계를 부를 때마다 정해 둔 것을 차례로 내는 모델: 임대조건을 넣은 답(True), 뺀 답(False), 읽을 수 없는 글, 오류."""

    def __init__(self, *replies):
        super().__init__()
        self.replies = list(replies)

    def chat(self, prompt, deadline):
        if "[추출 단계: 공급 표]" not in prompt:
            return super().chat(prompt, deadline)
        self.prompts.append(prompt)
        planned = self.replies.pop(0)
        if isinstance(planned, Exception):
            raise planned
        if isinstance(planned, str):
            return Reply(planned, USAGE)
        return Reply(json.dumps({"data": {
            "housingTypes": [{"key": "h1", "complexName": "Alpha", "name": "26A", "rowIds": ["P1:T1:R2"], "targets": ["t1"]}],
            "targets": [{"key": "t1", "label": "청년", "applicationCondition": "1구간"}],
            "quotas": [{"kind": "WINNER", "count": 20, "members": [["h1", "t1"]], "rowIds": ["P1:T1:R2"]}],
            "leaseTerms": [{"members": [["h1", "t1"]], "rentalDeposit": 12438000, "monthlyRent": 144360, "rowIds": ["P2:T1:R2"]}]
            if planned else []}}, ensure_ascii=False), USAGE)


@pytest.mark.parametrize(("replies", "calls", "leases"), [
    ((False, True), 2, 1),  # 첫 답이 임대조건을 통째로 빠뜨렸다.
    ((True,), 1, 1),
    ((False, False), 2, 0),  # 두 번 다 빠뜨리면 거기서 멈춘다.
    ((False, TransientError("MODEL_UNAVAILABLE", "AI 모델이 잠시 요청을 받지 못합니다.")), 2, 0),
    ((False, "읽을 수 없는 응답"), 2, 0),
], ids=["left-out", "read", "left-out-twice", "second-fails", "second-unreadable"])
def test_supply_stage_is_called_again_once_when_the_result_has_no_amount_at_all(replies, calls, leases):
    model = SupplyRepliesModel(*replies)

    result = AnnouncementPdfExtractor(model).extract(job(income_step_rent_pdf()))

    sheet = supply_sheet(result)
    assert sum("[추출 단계: 공급 표]" in prompt for prompt in model.prompts) == calls and not model.replies
    assert len(sheet["leaseTerms"]) == leases and [item["name"] for item in sheet["housingTypes"]] == ["26A"]
    # 다시 부른 호출의 토큰도 사용량에 넣는다. 실패한 호출은 토큰을 쓰지 않았다.
    answered = calls - sum(isinstance(reply, Exception) for reply in replies) + 2
    assert result["usage"] == {key: value * answered for key, value in USAGE.items()}


def test_supply_stage_is_called_again_when_the_amounts_are_only_in_columns_by_applicant():
    document = pymupdf.open()
    grid_page(document, [["단지명", "주택형", "공급대상", "모집호수", "주거전용", "주거공용"], ["Alpha", "26A", "청년", "20", "26.73", "13.07"]])
    page = document.new_page()  # 구간 | 청년(임대보증금 | 월임대료) | 고령자(임대보증금 | 월임대료)
    for left, top, right, bottom, text in [
            (20, 48, 110, 108, "구간"), (110, 48, 290, 78, "청년"), (290, 48, 470, 78, "고령자"),
            *((110 + 90 * at, 78, 200 + 90 * at, 108, name) for at, name in enumerate(["임대보증금", "월임대료"] * 2)),
            *((20 + 90 * at, 108, 110 + 90 * at, 138, cell) for at, cell in enumerate(["1구간", "12,438,000", "144,360", "11,000,000", "120,000"]))]:
        page.draw_rect(pymupdf.Rect(left, top, right, bottom))
        page.insert_text((left + 2, top + 18), text, fontname="korea", fontsize=7)
    model = SupplyRepliesModel(False, True)

    AnnouncementPdfExtractor(model).extract(job(document.tobytes()))

    assert not model.replies


def test_supply_stage_is_not_called_again_without_time_left_or_amounts_to_read(monkeypatch):
    # 표에 금액이 없는 공고와, 답에 없어도 코드가 표에서 금액을 채운 공고
    for source in (reserve_tables_pdf("모집호수"), structured_table_pdf()):
        model = SupplyRepliesModel(False)
        AnnouncementPdfExtractor(model).extract(job(source))
        assert not model.replies

    monkeypatch.setattr(supply_sources, "RETRY_MIN_TIME", ATTEMPT_BUDGET.total_seconds())
    late = SupplyRepliesModel(False)
    AnnouncementPdfExtractor(late).extract(job(income_step_rent_pdf()))
    assert not late.replies


class FlakyEligibilityModel(FakeModel):
    """신청자격 단계에서만 정해 둔 오류를 차례로 내고, 다 내면 정상 응답을 준다."""

    def __init__(self, *errors):
        super().__init__()
        self.errors = list(errors)
        self.eligibility_calls = 0
        self.eligibility_deadlines = []

    def chat(self, prompt, deadline):
        if ELIGIBILITY_STAGE in prompt:
            self.eligibility_deadlines.append(deadline)
            self.eligibility_calls += 1
            if self.errors:
                raise self.errors.pop(0)
        return super().chat(prompt, deadline)


def _unavailable():
    return TransientError("MODEL_UNAVAILABLE", "AI 모델이 잠시 요청을 받지 못합니다.")


def test_eligibility_stage_is_called_again_once_after_a_transient_error():
    model = FlakyEligibilityModel(_unavailable())

    result = AnnouncementPdfExtractor(model).extract(job(pdf(COVER, NOTICE, SUPPLY, RENT, NOTICE)))

    assert json.loads(result["json"])["data"]["eligibility"] == EMPTY_ELIGIBILITY_DATA
    assert result[INCOMPLETE] is False
    assert model.eligibility_calls == 2 and not [warning for warning in result["warnings"] if "신청자격" in warning]
    # 다시 부를 때도 처음과 같은 마감을 쓴다(공급·본문 단계와 같은 마감). 새 마감을 잡으면 시도 예산을 넘는다.
    assert model.eligibility_deadlines == [model.deadlines[0]] * 2
    # 실패한 호출은 토큰을 쓰지 않았다. 공급·본문·신청자격 한 번씩이다.
    assert result["usage"] == {key: value * 3 for key, value in USAGE.items()}


def test_eligibility_stage_that_fails_twice_leaves_a_warning_and_the_job_succeeds():
    model = FlakyEligibilityModel(_unavailable(), _unavailable())

    result = AnnouncementPdfExtractor(model).extract(job(pdf(COVER, NOTICE, SUPPLY, RENT, NOTICE)))

    tree = json.loads(result["json"])
    assert len(tree["data"]["supplySheet"]["housingTypes"]) == 1 and tree["data"]["eligibility"] is None
    assert model.eligibility_calls == 2
    assert "신청자격을 읽지 못했습니다: AI 모델이 잠시 요청을 받지 못합니다." in result["warnings"]
    # 다시 하면 신청자격이 채워질 수 있어, 같은 PDF의 다음 작업이 이 결과를 다시 쓰지 않게 알린다.
    assert result[INCOMPLETE] is True


def test_eligibility_stage_is_not_called_again_after_a_permanent_error_or_without_time_left(monkeypatch):
    rejected = FlakyEligibilityModel(PermanentError("MODEL_REJECTED", "AI 모델이 요청을 거절했습니다(HTTP 400)."))
    AnnouncementPdfExtractor(rejected).extract(job(pdf(COVER, NOTICE, SUPPLY, RENT, NOTICE)))
    assert rejected.eligibility_calls == 1

    # 마감까지 한 번 더 부를 시간이 남지 않으면 일시 오류여도 다시 부르지 않는다.
    monkeypatch.setattr(announcement, "ELIGIBILITY_RETRY_MIN_TIME", ATTEMPT_BUDGET.total_seconds())
    late = FlakyEligibilityModel(_unavailable())
    result = AnnouncementPdfExtractor(late).extract(job(pdf(COVER, NOTICE, SUPPLY, RENT, NOTICE)))
    assert late.eligibility_calls == 1 and json.loads(result["json"])["data"]["eligibility"] is None


def test_eligibility_quote_read_across_the_columns_of_a_two_up_page_is_not_warned_again():
    """두 쪽을 모아 찍은 쪽은 원문 글이 좌우 단을 줄마다 섞어, 단 안에서 줄을 넘는 낱말('보호/하는')이 끊긴다. 신청자격 단계는
    읽는 순서로 만든 글에서 근거를 확인했으므로, 마지막 근거 검사도 같은 글에서 찾아 '원문에 없음' 경고를 다시 내지 않는다."""
    document = pymupdf.open(stream=structured_table_pdf(), filetype="pdf")
    page = document.new_page(width=842, height=595)
    for x, y, text in [(40, 60, "2. 신청자격"), (460, 60, "소득 기준 안내"), (40, 80, "성폭력피해자를 보호"),
                       (460, 80, "자산 기준 안내"), (40, 100, "하는 가족으로서 무주택세대구성원")]:
        page.insert_text((x, y), text, fontname="korea", fontsize=8)
    reply = {"requirements": [{"id": "r1", "kind": "NO_HOUSE", "scope": "HOUSEHOLD",
                               "text": "보호하는 가족으로서 무주택세대구성원", "page": 1}],
             "routes": [{"requires": ["r1"]}]}

    result = AnnouncementPdfExtractor(StageReplyModel(None, NOTICE_REPLY, reply), FakeJudge()).extract(job(document.tobytes()))

    tree = json.loads(result["json"])
    assert [item["page"] for item in tree["evidence"] if item["path"] == "eligibility.common.requirements[0]"] == [2]
    assert not [warning for warning in result["warnings"] if "근거 인용문" in warning]


def merged_count_pdf():
    """모집호수 칸 하나(70)가 49A·49B·49C 세 주택형 행에 세로 병합된 표. 병합 칸 안에는 가로선이 없다."""
    document = pymupdf.open()
    page = document.new_page()
    page.insert_text((20, 30), "Sample Notice", fontname="korea", fontsize=8)
    xs, ys = [20, 130, 220, 310, 400, 490, 575], [48, 78, 108, 138, 168]
    rows = [["단지명", "주택형", "주거전용", "모집호수", "임대보증금(천원)", "월임대료(원)"],
            ["Test", "49A", "49.92", "70", "46,920", "178,670"], ["", "49B", "49.90"], ["", "49C", "49.94"]]
    for x in xs:
        page.draw_line((x, ys[0]), (x, ys[-1]))
    for y in (ys[0], ys[1], ys[-1]):
        page.draw_line((xs[0], y), (xs[-1], y))
    for y in ys[2:4]:
        page.draw_line((xs[1], y), (xs[3], y))
    for row_index, row in enumerate(rows):
        for column, value in enumerate(row):
            if value:
                page.insert_text((xs[column] + 2, ys[row_index] + 18), value, fontname="korea", fontsize=7)
    return document.tobytes()


def test_rows_joined_by_a_merged_count_are_split_into_housing_types_in_the_supply_sheet():
    # 모델은 세 주택형이 함께 쓰는 모집 칸 70을 멤버 셋인 수량 하나로 답한다. 안쪽 공급행 결과는 세 주택형을 공급행 하나(49)로
    # 묶지만, 공급표는 주택형마다 하나이고 모집 70은 셋이 함께 쓰는 묶음 하나다.
    supply = {"data": {
        "housingTypes": [{"key": f"h{number}", "rowIds": [f"P1:T1:R{number}"], "complexName": "Test", "name": label,
                          "targets": ["t1"]} for number, label in ((2, "49A"), (3, "49B"), (4, "49C"))],
        "targets": [{"key": "t1", "label": "일반"}],
        "quotas": [{"kind": "WINNER", "count": 70, "members": [["h2"], ["h3"], ["h4"]], "rowIds": ["P1:T1:R2"]}],
        "leaseTerms": []}}

    result = AnnouncementPdfExtractor(StageReplyModel(supply, NOTICE_REPLY, ELIGIBILITY_REPLY), FakeJudge()).extract(
        job(merged_count_pdf()))

    tree = json.loads(result["json"])
    assert "supplyRows" not in tree["data"]
    sheet = tree["data"]["supplySheet"]
    assert [item["name"] for item in sheet["housingTypes"]] == ["49A", "49B", "49C"]
    assert [(quota["kind"], quota["count"], [member["housingType"] for member in quota["members"]])
            for quota in sheet["quotas"]] == [("WINNER", 70, ["h0", "h1", "h2"])]
    # 묶은 공급행 표시는 내부 값이라 결과에 남지 않는다.
    assert "_joinedSupplyRows" not in tree


PUBLICATION = {"publication": {"title": "행복주택 입주자 모집공고"}}


def publication_review(request_source, job_input):
    result = AnnouncementPdfExtractor(FakeModel()).extract(
        job(pdf(COVER, SUPPLY, RENT), job_input, request_source=request_source))
    return json.loads(result["json"]).get("publicationReview")


def test_only_server_jobs_with_a_publication_snapshot_carry_a_publication_review():
    review = publication_review("BATCH", PUBLICATION)
    assert review["reasons"] and review["rentalType"] is None
    assert publication_review("BATCH", None) is None
    assert publication_review("ADMIN", PUBLICATION) is None


def test_publication_asks_about_a_date_with_the_schedule_table_read_from_the_original_pdf():
    """수집 날짜가 없는 공고(GH·SH)는 이 표를 보이고 날짜의 절차를 묻는다. 표를 읽지 못하면 그런 공고는 모두 보류된다."""
    schedule = [["구분", "신청접수", "서류제출", "당첨자 발표", "계약체결", "입주"],
                ["일정", "26.11.03", "26.11.10", "26.12.01", "26.12.15", "27.01"]]
    document = pymupdf.open()
    document.new_page().insert_text((20, 72), "표가 없는 쪽", fontname="korea", fontsize=6)
    draw_grid(document.new_page(), schedule)
    source = publication.Source(["", ""], {}, announcement.page_tables(document.tobytes()))
    cite = {"page": 2, "quote": "당첨자 발표 26.12.01", "written": "26.12.01"}

    check = publication.date_check("winnerAnnouncementDate", date(2026, 12, 1), cite, source)

    # 선으로 그린 fixture 표는 칸 사이에 빈 칸이 끼어 읽힌다.
    assert [[cell for cell in row if cell] for row in check.state["schedule"]] == schedule
    assert isinstance(publication.date_check("winnerAnnouncementDate", date(2026, 12, 1), cite | {"page": 1}, source),
                      publication.Unanswerable)


def test_error_while_assessing_publication_keeps_the_extraction_and_holds_it(monkeypatch):
    def broken(*args):
        raise ValueError("판정 오류")
    monkeypatch.setattr(announcement.publication, "assess", broken)

    review = publication_review("BATCH", PUBLICATION)

    assert review["reasons"] == ["공개 판정 중 오류가 났습니다."]
    assert (review["rentalType"], review["eligibilityPublishable"]) == (None, False)
