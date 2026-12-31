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

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import jakarta.interceptor.InvocationContext;

import io.quarkiverse.mcp.server.McpConnection;
import io.quarkiverse.mcp.server.ToolCallException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The access level the eval tool needs for each expression language, enforced by {@link McpSecurityInterceptor} when
 * the security layer is enabled. Below the admin access level the tool accepts only the data-navigation languages
 * (simple, jsonpath, jq, xpath) and the default when none is given; every other language (groovy, java, bean, python3,
 * and so on) needs the admin access level.
 * <p>
 * The interceptor decision is exercised on its own: {@code proceed()} records the pass and returns a sentinel instead
 * of evaluating the expression, so the test needs no running integration and no language component. The evaluation of
 * the data-navigation languages is covered by {@code AuthoringToolsTest}.
 */
class McpEvalLanguageAccessLevelTest {

    private static final String PROCEEDED = "proceeded";

    @Test
    void codeRunningLanguageNeedsAdminAtReadOnly() throws Exception {
        assertThatThrownBy(() -> eval("read-only", "groovy"))
                .isInstanceOf(ToolCallException.class)
                .hasMessageContaining("groovy")
                .hasMessageContaining("admin");
    }

    @Test
    void codeRunningLanguageNeedsAdminAtReadWrite() throws Exception {
        assertThatThrownBy(() -> eval("read-write", "groovy"))
                .isInstanceOf(ToolCallException.class)
                .hasMessageContaining("admin");
    }

    @Test
    void beanLanguageNeedsAdminAtReadOnly() throws Exception {
        // bean is not in the allow-list, so it is refused even though it is not in the old code-language deny-list
        assertThatThrownBy(() -> eval("read-only", "bean"))
                .isInstanceOf(ToolCallException.class)
                .hasMessageContaining("bean")
                .hasMessageContaining("admin");
    }

    @Test
    void python3LanguageNeedsAdminAtReadOnly() throws Exception {
        assertThatThrownBy(() -> eval("read-only", "python3"))
                .isInstanceOf(ToolCallException.class)
                .hasMessageContaining("python3")
                .hasMessageContaining("admin");
    }

    @Test
    void theLanguageMatchIgnoresCaseAndSurroundingSpace() throws Exception {
        assertThatThrownBy(() -> eval("read-only", "  Groovy  "))
                .isInstanceOf(ToolCallException.class)
                .hasMessageContaining("admin");
    }

    @Test
    void codeRunningLanguageIsAllowedAtAdmin() throws Exception {
        assertThat(eval("admin", "groovy")).isEqualTo(PROCEEDED);
    }

    @Test
    void dataNavigationLanguageIsAllowedAtReadOnly() throws Exception {
        assertThat(eval("read-only", "jsonpath")).isEqualTo(PROCEEDED);
    }

    @Test
    void theDefaultLanguageIsAllowedAtReadOnly() throws Exception {
        assertThat(eval("read-only", null)).isEqualTo(PROCEEDED);
    }

    /**
     * Runs the real {@code camel_eval_expression} tool method through the security interceptor at the given access
     * level with the given language. Returns the sentinel when the call is allowed, or throws what the interceptor
     * throws when it is refused.
     */
    private static Object eval(String accessLevel, String language) throws Exception {
        McpSecurityConfig config = new McpSecurityConfig();
        config.enabled = true;
        config.accessLevel = accessLevel;
        config.redactionEnabled = false;
        config.redactionPatterns = Optional.empty();
        config.maxArgumentLength = McpSecurityConfig.DEFAULT_MAX_ARGUMENT_LENGTH;
        McpSecurityInterceptor interceptor = new McpSecurityInterceptor();
        interceptor.config = config;
        interceptor.auditLogger = new McpAuditLogger();
        McpSecretRedactor redactor = new McpSecretRedactor();
        redactor.config = config;
        interceptor.redactor = redactor;

        Method method = AuthoringTools.class.getMethod("camel_eval_expression", McpConnection.class, String.class,
                String.class, String.class, String.class, Object.class, Object.class, Boolean.class, String.class,
                Object.class);
        // connection, expression, language, body, name, headers, variables, predicate, resultType, options
        Object[] params = { null, "${body}", language, null, null, null, null, null, null, null };
        return interceptor.intercept(new Invocation(method, params));
    }

    /** The invocation of one tool method whose {@code proceed()} records the pass instead of evaluating. */
    private static final class Invocation implements InvocationContext {
        private final Method method;
        private Object[] parameters;
        private final Map<String, Object> contextData = new HashMap<>();

        Invocation(Method method, Object[] parameters) {
            this.method = method;
            this.parameters = parameters;
        }

        @Override
        public Object getTarget() {
            return null;
        }

        @Override
        public Object getTimer() {
            return null;
        }

        @Override
        public Method getMethod() {
            return method;
        }

        @Override
        public Constructor<?> getConstructor() {
            return null;
        }

        @Override
        public Object[] getParameters() {
            return parameters;
        }

        @Override
        public void setParameters(Object[] params) {
            this.parameters = params;
        }

        @Override
        public Map<String, Object> getContextData() {
            return contextData;
        }

        @Override
        public Object proceed() {
            return PROCEEDED;
        }
    }
}
