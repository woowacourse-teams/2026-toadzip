"""공고문 PDF 추출기. 고른 쪽의 텍스트와 표를 Claude Sonnet에 보내고, 결과를 PDF 보정 화면이 읽는 형식(result.example.json)으로 만든다.

이 모듈은 실행 흐름만 맡는다. 쪽 선택은 pages, 신청자격 절의 쪽과 글은 eligibility_pages, 공급표를 코드와 모델 중 어디서 읽을지는
supply_sources, 본문·신청자격 단계 프롬프트는 stage_prompts, 신청자격 응답 정리는 eligibility, 단계 결과 합치기는 merge가 한다.
공급행은 공고문 PDF에서만 읽는다(기관 공급 API 행은 입력으로 받지 않는다). 모델·문구·쪽 입력을 바꾸면 대표 PDF로 정확도를 다시 확인한다.
"""

import json
import logging
import re
import time
from concurrent.futures import ThreadPoolExecutor

from ai_worker import (applicant_types, checks, claude, eligibility, eligibility_pages, merge, pages, publication,
                       stage_prompts, supply_grouping, supply_sources, tables, version)
from ai_worker.extraction import ATTEMPT_BUDGET, INCOMPLETE, PermanentError, TransientError
from ai_worker.jobs import Job

log = logging.getLogger(__name__)

KIND = "ANNOUNCEMENT_PDF_EXTRACTION"
# ai_jobs.request_source. 서버가 스스로 넣은 작업이다(관리자 요청은 ADMIN).
BATCH = "BATCH"
SUPPLY_TABLE_UNSTRUCTURED = "SUPPLY_TABLE_UNSTRUCTURED"
PDF_TEXT_MISSING = "PDF_TEXT_MISSING"
# 쪽 처리가 이만큼도 남기지 않으면 모델을 부르지 않는다. 쪽마다 확인해 남은 쪽을 읽지 않고 바로 실패로 끝낸다.
# 모델 호출과 응답 뒤 검산을 위한 최소 시간 여유다.
MIN_MODEL_TIME = 240
# 신청자격 단계를 다시 부르려면 모델 마감까지 이만큼은 남아야 한다(신청자격 단계 한 번이 20~40초).
ELIGIBILITY_RETRY_MIN_TIME = 60


