#!/usr/bin/env python3
"""Check commit titles, branch names and PR targets against CONTRIBUTING.md, and start work branches from the latest develop."""
import argparse
import re
import subprocess
import sys

TYPES = "feat|fix|docs|style|refactor|test|build|ci|chore"
TITLE = re.compile(rf"^(?:{TYPES})(?:\([a-z][a-z0-9-]*\))?: (?P<summary>.+?)(?P<issue> \(#[1-9][0-9]*\))?$")
WORK_BRANCH = re.compile(rf"^(?:{TYPES})/[1-9][0-9]*-[a-z0-9]+(?:-[a-z0-9]+)*$")
HANGUL = re.compile(r"[가-힣]")
# Git이 만드는 메시지는 로컬 훅에서 막지 않는다. PR 검사는 병합 커밋을 제외하고 읽는다.
GIT_GENERATED = re.compile(r"^(?:Merge |Revert \"|fixup! |squash! |amend! )")


def title_errors(title, require_issue=True):
    match = TITLE.match(title)
    if not match:
        return [f"형식은 '타입(범위): 한글 요약 (#이슈번호)'입니다: {title!r}"]
    summary = match.group("summary")
    errors = []
    if require_issue and not match.group("issue"):
        errors.append(f"제목 끝에 (#이슈번호)가 필요합니다: {title!r}")
    if not HANGUL.search(summary):
        errors.append(f"요약은 한글로 작성합니다: {title!r}")
    if re.search(r"다\.?$", summary):
        errors.append(f"요약은 '추가', '수정'처럼 끝냅니다: {title!r}")
    return errors


def pr_errors(base, head, title):
    if head == "develop":
        if base != "main":
            return [f"develop은 main으로만 병합합니다: {base!r}"]
        # 릴리스 PR은 이슈가 없다. 포함 커밋도 develop 병합 때 이미 검사했다.
        return title_errors(title, require_issue=False)
    errors = []
    if not WORK_BRANCH.match(head):
        errors.append(f"브랜치 이름은 '타입/이슈번호-영문-설명'입니다: {head!r}")
    # 다른 작업 브랜치 위에 쌓은 PR도 허용한다.
    if base != "develop" and not WORK_BRANCH.match(base):
        errors.append(f"작업 브랜치는 develop이나 다른 작업 브랜치로 병합합니다: {base!r}")
    errors += [f"PR 제목: {error}" for error in title_errors(title)]
    return errors


def commit_warnings(commit_titles):
    # 커밋 제목은 병합을 막지 않고 경고만 남긴다.
    return [f"커밋: {error}" for title in commit_titles for error in title_errors(title)]


def commit_titles(revisions):
    result = subprocess.run(
        ["git", "log", "--no-merges", "--format=%s", revisions],
        check=True, capture_output=True, text=True,
    )
    return result.stdout.splitlines()


def git(*arguments, check=True):
    return subprocess.run(["git", *arguments], check=check, capture_output=True, text=True)


def created_from(branch):
    """방금 만든 브랜치면 출발한 브랜치 이름을, 아니면 None을 돌려준다."""
    entries = git("reflog", "show", "--format=%gs", f"refs/heads/{branch}", check=False).stdout.splitlines()
    if len(entries) != 1 or not entries[0].startswith("branch: Created from "):
        return None
    source = entries[0].removeprefix("branch: Created from ")
    if source == "HEAD":
        moved = git("reflog", "show", "--format=%gs", "-n1", "HEAD", check=False).stdout.strip()
        source = moved.removeprefix("checkout: moving from ").split(" to ")[0]
    return source


