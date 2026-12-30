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

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=docs_only.sh
source "${SCRIPT_DIR}/docs_only.sh"

pass=0
fail=0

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

pages=docs/user-manual/modules/ROOT/pages

assert_eq true "$(printf '%s\n' "$pages/routes.adoc" | isDocsOnlyChange)" "a user manual page"
assert_eq true "$(printf '%s\n' "$pages/routes.adoc" "$pages/camel-4x-upgrade-guide-4_25.adoc" \
  docs/user-manual/modules/ROOT/nav.adoc docs/user-manual/antora.yml | isDocsOnlyChange)" \
  "several user manual files"
assert_eq true "$(printf '%s\n' "$pages/camel-maven-plugin.adoc" | isDocsOnlyChange)" \
  "a copied Maven plugin page: the docs build copies it again and the uncommitted changes check finds an edit"
assert_eq false "$(printf '%s\n' "$pages/routes.adoc" core/camel-api/src/main/java/org/apache/camel/Exchange.java | isDocsOnlyChange)" \
  "a user manual page and a source file"
assert_eq false "$(printf '%s\n' components/camel-kafka/src/main/docs/kafka-component.adoc | isDocsOnlyChange)" \
  "a component page is not a user manual page"
assert_eq false "$(printf '%s\n' docs/pom.xml | isDocsOnlyChange)" "the pom of the docs module"
assert_eq false "$(printf '%s\n' "$pages/jbang-commands/camel-jbang-run.adoc" | isDocsOnlyChange)" "a generated CLI command page"
assert_eq false "$(printf '%s\n' docs/user-manual/modules/ROOT/partials/jbang-commands/examples/camel-jbang-run.adoc | isDocsOnlyChange)" \
  "a generated CLI command partial"
assert_eq false "$(printf '%s\n' "$pages/camel-jbang-configuration.adoc" | isDocsOnlyChange)" "the generated CLI configuration page"
assert_eq false "$(printf '' | isDocsOnlyChange)" "no changed file"
assert_eq false "$(printf '\n\n' | isDocsOnlyChange)" "only blank lines"

# more names than fit in the buffer of a pipe: the command that writes them must not fail
long=$(printf 'components/camel-kafka/src/main/docs/kafka-component-%s.adoc\n' {1..5000})
status=0
actual=$(echo "$long" | isDocsOnlyChange) || status=$?
assert_eq "false 0" "$actual $status" "a long list of files that starts with a component page"

diff=$(cat <<'DIFF'
diff --git a/docs/user-manual/modules/ROOT/pages/a.adoc b/docs/user-manual/modules/ROOT/pages/b.adoc
similarity index 90%
diff --git a/docs/user-manual/modules/ROOT/pages/c.adoc b/docs/user-manual/modules/ROOT/pages/c.adoc
--- a/docs/user-manual/modules/ROOT/pages/c.adoc
+++ b/docs/user-manual/modules/ROOT/pages/c.adoc
DIFF
)
assert_eq "$(printf '%s\n' "$pages/a.adoc" "$pages/b.adoc" "$pages/c.adoc")" "$(echo "$diff" | diffFiles)" \
  "the old and new path of a renamed file, and each file once"
assert_eq false "$(printf '%s\n' 'diff --git a/core/X.java b/docs/user-manual/modules/ROOT/pages/x.adoc' | diffFiles | isDocsOnlyChange)" \
  "a file moved into the user manual from elsewhere"

echo ""
echo "docs_only_test.sh: ${pass} passed, ${fail} failed"
if [[ "$fail" -ne 0 ]]; then
  exit 1
fi
