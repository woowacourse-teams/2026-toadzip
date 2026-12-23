import dataclasses
import time

import pymupdf
import pytest

from ai_worker import pages, source_check, stage_prompts, supply_grouping, tables
from ai_worker.extraction import PermanentError
from conftest import COVER, NOTICE, RENT, RENT_CELLS, SUPPLY, text_pdf as pdf

QUALIFICATION = "3. 신청자격 입주자 모집공고일 현재 무주택세대구성원"
SCHEDULE = "5. 공급일정 및 세부절차 신청기간 ‘26.11.10(화)~11.12(목) 09:00~18:00"
CONTACT = "12. 문의처 신청문의 여수미평1관리소 (061-652-4568)"
def test_selects_first_page_and_pages_with_sections():
    selection = pages.select([COVER, NOTICE, SUPPLY, NOTICE, RENT, NOTICE, SCHEDULE, NOTICE, CONTACT])

    assert selection == pages.PageSelection([1, 3, 5, 7, 9], False)


def test_selects_page_after_supply_and_rent_tables_that_may_continue():
    assert pages.select([COVER, SUPPLY + " " + RENT, QUALIFICATION, NOTICE]).pages == [1, 2, 3]


def test_skips_form_pages_even_with_keywords():
    assert pages.select([COVER, SUPPLY, "[별지1] 공급신청서 " + RENT, RENT]).pages == [1, 2, 4]


def test_skips_form_page_with_leading_page_number_footer():
    selection = pages.select([COVER, SUPPLY, RENT, NOTICE, "- 5 - [별지2] 개인정보 수집 동의서 입주자선정방법"])

    assert selection.pages == [1, 2, 3]


def test_finds_rent_table_in_thousands_of_won():
    rent_in_thousands = "금회모집 임대조건 임대보증금(천원) 월임대료 (원) 67,400 3,370 64,030 342,610"

    assert pages.select([COVER, SUPPLY, rent_in_thousands]) == pages.PageSelection([1, 2, 3], False)


def test_uses_whole_document_without_supply_or_rent_table():
    assert pages.select([COVER, SUPPLY, NOTICE]) == pages.PageSelection([1, 2, 3], True)


def test_prose_words_without_values_do_not_select_page():
    prose = "당첨자 발표일이 동일한 주택 입주자선정제한 주거전용면적은 주거의 용도로만 쓰이는 면적"

    assert pages.select([COVER, SUPPLY, RENT, NOTICE, prose, "문의처는 콜센터입니다"]).pages == [1, 2, 3]


def test_finds_sections_with_spaced_or_doubled_letters():
    spaced_rent = "임 대 보 증 금 월 임 대 료 2,520,000 2,394,000 50,160"
    doubled_supply = "공공공공용용용용 26.37 31.32 55.83"

    assert pages.select([COVER, NOTICE, doubled_supply, NOTICE, spaced_rent, NOTICE]).pages == [1, 3, 5]


def test_keeps_complete_sections_and_stops_before_other_sections_and_attached_forms():
    texts = [COVER, "2. 임대대상 및 임대조건\n" + SUPPLY,
             "26B 청년 30 26.44 15.24 57.59", "26C 고령자 2 26.50 15.30 57.80",
             "36A2 청년 10 36.59 20.32 82.10", RENT,
             "3. 신청자격 및 입주자 선정방법\n대학생 자격", "청년 자격의 계속", "고령자 자격의 계속",
             "4. 공급일정 및 신청방법\n" + SCHEDULE,
             "5. 신청서류\n제출할 서류 목록",
             "9. 임대센터 위치안내\n다산역 센터 031-510-0036", "용인 센터 031-8081-3500",
             "[붙임 1] 개인정보 수집 동의서\n선정순위 결정"]

    with pages.open_pdf(pdf(*texts)) as document:
        selection = pages.select(pages.page_texts(document, later()))
        split = pages.prompt_pages(document, selection.pages, later())

    assert set(range(2, 11)).issubset(selection.pages)
    assert {12, 13}.issubset(selection.pages)
    assert 11 not in selection.pages
    assert 14 not in selection.pages
    # 표 셀을 읽지 못한 쪽이라 공급 단계에는 고른 쪽 원문이, 본문 단계에는 본문이 간다.
    assert "36A2 청년 10" in split.supply_text
    assert "고령자 자격의 계속" in split.notice_text
    assert "031-8081-3500" in split.notice_text


def test_headerless_table_continues_for_more_than_one_following_page():
    continuation = "26B 청년 30 26.44 15.24 57.59"

    selection = pages.select([COVER, SUPPLY, continuation, continuation, continuation, RENT, NOTICE])

    assert {2, 3, 4, 5}.issubset(selection.pages)


