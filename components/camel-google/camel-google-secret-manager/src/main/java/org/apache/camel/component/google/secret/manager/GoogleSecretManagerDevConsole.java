/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements.  See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to You under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with
 * the License.  You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.apache.camel.component.google.secret.manager;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import org.apache.camel.component.google.secret.manager.vault.PubsubReloadTriggerTask;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.PeriodTaskScheduler;
import org.apache.camel.spi.PropertiesFunction;
import org.apache.camel.spi.annotations.DevConsole;
import org.apache.camel.support.PluginHelper;
import org.apache.camel.support.console.AbstractDevConsole;
import org.apache.camel.util.TimeUtils;
import org.apache.camel.util.json.JsonRecordSupport;
import org.apache.camel.vault.GcpVaultConfiguration;

@DevConsole(name = "gcp-secrets", displayName = "GCP Secrets",
            description = "Shows the Google Secret Manager properties function: login method, refresh settings, and the secrets resolved by gcp: placeholders")
public class GoogleSecretManagerDevConsole extends AbstractDevConsole {

    private GoogleSecretManagerPropertiesFunction propertiesFunction;
    private PubsubReloadTriggerTask secretsRefreshTask;

    public record SecretEntry(
            @Metadata(description = "The secret name") String name,
            @Metadata(description = "Epoch time in milliseconds of the last update of the secret, as told by the update event the refresh task received (only present when known)") Long timestamp,
            @Metadata(description = "Relative age of the last update (only present when known)") String age) {
    }

    public record Response(
            @Metadata(description = "The login method: Default Instance or Service Account Key File (only present when the GCP Secret Manager properties function is active)") String login,
            @Metadata(description = "Whether Camel reloads when a secret in use is updated (only present when the GCP vault configuration exists)") Boolean refreshEnabled,
            @Metadata(description = "The refresh period of the GCP vault configuration, in milliseconds (only present when that configuration exists)") Long refreshPeriod,
            @Metadata(description = "Epoch time in milliseconds of the last check for updated secrets (only present when known)") Long lastCheckTimestamp,
            @Metadata(description = "Relative age of the last check (only present when known)") String lastCheckAge,
            @Metadata(description = "Epoch time in milliseconds of the last reload of Camel after a secret was updated (only present when known)") Long lastReloadTimestamp,
            @Metadata(description = "Relative age of the last reload (only present when known)") String lastReloadAge,
            @Metadata(description = "The names of the secrets resolved by gcp: property placeholders, sorted (only present when the GCP Secret Manager properties function is active)") List<SecretEntry> secrets) {
    }

    public GoogleSecretManagerDevConsole() {
        super("camel", "gcp-secrets", "GCP Secrets",
              "Shows the Google Secret Manager properties function: login method, refresh settings, and the secrets resolved by gcp: placeholders");
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();

        if (getCamelContext().getPropertiesComponent().hasPropertiesFunction("gcp")) {
            PropertiesFunction pf = getCamelContext().getPropertiesComponent().getPropertiesFunction("gcp");
            if (pf instanceof GoogleSecretManagerPropertiesFunction) {
                propertiesFunction = (GoogleSecretManagerPropertiesFunction) pf;
            }
        }
        GcpVaultConfiguration gcp = getCamelContext().getVaultConfiguration().getGcpVaultConfiguration();
        if (gcp != null && gcp.isRefreshEnabled()) {
            PeriodTaskScheduler scheduler = PluginHelper.getPeriodTaskScheduler(getCamelContext());
            secretsRefreshTask = scheduler.getTaskByType(PubsubReloadTriggerTask.class);
        }
    }

    @Override
    protected String doCallText(Map<String, Object> options) {
        StringBuilder sb = new StringBuilder();

        if (propertiesFunction != null) {
            sb.append("GCP Secret Manager:");
            if (propertiesFunction.isUseDefaultInstance()) {
                sb.append("\n    Login: Default Instance");
            } else {
                sb.append("\n    Login: Service Account Key File");
            }
            GcpVaultConfiguration gcp = getCamelContext().getVaultConfiguration().getGcpVaultConfiguration();
            if (gcp != null) {
                sb.append(String.format("%n    Refresh Enabled: %s", gcp.isRefreshEnabled()));
                sb.append(String.format("%n    Refresh Period: %s", gcp.getRefreshPeriod()));
            }
            if (secretsRefreshTask != null) {
                Instant last = secretsRefreshTask.getLastCheckTime();
                String s = last != null ? TimeUtils.printSince(last.toEpochMilli()) : "none";
                sb.append(String.format("%n    Last Check: %s", s));
                last = secretsRefreshTask.getLastReloadTime();
                s = last != null ? TimeUtils.printSince(last.toEpochMilli()) : "none";
                sb.append(String.format("%n    Last Reload: %s", s));
            }
            sb.append("\n\nSecrets in use:");

            List<String> sorted = new ArrayList<>(propertiesFunction.getSecrets());
            Collections.sort(sorted);

            for (String sec : sorted) {
                Instant last = secretsRefreshTask != null ? secretsRefreshTask.getUpdates().get(sec) : null;
                String age = last != null ? TimeUtils.printSince(last.toEpochMilli()) : null;
                if (age != null) {
                    sb.append(String.format("%n    %s (age: %s)", sec, age));
                } else {
                    sb.append(String.format("%n    %s", sec));
                }
            }
        }

        return sb.toString();
    }

    @Override
    protected Map<String, Object> doCallJson(Map<String, Object> options) {
        String login = null;
        Boolean refreshEnabled = null;
        Long refreshPeriod = null;
        Long lastCheckTimestamp = null;
        String lastCheckAge = null;
        Long lastReloadTimestamp = null;
        String lastReloadAge = null;
        List<SecretEntry> secrets = null;

        if (propertiesFunction != null) {
            login = propertiesFunction.isUseDefaultInstance() ? "Default Instance" : "Service Account Key File";
            GcpVaultConfiguration gcp = getCamelContext().getVaultConfiguration().getGcpVaultConfiguration();
            if (gcp != null) {
                refreshEnabled = gcp.isRefreshEnabled();
                refreshPeriod = gcp.getRefreshPeriod();
            }
            if (secretsRefreshTask != null) {
                Instant last = secretsRefreshTask.getLastCheckTime();
                if (last != null) {
                    lastCheckTimestamp = last.toEpochMilli();
                    lastCheckAge = TimeUtils.printSince(lastCheckTimestamp);
                }
                last = secretsRefreshTask.getLastReloadTime();
                if (last != null) {
                    lastReloadTimestamp = last.toEpochMilli();
                    lastReloadAge = TimeUtils.printSince(lastReloadTimestamp);
                }
            }

            List<String> sorted = new ArrayList<>(propertiesFunction.getSecrets());
            Collections.sort(sorted);

            List<SecretEntry> arr = new ArrayList<>();
            for (String sec : sorted) {
                Long timestamp = null;
                String age = null;
                Instant last = secretsRefreshTask != null ? secretsRefreshTask.getUpdates().get(sec) : null;
                if (last != null) {
                    timestamp = last.toEpochMilli();
                    age = TimeUtils.printSince(timestamp);
                }
                arr.add(new SecretEntry(sec, timestamp, age));
            }
            secrets = arr;
        }

        Response response = new Response(
                login, refreshEnabled, refreshPeriod, lastCheckTimestamp, lastCheckAge, lastReloadTimestamp,
                lastReloadAge, secrets);
        return JsonRecordSupport.toJsonObject(response);
    }
}
