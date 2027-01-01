"""PDF 한 쪽의 글과 낱말을 눈에 보이는 순서로 읽는다.

인쇄해서 만든 PDF(Foxit PhantomPDF Printer, Microsoft Print to PDF)는 한 줄의 한글과 숫자·괄호를 따로 그린다. PyMuPDF는 따로 그린
글자를 다른 줄로 읽어, '(경기 의왕시 부곡시장1길 38)'이 '경기( 의왕시 부곡시장길1 38)'이 된다. 그런 줄이 있는 쪽만 글자 좌표로 줄을
다시 짜고, 나머지 쪽은 PyMuPDF가 읽은 그대로 돌려준다.
"""

from itertools import pairwise
from typing import NamedTuple

import pymupdf

# 아래 비율은 모두 글자 크기를 1로 본 길이다.
_SAME_BASELINE = 0.3
_WORD_GAP = 0.25
# 원문에 빈칸이 있으면 이만큼만 떨어져도 낱말을 나눈다('2026. 09. 15').
_BLANK_GAP = 0.1
_LINE_GAP = 1.0
# 글자 상자는 옆 글자와 조금 겹친다.
_OVERLAP = 0.15
# 굵은 제목은 같은 글자를 조금씩 밀어 여러 번 그린다.
_REPRINT = 0.3
# get_sorted_text가 같은 줄로 보는 위·아래 좌표 차이(pt).
_ROW_TOLERANCE = 3
_BLANK_LINES = 5

# (x0, y0, x1, y1, 글, 블록, 줄, 줄 안 순서). PyMuPDF get_text("words")와 같다.
Word = tuple[float, float, float, float, str, int, int, int]


class _Char(NamedTuple):
    x0: float
    y0: float
    x1: float
    y1: float
    value: str
    after_blank: bool


class _Line(NamedTuple):
    block: int
    number: int
    baseline: float
    size: float
    chars: list[_Char]


def words(page: pymupdf.Page) -> list[Word]:
    """get_text("words", sort=True)와 같되, 따로 그린 글자를 제자리에 넣은 낱말. 다시 짠 줄의 낱말은 블록·줄 번호가 같다."""
    return _joined(page, None) or page.get_text("words", sort=True)


def text(page: pymupdf.Page, clip: pymupdf.Rect | None = None, sort: bool = True) -> str:
    """get_text("text")와 같되, 따로 그린 글자를 제자리에 넣은 글. 다시 짠 쪽은 sort와 관계없이 보이는 순서다."""
    joined = _joined(page, clip)
    return _laid_out(joined) if joined else page.get_text("text", clip=clip, sort=sort)


def torn(page: pymupdf.Page) -> bool:
    """따로 그린 글자가 다른 줄 사이에 낀 쪽인지. 표 칸처럼 한 쪽을 여러 번 나눠 읽기 전에 한 번만 묻는다."""
    return _is_torn(_lines(page, None))


def _is_torn(lines: list[_Line]) -> bool:
    return any(_interleaved(first, second) for first, second in _neighbors(lines))


def _joined(page: pymupdf.Page, clip: pymupdf.Rect | None) -> list[Word] | None:
    """따로 그린 글자가 다른 줄 사이에 낀 쪽의 낱말. 그런 줄이 없으면 None이다."""
    lines = _lines(page, clip)
    if not _is_torn(lines):
        return None
    rebuilt: list[Word] = []
    replaced: set[tuple[int, int]] = set()
    for group in _groups(lines):
        if len(group) > 1:
            replaced.update((line.block, line.number) for line in group)
            rebuilt.extend(_words_of(group))
    kept = [word for word in page.get_text("words", clip=clip) if (word[5], word[6]) not in replaced]
    return [word for row in _rows(sorted([*kept, *rebuilt], key=lambda word: (word[3], word[0]))) for word in sorted(row)]


def _lines(page: pymupdf.Page, clip: pymupdf.Rect | None) -> list[_Line]:
    """빈칸을 뺀 가로쓰기 줄. 블록·줄 번호가 get_text("words")와 같도록 같은 flags로 읽는다."""
    found = []
    for block in page.get_text("rawdict", clip=clip, flags=pymupdf.TEXTFLAGS_WORDS)["blocks"]:
        for number, line in enumerate(block.get("lines", [])):
            spans = line["spans"]
            written = [char for span in spans for char in span["chars"]]
            chars = [_Char(*char["bbox"], char["c"], index > 0 and not written[index - 1]["c"].strip())
                     for index, char in enumerate(written) if char["c"].strip()]
            if chars and line["dir"] == (1.0, 0.0):
                found.append(_Line(block["number"], number, spans[0]["origin"][1], max(span["size"] for span in spans),
                                   sorted(chars)))
    return found


