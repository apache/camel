#!/bin/bash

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

set -e

# Script to setup Salesforce environment for Camel Salesforce component integration tests
# It uses the local target-org of sfdx-project if there is one, and otherwise creates a scratch org

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_DIR="$SCRIPT_DIR/sfdx-project"

echo "=== Salesforce Integration Test Setup ==="
echo ""

# Check if SF CLI is installed
if ! command -v sf &> /dev/null; then
    echo "ERROR: Salesforce CLI (sf) is not installed or not in PATH"
    echo "Please install from: https://developer.salesforce.com/tools/salesforcecli"
    exit 1
fi

echo "✓ Salesforce CLI found: $(sf version --json | grep '"cliVersion"' | cut -d'"' -f4)"
echo ""

# Check if jq is available for JSON parsing (required for org detection)
if ! command -v jq >/dev/null 2>&1; then
    echo "ERROR: jq is required for JSON parsing but not found in PATH"
    echo ""
    echo "Please install jq:"
    echo "  - macOS: brew install jq"
    echo "  - Ubuntu/Debian: apt-get install jq"
    echo "  - RHEL/CentOS: yum install jq"
    echo ""
    echo "Download: https://jqlang.github.io/jq/download/"
    exit 1
fi

echo "✓ jq found: $(jq --version)"
echo ""

DEPLOY_SOURCE="${SALESFORCE_DEPLOY_SOURCE:-true}"

# The tests read these as well, and they take priority over the credentials stored below
LOGIN_PROPERTIES="$SCRIPT_DIR/../../test-salesforce-login.properties"

# Whether a login setting is set in the environment, as a Maven property (passed by the pom) or in the properties file
has_login_setting() {
    local env_value="$1" maven_value="$2" key="$3"
    [ -n "$env_value" ] || [ -n "$maven_value" ] \
        || grep -qE "^[[:space:]]*${key//./\\.}[[:space:]]*=[[:space:]]*[^[:space:]]" "$LOGIN_PROPERTIES" 2>/dev/null
}

if has_login_setting "$SALESFORCE_PASSWORD" "$MAVEN_SALESFORCE_PASSWORD" salesforce.password; then
    HAS_PASSWORD=true
fi
if has_login_setting "$SALESFORCE_AUTH_TYPE" "$MAVEN_SALESFORCE_AUTH_TYPE" salesforce.auth.type; then
    HAS_AUTH_TYPE=true
fi

fail_on_password_with_refresh_token() {
    if [ -n "$HAS_PASSWORD" ] && [ -z "$HAS_AUTH_TYPE" ]; then
        echo "ERROR: A Salesforce password is set as well as the refresh token, so the tests cannot choose how to log in."
        echo "Unset SALESFORCE_PASSWORD and salesforce.password, or set SALESFORCE_AUTH_TYPE=REFRESH_TOKEN."
        exit 1
    fi
}

# Change to project directory to check for local target-org
cd "$PROJECT_DIR"

# Check if there's already a target-org configured locally (not globally)
EXISTING_TARGET_ORG=$(sf config get target-org --json 2>/dev/null | jq -r '.result[] | select(.location == "Local") | .value // empty')

if [ -n "$EXISTING_TARGET_ORG" ]; then
    echo "Mode: Using Existing Target Org"
    echo "--------------------------------"
    echo "✓ Found existing local target-org: $EXISTING_TARGET_ORG"
    echo ""
    # Skip org creation, proceed to deployment

else
    echo "Mode: Auto-Create Scratch Org"
    echo "-----------------------------"

    # A scratch org always has a refresh token, so check before creating one
    fail_on_password_with_refresh_token

    # Get Dev Hub username - check if explicitly provided first
    DEV_HUB="${SALESFORCE_DEV_HUB}"

    if [ -z "$DEV_HUB" ]; then
        # Get default Dev Hub username from SF CLI
        DEV_HUB=$(sf org list --json 2>/dev/null | jq -r '(.result.devHubs // []) + (.result.nonScratchOrgs // []) + (.result.scratchOrgs // []) + (.result.sandboxes // []) + (.result.other // []) | .[] | select(.isDefaultDevHubUsername == true) | .username' | head -1)
    fi

    if [ -z "$DEV_HUB" ]; then
        echo "ERROR: No local target-org and no default Dev Hub set"
        echo ""
        echo "To run integration tests, you must either:"
        echo ""
        echo "1. Authenticate to a Dev Hub and set it as default (for automatic scratch org creation):"
        echo "   sf org login web --set-default-dev-hub"
        echo ""
        echo "2. Use an org you have logged in to, by running this in $PROJECT_DIR:"
        echo "   sf config set target-org=<username or alias>"
        exit 1
    fi
    echo "✓ Using Dev Hub: $DEV_HUB"

    # Generate unique scratch org alias
    SCRATCH_ORG_ALIAS="camel-sf-test-$(date +%s)"
    SCRATCH_ORG_DURATION="${SALESFORCE_SCRATCH_ORG_DURATION:-7}"

    echo "Creating scratch org: $SCRATCH_ORG_ALIAS (${SCRATCH_ORG_DURATION} days)..."

    sf org create scratch \
        --definition-file "config/scratch-org-def.json" \
        --alias "$SCRATCH_ORG_ALIAS" \
        --duration-days "$SCRATCH_ORG_DURATION" \
        --set-default \
        --target-dev-hub "$DEV_HUB"

    echo "✓ Scratch org created: $SCRATCH_ORG_ALIAS"
    echo ""

    # SF CLI automatically sets the created scratch org as default, no need to specify TARGET_ORG

