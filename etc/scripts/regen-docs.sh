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

# The build of a pull request that changes only pages of the user manual
# (.github/actions/incremental-build/docs_only.sh tells): the steps of the full
# build (regen.sh) that read the user manual, without building the project.
#
# - docs: copies the Maven plugin pages, prepares the doc symlinks and checks the xrefs
# - camel-jbang-core: validates the YAML examples of the manual and writes eip-samples.json
# - camel-catalog: checks the upgrade guides. A mistake in a guide exits with 2, as the full build finds it as well
#
# The two Maven plugins are built from this checkout, against the snapshots of
# their dependencies. The caller runs the full build when this script fails, for
# example when a snapshot is behind the checkout.
set -e
cd "$(dirname "$0")/../.."

log=build-regen.log
: > "$log"

mvn() {
  # shellcheck disable=SC2086
  if ! ./mvnw --batch-mode -Papache-snapshots ${MAVEN_EXTRA_ARGS} "$@" >> "$log" 2>&1; then
    echo "❌ mvn $* failed. Last 50 lines of $log:"
    tail -n 50 "$log"
    exit 1
  fi
}

# shellcheck disable=SC2086
version=$(./mvnw -q -N ${MAVEN_EXTRA_ARGS} help:evaluate -Dexpression=project.version -DforceStdout 2>/dev/null)
plugin="org.apache.camel:camel-package-maven-plugin:${version}"
validator="org.apache.camel:camel-yaml-dsl-validator-maven-plugin:${version}"

mvn -Dquickly install \
  -pl tooling/maven/camel-package-maven-plugin,dsl/camel-yaml-dsl/camel-yaml-dsl-validator,dsl/camel-yaml-dsl/camel-yaml-dsl-validator-maven-plugin
echo "✅ Maven plugins of the documentation built."

mvn -pl docs \
  org.apache.maven.plugins:maven-resources-plugin:copy-resources@copy-maven-plugin-doc \
  "${plugin}:prepare-doc-symlinks@prepare-doc-symlinks" \
  "${plugin}:xref-check@xref-check"
echo "✅ docs: Maven plugin pages copied, doc symlinks prepared, xrefs checked."

mvn -pl dsl/camel-jbang/camel-jbang-core "${validator}:generate-doc-samples@generate-doc-samples"
echo "✅ camel-jbang-core: YAML examples of the documentation validated, samples generated."

# shellcheck disable=SC2086
if ! ./mvnw --batch-mode -Papache-snapshots ${MAVEN_EXTRA_ARGS} -pl catalog/camel-catalog \
  "${plugin}:prepare-upgrade-guides" >> "$log" 2>&1; then
  if grep -q 'problems found in the upgrade guides' "$log"; then
    echo "❌ Mistakes in the upgrade guides, see design/upgrade-guides-as-data.adoc (Checks in the build):"
    grep -E '^\[ERROR\] camel-4x-upgrade-guide-' "$log"
    exit 2
  fi
  echo "❌ The check of the upgrade guides failed. Last 50 lines of $log:"
  tail -n 50 "$log"
  exit 1
fi
echo "✅ camel-catalog: upgrade guides checked."
