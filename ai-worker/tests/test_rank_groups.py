import pymupdf
import pytest

from ai_worker import rank_groups

GA, SPLIT = ["「가」군"], ["· 생계·의료급여수급자", "선정기준액 이하인자 :", "「가」군", "· 그 외 : 「나」군"]
SPLIT_TEXT = "· 생계·의료급여수급자 선정기준액 이하인자 : 「가」군 · 그 외 : 「나」군"


def _page(items, statements, header="임대조건"):
    """영구임대 '입주자 선정 방법'의 순위 표. items는 (y, 목 글), statements는 (y, 임대조건 칸의 줄들)이다. 임대조건 칸은
    여러 목에 걸쳐 병합되므로 가로줄을 긋지 않는다."""
    page = pymupdf.open().new_page()
    for x in (36, 68, 480, 570):
        page.draw_line((x, 100), (x, 400))
    for y in (100, 124, 400):
        page.draw_line((36, y), (570, y))
    for x, text in ((42, "순위"), (240, "입주자격"), (505, header)):
        page.insert_text((x, 115), text, fontname="korea", fontsize=8)
    page.insert_text((42, 250), "1순위", fontname="korea", fontsize=8)
    for y, text in items:
        page.insert_text((73, y), text, fontname="korea", fontsize=8)
    for y, lines in statements:
        for index, line in enumerate(lines):
            page.insert_text((486, y + 13 * index), line, fontname="korea", fontsize=7)
    return page


def test_each_item_gets_the_group_written_beside_it_and_a_merged_cell_covers_every_item_it_spans():
    page = _page([(140, "가. 생계급여수급자"), (160, "나. 국가유공자"), (225, "다. 위안부 피해자"),
                  (245, "라. 북한이탈주민"), (275, "마. 장애인"), (330, "바. 65세 이상 직계존속을 부양하는 사람")],
                 [(140, GA), (165, SPLIT), (225, GA), (250, SPLIT), (335, GA)])

    found = rank_groups.read(page, 8)

    assert {item: rent.groups for item, rent in found.items()} == {
        "가": ("가",), "나": ("가", "나"), "다": ("가",), "라": ("가", "나"), "마": ("가", "나"), "바": ("가",)}
    assert (found["라"].text, found["라"].page) == (SPLIT_TEXT, 8)


@pytest.mark.parametrize("items, statements, header", [
    # 임대조건 칸이 없는 표(증평 등 일부 영구임대)는 목마다의 군을 적지 않는다.
    ([(140, "가. 생계급여수급자")], [(140, GA)], "비고"),
    # 군 표기가 옆에 없는 목이 하나라도 있으면 표를 잘못 읽은 것일 수 있어 아무것도 쓰지 않는다.
    ([(140, "가. 생계급여수급자"), (300, "나. 국가유공자")], [(140, GA)], "임대조건"),
    # 한 목 옆에 서로 다른 표기가 둘이면 어느 것인지 알 수 없다.
    ([(140, "가. 생계급여수급자")], [(140, GA), (200, SPLIT)], "임대조건"),
    # '그 외' 줄이 없는 조건 표기는 끝을 알 수 없다.
    ([(140, "가. 생계급여수급자")], [(140, SPLIT[:3])], "임대조건"),
    # 목 글자가 순서대로 이어지지 않으면 목을 빠뜨린 것이다.
    ([(140, "가. 생계급여수급자"), (200, "다. 위안부 피해자")], [(140, GA), (200, GA)], "임대조건"),
])
def test_a_table_that_cannot_be_read_with_certainty_gives_nothing(items, statements, header):
    assert rank_groups.read(_page(items, statements, header), 8) == {}
