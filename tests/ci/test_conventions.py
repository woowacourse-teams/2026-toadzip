#!/usr/bin/env python3
"""Exercise the convention checker and its Git hooks against disposable repositories, without GitHub."""
import importlib.util
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[2]
CHECKER = ROOT / "scripts/check-conventions.py"
spec = importlib.util.spec_from_file_location("check_conventions", CHECKER)
conventions = importlib.util.module_from_spec(spec)
spec.loader.exec_module(conventions)


class TitleTests(unittest.TestCase):
    def test_accepts_contributing_examples(self):
        for title in (
            "feat(auth): 카카오 로그인 콜백 추가 (#12)",
            "fix(residence): 중복 주소 검증 (#18)",
            "docs: 팀 브랜치 컨벤션 추가 (#21)",
            "test(conditions): 테스트 수정 (#698) (#699)",
        ):
            self.assertEqual([], conventions.title_errors(title), title)

    def test_rejects_broken_titles(self):
        for title in (
            "fix(notification): 비회원 알림 받기 시 로그인 모달 바로 표시",
            "[BE] 기본 조건 비교 v2로 실행 경로 전환 (#562)",
            "Chore/238 loki",
            "feat: add login (#12)",
            "feat: 로그인을 추가한다 (#12)",
            "feat: 로그인을 추가했다. (#12)",
            "Feat: 로그인 추가 (#12)",
        ):
            self.assertTrue(conventions.title_errors(title), title)

    def test_issue_is_optional_only_when_asked(self):
        title = "chore(release): develop 변경사항 운영 반영"
        self.assertTrue(conventions.title_errors(title))
        self.assertEqual([], conventions.title_errors(title, require_issue=False))


class PullRequestTests(unittest.TestCase):
    TITLE = "ci: 규칙 검사 추가 (#700)"

    def test_accepts_work_branch_to_develop(self):
        self.assertEqual([], conventions.pr_errors("develop", "ci/700-convention-check", self.TITLE))

    def test_accepts_stacked_pull_request(self):
        self.assertEqual([], conventions.pr_errors(
            "feat/529-supply-row-application-type", "fix/529-ai-worker-housing-type-counts", self.TITLE))

    def test_accepts_release_without_issue(self):
        self.assertEqual([], conventions.pr_errors("main", "develop", "chore(release): develop 변경사항 운영 반영"))

    def test_rejects_release_to_other_base(self):
        self.assertTrue(conventions.pr_errors("feat/1-x", "develop", "chore(release): 반영"))

    def test_rejects_branch_names(self):
        for head in ("codex/558-retry-initial-registration", "fix/guest-alert-login-modal", "chore-55-db-host"):
            self.assertTrue(conventions.pr_errors("develop", head, self.TITLE), head)

    def test_rejects_work_branch_to_main(self):
        self.assertTrue(conventions.pr_errors("main", "ci/700-convention-check", self.TITLE))

    def test_warns_each_broken_commit_without_failing_the_pull_request(self):
        self.assertEqual(2, len(conventions.commit_warnings([self.TITLE, "wip", "fix typo"])))


class CommitMessageHookTests(unittest.TestCase):
    def run_hook(self, message):
        with tempfile.NamedTemporaryFile("w", encoding="utf-8", suffix=".txt", delete=False) as file:
            file.write(message)
        self.addCleanup(Path(file.name).unlink)
        return subprocess.run(
            [sys.executable, "-B", str(CHECKER), "commit-msg", file.name], capture_output=True, text=True,
        )

    def test_warns_on_first_non_comment_line_without_blocking(self):
        passed = self.run_hook("# 주석\n\nfeat: 로그인 추가 (#12)\n\n본문\n")
        self.assertEqual((0, ""), (passed.returncode, passed.stderr))
        warned = self.run_hook("로그인 추가\n")
        self.assertEqual(0, warned.returncode)
        self.assertIn("convention warning", warned.stderr)

    def test_ignores_git_generated_messages(self):
        for message in ("Merge branch 'develop' into feat/1-x\n", 'Revert "feat: 로그인 추가 (#12)"\n', "fixup! feat: 로그인 추가 (#12)\n"):
            self.assertEqual("", self.run_hook(message).stderr, message)


class PostCheckoutHookTests(unittest.TestCase):
    """origin에 develop 새 커밋이 생긴 뒤, 오래된 로컬 develop에서 작업 브랜치를 만드는 상황."""

    def setUp(self):
        directory = tempfile.TemporaryDirectory(prefix="convention-hook-test-")
        self.addCleanup(directory.cleanup)
        base = Path(directory.name)
        self.git(base, "init", "--quiet", "--bare", "-b", "develop", "origin.git")
        self.local = self.clone(base, "local")
        (self.local / ".githooks").mkdir()
        hook = self.local / ".githooks/post-checkout"
        hook.write_text(f'#!/bin/sh\nexec "{sys.executable}" -B "{CHECKER}" post-checkout "$1" "$2" "$3"\n')
        hook.chmod(0o755)
        self.git(self.local, "commit", "--quiet", "--allow-empty", "-m", "first")
        self.git(self.local, "push", "--quiet", "origin", "develop")
        self.git(self.local, "config", "core.hooksPath", ".githooks")
        teammate = self.clone(base, "teammate")
        self.git(teammate, "commit", "--quiet", "--allow-empty", "-m", "teammate")
        self.git(teammate, "push", "--quiet", "origin", "develop")
        self.latest = self.git(teammate, "rev-parse", "HEAD").stdout.strip()

    def git(self, cwd, *arguments):
        return subprocess.run(["git", *arguments], cwd=cwd, check=True, capture_output=True, text=True)

    def clone(self, base, name):
        self.git(base, "clone", "--quiet", "origin.git", name)
        repository = base / name
        self.git(repository, "config", "user.name", "Convention hook test")
        self.git(repository, "config", "user.email", "convention-test@example.invalid")
        return repository

    def head(self, revision="HEAD"):
        return self.git(self.local, "rev-parse", revision).stdout.strip()

    def test_new_branch_from_develop_starts_at_latest_develop(self):
        result = self.git(self.local, "switch", "--quiet", "-c", "feat/1-login")
        self.assertEqual(self.latest, self.head())
        self.assertIn("1개를 반영", result.stderr)

    def test_local_develop_is_updated_too(self):
        self.git(self.local, "checkout", "--quiet", "-b", "feat/1-login")
        self.assertEqual(self.latest, self.head("develop"))

    def test_warns_on_branch_name_and_keeps_branch(self):
        result = self.git(self.local, "switch", "--quiet", "-c", "codex/1-login")
        self.assertIn("브랜치 이름", result.stderr)
        self.assertEqual(self.latest, self.head())

    def test_leaves_branch_stacked_on_work_branch(self):
        self.git(self.local, "switch", "--quiet", "-c", "feat/1-login")
        self.git(self.local, "commit", "--quiet", "--allow-empty", "-m", "login")
        stacked_from = self.head()
        self.git(self.local, "switch", "--quiet", "-c", "feat/2-logout")
        self.assertEqual(stacked_from, self.head())

    def test_switching_to_existing_branch_does_nothing(self):
        self.git(self.local, "branch", "feat/1-login", "develop~0")
        self.git(self.local, "switch", "--quiet", "feat/1-login")
        self.git(self.local, "switch", "--quiet", "develop")
        result = self.git(self.local, "switch", "--quiet", "feat/1-login")
        self.assertEqual("", result.stderr)


if __name__ == "__main__":
    unittest.main()