def start_from_latest_develop(branch):
    """develop에서 막 만든 브랜치를 원격 develop 최신 커밋까지 앞으로 감는다."""
    # develop이 다른 작업 폴더에 체크아웃돼 있으면 로컬 develop 갱신은 거부되므로 원격 추적 브랜치만 갱신한다.
    if git("fetch", "--quiet", "origin", "develop:develop", check=False).returncode != 0:
        if git("fetch", "--quiet", "origin", "develop", check=False).returncode != 0:
            return ["원격 develop을 가져오지 못해 최신 여부를 확인하지 못했습니다."]
    behind = int(git("rev-list", "--count", "HEAD..origin/develop").stdout)
    if behind == 0:
        if git("merge-base", "--is-ancestor", "origin/develop", "HEAD", check=False).returncode == 0:
            return []
        return [f"{branch}이 원격 develop에 없는 커밋에서 시작했습니다. 로컬 develop을 확인하세요."]
    if git("merge-base", "--is-ancestor", "HEAD", "origin/develop", check=False).returncode != 0:
        return [f"{branch}이 원격 develop과 갈라진 커밋에서 시작했습니다. 로컬 develop을 확인하세요."]
    if git("merge", "--ff-only", "--quiet", "origin/develop", check=False).returncode != 0:
        return [f"develop 최신 커밋 {behind}개를 반영하지 못했습니다(작업 중인 파일과 충돌). "
                "정리한 뒤 git merge --ff-only origin/develop 을 실행하세요."]
    print(f"develop 최신 커밋 {behind}개를 반영해 {branch}을 최신 develop에서 시작합니다.", file=sys.stderr)
    return []


def post_checkout(previous, flag):
    if flag != "1" or set(previous) == {"0"}:
        return []
    branch = git("symbolic-ref", "--quiet", "--short", "HEAD", check=False).stdout.strip()
    if not branch or branch in ("develop", "main"):
        return []
    source = created_from(branch)
    if source is None:
        return []
    warnings = []
    if not WORK_BRANCH.match(branch):
        warnings.append(f"브랜치 이름은 '타입/이슈번호-영문-설명'입니다: {branch!r} (git branch -m 새이름)")
    if source in ("develop", "origin/develop"):
        warnings += start_from_latest_develop(branch)
    return warnings


def commit_message_title(path):
    with open(path, encoding="utf-8") as message:
        for line in message:
            if line.strip() and not line.startswith("#"):
                return line.rstrip("\n")
    return ""


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest="command", required=True)
    hook = commands.add_parser("commit-msg", help="커밋 제목이 규칙과 다르면 알립니다(커밋은 막지 않음).")
    hook.add_argument("message_file")
    checkout = commands.add_parser("post-checkout", help="새 작업 브랜치를 최신 develop에서 시작하게 합니다.")
    checkout.add_argument("previous")
    checkout.add_argument("current")
    checkout.add_argument("flag")
    pull = commands.add_parser("pr", help="PR 제목·브랜치·병합 대상을 검사하고, 포함 커밋 제목은 경고로 남깁니다.")
    pull.add_argument("--base", required=True)
    pull.add_argument("--head", required=True)
    pull.add_argument("--title", required=True)
    pull.add_argument("--commits", help="검사할 커밋 범위(예: BASE_SHA..HEAD_SHA)")
    arguments = parser.parse_args()

    # 로컬 훅은 알리기만 하고 커밋·체크아웃을 막지 않는다. 강제는 PR 검사가 맡는다.
    if arguments.command in ("post-checkout", "commit-msg"):
        if arguments.command == "post-checkout":
            warnings = post_checkout(arguments.previous, arguments.flag)
        else:
            title = commit_message_title(arguments.message_file)
            warnings = [] if GIT_GENERATED.match(title) else title_errors(title)
        for warning in warnings:
            print(f"convention warning: {warning}", file=sys.stderr)
        return 0
    errors = pr_errors(arguments.base, arguments.head, arguments.title)
    if arguments.head != "develop" and arguments.commits:
        for warning in commit_warnings(commit_titles(arguments.commits)):
            print(f"::warning title=Convention Check::{warning}")

    for error in errors:
        print(f"convention check failed: {error}", file=sys.stderr)
    if errors:
        print("규칙: CONTRIBUTING.md의 브랜치 생성·커밋 메시지", file=sys.stderr)
        return 1
    print("convention check passed")
    return 0


if __name__ == "__main__":
    sys.exit(main())