def test_table_of_contents_does_not_open_a_section_spanning_unrelated_pages():
    toc = "목차\n1. 공급대상 ······· 2\n2. 신청자격 ······· 15\n3. 문의처 ······· 30"

    selection = pages.select([COVER, toc, "그림만 있는 안내", SUPPLY, RENT, NOTICE])

    assert 3 not in selection.pages


def test_a_supply_table_sharing_a_page_with_the_contents_is_kept():
    toc = "목차\n1. 공급대상 ······· 2\n2. 신청자격 ······· 15\n3. 문의처 ······· 30"

    selection = pages.select([COVER, toc + "\n" + SUPPLY, RENT, NOTICE])

    assert not selection.whole_document
    assert 2 in selection.pages


def test_a_numbered_item_in_the_middle_of_a_line_does_not_end_a_section():
    """줄 가운데의 번호 항목('…안내        1. 서류 제출처는…')은 절 제목이 아니다. 절 제목으로 보면 신청방법 절의 뒤쪽 쪽이 빠진다."""
    selection = pages.select([COVER, SUPPLY, RENT, "3. 신청방법\n인터넷 신청", "제출 안내" + " " * 20 + "1. 서류 제출처는 관리소",
                              "방문 신청 시 신분증 지참", "4. 유의사항"])

    assert selection.pages == [1, 2, 3, 4, 5, 6]


def test_continuation_above_the_next_section_heading_is_kept():
    selection = pages.select([COVER, SUPPLY, RENT, QUALIFICATION,
                              "고령자 자격의 마지막 문단\n4. 유의사항", "그림 안내"])

    assert 5 in selection.pages
    assert 6 not in selection.pages


def test_a_body_reference_to_an_attached_form_does_not_drop_eligibility():
    qualification = "3. 신청자격\n청년은 [붙임1] 신청서를 제출한다. 나이 19~39세"
    selection = pages.select([COVER, SUPPLY, RENT, qualification, "고령자는 65세 이상", "4. 유의사항"])

    assert {4, 5}.issubset(selection.pages)


def test_last_contact_section_keeps_all_pages_until_document_end():
    selection = pages.select([COVER, SUPPLY, RENT, "9. 문의처\n다산센터 031-510-0036", "용인센터 031-8081-3500"])

    assert {4, 5}.issubset(selection.pages)


def test_numeric_examples_in_the_next_section_do_not_extend_the_supply_table():
    selection = pages.select([COVER, SUPPLY, "3. 유의사항\n면적 예시 26.44 15.24 57.59",
                              "숫자 예시 계속 26.44 15.24 57.59", RENT])

    assert 3 not in selection.pages
    assert 4 not in selection.pages


def table_pdf():
    document = pymupdf.open()
    page = document.new_page()
    xs, ys = [20, 140, 240, 340, 450], [20, 50, 80, 110]
    for x in xs:
        page.draw_line((x, ys[0]), (x, ys[-1]))
    for y in ys:
        page.draw_line((xs[1] if y == 80 else xs[0], y), (xs[-1], y))
    for row, values in enumerate([
        ["주택형 / 전용", "공급계층", "임대보증금(천원)", "월임대료(원)"],
        ["26A 26.4422", "청년 소득 없음", "46,920", "178,670"],
        ["", "청년 소득 있음", "49,680", "189,910"],
    ]):
        for col, value in enumerate(values):
            page.insert_text((xs[col] + 4, ys[row] + 18), value, fontname="korea", fontsize=7)
    return document.tobytes()


def alternative_supply_table_pdf(heading: str | None = None):
    document = pymupdf.open()
    page = document.new_page()
    xs, ys = [20, 120, 220, 320, 420, 520], [20, 50, 80]
    if heading:
        page.insert_text((20, 14), heading, fontname="korea", fontsize=8)
    for x in xs:
        page.draw_line((x, ys[0]), (x, ys[-1]))
    for y in ys:
        page.draw_line((xs[0], y), (xs[-1], y))
    for row_index, row in enumerate([
        ["단지명", "공급유형", "모집세대수", "주거전용", "주거공용"],
        ["단지A", "행복주택", "10", "26.44", "15.20"],
    ]):
        for column, value in enumerate(row):
            page.insert_text((xs[column] + 3, ys[row_index] + 18), value, fontname="korea", fontsize=7)
    return document.tobytes()


A1_HEADING, A3_HEADING = "■ 광주선운2 A-1블록 (총 336세대)", "■ 광주선운2 A-3블록 (총 147세대)"


