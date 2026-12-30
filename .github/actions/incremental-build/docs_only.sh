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

# Tells whether a pull request changes only pages of the user manual, so the PR
# build can check them without the full regen build (etc/scripts/regen-docs.sh).

# The pages of the user manual that the build generates from the code of the
# Camel CLI. A change of one of them needs the full build to compare it with
# what the code generates.
DOCS_ONLY_GENERATED_PAGES='^docs/user-manual/modules/ROOT/(pages|partials)/jbang-commands/|^docs/user-manual/modules/ROOT/pages/camel-jbang-configuration\.adoc$'

# Reads changed file names, one per line, and prints true when every one is a
# user manual page that is not generated, else false. No file at all is false.
isDocsOnlyChange() {
  local file
  local count=0
  local docsOnly=true
  while IFS= read -r file; do
    [[ -z "$file" ]] && continue
    count=$((count + 1))
    if [[ ! "$file" =~ ^docs/user-manual/ ]] || [[ "$file" =~ $DOCS_ONLY_GENERATED_PAGES ]]; then
      # read on to the end: with a long list, the command that writes it into the
      # pipe fails (broken pipe) when this function returns early
      docsOnly=false
    fi
  done
  if [[ "$count" -eq 0 ]]; then
    docsOnly=false
  fi
  echo "$docsOnly"
}

# The old and new paths of every file in a unified diff, one per line.
diffFiles() {
  awk '/^diff --git a\// { print substr($3, 3); print substr($4, 3) }' | sort -u
}
