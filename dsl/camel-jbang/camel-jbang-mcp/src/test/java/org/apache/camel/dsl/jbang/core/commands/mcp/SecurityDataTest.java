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
package org.apache.camel.dsl.jbang.core.commands.mcp;

import java.util.List;
import java.util.Map;

import org.apache.camel.catalog.CamelCatalog;
import org.apache.camel.catalog.DefaultCamelCatalog;
import org.apache.camel.tooling.model.ComponentModel;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SecurityDataTest {

    private static final CamelCatalog CATALOG = new DefaultCamelCatalog();

    private final SecurityData data = new SecurityData();

    // a name that is not a scheme never matches the component of a route, so the scan never shows its advice
    @Test
    void curatedComponentsAreInTheCatalog() {
        assertThat(CATALOG.findComponentNames()).containsAll(data.getCuratedComponents());
        assertThat(data.getCuratedComponents()).doesNotHaveDuplicates();
    }

    @Test
    void curatedComponentsHaveTheirOwnAdviceAndRisk() {
        assertThat(data.getCuratedComponents()).allSatisfy(name -> {
            assertThat(data.getSecurityConsiderations(name)).isNotEqualTo(SecurityData.DEFAULT_CONSIDERATIONS);
            assertThat(data.getRiskLevel(name)).isIn("critical", "high", "medium", "low");
        });
    }

    @Test
    void componentsWithAMarkedOptionAreSensitive() {
        assertThat(data.isSecuritySensitive(CATALOG, "salesforce")).isTrue();
        assertThat(data.getSecurityOptions(CATALOG.componentModel("salesforce"))).containsEntry("clientSecret", "secret");
        // an unknown risk is not a low risk
        assertThat(data.getRiskLevel("salesforce")).isEqualTo("unrated");
        // an insecure flag counts as well as a secret
        assertThat(data.getSecurityOptions(CATALOG.componentModel("netty")))
                .containsEntry("transferExchange", "insecure:serialization");
    }

    @Test
    void componentsThatAreSensitiveByNatureStaySensitive() {
        for (String name : List.of("file", "ldap", "jdbc", "platform-http")) {
            assertThat(data.isSecuritySensitive(CATALOG, name)).as(name).isTrue();
        }
    }

    // the catalogs before 4.21, which a scan can load with camelVersion
    @Test
    void theSecretFlagAloneMarksAnOption() {
        ComponentModel model = new ComponentModel();
        ComponentModel.ComponentOptionModel token = new ComponentModel.ComponentOptionModel();
        token.setName("token");
        token.setSecret(true);
        model.addComponentOption(token);

        assertThat(data.getSecurityOptions(model)).containsExactly(Map.entry("token", "secret"));
    }

    @Test
    void otherComponentsAreNotSensitive() {
        assertThat(data.isSecuritySensitive(CATALOG, "bean")).isFalse();
        assertThat(data.isSecuritySensitive(CATALOG, "timer")).isFalse();
        assertThat(data.isSecuritySensitive(CATALOG, "no-such-component")).isFalse();
    }

    @Test
    void componentsResourceNamesTheDerivedComponents() throws Exception {
        JsonObject result = (JsonObject) Jsoner.deserialize(resources().securityComponents().text());

        JsonArray others = result.getCollection("otherComponents");
        assertThat(others).contains("salesforce", "aws2-ddb").doesNotContain("kafka", "file", "bean");
        assertThat(result.getInteger("totalComponents")).isEqualTo(data.getCuratedComponents().size() + others.size());
    }

    @Test
    void detailResourceListsTheMarkedOptions() throws Exception {
        JsonObject salesforce = (JsonObject) Jsoner.deserialize(resources().securityComponentDetail("salesforce").text());
        assertThat(salesforce.getBoolean("securitySensitive")).isTrue();
        assertThat((JsonObject) salesforce.get("securityOptions")).containsEntry("clientSecret", "secret");

        JsonObject bean = (JsonObject) Jsoner.deserialize(resources().securityComponentDetail("bean").text());
        assertThat(bean.getBoolean("securitySensitive")).isFalse();

        // the name of the technology is not the scheme: say so instead of calling it harmless
        JsonObject unknown = (JsonObject) Jsoner.deserialize(resources().securityComponentDetail("rabbitmq").text());
        assertThat(unknown.getString("message")).contains("no component 'rabbitmq'");
    }

    private SecurityResources resources() {
        SecurityResources answer = new SecurityResources();
        answer.securityData = data;
        return answer;
    }
}
