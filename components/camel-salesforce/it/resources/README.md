# Salesforce Integration Test Setup

This directory contains the Salesforce configuration and setup scripts for the Camel Salesforce component integration tests.

## Overview

The integration tests use the **Salesforce CLI (sf)** to deploy metadata to a Salesforce org. The metadata is stored in **source format** (not metadata API format) for easier version control and compatibility with modern Salesforce development tools.

## Prerequisites

1. **Salesforce CLI** must be installed

   **Install via npm (recommended):**
   ```bash
   npm install -g @salesforce/cli
   ```

   **Or download installer:**
   - Download from: https://developer.salesforce.com/tools/salesforcecli

   **Verify installation:**
   ```bash
   sf --version
   ```

2. **jq** (JSON processor) - **Required** for parsing SF CLI JSON output

   **Installation:**
   ```bash
   # macOS
   brew install jq

   # Ubuntu/Debian
   sudo apt-get install jq

   # RHEL/CentOS
   sudo yum install jq
   ```

   Download: https://jqlang.github.io/jq/download/

## Running Integration Tests

When integration tests are run via maven, `setup-salesforce.sh` is executed and automatically detects which mode to use with the following priority:

1. **Existing Scratch Org**: If a `target-org` is configured locally (in `sfdx-project/.sf/config.json`), it will be reused. You can run this command to see the current local target-org:
   ```bash
   sf config get target-org --verbose
   ```
2. **Auto-Create Scratch Org**: If no local org exists, a new scratch org is created

All operations use the **Salesforce CLI's local default org** mechanism, scoped to the project directory.

To reset and create a fresh org:
```bash
sf config unset target-org
```

### Option A: Scratch Orgs

If you have a Dev Hub authenticated, a scratch org is automatically created on the first run and reused on subsequent runs:

```bash
# One-time setup: enable Dev Hub in the org (Setup > Dev Hub; this cannot be undone), then authenticate to it
sf org login web --set-default-dev-hub

# First run - scratch org is automatically created and set as local default
mvn clean verify -Pintegration

# Subsequent runs - reuses the same org (no new org creation)
mvn clean verify -Pintegration
```

**How it works:**
- **First run**: Creates a new scratch org with a unique name (e.g., `camel-sf-test-1733123456`)
- Sets it as the **local default org** (stored in `sfdx-project/.sf/config.json`)
- Deploys the source metadata to the org
- Extracts the **refresh token** and username from SF CLI and stores them for test authentication
- Runs the integration tests
- **Subsequent runs**: Detects existing local target-org and reuses it (skips org creation)
- The scratch org remains available for 7 days by default

**Authentication:**
The integration tests use the **refresh token flow** with `PlatformCLI` (SF CLI's built-in connected app). This approach:
- Uses the refresh token already stored by SF CLI (no additional OAuth flow needed)
- Does not require a security token
- Does not require username/password
- Works immediately after scratch org creation

**After tests run:**
The scratch org is configured as the local default. You can:
- View org details: `sf org display`
- Open in browser: `sf org open`
- List all orgs: `sf org list`
- Delete when done: `sf org delete scratch --target-org <alias> --no-prompt`
- Reset to create a new org: `sf config unset target-org`

### Option B: An Org You Have Logged In To

Log in with the web flow and set the org as the local target-org. The script deploys the metadata to it, which stays in
the org, and the tests can use up its daily API allowance.

```bash
sf org login web --alias my-test-org

cd it/resources/sfdx-project
sf config set target-org=my-test-org
cd -

mvn clean verify -Pintegration
```

### Additional Configuration Options

#### Custom Scratch Org Duration             
```bash
export SALESFORCE_SCRATCH_ORG_DURATION=14  # Default: 7 days (max: 30)
mvn clean verify -Pintegration
```

#### Skip Source Deployment (Reuse Existing Org)
If the org already has the metadata deployed:
```bash
export SALESFORCE_DEPLOY_SOURCE=false
mvn clean verify -Pintegration
```

#### Specify Dev Hub Explicitly
If you want to specify which Dev Hub to use (instead of the default):
```bash
export SALESFORCE_DEV_HUB="mydevhub@example.com"
mvn clean verify -Pintegration
```

## Client credentials test

`SalesforceClientCredentialsFlowManualIT` needs a client secret, which the setup does not provide because
Salesforce restricts creating connected apps. It is skipped unless you set the secret of an app of your own that allows
the client credentials flow, in a `SALESFORCE_*` variable, `test-salesforce-login.properties` or a `-D` option. Run it on its own, because these variables apply to every test in the run, and the other tests need
the app the org was logged in with:

```bash
export SALESFORCE_CLIENT_ID=<consumer key>
export SALESFORCE_CLIENT_SECRET=<consumer secret>
mvn verify -Pintegration -Dit.test=SalesforceClientCredentialsFlowManualIT
```

## Other Credentials

The script stores a refresh token, and `SALESFORCE_*` variables, `test-salesforce-login.properties` and `-D` options
override what it stores. If a password is set in any of them as well, the tests cannot choose how to log in, so the
script stops. Unset `SALESFORCE_PASSWORD` and `salesforce.password`, or set `SALESFORCE_AUTH_TYPE=REFRESH_TOKEN`.

If an org has no refresh token to store, for example after a JWT login, the script only continues when one of these
provides the credentials for the tests.

## Environment Variables

| Variable | Description | Default | Required |
|----------|-------------|---------|----------|
| `SALESFORCE_DEV_HUB` | Dev Hub username (skips auto-detection) | Auto-detected | No |
| `SALESFORCE_DEPLOY_SOURCE` | Deploy source to org | `true` | No |
| `SALESFORCE_SCRATCH_ORG_DURATION` | Scratch org lifetime in days (1-30) | `7` | No |

**How SF CLI Tracks Orgs:**
- All org authentication is stored **locally** in `sfdx-project/.sf/` directory (git-ignored)
- The script sets the created org as the **local default** (not global)
- Subsequent runs automatically detect and reuse the local target-org
- This keeps the project isolated from other SF CLI usage on your machine
- Use `sf org display` to see which org is currently the local default
- Use `sf config get target-org` to see where the org is configured (Local vs Global)

## Manual Setup Script Execution

You can run the setup script manually, outside of a maven execution:

```bash
cd it/resources
./setup-salesforce.sh
```

## Additional Resources

- [Salesforce CLI Documentation](https://developer.salesforce.com/docs/atlas.en-us.sfdx_cli_reference.meta/sfdx_cli_reference/)
- [Salesforce DX Developer Guide](https://developer.salesforce.com/docs/atlas.en-us.sfdx_dev.meta/sfdx_dev/)
- [Scratch Orgs](https://developer.salesforce.com/docs/atlas.en-us.sfdx_dev.meta/sfdx_dev/sfdx_dev_scratch_orgs.htm)