def draw_block_table(page, top, heading=None, below_heading=None):
    """단지명 열이 없는 공급표를 top 높이에 그린다. heading이 있으면 표 위에 블록 제목을, below_heading이 있으면 제목과 표 사이에
    한 줄을 더 적는다."""
    xs = [20, 120, 240, 340, 440, 560]
    if heading:
        page.insert_text((20, top - (28 if below_heading else 14)), heading, fontname="korea", fontsize=8)
    if below_heading:
        page.insert_text((20, top - 14), below_heading, fontname="korea", fontsize=8)
    ys = [top, top + 30, top + 60]
    for x in xs:
        page.draw_line((x, ys[0]), (x, ys[-1]))
    for y in ys:
        page.draw_line((xs[0], y), (xs[-1], y))
    for row_index, row in enumerate([["공급형별", "공급대상", "금회모집 예비자수", "임대보증금(천원)", "월임대료(원)"],
                                      ["55B-1", "신혼부부", "20", "67,400", "342,610"]]):
        for column, value in enumerate(row):
            page.insert_text((xs[column] + 3, ys[row_index] + 18), value, fontname="korea", fontsize=7)


def block_heading_tables_pdf():
    """블록 제목 아래 공급표를 두고, 그 아래 다른 블록 제목과 공급표를 둔 쪽(광주선운2 A-1·A-3블록)."""
    document = pymupdf.open()
    page = document.new_page()
    draw_block_table(page, 60, A1_HEADING)
    draw_block_table(page, 220, A3_HEADING)
    return document.tobytes()


def block_tables_across_pages_pdf(between: str | None = None):
    """A-1블록 제목과 표가 있는 쪽, 그다음 쪽에 제목 없이 이어진 A-1블록 표와 A-3블록 제목·표.
    between이 있으면 두 쪽 사이에 표 없는 글 쪽이 낀다."""
    document = pymupdf.open()
    draw_block_table(document.new_page(), 60, A1_HEADING)
    if between:
        document.new_page().insert_text((20, 60), between, fontname="korea", fontsize=8)
    page = document.new_page()
    draw_block_table(page, 60)
    draw_block_table(page, 220, A3_HEADING)
    return document.tobytes()


def test_each_supply_row_remembers_the_text_above_its_table_on_the_page():
    with pages.open_pdf(block_heading_tables_pdf()) as document:
        split = pages.prompt_pages(document, [1], later())

    first, second = split.supply_tables
    above_first, above_second = (split.supply_row_headings[table.rows[1].id] for table in (first, second))
    assert "광주선운2 A-1블록" in above_first and "A-3블록" not in above_first
    # 아래 표 위의 글에는 두 제목이 다 있고, 표에 가까운 제목이 뒤에 온다(source_check.nearest_heading이 고른다).
    assert above_second.index("A-1블록") < above_second.index("A-3블록")


def test_supply_stage_is_given_the_titles_above_tables_set_apart_under_different_titles():
    with pages.open_pdf(block_heading_tables_pdf()) as document:
        split = pages.prompt_pages(document, [1], later())

    # 표 행에는 단지명이 없어 표 위 글을 주지 않으면 모델이 단지를 가릴 수 없다. 표 입력 앞 머리글에 표마다 준다.
    # 아래 표의 표 위 글은 위 표 아랫변부터라 위 표의 제목과 칸 글자가 섞이지 않는다.
    prompt = stage_prompts.supply_prompt(split)
    assert (f"- [표 1 / 원본 1쪽] {A1_HEADING}\n- [표 2 / 원본 1쪽] {A3_HEADING}\n\n" + split.supply_text) in prompt
    # 표 번호는 표 입력의 표 머리와 같은 표기다. 공통 지시문(캐시하는 앞부분)과 표 입력은 다른 공고와 같다.
    assert "[표 2 / 원본 1쪽]\n\n[P1:T2:R1]" in split.supply_text and "표 위 글" not in split.supply_text
    assert prompt.startswith(stage_prompts.FIXED_HEADS[0] + "\n\n[표 위 글]\n")
    # 단지명이 표 밖 제목에 있으면 본문 단계에 '단지명 열 없음'을 알려 건설위치로 단지 개요를 만들게 한다.
    assert split.complex_candidates == []
    assert "(후보 없음: 공급 표에 단지명 열이 없음)" in stage_prompts.notice_prompt(split)
    # 제목이 단지 이름인지는 코드가 알 수 없다. 같은 주택형(55B-1)을 한 단지로 묶지 않고 모델 단계로 넘긴다.
    assert supply_grouping.group(split.supply_tables, split.supply_row_values, split.tableless_supply_pages) is None