class AnnouncementPdfExtractor:
    def __init__(self, model: supply_sources.Model, column_judge: supply_sources.ColumnJudge | None = None, *,
                 notice_model: supply_sources.Model | None = None,
                 eligibility_model: supply_sources.Model | None = None):
        """model은 공급 단계의 모델이다. 본문·신청자격 단계는 따로 주지 않으면 같은 모델을 쓴다."""
        self.model = model
        self.notice_model = notice_model or model
        self.eligibility_model = eligibility_model or model
        # 없으면 코드가 읽은 수량 열의 뜻을 확인할 수 없어 공급표는 늘 모델 단계로 처리한다.
        self.column_judge = column_judge
        # Jev가 없으면 공급표를 늘 모델 단계로 읽어 결과가 달라질 수 있으므로 버전에 넣는다.
        self.version = version.source_version(f"jev={column_judge is not None}")

    def extract(self, job: Job) -> dict:
        if job.kind != KIND:
            raise PermanentError("UNSUPPORTED_JOB", "이 워커가 처리하지 않는 작업입니다.")
        # 시도 예산은 PDF 처리부터 잰다. 모델 호출만 재면 큰 PDF의 쪽 처리 시간만큼 마감을 넘는다.
        deadline = time.monotonic() + ATTEMPT_BUDGET.total_seconds()
        model_cutoff = deadline - MIN_MODEL_TIME
        document = pages.open_pdf(job.pdf)
        with document:
            texts = pages.page_texts(document, model_cutoff)
            # 스캔본은 쪽마다 글자가 없어 표 칸을 읽을 수 없고, 값을 원문 칸과 대조할 수도 없다. 비용을 쓰기 전에 끝낸다.
            if not any(text.strip() for text in texts):
                raise PermanentError(
                    PDF_TEXT_MISSING,
                    "이미지로 된(스캔) PDF라 글자를 읽을 수 없어 자동 추출을 하지 않았습니다. "
                    "공급정보 편집에서 직접 입력하거나 글자가 들어 있는 PDF로 다시 시도해 주세요.",
                )
            selection = pages.select(texts)
            selected = pages.prompt_pages(document, selection.pages, model_cutoff)
            if selected.unstructured_supply_pages:
                numbers = ", ".join(str(number) for number in selected.unstructured_supply_pages)
                raise PermanentError(
                    SUPPLY_TABLE_UNSTRUCTURED,
                    f"공급·임대 표 구조를 읽지 못해 추출을 중단했습니다. 원본 PDF {numbers}쪽을 확인해 주세요.",
                )
            # 신청자격은 없어도 되는 결과다. 그 쪽을 읽다 시간이 모자라면 공급·본문은 살리고 신청자격 단계만 건너뛴다.
            try:
                eligibility_source, eligibility_error = eligibility_pages.read(document, texts, selected, model_cutoff), None
            except PermanentError as unread:
                eligibility_source, eligibility_error = eligibility_pages.EligibilityPages([], [], [], False), unread.message
        notice_prompt = stage_prompts.notice_prompt(selected)
        plan = supply_sources.SupplyPlan(self.model, self.column_judge, selected, texts[:2])
        # 세 역할은 서로 의존하지 않는다. 같은 남은 마감 안에서 병렬 호출해 분리 비용이 순차 지연으로 누적되지 않게 한다.
        model_deadline = deadline - claude.READ_TIMEOUT
        with ThreadPoolExecutor(max_workers=3, thread_name_prefix="announcement-extraction") as pool:
            # 본문·신청자격 단계는 공급표와 상관없이 늘 부르므로 먼저 보내고, 그동안 공급표를 읽을 곳을 정한다.
            notice_future = pool.submit(self.notice_model.chat, notice_prompt, model_deadline)
            eligibility_future = None if eligibility_error else pool.submit(
                _eligibility_reply, self.eligibility_model, stage_prompts.eligibility_prompt(eligibility_source),
                model_deadline)
            source = plan.start(model_cutoff, model_deadline, pool)
            source.wait()
            notice_reply = notice_future.result()
            eligibility_reply = None
            if eligibility_future:
                eligibility_reply, eligibility_error = _optional_reply(eligibility_future)
        supply = source.read()
        # 신청자 표기만 다른 주택형을 공급대상으로 나눈다. 신청 조건(merge)이 대상 이름으로 붙기 전에 한다.
        applicant_types.fold(supply.sheet, job.input)
        notice_tree = checks.first_json_object(notice_reply.content, {
            "announcement": dict, "receptionPlaces": list, "complexes": list, "schedules": list,
            "unresolvedFields": list,
        })
        warnings = [f"공급표·임대조건표 쪽을 찾지 못해 전체 {len(texts)}쪽을 보냈습니다."] if selection.whole_document else []
        warnings += supply.warnings
        # 공급 근거는 원문 행 ID에서 원본 쪽을 복원하므로 첨부 쪽 번호 변환을 하지 않는다.
        warnings += _remap_stage_pages(notice_tree, selected.notice_pages, texts)
        # 신청자격 단계는 쪽 글을 읽는 순서로 다시 만들어 보냈다. 요건 근거와 마지막 근거 검사가 그 쪽은 같은 글에서 찾는다.
        read_texts = eligibility_source.source_texts(texts)
        extracted = _eligibility(eligibility_reply, eligibility_error, notice_tree, eligibility_source, read_texts)
        warnings += extracted.warnings
        # merge는 페이지 변환 전에 tree를 만들므로, 최종 결과의 근거를 원본 PDF 쪽 번호로 변환한다.
        tree, merge_warnings = merge.merge(supply.tree, supply.sheet, notice_tree, extracted)
        warnings += merge_warnings
        warnings += checks.review(tree, supply.sheet, list(read_texts), list(read_texts.values()), selected.rental_rows)
        checks.normalize_note_paths(tree, warnings)
        tree["data"]["supplySheet"] = supply.sheet.emit(tree["data"].get("eligibility"))
        warnings += checks.missing_housing_types(tree["data"]["supplySheet"], supply_grouping.type_cells(selected.supply_tables))
        usage = _combined_usage(*supply.usage, notice_reply.usage, *([eligibility_reply.usage] if eligibility_reply else []))
        log.info("작업 %d 추출 완료 pages=%d/%d eligibilityPages=%d%s tableRows=%d warnings=%d supply=%s "
                 "usage=%s", job.id, len(selection.pages), len(texts), len(eligibility_source.pages),
                 "" if eligibility_source.section_found else "(절 제목 없음)", len(selected.supply_row_ids),
                 len(warnings), supply.kind, usage)
        snapshot = (job.input or {}).get("publication")
        if job.request_source == BATCH and snapshot:
            try:
                tree["publicationReview"] = publication.assess(
                    tree, publication.Source(texts, selected.supply_row_text, page_tables(job.pdf)), warnings,
                    self.column_judge, deadline, snapshot)
            except Exception:
                # 판정 오류로 유료 추출 결과까지 버리지 않는다. 결과는 남기고 운영자 검수로 보낸다.
                log.exception("작업 %d 공개 판정 중 오류", job.id)
                tree["publicationReview"] = publication.held("공개 판정 중 오류가 났습니다.")
        return {
            "json": json.dumps(tree, ensure_ascii=False),
            "pages": selection.pages,
            "totalPages": len(texts),
            "warnings": warnings,
            "usage": usage,
            # 신청자격을 읽지 못한 결과(일시 오류, 시간 부족, 형식 오류)는 다시 하면 채워질 수 있다.
            INCOMPLETE: extracted.data is None,
        }


