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

VERSION=${1}
DOWNLOAD=${2:-/tmp/camel-release}
mkdir ${DOWNLOAD} 2>/dev/null

# The following component contain schema definitions that must be published
RUNDIR=$(cd ${0%/*} && echo $PWD)
# camel-spring-xml is published in spring/ as camel-spring-<version>.xsd, the name the Spring XML
# namespace has always had on the website
COMPLIST=( "camel-spring-xml:spring"
  "camel-cxf-spring-rest:cxf/jaxrs"
  "camel-cxf-spring-soap:cxf/jaxws"
  "camel-spring-security:spring-security"
  "camel-xml-io:xml-io" )
# The YAML DSL JSON Schemas are taken from the camel-yaml-dsl jar and published in yaml-dsl/ as
# <schema>-<version>.json. The canonical schema exists since Camel 4.21.
YAML_SCHEMAS=( "camelYamlDsl" "camelYamlDsl-canonical" )
SITE_DIR="${DOWNLOAD}/websites/production/camel"
WEBSITE_URL="https://svn.apache.org/repos/infra/websites/production/camel/content"
GIT_WEBSITE_URL="https://gitbox.apache.org/repos/asf/camel-website.git"

if [ -z "${VERSION}" -o ! -d "${DOWNLOAD}" ]
then
 echo "Usage: release-website.sh <camel-version> [temp-directory]"
 exit 1
fi

echo "Using ${SITE_DIR} as temporary checkout area."
if [ -d "${SITE_DIR}" ]
then
 echo "Temporary checkout area should not exist or should be empty."
 echo "Please remove and rerun release script."
 exit 1
fi
mkdir -p "${SITE_DIR}/${VERSION}"

echo "################################################################################"
echo "               DOWNLOADING COMPONENTS FROM APACHE REPOSITORY                    "
echo "################################################################################"
for comp in ${COMPLIST[*]}; do
  src=${comp%:*}
  dest=${comp#*:}
  wget -e robots=off --wait 3 --no-check-certificate \
    -r -np "--reject=html,txt" "--accept=xsd" "--follow-tags=" \
    -P "${DOWNLOAD}/${VERSION}" -nH "--cut-dirs=3" "--level=1" "--ignore-length" \
    "https://repository.apache.org/content/repositories/releases/org/apache/camel/${src}/${VERSION}/"
done
YAML_DSL_JAR="${DOWNLOAD}/${VERSION}/camel-yaml-dsl-${VERSION}.jar"
wget --no-check-certificate -O "${YAML_DSL_JAR}" \
  "https://repository.apache.org/content/repositories/releases/org/apache/camel/camel-yaml-dsl/${VERSION}/camel-yaml-dsl-${VERSION}.jar" \
  || { echo "ERROR: failed to download camel-yaml-dsl-${VERSION}.jar"; exit 1; }
echo

echo "################################################################################"
echo "                           CHECKOUT CAMEL WEBSITE                               "
echo "################################################################################"
cd "${SITE_DIR}/${VERSION}" && git clone "${GIT_WEBSITE_URL}"

echo "################################################################################"
echo "                           PUBLISH CAMEL SCHEMAS                                "
echo "################################################################################"
for comp in ${COMPLIST[*]}; do
  src=${comp%:*}
  dest=${comp#*:}
  mkdir -p ${SITE_DIR}/${VERSION}/camel-website/static/schema/${dest}/
  for xsd in ${DOWNLOAD}/${VERSION}/org/apache/camel/${src}/${VERSION}/*.xsd; do
    name=$(basename "${xsd}")
    cp "${xsd}" "${SITE_DIR}/${VERSION}/camel-website/static/schema/${dest}/${name/camel-spring-xml-/camel-spring-}"
  done
  # update_latest_released_schema("${SITE_DIR}/content/schema/${dest}/")
done
mkdir -p ${SITE_DIR}/${VERSION}/camel-website/static/schema/yaml-dsl/
for schema in "${YAML_SCHEMAS[@]}"; do
  if unzip -l "${YAML_DSL_JAR}" "schema/${schema}.json" > /dev/null 2>&1; then
    unzip -p "${YAML_DSL_JAR}" "schema/${schema}.json" > "${SITE_DIR}/${VERSION}/camel-website/static/schema/yaml-dsl/${schema}-${VERSION}.json"
  else
    echo "camel-yaml-dsl ${VERSION} has no ${schema}.json"
  fi
done
echo

echo "NOTE: Manual steps required! Check the schemas for new artifacts,"
echo "      add them to the repository as required and commit your changes. This step"
echo "      is intentionally not automated at this point to avoid errors."
echo
echo "cd ${SITE_DIR}/${VERSION}/camel-website/"
echo "git status"
echo "git add <schema-${VERSION}-qualifier>.xsd static/schema/yaml-dsl/"
echo "git commit -m \"Add XML and YAML schemas for Camel ${VERSION}\""
echo "git push"
echo