def test_block_title_is_given_even_when_other_lines_sit_between_it_and_the_table():
    # 부천시 행복주택은 단지 제목과 표 사이에 구조·난방 줄이 있고, 단위 줄을 끼우는 공고도 있다. 표 바로 윗줄만 읽으면 단지 이름이 빠진다.
    document = pymupdf.open()
    page = document.new_page()
    page.insert_text((20, 30), "2. 임대대상 및 임대조건", fontname="korea", fontsize=8)
    page.insert_text((20, 44), "가. 공급대상", fontname="korea", fontsize=8)
    page.insert_text((20, 58), "아래 표를 확인하시기 바랍니다.", fontname="korea", fontsize=8)
    draw_block_table(page, 100, A1_HEADING, "(단위: 천원, 원)")
    draw_block_table(page, 240, A3_HEADING, "철근콘크리트 구조, 개별난방")
    with pages.open_pdf(document.tobytes()) as opened:
        split = pages.prompt_pages(opened, [1], later())

    # 표 위 글은 표에 가까운 세 줄까지, 적힌 순서대로 준다.
    assert (f"- [표 1 / 원본 1쪽] 아래 표를 확인하시기 바랍니다. / {A1_HEADING} / (단위: 천원, 원)\n"
            f"- [표 2 / 원본 1쪽] {A3_HEADING} / 철근콘크리트 구조, 개별난방\n\n") in stage_prompts.supply_prompt(split)


def test_other_notices_are_sent_to_the_supply_stage_without_the_text_above_their_tables():
    def prompt(pdf, numbers):
        with pages.open_pdf(pdf) as document:
            split = pages.prompt_pages(document, numbers, later())
        return split, stage_prompts.supply_prompt(split)

    # 단지명 칸이 단지를 가리는 표: 표 위 글까지 주면 모델이 표 제목을 단지명으로 읽을 수 있다.
    split, named = prompt(alternative_supply_table_pdf(heading="2. 임대대상 및 임대조건"), [1])
    assert [table.title for table in split.supply_tables] == ["2. 임대대상 및 임대조건"]
    assert "단지A" in split.complex_candidates
    assert named == stage_prompts.FIXED_HEADS[0] + "\n\n" + split.supply_text
    # 제목 아래 표와 다음 쪽에 제목 없이 이어진 표뿐인 공고(단지 한 곳): 서로 다른 제목이 둘이 아니다.
    document = pymupdf.open()
    draw_block_table(document.new_page(), 60, A1_HEADING)
    draw_block_table(document.new_page(), 60)
    split, continued = prompt(document.tobytes(), [1, 2])
    assert [table.title for table in split.supply_tables] == [A1_HEADING, ""]
    assert continued == stage_prompts.FIXED_HEADS[0] + "\n\n" + split.supply_text


def test_a_table_continued_on_the_next_page_is_checked_against_the_block_title_on_the_page_before():
    names = ("광주선운2 A-1블록", "광주선운2 A-3블록")

    def nearest(pdf, numbers):
        with pages.open_pdf(pdf) as document:
            split = pages.prompt_pages(document, numbers, later())
        return [[name for name in names if source_check.nearest_heading(
            name, split.supply_row_headings[table.rows[1].id], names)] for table in split.supply_tables]

    # 둘째 쪽 첫 표는 제목 없이 이어진 A-1블록 표다. 앞 쪽 글이 없으면 그 행의 단지명을 확인할 수 없어 비워진다.
    assert nearest(block_tables_across_pages_pdf(), [1, 2]) == [[names[0]], [names[0]], [names[1]]]
    # 공급표가 없는 쪽이 사이에 끼면 이어진 표가 아니라서 앞 쪽 제목으로 확인하지 않는다.
    assert nearest(block_tables_across_pages_pdf(between="3. 신청자격"), [1, 2, 3]) == [[names[0]], [], [names[1]]]


def test_a_block_name_from_the_page_before_is_not_confirmed_for_a_table_under_its_own_title():
    # 쪽마다 제목과 표를 둔 단지 세 곳. 모델이 둘째 단지 이름을 내지 않고 그 표의 행에 첫 단지 이름을 붙였다.
    document = pymupdf.open()
    for heading in (A1_HEADING, "■ 광주선운2 A-2블록 (총 200세대)", A3_HEADING):
        draw_block_table(document.new_page(), 60, heading)
    draw_block_table(document.new_page(), 60)
    with pages.open_pdf(document.tobytes()) as opened:
        split = pages.prompt_pages(opened, [1, 2, 3, 4], later())
    headings = source_check.Headings(split.supply_row_headings, ("광주선운2 A-1블록", "광주선운2 A-3블록"))

    def confirmed(name):
        return [headings.confirms(name, [table.rows[1].id], split.supply_row_values) for table in split.supply_tables]

    # 앞 쪽 글은 표 위에 글이 없는 이어진 표(넷째 쪽)에만 붙는다. 둘째 쪽 표는 제 제목의 이름만 받으므로 첫 단지 이름은 비워진다.
    assert headings.usable
    assert confirmed("광주선운2 A-1블록") == [True, False, False, False]
    assert confirmed("광주선운2 A-3블록") == [False, False, True, True]


def test_real_table_keeps_decimal_amount_units_and_merged_cells():
    with pages.open_pdf(table_pdf()) as document:
        split = pages.prompt_pages(document, [1], later())

    assert "[P1:T1:R2] 26A 26.4422\t청년 소득 없음\t46,920\t178,670" in split.supply_text
    [table] = split.supply_tables
    assert table.cells[0][2] == "임대보증금(천원)"
    assert table.cells[1] == ["26A 26.4422", "청년 소득 없음", "46,920", "178,670"]
    assert table.cells[2] == [None, "청년 소득 있음", "49,680", "189,910"]


