import pymupdf
import pytest

from ai_worker import page_text, pages

SIZE = 12


def _page(*pieces: tuple[float, float, str]) -> pymupdf.Page:
    """조각마다 (x, 기준선 y, 글)을 따로 그린 쪽. 숫자와 괄호는 폭이 좁은 글꼴로 그린다."""
    page = pymupdf.open().new_page()
    for x, y, value in pieces:
        page.insert_text((x, y), value, fontname="helv" if value.isascii() else "korea", fontsize=SIZE)
    return page


def _printed(copies: tuple[float, ...] = (0,)) -> pymupdf.Page:
    """'(경기 의왕시 부곡시장1길 38)'을 인쇄용 PDF처럼 한글을 한 번에, 숫자와 괄호를 따로 그린 쪽. 한글은 '장'과 '길' 사이를 숫자 폭만큼
    비우고 빈칸 글자는 넣지 않는다. copies는 굵게 보이려고 조금씩 밀어 되풀이해 그린 거리다."""
    korean, gap = "경기 의왕시 부곡시장길", 0.55 * SIZE
    page = pymupdf.open().new_page()
    for shift in copies:
        page.insert_text((64 + shift, 100), korean, fontname="korea", fontsize=SIZE)
        content = page.get_contents()[-1]
        joined, apart = (text.encode("utf-16-be").hex().encode() for text in ("장길", "장"))
        drawn = page.parent.xref_stream(content).replace(joined, apart + b"> -550 <" + joined[len(apart):])
        page.parent.update_stream(content, drawn)
        # 이 글꼴은 한글과 빈칸의 폭이 모두 글자 크기와 같다.
        end = 64 + shift + SIZE * len(korean) + gap
        for x, value in ((60 + shift, "("), (end - SIZE - gap, "1"), (end + 4, "38)")):
            page.insert_text((x, 100), value, fontname="helv", fontsize=SIZE)
    return page


def test_reads_separately_drawn_digits_and_brackets_where_they_are_printed():
    page = _printed()
    assert "부곡시장길1" in page.get_text("text", sort=True)

    assert page_text.text(page).split() == ["(경기", "의왕시", "부곡시장1길", "38)"]
    assert [word[4] for word in page_text.words(page)] == ["(경기", "의왕시", "부곡시장1길", "38)"]


def test_a_rejoined_line_stays_one_line_beside_a_table():
    page = _printed()
    # 표 밖 글은 블록·줄 번호로 줄을 나눈다.
    assert len({word[5:7] for word in page_text.words(page)}) == 1
    assert pages._text_without_tables(page, [(300, 300, 400, 400)]) == "(경기 의왕시 부곡시장1길 38)"


@pytest.mark.parametrize("pieces", [
    [(60, 100, "공급호수 : 26A 22호"), (60, 130, "임대보증금 11,801,000원")],
    # 두 단으로 나눠 적은 줄은 사이에 낀 글자가 없다.
    [(60, 100, "1. 공급대상"), (330, 100, "2. 신청자격")],
])
def test_leaves_pages_without_separately_drawn_characters_as_read(pieces):
    page = _page(*pieces)
    assert not page_text.torn(page)
    assert page_text.text(page) == page.get_text("text", sort=True)
    assert page_text.words(page) == page.get_text("words", sort=True)


def test_drops_the_copies_of_a_title_printed_over_itself():
    assert page_text.text(_printed(copies=(0, 0.4, 0.8))).split() == ["(경기", "의왕시", "부곡시장1길", "38)"]


def test_keeps_a_narrow_blank_that_the_page_wrote():
    # 다시 짠 줄에서도 원문의 좁은 빈칸을 살려, 날짜를 면적(09.15)처럼 붙이지 않는다.
    page = _printed()
    page.insert_text((60, 140), "공고 접수", fontname="korea", fontsize=SIZE)
    page.insert_text((60 + 2 * SIZE, 140), "-", fontname="helv", fontsize=SIZE)
    page.insert_text((60 + 5 * SIZE + 4, 140), "2026. 09. 15", fontname="tiro", fontsize=SIZE)
    assert "2026. 09. 15" in page_text.text(page)


def test_places_lines_like_pymupdf():
    page = _page((60, 100, "단지명"), (200, 100, "모집"), (60, 130, "대구신서13"), (200, 130, "22"), (60, 260, "비고"))
    assert page_text._laid_out(page.get_text("words", sort=True)) == page.get_text("text", sort=True)
