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

# Unit tests for doc_examples.sh (CAMEL-28213): which changes run the doc
# example tests, and that the step fails when a test failed or did not run.

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=doc_examples.sh
source "${SCRIPT_DIR}/doc_examples.sh"

pass=0
fail=0

# 1 when needsDocExampleTests succeeds for the file names on stdin, 0 otherwise
needs() {
  if needsDocExampleTests; then echo 1; else echo 0; fi
}

assert_eq() {
  local expected="$1"
  local actual="$2"
  local message="$3"
  if [[ "$expected" == "$actual" ]]; then
    pass=$((pass + 1))
  else
    echo "FAIL: $message"
    echo "  expected: [$expected]"
    echo "  actual:   [$actual]"
    fail=$((fail + 1))
  fi
}

# The files of #31551, which added an invalid YAML example to a component page
assert_eq "1" "$(printf '%s\n' \
  components/camel-ai/camel-a2a/src/main/docs/a2a-producer.adoc \
  catalog/camel-catalog/src/generated/resources/org/apache/camel/catalog/docs/a2a-producer.adoc \
  | needs)" "a component page runs the tests"

assert_eq "1" "$(printf '%s\n' docs/user-manual/modules/ROOT/pages/rest-dsl.adoc | needs)" \
  "a user manual page needs the tests (the workflow skips the step when only such pages change)"

assert_eq "1" "$(printf '%s\n' core/camel-core-engine/src/main/docs/modules/eips/pages/split-eip.adoc | needs)" \
  "an EIP page runs the tests"

# An option renamed without touching the page: the regenerated catalog JSON shows it
assert_eq "1" "$(printf '%s\n' \
  components/camel-kafka/src/main/java/org/apache/camel/component/kafka/KafkaConfiguration.java \
  catalog/camel-catalog/src/generated/resources/org/apache/camel/catalog/components/kafka.json \
  | needs)" "a catalog change runs the tests"

assert_eq "1" "$(printf '%s\n' \
  dsl/camel-yaml-dsl/camel-yaml-dsl/src/generated/resources/schema/camelYamlDsl.json \
  | needs)" "a YAML DSL schema change runs the tests"

assert_eq "1" "$(printf '%s\n' \
  dsl/camel-yaml-dsl/camel-yaml-dsl-validator/src/main/java/org/apache/camel/dsl/yaml/validator/YamlValidator.java \
  | needs)" "a YAML validator change runs the tests"

assert_eq "1" "$(printf '%s\n' \
  dsl/camel-jbang/camel-jbang-core/src/test/java/org/apache/camel/dsl/jbang/core/commands/ai/CatalogDocExamplesTest.java \
  | needs)" "a change of a doc example test runs the tests"

# The case of #31883: only option descriptions changed, and CatalogDocsTest searches them
assert_eq "1" "$(printf '%s\n' \
  core/camel-core-model/src/main/java/org/apache/camel/model/SplitDefinition.java \
  catalog/camel-catalog/src/generated/resources/org/apache/camel/catalog/models/split.json \
  | needs)" "a change of an option description runs the tests"

assert_eq "1" "$(printf '%s\n' \
  dsl/camel-jbang/camel-jbang-core/src/test/java/org/apache/camel/dsl/jbang/core/commands/ai/CatalogDocsTest.java \
  | needs)" "a test matched by a wildcard runs the tests"

assert_eq "0" "$(printf '%s\n' \
  components/camel-kafka/src/main/java/org/apache/camel/component/kafka/KafkaConsumer.java \
  components/camel-kafka/src/test/java/org/apache/camel/component/kafka/KafkaConsumerTest.java \
  | needs)" "a Java change that leaves the catalog alone does not run the tests"

assert_eq "0" "$(printf '%s\n' .github/workflows/pr-build-main.yml | needs)" \
  "a CI change does not run the tests"

assert_eq "0" "$(printf '%s\n' docs/user-manual/modules/ROOT/nav.adoc.bak README.md | needs)" \
  "a file that only contains .adoc in its name does not run the tests"

assert_eq "0" "$(printf '' | needs)" "no changed file does not run the tests"

# ── main(), with stubs for the PR diff and Maven ──

work_dir=$(mktemp -d)
trap 'rm -rf "$work_dir"' EXIT
IFS=, read -r -a modules <<< "$DOC_EXAMPLES_MODULES"
IFS=, read -r -a patterns <<< "$DOC_EXAMPLES_TESTS"
reports_dir="${modules[0]}/target/surefire-reports"

fetchDiff() { echo "$DIFF"; }

# Stands in for Maven: writes a passing report per test, except for $MISSING,
# and with $FAILED a failing one
fake_mvn() {
  touch mvn-called
  echo "$LOG" > doc-examples-test.log
  mkdir -p "$reports_dir"
  local test
  for test in "${patterns[@]}"; do
    [[ "$test" == "$MISSING" ]] || echo "Tests run: 1" > "${reports_dir}/org.x.${test//\*/s}.txt"
  done
  if [[ -n "$FAILED" ]]; then
    echo "org.x.${FAILED}.y -- Time elapsed: 0.1 s <<< FAILURE!" > "${reports_dir}/org.x.${FAILED}.txt"
  fi
  return "$MVN_RC"
}

# Runs main with the given variables and prints "<exit code> <called|skipped>"
run_main() {
  local DIFF="$page" LOG="" MISSING="" FAILED="" MVN_RC=0
  local "$@"
  (
    cd "$work_dir"
    rm -f mvn-called summary.md
    rc=0
    (GITHUB_STEP_SUMMARY=summary.md main fake_mvn 1 apache/camel) > out.txt 2>&1 || rc=$?
    if [[ -f mvn-called ]]; then echo "$rc called"; else echo "$rc skipped"; fi
  )
}
page='diff --git a/components/x/src/main/docs/x.adoc b/components/x/src/main/docs/x.adoc'

assert_eq "0 skipped" "$(run_main DIFF='diff --git a/components/x/X.java b/components/x/X.java')" \
  "an unrelated change does not start Maven"
assert_eq "0 called" "$(run_main DIFF="$page")" "passing tests pass the step"
assert_eq "0 called" "$(run_main DIFF=)" "an unreadable diff runs the tests"
assert_eq "1 called" "$(run_main FAILED=EipDocExamplesTest)" "a failed test fails the step although Maven succeeded"
assert_eq "1" "$(grep -c '| org.x.EipDocExamplesTest.y |' "$work_dir/summary.md")" "the summary names the failed test"
assert_eq "3 called" "$(run_main MVN_RC=3)" "a Maven failure fails the step"
assert_eq "1 called" "$(run_main LOG='[ERROR] There was a timeout in the fork')" "a test that hangs fails the step"
for pattern in "${patterns[@]}"; do
  # The wildcard is also satisfied by the tests it matches that are named
  [[ "$pattern" == *'*'* ]] && continue
  assert_eq "1 called" "$(run_main MISSING="$pattern")" "$pattern without a report fails the step"
done

# A failure that the incremental test step left behind is not one of this run
mkdir -p "$work_dir/$reports_dir"
echo "org.x.OtherTest.y -- Time elapsed: 0.1 s <<< FAILURE!" > "$work_dir/$reports_dir/org.x.OtherTest.txt"
assert_eq "0 called" "$(run_main DIFF="$page")" "an older report does not fail the step"

echo "doc_examples_test: ${pass} passed, ${fail} failed"
if [[ ${fail} -gt 0 ]]; then
  exit 1
fi