def test_alternate_supply_headers_are_routed_to_the_supply_stage():
    with pages.open_pdf(alternative_supply_table_pdf()) as document:
        split = pages.prompt_pages(document, [1], later())

    assert "공급유형" in split.supply_text
    assert "모집세대수" in split.supply_text
    assert "[P1:T1:R2]" in split.supply_text
    assert "단지A" in split.complex_candidates
    assert "단지A" not in split.notice_text
    assert not split.table_structure_fallback


def test_prompt_pages_carries_header_columns_to_a_real_continuation_table_page(monkeypatch):
    first_page = [
        ["단지명", "공급형", "", "공급대상", "모집호수", "계약면적", "", "", "", "", "최대거주기간", "난방", "층수", "총세대수"],
        ["", "주택구분", "청약구분", "", "예비자", "주거전용", "주거공용", "", "", "합계", "", "", "", ""],
        ["", "", "", "", "일반공급", "", "", "기타공용", "주차장", "", "", "", "", ""],
        ["Test", "26", "26A", "청년", "20", "26.0000", "15.0000", "2.0000", "13.0000", "55.0000",
         "10년", "개별난방", "5층", "100세대"],
    ]
    continuation = [
        ["", "26", "26A", "청년", "20", "26.0000", "15.0000", "2.0000", "13.0000", "55.0000", "10년", "개별난방", "5층", "100세대"],
        ["", "26", "26B", "고령자", "3", "26.0000", "15.0000", "2.0000", "13.0000", "55.0000", "10년", "개별난방", "5층", "100세대"],
    ]
    matrix = {0: first_page, 1: continuation}

    def detected(page):
        return [tables.DetectedTable(matrix[page.number], tuple(page.rect))], False

    monkeypatch.setattr(tables, "detected_tables", detected)
    with pages.open_pdf(continued_supply_pdf()) as document:
        split = pages.prompt_pages(document, [1, 2], time.monotonic() + 30)

    assert all(not split.supply_row_values[f"P1:T1:R{row}"] for row in (1, 2, 3))
    assert split.supply_row_values["P2:T1:R1"] == {
        "supplyType": "26", "housingType": "26A", "target": "청년", "reserveCount": "20",
        "exclusiveArea": "26.0000", "commonArea": "15.0000", "totalHouseholdCount": "100세대",
    }


def test_prompt_pages_keeps_house_type_subtypes_under_the_housing_type_row_id(monkeypatch):
    cells = [
        ["주택형 (신청형)", "주택 타입", "주거 전용", "주거 공용", "금회 예비입주자 모집 호수"],
        ["059.9000B", "59B", "59.93", "21.5130", "25"],
        [None, "59B1", "59.92", "21.5094", None],
    ]
    monkeypatch.setattr(tables, "detected_tables", lambda page: ([tables.DetectedTable(cells, tuple(page.rect))], False))
    with pages.open_pdf(continued_supply_pdf()) as document:
        split = pages.prompt_pages(document, [1], time.monotonic() + 30)

    assert split.supply_row_subtypes == {"P1:T1:R2": (
        tables.TableSubtype("59B", 59.93, 21.513, None), tables.TableSubtype("59B1", 59.92, 21.5094, None))}


@pytest.mark.parametrize("repeated_header", [[], [["주택형", "주택타입", "주거전용", "주거공용", "예비자"]]])
def test_housing_type_continued_on_the_next_page_has_no_partial_subtypes(monkeypatch, repeated_header):
    first_page = [
        ["주택형", "주택타입", "주거전용", "주거공용", "예비자"],
        ["049.7600A", "49A", "49.76", "17.8623", "35"],
        ["059.9000A", "59A", "59.98", "21.5309", "125"],
    ]
    # 쪽을 넘은 병합 칸은 머리글 없는 이어짐 표 첫 행에서 빈칸('')으로 읽힌다.
    # 다음 쪽 표는 머리글을 다시 적을 수도 있다.
    continuation = [
        *repeated_header,
        ["", "59A1", "59.99", "21.5345", ""],
        ["059.9000B", "59B", "59.93", "21.5130", "25"],
    ]
    matrix = {0: first_page, 1: continuation}
    monkeypatch.setattr(tables, "detected_tables",
                        lambda page: ([tables.DetectedTable(matrix[page.number], tuple(page.rect))], False))
    with pages.open_pdf(continued_supply_pdf()) as document:
        split = pages.prompt_pages(document, [1, 2], time.monotonic() + 30)

    assert {row_id: [item.name for item in subtypes] for row_id, subtypes in split.supply_row_subtypes.items()} == {
        "P1:T1:R2": ["49A"], f"P2:T1:R{2 + len(repeated_header)}": ["59B"]}