def page_tables(pdf: bytes):
    """공개 판정이 날짜의 절차를 물을 때 쓰는, 원본 쪽 번호 → 그 쪽의 표 칸. 물을 때만 PDF를 다시 연다."""
    def read(number):
        with pages.open_pdf(pdf) as original:
            return [table.cells for table in tables.detected_tables(original[number - 1])[0] if not table.overview]
    return read


def _eligibility_reply(model: supply_sources.Model, prompt: str, deadline: float) -> claude.Reply:
    """신청자격 단계는 일시 오류(연결 실패, 429, 5xx)로 실패하면 한 번 다시 부른다. 이 단계만 실패해도 작업은 성공으로 끝나
    워커의 작업 재시도가 일어나지 않기 때문이다. 마감까지 한 번 부를 시간이 남지 않았으면(시간 초과 포함) 다시 부르지 않는다."""
    try:
        return model.chat(prompt, deadline)
    except TransientError:
        if deadline - time.monotonic() < ELIGIBILITY_RETRY_MIN_TIME:
            raise
        return model.chat(prompt, deadline)


def _optional_reply(future) -> tuple[claude.Reply | None, str | None]:
    """신청자격은 공급 보정에 없어도 되는 결과라, 그 단계만 실패하면 작업을 실패시키지 않고 이유를 경고로 남긴다."""
    try:
        return future.result(), None
    except (PermanentError, TransientError) as error:
        return None, error.message


def _eligibility(reply: claude.Reply | None, error: str | None, notice_tree: dict,
                 source: eligibility_pages.EligibilityPages, page_texts: dict[int, str]) -> eligibility.Extracted:
    if reply is None:
        return eligibility.failed(error or "응답 없음")
    try:
        answer = checks.json_object(reply.content)
    except PermanentError as invalid:
        return eligibility.failed(invalid.message)
    posted_date = (notice_tree.get("data", {}).get("announcement") or {}).get("postedDate")
    return eligibility.normalize(answer, posted_date, source.pages, page_texts,
                                 _supply_groups(source))


def _supply_groups(source: eligibility_pages.EligibilityPages) -> dict[str, eligibility.SupplyGroups]:
    """순위 표의 목 → 그 목이 신청하는 공급표 신청자 묶음 이름들. 공급표에 없는 군이 적힌 목은 뺀다."""
    names = {match[0]: name for name in source.applicant_groups if (match := re.search(r"[가-하]", name))}
    return {item: eligibility.SupplyGroups([names[group] for group in rent.groups], rent.text, rent.page)
            for item, rent in source.rank_groups.items() if all(group in names for group in rent.groups)}


def _remap_stage_pages(tree: dict, source_pages: list[int], texts: list[str]) -> list[str]:
    warnings: list[str] = []
    checks.remap_pages(checks.objects(tree.get("evidence")), source_pages, warnings, texts)
    return warnings


def _combined_usage(*usages: dict) -> dict:
    result = {}
    for key in ("promptTokens", "outputTokens", "thinkingTokens"):
        values = [usage.get(key) for usage in usages]
        result[key] = sum(values) if all(isinstance(value, int) and not isinstance(value, bool) for value in values) else None
    return result
