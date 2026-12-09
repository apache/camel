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
package org.apache.camel.support.http;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class HttpMethodRestrictHelperTest {

    @Test
    void wholeMethodNamesAreAllowed() {
        assertThat(HttpMethodRestrictHelper.isMethodAllowed("GET,POST", "GET")).isTrue();
        assertThat(HttpMethodRestrictHelper.isMethodAllowed("GET,POST", "POST")).isTrue();
        assertThat(HttpMethodRestrictHelper.isMethodAllowed("GET,POST", "PUT")).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = { "OST", "POS", "ET", "G", "GETPOST", "GET,POST", "" })
    void methodNameThatIsPartOfAnAllowedNameIsNotAllowed(String method) {
        assertThat(HttpMethodRestrictHelper.isMethodAllowed("GET,POST", method)).isFalse();
        assertThat(HttpMethodRestrictHelper.isListed("GET,POST", method)).isFalse();
    }

    @Test
    void entriesAreTrimmed() {
        assertThat(HttpMethodRestrictHelper.isMethodAllowed(" GET , POST ", "POST")).isTrue();
        assertThat(HttpMethodRestrictHelper.isMethodAllowed("GET,\tPOST", "POST")).isTrue();
        assertThat(HttpMethodRestrictHelper.isMethodAllowed("GET, , POST", "POST")).isTrue();
        assertThat(HttpMethodRestrictHelper.parse(" get , POST ,")).containsExactly("GET", "POST");
    }

    @Test
    void methodsAreComparedIgnoringCase() {
        assertThat(HttpMethodRestrictHelper.isMethodAllowed("post", "POST")).isTrue();
        assertThat(HttpMethodRestrictHelper.isMethodAllowed("POST", "post")).isTrue();
        assertThat(HttpMethodRestrictHelper.parse("get,GET,Post")).containsExactly("GET", "POST");
    }

    @Test
    void nonStandardMethodNamesAreKept() {
        assertThat(HttpMethodRestrictHelper.isMethodAllowed("GET,PROPFIND", "PROPFIND")).isTrue();
        assertThat(HttpMethodRestrictHelper.parse("GET,propfind")).containsExactly("GET", "PROPFIND");
    }

    @Test
    void unsetAllowsAllMethods() {
        assertThat(HttpMethodRestrictHelper.isMethodAllowed(null, "DELETE")).isTrue();
        assertThat(HttpMethodRestrictHelper.isAllMethods(null)).isTrue();
        assertThat(HttpMethodRestrictHelper.parse(null)).isNull();
        assertThat(HttpMethodRestrictHelper.isListed(null, "GET")).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = { "all", "ALL", " All ", "GET,all" })
    void allAllowsAllMethods(String restrict) {
        assertThat(HttpMethodRestrictHelper.isMethodAllowed(restrict, "DELETE")).isTrue();
        assertThat(HttpMethodRestrictHelper.isMethodAllowed(restrict, "PROPFIND")).isTrue();
        assertThat(HttpMethodRestrictHelper.isAllMethods(restrict)).isTrue();
        assertThat(HttpMethodRestrictHelper.parse(restrict)).isNull();
        assertThat(HttpMethodRestrictHelper.isListed(restrict, "OPTIONS")).isFalse();
    }

    @Test
    void listIsNotAllMethods() {
        assertThat(HttpMethodRestrictHelper.isAllMethods("GET,POST")).isFalse();
        assertThat(HttpMethodRestrictHelper.isAllMethods("GET,ALLOW")).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = { "", " ", "\t", ",", " , , ", ",,," })
    void blankValueIsInvalid(String restrict) {
        assertThatThrownBy(() -> HttpMethodRestrictHelper.validate(restrict))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("httpMethodRestrict")
                .hasMessageContaining("all");
        assertThat(HttpMethodRestrictHelper.isMethodAllowed(restrict, "GET")).isFalse();
    }

    @Test
    void listedIgnoresAll() {
        assertThat(HttpMethodRestrictHelper.isListed("GET,OPTIONS", "OPTIONS")).isTrue();
        assertThat(HttpMethodRestrictHelper.isListed("GET,options ", "OPTIONS")).isTrue();
        assertThat(HttpMethodRestrictHelper.isListed("GET", "OPTIONS")).isFalse();
    }
}