def test_continued_housing_type_without_subtypes_keeps_the_subtypes_of_the_housing_type_before_it(monkeypatch):
    # 앞 쪽 마지막 신청형(059.9000A)은 면적을 읽지 못해 세부 타입이 없다. 그 앞 신청형(049.7600A)의 세부 타입은 남는다.
    first_page = [
        ["주택형", "주택타입", "주거전용", "주거공용", "예비자"],
        ["049.7600A", "49A", "49.76", "17.8623", "35"],
        ["059.9000A", "59A", "", "", "125"],
    ]
    continuation = [
        ["", "59A1", "59.99", "21.5345", ""],
        ["059.9000B", "59B", "59.93", "21.5130", "25"],
    ]
    matrix = {0: first_page, 1: continuation}
    monkeypatch.setattr(tables, "detected_tables",
                        lambda page: ([tables.DetectedTable(matrix[page.number], tuple(page.rect))], False))
    with pages.open_pdf(continued_supply_pdf()) as document:
        split = pages.prompt_pages(document, [1, 2], time.monotonic() + 30)

    assert {row_id: [item.name for item in subtypes] for row_id, subtypes in split.supply_row_subtypes.items()} == {
        "P1:T1:R2": ["49A"], "P2:T1:R2": ["59B"]}


def continued_supply_pdf() -> bytes:
    document = pymupdf.open()
    headers = [
        ["단지명", "공급형", "", "공급대상", "모집호수", "계약면적", "", "", "", "", "최대거주기간", "난방", "층수", "총세대수"],
        ["", "주택구분", "청약구분", "", "예비자", "주거전용", "주거공용", "", "", "합계", "", "", "", ""],
        ["", "", "", "", "일반공급", "", "", "기타공용", "주차장", "", "", "", "", ""],
    ]
    _draw_grid(document.new_page(), headers + [["Test", "26", "26A", "청년", "20", "26.0000", "15.0000", "2.0000",
                                                "13.0000", "55.0000", "10년", "개별난방", "5층", "100세대"]])
    _draw_grid(document.new_page(), [
        ["", "26", "26A", "청년", "20", "26.0000", "15.0000", "2.0000", "13.0000", "55.0000", "10년", "개별난방", "5층", "100세대"],
        ["", "26", "26B", "고령자", "3", "26.0000", "15.0000", "2.0000", "13.0000", "55.0000", "10년", "개별난방", "5층", "100세대"],
    ])
    return document.tobytes()


def _draw_grid(page, rows: list[list[str]]) -> None:
    width = 38 if len(rows[0]) > 10 else 80
    xs = [20 + index * width for index in range(len(rows[0]) + 1)]
    ys = [50 + index * 25 for index in range(len(rows) + 1)]
    for x in xs:
        page.draw_line((x, ys[0]), (x, ys[-1]))
    for y in ys:
        page.draw_line((xs[0], y), (xs[-1], y))
    for row_index, row in enumerate(rows):
        for column, value in enumerate(row):
            if value:
                page.insert_text((xs[column] + 2, ys[row_index] + 16), value, fontname="korea",
                                 fontsize=4 if len(rows[0]) > 10 else 6)


def test_empty_coordinate_read_keeps_page_text_instead_of_a_table_with_missing_values(monkeypatch):
    original = pymupdf.Page.get_text

    def empty_cell(page, *args, **kwargs):
        return "" if kwargs.get("clip") else original(page, *args, **kwargs)

    monkeypatch.setattr(pymupdf.Page, "get_text", empty_cell)
    with pages.open_pdf(table_pdf()) as document:
        split = pages.prompt_pages(document, [1], later())

    assert "46,920" in split.notice_text and "46,920" in split.supply_text
    assert split.supply_tables == [] and split.supply_row_values == {}
    assert split.table_structure_fallback


def test_reads_text_of_each_page():
    with pages.open_pdf(pdf(COVER, SUPPLY, CONTACT)) as document:
        texts = pages.page_texts(document, later())

    assert len(texts) == 3
    assert "공용" in texts[1]


def later() -> float:
    return time.monotonic() + 600


class Clock:
    """쪽 하나를 처리할 때마다 10초가 지난 것처럼 시각을 돌려준다."""

    def __init__(self):
        self.now = 1000.0

    def __call__(self):
        self.now += 10
        return self.now


@pytest.mark.parametrize("read", [
    lambda document, deadline: pages.page_texts(document, deadline),
    lambda document, deadline: pages.prompt_pages(document, [1, 2, 3], deadline),
])
def test_stops_reading_pages_once_deadline_passes(monkeypatch, read):
    clock = Clock()
    monkeypatch.setattr(pages.time, "monotonic", clock)
    read_pages = []
    original = pymupdf.Page.get_text
    monkeypatch.setattr(pymupdf.Page, "get_text", lambda page, *args, **kwargs: read_pages.append(page.number) or original(page, *args, **kwargs))

    with pages.open_pdf(pdf(COVER, SUPPLY, RENT)) as document:
        with pytest.raises(PermanentError) as error:
            read(document, 1015)

    assert error.value.code == "PDF_TOO_SLOW"
    assert set(read_pages) == {0, 1}


