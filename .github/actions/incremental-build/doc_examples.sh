#!/usr/bin/env bash
#
# Licensed to the Apache Software Foundation (ASF) under one or more
# contributor license agreements.  See the NOTICE file distributed with
# this work for additional information regarding copyright ownership.
# The ASF licenses this file to You under the Apache License, Version 2.0
# (the "License"); you may not use this file except in compliance with
# the License.  You may obtain a copy of the License at
#
#      http://www.apache.org/licenses/LICENSE-2.0
#
# Unless required by applicable law or agreed to in writing, software
# distributed under the License is distributed on an "AS IS" BASIS,
# WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
# See the License for the specific language governing permissions and
# limitations under the License.
#

# CAMEL-28213: runs the doc example tests, and the other tests that read the
# documentation of the catalog, when a pull request changes a page, the catalog
# or the YAML validation. The incremental build normally does not test their
# modules for such a change. Must run after etc/scripts/regen.sh: the modules are
# tested without -am, against the artifacts it installed, among them the
# camel-catalog with the pages. See .github/CI-ARCHITECTURE.md.
#
# Usage: doc_examples.sh <maven binary> <pr id> <repository>
# Without a PR id, the diff of HEAD~1 is used.

set -euo pipefail
trap '' PIPE

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=pr_diff.sh
source "${SCRIPT_DIR}/pr_diff.sh"
# shellcheck source=docs_only.sh
source "${SCRIPT_DIR}/docs_only.sh"

DOC_EXAMPLES_MODULES="dsl/camel-yaml-dsl/camel-yaml-dsl-validator,dsl/camel-jbang/camel-jbang-core,dsl/camel-jbang/camel-jbang-code-assist"
# Every entry must have run for the step to pass: name a test that must not get lost
DOC_EXAMPLES_TESTS="EipDocExamplesTest,UserManualDocExamplesTest,CatalogDocExamplesTest,CatalogDocJavaExamplesTest,CatalogDoc*Test"

# Reads the changed file names on stdin and succeeds when the doc example tests
# must run: a page changed, the catalog changed (an option or a header an
# example uses), or the YAML DSL schema, the YAML validator or one of the tests changed.
needsDocExampleTests() {
  local tests="${DOC_EXAMPLES_TESTS//,/|}"
  tests="${tests//\*/[^/]*}"
  grep -qE "\.adoc$|^catalog/camel-catalog/src/generated/|^dsl/camel-yaml-dsl/camel-yaml-dsl/src/generated/resources/schema/|^dsl/camel-yaml-dsl/camel-yaml-dsl-validator/src/|/(${tests})\.java$"
}

# Succeeds when every test ran and none failed, as Maven ignores test failures.
checkReports() {
  local log="$1"
  shift
  local result=0

  # Surefire only logs a fork timeout when test failures are ignored
  if grep -q 'There was a timeout in the fork' "$log"; then
    echo "ERROR: a test did not finish within the fork timeout"
    result=1
  fi
  # A renamed test runs nothing, and Maven succeeds
  local test
  for test in "${tests[@]}"; do
    if [[ -z "$(find "$@" -name "*.${test}.txt" 2>/dev/null)" ]]; then
      echo "ERROR: ${test} did not run, there is no test report"
      result=1
    fi
  done
  if grep -rqsE --include='*.txt' '<<< (FAILURE|ERROR)!' "$@"; then
    result=1
  fi
  return "$result"
}

main() {
  local mavenBinary="$1"
  local prId="${2:-}"
  local repository="${3:-}"
  local log="doc-examples-test.log"
  local modules tests module
  IFS=, read -r -a modules <<< "$DOC_EXAMPLES_MODULES"
  IFS=, read -r -a tests <<< "$DOC_EXAMPLES_TESTS"
  local reports=()
  for module in "${modules[@]}"; do
    reports+=("${module}/target/surefire-reports")
  done

  local diff_body
  if [ -n "$prId" ]; then
    diff_body=$(fetchDiff "$prId" "$repository" "${GITHUB_BASE_REF:-main}")
  else
    diff_body=$(git diff HEAD~1 2>/dev/null || true)
  fi
  local files
  files=$(echo "$diff_body" | diffFiles)
  # needsDocExampleTests reads a here-string, not a pipe: grep -q stops at the first match, and with
  # pipefail the writer's broken pipe would turn the match into a failure
  if [ -z "$files" ]; then
    # Without the changed files the need is unknown: run the tests rather than skip them
    echo "WARNING: Could not get the changed files, running the doc example tests"
  elif ! needsDocExampleTests <<< "$files"; then
    echo "No documentation page, catalog, YAML DSL schema or YAML validator change: the doc example tests are not run"
    exit 0
  fi

  echo "Running the doc example tests: ${DOC_EXAMPLES_TESTS}"
  # Reports of the incremental test step would be taken for reports of this run
  rm -rf "${reports[@]}"
  local ret=0
  # MVND_OPTS (set by install-mvnd) carries -Dci.env.name and the rerun counts of the PR build.
  # The jbang modules depend on the validator, so a failed test there would skip
  # them even with -fae: ignore test failures in Maven and read them from the reports,
  # so one run reports the broken examples of every module.
  # shellcheck disable=SC2086
  $mavenBinary -l "$log" ${MVND_OPTS:-} ${MAVEN_EXTRA_ARGS:-} test \
    -pl "$DOC_EXAMPLES_MODULES" \
    -Dtest="$DOC_EXAMPLES_TESTS" \
    -Dsurefire.failIfNoSpecifiedTests=false \
    -Dmaven.test.failure.ignore=true || ret=$?
  if [[ ${ret} -eq 0 ]]; then
    checkReports "$log" "${reports[@]}" || ret=1
  fi

  if [[ ${ret} -ne 0 ]]; then
    echo "The doc example tests failed (exit code $ret). Last 200 lines of $log:"
    tail -200 "$log" || true
    if [ -n "${GITHUB_STEP_SUMMARY:-}" ]; then
      {
        echo ""
        echo "### Doc example tests failed"
        echo ""
        echo "A route example of the documentation is invalid (the message names the page and the example), or a test of the catalog documentation no longer matches the catalog. The messages are in the log artifact of the step. When no test is listed, a test did not run or the Maven build failed."
        echo ""
        echo -e "| Failed Test | Duration | Failure Type |\n| --- | --- | --- |"
      } >> "$GITHUB_STEP_SUMMARY"
      find "${reports[@]}" -name '*.txt' -exec "${SCRIPT_DIR}/parse_errors.sh" {} \; 2>/dev/null || true
    fi
  else
    echo "The doc example tests passed"
  fi
  exit $ret
}

# Run main only when executed, not when sourced by the unit test
if [[ "${BASH_SOURCE[0]}" == "${0}" ]]; then
  main "$@"
fi
