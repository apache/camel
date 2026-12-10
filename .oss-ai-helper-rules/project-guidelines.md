# Project Guidelines

This rule file contains branching, commit, PR, and task-finding conventions for the project. Commands read this file to determine how to name branches, format commits, and search for tasks.

- **Fix branch:** `fix/<ISSUE_ID>`
- **Feature branch:** `feature/<ISSUE_ID>-<short-slug>`
- **Bugfix branch:** `bugfix/<ISSUE_ID>`
- **Quick-fix branch:** `quick-fix/<short-slug>`
- **Commit format (fix):** `<ISSUE_ID>: <brief description of fix>`
- **Commit format (quick-fix):** `chore: <brief description>`
- **CI-issue branch:** `ci-issue/<short-slug>`
- **Commit format (ci-issue):** `ci: <brief description>`
- **PR creation:** always
- **Backport upgrade-guide policy:** the `docs/user-manual/modules/ROOT/pages/camel-4x-upgrade-guide-4_XX.adoc` files for ALL versions live on `main` and act as the canonical history across all releases. When a PR is backported to a maintenance branch (e.g. `camel-4.22.x`, `camel-4.18.x`) and adds an upgrade-guide note for that release line, the corresponding entry must ALSO be added to the matching `camel-4x-upgrade-guide-4_XX.adoc` file on `main` — either as part of the backport workflow or in a follow-up doc-sync PR. Without this, `main`'s version-specific upgrade guides drift out of sync with what's actually shipping on the maintenance branches.
- **Find-task source:** Jira
- **Find-task beginner JQL:** `project = CAMEL AND status = Open AND labels = good-first-issue` (maxResults=10)
- **Find-task intermediate:** Filter 12352792 (easy issues)
- **Find-task experienced JQL:** `project = CAMEL AND status = Open AND labels = help-wanted` (maxResults=10)
- **Scope-too-large redirect:** create a Jira issue directly
- **Merge procedure:**
  1. Derive milestone from target branch: read `<version>` from root `pom.xml` on the target branch and strip `-SNAPSHOT` (e.g., `4.25.0-SNAPSHOT` → `4.24.0`)
  2. Assign milestone to PR (`gh pr edit <PR> --milestone <version>`; if the milestone does not exist yet, create it with `gh api repos/{owner}/{repo}/milestones -f title="<version>"`) and set `fixVersions` on the JIRA issue to the same version (before closing, as it cannot be set on a closed issue)
  3. Assign PR to the PR author (`gh pr edit <PR> --add-assignee <author>`) and verify JIRA issue is assigned to the contributor. **Never guess the author** — look it up with `gh pr view <PR> --json author --jq '.author.login'`
  4. Categorize PR with labels based on JIRA issue type or PR content: `bug` (Bug; Camel end-user facing fixes only, CI/build/internal fixes are `task`), `enhancement` (Improvement/New Feature), `documentation` (Documentation), `task` (Task/refactoring/build), `dependency` (dependency upgrades), `test` (Test)
  5. Merge the PR (`gh pr merge <PR> --squash`, or `--merge` / `--rebase` as appropriate) after verifying human approval (an approval an agent submitted on behalf of a committer, from that committer's account, counts) and no unresolved conversations (a straight-cherry-pick backport PR needs no new approval once CI is green). If any commit was AI-assisted, the squash-merge commit message MUST keep the AI co-authorship trailer (e.g., `Co-authored-by: Claude Opus 4.6 <noreply@anthropic.com>`)
  6. Close the JIRA issue (transition to Resolved/Fixed, add comment linking to merged PR)
  7. Delete the PR branch
