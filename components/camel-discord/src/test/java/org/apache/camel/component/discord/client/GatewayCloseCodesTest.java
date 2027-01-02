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
package org.apache.camel.component.discord.client;

import org.apache.camel.component.discord.client.GatewayCloseCodes.Action;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class GatewayCloseCodesTest {

    @ParameterizedTest
    @ValueSource(ints = { 4004, 4010, 4011, 4012, 4013, 4014 })
    void codesThatNeedTheOperatorAreFatal(int code) {
        assertThat(GatewayCloseCodes.actionFor(code)).isEqualTo(Action.FATAL);
    }

    @ParameterizedTest
    @ValueSource(ints = { 4003, 4007, 4009 })
    void codesThatEndTheSessionNeedANewIdentify(int code) {
        assertThat(GatewayCloseCodes.actionFor(code)).isEqualTo(Action.IDENTIFY);
    }

    @ParameterizedTest
    @ValueSource(ints = { -1, 1000, 1001, 1006, 4000, 4001, 4002, 4005, 4008, 4999 })
    void otherCodesResume(int code) {
        assertThat(GatewayCloseCodes.actionFor(code)).isEqualTo(Action.RESUME);
    }

    @Test
    void describesAMissingIntent() {
        assertThat(GatewayCloseCodes.describe(4014))
                .isEqualTo("Message Content intent is not enabled for this bot in the developer portal");
    }

    @Test
    void describesARejectedToken() {
        assertThat(GatewayCloseCodes.describe(4004)).isEqualTo("Discord rejected the bot token");
    }

    @Test
    void describesAnyOtherCode() {
        assertThat(GatewayCloseCodes.describe(4999)).contains("4999");
        assertThat(GatewayCloseCodes.describe(-1)).isNotBlank().doesNotContain("-1");
    }
}