def test_prompt_numbers_selected_pages_in_order():
    with pages.open_pdf(pdf("cover", "notice", "supply", "contact")) as document:
        split = pages.prompt_pages(document, [1, 3, 4], later())

    # 공급표의 근거는 원본 쪽이 든 행 ID라 첨부 순번을 적지 않는다.
    for text, heads in ((split.notice_text, ("[첨부 1쪽 / 원본 1쪽]", "[첨부 2쪽 / 원본 3쪽]", "[첨부 3쪽 / 원본 4쪽]")),
                        (split.supply_text, ("[원본 1쪽]", "[원본 3쪽]", "[원본 4쪽]"))):
        assert (text.index(f"{heads[0]}\ncover") < text.index(f"{heads[1]}\nsupply") < text.index(f"{heads[2]}\ncontact"))
        assert "notice" not in text


def test_rental_rows_are_counted_once_across_selected_pages(monkeypatch):
    calls = []
    monkeypatch.setattr(tables, "detected_tables", lambda page: calls.append(page.number) or (
        [tables.DetectedTable(RENT_CELLS, tuple(page.rect))], False))
    with pymupdf.open(stream=pdf("cover", "rent", "rent again"), filetype="pdf") as document:
        assert pages.prompt_pages(document, [1, 2, 3], later()).rental_rows == 4
    # 표 찾기는 쪽마다 1초 안팎이라 프롬프트와 검산이 한 번의 결과를 같이 쓴다.
    assert calls == [0, 1, 2]


@pytest.mark.parametrize("content", [b"<html>not a pdf</html>", b"", b"%PDF-1.7 broken"])
def test_unreadable_pdf_is_permanent_error(content):
    with pytest.raises(PermanentError) as error:
        pages.open_pdf(content)

    assert error.value.code == pages.UNREADABLE_CODE


def test_encrypted_pdf_is_permanent_error():
    document = pymupdf.open()
    document.new_page().insert_text((72, 72), "secret")
    encrypted = document.tobytes(encryption=pymupdf.PDF_ENCRYPT_AES_256, user_pw="user", owner_pw="owner")

    with pytest.raises(PermanentError) as error:
        pages.open_pdf(encrypted)

    assert error.value.code == pages.UNREADABLE_CODE


def test_selects_a_separate_complex_overview_address_page_but_not_addressless_guidance():
    overview = "단지 개요 건설위치 강원특별자치도 평창군 용평면 새이들길 23 전체 세대수 미확인"
    guidance = "단지 개요와 단지주소는 원문에서 확인하세요."
    selection = pages.select([COVER, SUPPLY, RENT, NOTICE, overview, guidance])
    assert 5 in selection.pages and 6 not in selection.pages


@pytest.mark.parametrize("caption, x, unit", [
    ("(단위: 천원)", 20, "천원"),
    ("■ 임대조건", 20, None),
    # 표 너비 밖(두 단 편집의 옆 단)에 적은 단위는 이 표의 단위가 아니다.
    ("(단위: 천원)", 590, None),
])
def test_money_unit_written_just_above_a_table_is_the_unit_of_money_columns_without_one(caption, x, unit):
    # 울산다운2 임대조건표는 보증금 머리글에 단위가 없고 표 바로 위에 (단위: 천원)을 적는다. 월임대료(원)처럼 머리글에
    # 단위가 있는 열은 그 단위를 지킨다.
    from conftest import grid_page
    document = pymupdf.open()
    page = grid_page(document, [
        ["공급형", "주택형", "공급대상", "임대보증금", "월임대료 (원)", "주거전용"],
        ["55", "55A", "신혼부부", "66,000", "302,500", "55.93"],
    ])
    if x > page.rect.x1 - 60:
        page.set_mediabox(pymupdf.Rect(0, 0, x + 120, page.rect.y1))
    page.insert_text((x, 40), caption, fontname="korea", fontsize=8)
    with pages.open_pdf(document.tobytes()) as opened:
        split = pages.prompt_pages(opened, [1], later())

    [table] = split.supply_tables
    values = table.rows[1].values
    assert table.money_unit == unit
    assert (values.get("rentalDepositUnit"), values.get("monthlyRentUnit")) == (unit, "원")


