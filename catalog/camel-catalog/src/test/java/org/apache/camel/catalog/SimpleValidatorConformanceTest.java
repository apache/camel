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
package org.apache.camel.catalog;

import java.io.InputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.graalvm.polyglot.Context;
import org.graalvm.polyglot.Source;
import org.graalvm.polyglot.Value;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The JS simple validator of the catalog, which editors and tools use without a JVM, must give the same answer as the
 * Java parser: every expression of simple-conformance.json, valid or refused, is checked with both (CAMEL-28480).
 * <p>
 * An entry is a mode (predicate or expression), the text, whether it is valid, and for a refused one, optionally, the
 * start of the message both give. A change to the Java parser, or to the JS validator, that the other does not follow
 * fails this test: add the expression to the file, with the answer the Java parser gives.
 */
public class SimpleValidatorConformanceTest {

    private static final CamelCatalog CATALOG = new DefaultCamelCatalog();
    private static Context js;
    private static Value validator;
    // where the JS validator was loaded from, to tell a stale copy from a fresh one when the test fails (CAMEL-28587)
    private static String validatorSource;

    @BeforeAll
    public static void loadValidator() throws Exception {
        js = Context.newBuilder("js").option("engine.WarnInterpreterOnly", "false").build();
        String resource = "org/apache/camel/catalog/simple/camel-simple-validator.js";
        URL url = SimpleValidatorConformanceTest.class.getClassLoader().getResource(resource);
        try (InputStream is = SimpleValidatorConformanceTest.class.getClassLoader().getResourceAsStream(resource)) {
            byte[] bytes = is.readAllBytes();
            String script = new String(bytes, StandardCharsets.UTF_8);
            validatorSource = url + ", " + bytes.length + " bytes, sha256 "
                              + HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes))
                              + ", has isNegation (CAMEL-28480) " + script.contains("isNegation");
            js.eval(Source.newBuilder("js", script, "camel-simple-validator.js").build());
        }
        validator = js.getBindings("js").getMember("CamelSimpleValidator");
    }

    @AfterAll
    public static void close() {
        if (js != null) {
            js.close();
        }
    }

    @Test
    public void testJsAndJavaGiveTheSameAnswer() throws Exception {
        JsonNode entries;
        try (InputStream is = getClass().getClassLoader().getResourceAsStream("simple-conformance.json")) {
            entries = new ObjectMapper().readTree(is);
        }
        List<String> differences = new ArrayList<>();
        for (JsonNode entry : entries) {
            String mode = entry.get("mode").asText();
            String text = entry.get("text").asText();
            boolean valid = entry.get("valid").asBoolean();
            String message = entry.has("message") ? entry.get("message").asText() : null;

            LanguageValidationResult java = "predicate".equals(mode)
                    ? CATALOG.validateLanguagePredicate(null, "simple", text)
                    : CATALOG.validateLanguageExpression(null, "simple", text);
            if (java.isSuccess() != valid) {
                differences.add("Java " + (java.isSuccess() ? "accepts" : "refuses") + " " + mode + " " + text
                                + (java.isSuccess() ? "" : ": " + java.getError()));
            } else if (message != null && !String.valueOf(java.getError()).contains(message)) {
                differences.add("Java refuses " + mode + " " + text + " without saying: " + message + "; it says: "
                                + java.getError());
            }

            Value result = validator.invokeMember("validate", text, mode);
            boolean jsValid = result.getMember("valid").asBoolean();
            StringBuilder jsErrors = new StringBuilder();
            Value diagnostics = result.getMember("diagnostics");
            for (long i = 0; i < diagnostics.getArraySize(); i++) {
                Value d = diagnostics.getArrayElement(i);
                if ("error".equals(d.getMember("severity").asString())) {
                    jsErrors.append(d.getMember("message").asString()).append("; ");
                }
            }
            if (jsValid != valid) {
                differences.add("JS " + (jsValid ? "accepts" : "refuses") + " " + mode + " " + text
                                + (jsValid ? "" : ": " + jsErrors));
            } else if (message != null && !jsErrors.toString().contains(message)) {
                differences.add("JS refuses " + mode + " " + text + " without saying: " + message + "; it says: "
                                + jsErrors);
            }
        }
        assertTrue(differences.isEmpty(), () -> entries.size() + " expressions, " + differences.size()
                                                + " where the answer is not the one in simple-conformance.json:\n"
                                                + String.join("\n", differences)
                                                + "\nJS validator loaded from " + validatorSource
                                                + "\n" + probes());
    }

    /**
     * What the JS engine gives for the small steps behind the 'not' and 'in' checks, to find the first value that is
     * not the same on a platform where the test fails (CAMEL-28587). Only used to build the failure message.
     */
    private static String probes() {
        StringBuilder sb = new StringBuilder("Platform: ").append(System.getProperty("os.arch")).append(", ")
                .append(System.getProperty("java.vm.name")).append(" ").append(System.getProperty("java.version"))
                .append(", ").append(js.getEngine().getImplementationName()).append(" ")
                .append(js.getEngine().getVersion());
        String[] snippets = {
                "['not' === 'not', 'not (a)'.startsWith('not '), /\\s/.test(' '), typeof isNegation]",
                "isNegation({ type: 'operator', value: 'not' })",
                // a let boolean set inside a loop, as unquoted in checkList and negated in checkOperands
                "(function () { let u = false; for (let i = 0; i < 2; i++) { if (i === 1) u = true; } return u; })()",
                // the unquoted words of a list are refused: one diagnostic is expected
                "(function () { const d = []; checkList('(DK, SE)', 0, 0, d); return d; })()",
                "Object.entries(CamelSimpleValidator.getOperators()).filter(([, o]) => o.kind === 'binary' || o.kind === 'logical')"
                                                                                               + ".map(([s]) => s).sort((a, b) => b.length - a.length)",
                "CamelSimpleValidator.tokenize(\"not (${header.a} == 'x')\")",
                "CamelSimpleValidator.validate(\"not (${header.a} == 'x')\", 'predicate')" };
        for (String snippet : snippets) {
            sb.append("\nJS probe ").append(snippet).append(" => ");
            try {
                sb.append(js.eval("js", "JSON.stringify(" + snippet + ")").asString());
            } catch (Exception e) {
                sb.append(e);
            }
        }
        return sb.toString();
    }
}