fi

# Earlier versions of this script generated a connected app, which Salesforce rejects, and stored its secret
rm -f salesforce-source/main/default/connectedApps/CamelSalesforceIntegrationTests.connectedApp-meta.xml \
    .local/connected-app-credentials.json

# Deploy source if requested
if [ "$DEPLOY_SOURCE" = "true" ]; then
    echo "Deploying source to org..."
    echo "-------------------------"

    # Deploy the source (SF CLI uses the default org automatically)
    sf project deploy start \
        --source-dir salesforce-source \
        --wait 10

    echo "✓ Source deployed successfully"

    # Assign permission set to the current user (ignore if already assigned)
    echo "Assigning permission set to user..."
    sf org assign permset --name Hard_Delete_Permission_Set 2>&1 || true
    echo "✓ Permission set assigned"
else
    echo "Skipping source deployment (SALESFORCE_DEPLOY_SOURCE=false)"
fi

# Get org information including refresh token
echo ""
echo "Retrieving org information..."
ORG_INFO=$(sf org display --json)
INSTANCE_URL=$(echo "$ORG_INFO" | jq -r '.result.instanceUrl')
ORG_USERNAME=$(echo "$ORG_INFO" | jq -r '.result.username')

# sf org display redacts the auth URL, whose format is force://clientId:clientSecret:refreshToken@instanceUrl
SFDX_AUTH_URL=$(sf org auth show-sfdx-auth-url --json | jq -r '.result.sfdxAuthUrl // empty')
CLIENT_ID=$(echo "$SFDX_AUTH_URL" | sed -n 's|force://\([^:]*\):.*|\1|p')
CLIENT_SECRET=$(echo "$SFDX_AUTH_URL" | sed -n 's|force://[^:]*:\([^:]*\):.*|\1|p')
REFRESH_TOKEN=$(echo "$SFDX_AUTH_URL" | sed -n 's|force://[^:]*:[^:]*:\([^@]*\)@.*|\1|p')

if [ -z "$REFRESH_TOKEN" ]; then
    if [ -n "$HAS_PASSWORD" ] || [ -n "$SALESFORCE_REFRESH_TOKEN" ] || [ -n "$SALESFORCE_KEYSTORE_RESOURCE" ] || [ -f "$LOGIN_PROPERTIES" ]; then
        echo "WARNING: No refresh token for $ORG_USERNAME, the tests must get their credentials elsewhere"
    else
        echo "ERROR: Could not get a refresh token for $ORG_USERNAME"
        echo "It is only available for orgs authenticated with a web-based OAuth flow, such as scratch orgs."
        exit 1
    fi
else
    fail_on_password_with_refresh_token
fi

echo "✓ Instance URL: $INSTANCE_URL"
echo "✓ Username: $ORG_USERNAME"

# Store credentials for integration tests
# Using refresh token flow with the app the org was logged in with, by default PlatformCLI (SF CLI's built-in connected app)
CREDENTIALS_FILE="$PROJECT_DIR/.local/test-credentials.json"

# Only the user may read the credentials; chmod as well, as rewriting a file keeps its permissions
mkdir -p "$PROJECT_DIR/.local"
chmod 700 "$PROJECT_DIR/.local"
echo ""
echo "Storing credentials for integration tests..."

umask 077
touch "$CREDENTIALS_FILE"
chmod 600 "$CREDENTIALS_FILE"
# Values go through the environment, not the command line, where other users could see the secrets
SF_CLIENT_ID="${CLIENT_ID:-PlatformCLI}" SF_CLIENT_SECRET="$CLIENT_SECRET" SF_REFRESH_TOKEN="$REFRESH_TOKEN" \
    SF_USERNAME="$ORG_USERNAME" SF_INSTANCE_URL="$INSTANCE_URL" \
    jq -n '{clientId: env.SF_CLIENT_ID, clientSecret: env.SF_CLIENT_SECRET, refreshToken: env.SF_REFRESH_TOKEN,
            username: env.SF_USERNAME, instanceUrl: env.SF_INSTANCE_URL}' > "$CREDENTIALS_FILE"

echo "✓ Credentials stored in: $CREDENTIALS_FILE"

echo ""
echo "=== Setup Complete ==="

# Display org info (uses default org)
echo ""
echo "Default Org Information:"
sf org display