def test_block_heading_tables_have_no_column_candidates_and_the_notice_stage_is_told_so():
    # 블록 제목 아래 표를 둔 여러 단지 공고는 단지명 열이 없다. 본문 단계는 표 밖(건설위치·제목)에서 단지마다 개요를 만든다.
    with pages.open_pdf(block_heading_tables_pdf()) as document:
        split = pages.prompt_pages(document, [1], later())

    assert split.supply_tables and not split.table_structure_fallback
    assert split.complex_candidates == []
    assert "[공급 표에서 읽은 단지명 후보]\n(후보 없음: 공급 표에 단지명 열이 없음)" in stage_prompts.notice_prompt(split)


def test_includes_small_supply_table_without_common_area_but_excludes_form():
    small = "주택형 전용면적 모집세대수 26A 26.37 4 31A 31.52 3"
    selection = pages.select([COVER, SUPPLY, RENT, NOTICE, NOTICE, small, "[별지1] " + small])
    assert 6 in selection.pages
    assert 7 not in selection.pages
    assert not selection.whole_document


@pytest.mark.parametrize("text, total", [
    ("공급호수 : 총 12세대", 12), ("공급호수\t8세대 (신혼부부 6세대, 청년 2세대)", 8), ("가. 금회 공급대상 : 총 5호", 5),
    ("공급호수 : 총 162개 단지 3,821세대 (예비입주자 모집세대수 포함)", 3821),
    ("공급호수 : 총 12세대\n공급호수 : 총 3세대", None),  # 단지마다 적은 수는 총 공급호수가 아니다
    ("공급대상(호점) 4호점", None), ("임대조건 및 공급호수 안내", None),
])
def test_stated_total_is_the_only_supply_count_written_in_the_notice(text, total):
    assert pages._declared_total(text) == total


def test_supply_stage_is_told_how_to_read_homes_only_when_a_table_lists_homes():
    homes = tables.SupplyTable.of(2, 1, [["주소", "호", "전용면적(㎡)"], ["수유동 1", "202", "42.24"]], None, False)
    types = tables.SupplyTable.of(2, 1, [["단지명", "주택형", "전용면적(㎡)"], ["가람", "26A", "26.24"]], None, False)

    assert "- [표 1 / 원본 2쪽] ○ 가동(4세대)" in stage_prompts._unit_tables([dataclasses.replace(homes, title="○ 가동(4세대)")])
    assert stage_prompts._unit_tables([types]) == ""


def draw_home_table(page, top, rows, merged=()):
    """칸 글자를 적은 표를 그린다. merged는 오른쪽 칸과 합친 머리글 칸 (줄, 열)이다."""
    xs, height = [20, 130, 175, 240, 325, 395, 480, 550], 26
    for at in range(len(rows) + 1):
        page.draw_line((xs[0], top + at * height), (xs[-1], top + at * height))
    for at, row in enumerate(rows):
        for column, x in enumerate(xs):
            if (at, column - 1) not in merged:
                page.draw_line((x, top + at * height), (x, top + (at + 1) * height))
        for column, value in enumerate(row):
            if value:
                page.insert_text((xs[column] + 3, top + at * height + 16), value, fontname="korea", fontsize=6)


def home_notice_pdf():
    """매입임대 공고(강북구·구로구): 본문에 총 공급호수, 집마다 한 줄인 표가 다음 쪽에 머리글 없이 이어진다."""
    document = pymupdf.open()
    page = document.new_page()
    page.insert_text((20, 40), "공급호수 : 총 4세대", fontname="korea", fontsize=9)
    draw_home_table(page, 80, [
        ["주소", "호수", "전용면적(㎡)", "소득 50% 이하", None, "소득 50% 초과 ~ 100% 이하", None],
        ["", "", "", "임대보증금(원)", "월임대료(원)", "임대보증금(원)", "월임대료(원)"],
        ["경인로70 도전숙", "604", "49.97", "28,660,000", "295,400", "47,780,000", "492,300"],
        ["경인로70 도전숙", "605", "49.97", "28,664,000", "295,400", "47,780,000", "492,300"]], merged={(0, 3), (0, 5)})
    draw_home_table(document.new_page(), 60, [["경인로70 도전숙", "609", "37.20", "22,570,000", "232,600", "37,620,000", "388,000"],
                                                   ["경인로70 도전숙", "612", "37.20", "22,570,000", "232,700", "37,620,000", "388,100"]])
    return document.tobytes()


def test_notice_listing_homes_gives_the_stated_total_the_instructions_and_the_income_groups_of_continued_rows():
    with pages.open_pdf(home_notice_pdf()) as document:
        split = pages.prompt_pages(document, [1, 2], later())

    assert split.declared_total == 4
    assert "[호수별 표]" in stage_prompts.supply_prompt(split)
    last = split.supply_tables[-1].rows[-1]
    assert (last.values["housingType"], last.values["complexName"]) == ("612", "경인로70 도전숙")
    assert split.supply_row_target_values[last.id]["소득 50% 초과 ~ 100% 이하"]["monthlyRent"] == "388,100"
