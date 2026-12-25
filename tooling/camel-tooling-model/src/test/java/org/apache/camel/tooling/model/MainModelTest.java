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
package org.apache.camel.tooling.model;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

class MainModelTest {

    @Test
    void testNestedGroup() {
        MainModel model = new MainModel();
        // the nested group is after its parent group, as in the camel-main metadata
        MainModel.MainGroupModel security = new MainModel.MainGroupModel("camel.security", "Security", null);
        MainModel.MainGroupModel jasypt = new MainModel.MainGroupModel("camel.security.jasypt", "Jasypt", null);
        MainModel.MainGroupModel otel = new MainModel.MainGroupModel("camel.opentelemetry", "Otel", null);
        MainModel.MainGroupModel otel2 = new MainModel.MainGroupModel("camel.opentelemetry2", "Otel 2", null);
        model.addGroup(security);
        model.addGroup(jasypt);
        model.addGroup(otel);
        model.addGroup(otel2);
        model.addOption(option("camel.security.policy"));
        model.addOption(option("camel.security.jasypt.password"));
        model.addOption(option("camel.security.jasypt.earlyDecryptionEnabled"));
        model.addOption(option("camel.opentelemetry.enabled"));
        model.addOption(option("camel.opentelemetry2.enabled"));

        assertSame(jasypt, model.findGroup("camel.security.jasypt.password"));
        assertSame(jasypt, model.findGroup("camel.security.jasypt.early-decryption-enabled"));
        assertSame(jasypt, model.findGroup("CAMEL.SECURITY.JASYPT.PASSWORD"));
        assertSame(security, model.findGroup("camel.security.policy"));
        assertSame(security, model.findGroup("camel.security.jasyptfoo"));
        assertSame(otel2, model.findGroup("camel.opentelemetry2.enabled"));
        assertNull(model.findGroup("camel.securityfoo.policy"));
        assertNull(model.findGroup(null));

        assertEquals(1, model.getGroupOptions(security).size());
        assertEquals("camel.security.policy", model.getGroupOptions(security).get(0).getName());
        assertEquals(2, model.getGroupOptions(jasypt).size());
        assertEquals(1, model.getGroupOptions(otel).size());
        assertEquals(1, model.getGroupOptions(otel2).size());
    }

    private static MainModel.MainOptionModel option(String name) {
        MainModel.MainOptionModel answer = new MainModel.MainOptionModel();
        answer.setName(name);
        return answer;
    }
}