def _neighbors(lines: list[_Line]):
    """기준선이 같은 줄의 짝."""
    ordered = sorted(lines, key=lambda line: line.baseline)
    for index, line in enumerate(ordered):
        for other in ordered[index + 1:]:
            if other.baseline - line.baseline > _SAME_BASELINE * max(line.size, other.size):
                break
            yield line, other


def _interleaved(first: _Line, second: _Line) -> bool:
    return _fills_gap(first, second) or _fills_gap(second, first)


def _fills_gap(line: _Line, other: _Line) -> bool:
    """other의 글자가 line의 두 글자 사이 빈 자리에 있는지."""
    slack = _OVERLAP * line.size
    return any(before.x1 - slack <= char.x0 and char.x1 <= after.x0 + slack
               for before, after in pairwise(line.chars) if after.x0 - before.x1 > slack
               for char in other.chars)


def _adjacent(first: _Line, second: _Line) -> bool:
    left, right = sorted((first, second), key=lambda line: line.chars[0].x0)
    gap = right.chars[0].x0 - max(char.x1 for char in left.chars)
    return -_OVERLAP * left.size <= gap <= _LINE_GAP * left.size


def _groups(lines: list[_Line]) -> list[list[_Line]]:
    """한 줄로 이어지는 줄끼리 묶는다."""
    group_of = {id(line): [line] for line in lines}
    for first, second in _neighbors(lines):
        one, two = group_of[id(first)], group_of[id(second)]
        if one is not two and (_interleaved(first, second) or _adjacent(first, second)):
            one.extend(two)
            group_of.update((id(line), one) for line in two)
    return list({id(group): group for group in group_of.values()}.values())


def _words_of(group: list[_Line]) -> list[Word]:
    size = max(line.size for line in group)
    parts: list[list[_Char]] = []
    for char in sorted(char for line in group for char in line.chars):
        if parts and any(printed.value == char.value and char.x0 - printed.x0 < _REPRINT * size for printed in parts[-1]):
            continue
        apart = (_BLANK_GAP if char.after_blank else _WORD_GAP) * size
        if parts and char.x0 - max(printed.x1 for printed in parts[-1]) <= apart:
            parts[-1].append(char)
        else:
            parts.append([char])
    block, number = min((line.block, line.number) for line in group)
    return [(part[0].x0, min(char.y0 for char in part), max(char.x1 for char in part), max(char.y1 for char in part),
             "".join(char.value for char in part), block, number, index) for index, part in enumerate(parts)]


def _laid_out(found: list[Word]) -> str:
    """낱말을 줄로 놓는다. 줄을 묶고 낱말·줄 사이를 벌리는 방법은 PyMuPDF의 get_sorted_text와 같아, 넓은 공백으로 단을 가르는 규칙이 그대로 맞는다."""
    left = min(word[0] for word in found)
    written, end = "", None
    for row in sorted(_rows(found), key=_bottom):
        if end is not None:
            top, bottom = min(word[1] for word in row), _bottom(row)
            # 세로로 반 넘게 겹친 줄은 줄바꿈 없이 잇는다.
            written += "\n" * (min(round((top - end) / (bottom - top)), _BLANK_LINES) + 1)
        written += _spaced(sorted(row), left)
        end = _bottom(row)
    return written


def _rows(found: list[Word]) -> list[list[Word]]:
    """차례로 읽어 위나 아래 좌표가 같은 낱말끼리 묶는다."""
    rows: list[list[Word]] = []
    top = bottom = 0.0
    for word in found:
        if rows and (abs(word[1] - top) <= _ROW_TOLERANCE or abs(word[3] - bottom) <= _ROW_TOLERANCE):
            rows[-1].append(word)
            top, bottom = min(top, word[1]), max(bottom, word[3])
        else:
            rows.append([word])
            top, bottom = word[1], word[3]
    return rows


def _bottom(row: list[Word]) -> float:
    return max(word[3] for word in row)


def _spaced(row: list[Word], left: float) -> str:
    written, end = "", left
    for word in row:
        width = max(word[2] - word[0], 0.1) / len(word[4])
        blanks = round((word[0] - end) / width)
        written += " " * max(blanks, 0 if end == left or word[0] <= end else 1) + word[4]
        end = word[2]
    return written
