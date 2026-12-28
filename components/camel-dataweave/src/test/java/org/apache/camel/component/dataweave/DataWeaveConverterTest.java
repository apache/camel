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
package org.apache.camel.component.dataweave;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit tests for the DataSonnet produced by {@link DataWeaveConverter}. The produced DataSonnet is executed against the
 * output of DataWeave by the DataWeave corpus test of camel-datasonnet.
 */
class DataWeaveConverterTest {

    private static final String DW_IMPORT = "local dw = (import 'camel-dataweave.libsonnet') + { cml:: cml };\n";

    private DataWeaveConverter converter;

    @BeforeEach
    void setUp() {
        converter = new DataWeaveConverter();
    }

    // Converts an expression that needs no library, or asserts the library import and returns what follows it
    private String expr(String dataWeave) {
        String result = converter.convertExpression(dataWeave);
        if (converter.needsDataWeaveLib()) {
            assertTrue(result.startsWith(DW_IMPORT), result);
            return result.substring(DW_IMPORT.length());
        }
        return result;
    }

    // -- Header

    @Test
    void testHeader() {
        String result = converter.convert("""
                %dw 2.0
                input payload application/xml
                output application/json
                ---
                { a: 1 }
                """);
        // an XML input is written as DataWeave writes it (dw.output)
        assertEquals("/** DataSonnet\nversion=2.0\noutput application/json\ninput payload application/xml\n*/\n" + DW_IMPORT
                     + "dw.output({\n  a: 1\n}, body)",
                result);
        assertTrue(converter.needsDataWeaveLib());
        assertEquals(0, converter.getTodoCount());
    }

    @Test
    void testOutputMediaTypes() {
        assertTrue(converter.convert("%dw 2.0\noutput application/java\n---\n1").contains("output application/x-java-object"));
        assertTrue(converter.convert("%dw 2.0\noutput json\n---\n1").contains("output application/json"));
    }

    @Test
    void testSkipNullOn() {
        String result = converter.convert("%dw 2.0\noutput application/json skipNullOn=\"everywhere\", indent=false\n---\n1");
        assertTrue(result.endsWith("dw.output(dw.skipNulls(1, \"everywhere\"), body)"), result);
        assertEquals(0, converter.getTodoCount());
    }

    @Test
    void testUnsupportedWriterPropertyAndModule() {
        String result = converter.convert("%dw 2.0\nimport modules::MyLib\noutput application/csv header=false\n---\npayload");
        assertEquals(2, converter.getTodoCount());
        assertTrue(result.contains("/* TODO: manual conversion needed -- import of module: modules::MyLib */\n"), result);
        assertTrue(result.contains("/* TODO: manual conversion needed -- writer property: header=false */\nbody"), result);
    }

    @Test
    void testKnownModuleImport() {
        converter.convert("%dw 2.0\nimport * from dw::core::Strings\n---\ncamelize(payload.a)");
        assertEquals(0, converter.getTodoCount());
    }

    // -- Selectors

    @Test
    void testSelectors() {
        assertEquals("body", expr("payload"));
        assertEquals("dw.sel(body, \"name\")", expr("payload.name"));
        assertEquals("dw.path(body, [\"customer\", \"name\"])", expr("payload.customer.name"));
        assertEquals("dw.sel(body, \"first-name\")", expr("payload.'first-name'"));
        assertEquals("dw.sel(dw.idx(dw.selRaw(body, \"items\"), 0), \"sku\")", expr("payload.items[0].sku"));
        assertEquals("dw.idx(body, \"customer\")", expr("payload[\"customer\"]"));
        assertEquals("dw.slice(dw.selRaw(body, \"items\"), -1, 0)", expr("payload.items[-1 to 0]"));
        assertEquals("dw.attr(dw.selRaw(body, \"order\"), \"id\")", expr("payload.order.@id"));
        assertEquals("dw.multi(body, \"item\")", expr("payload.*item"));
        assertEquals("dw.desc(body, \"sku\")", expr("payload..sku"));
        assertEquals("dw.has(body, \"a\")", expr("payload.a?"));
        assertEquals("dw.filter(dw.sel(body, \"items\"), function(item, index) dw.gt(dw.sel(item, \"qty\"), 1))",
                expr("payload.items[?($.qty > 1)]"));
        assertEquals(0, converter.getTodoCount());
    }

    @Test
    void testVariablesAndAttributes() {
        assertEquals("cml.variable(\"orderId\")", expr("vars.orderId"));
        assertEquals("cml.variable(\"orderId\")", expr("vars[\"orderId\"]"));
        assertEquals("dw.sel(cml.variable(\"cfg\"), \"x\")", expr("vars.cfg.x"));
        assertEquals("cml.header(\"x-id\")", expr("attributes.headers.'x-id'"));
        assertEquals("cml.header(\"x-id\")", expr("attributes.headers[\"x-id\"]"));
        assertEquals("cml.header(\"page\")", expr("attributes.queryParams.page"));
        assertEquals("cml.header(\"id\")", expr("attributes.uriParams.id"));
        assertEquals("cml.header(\"CamelHttpMethod\")", expr("attributes.method"));
        assertEquals(0, converter.getTodoCount());
    }

    @ParameterizedTest
    @ValueSource(strings = { "vars", "attributes.headers", "attributes.foo", "foo", "bar(1)", "upper(1, 2)", "$" })
    void testUnknownIsTodo(String dataWeave) {
        String result = converter.convertExpression(dataWeave);
        assertEquals(1, converter.getTodoCount(), result);
        assertTrue(result.contains("TODO"), result);
    }

    @Test
    void testDatePart() {
        assertEquals("cml.datePart(cml.parseDateTime(dw.required(dw.sel(body, \"date\")), null, \"Date\"), \"year\")",
                expr("(payload.date as Date).year"));
    }

    // -- Operators

    @Test
    void testOperators() {
        assertEquals("dw.concat([\"a\", dw.sel(body, \"b\")])", expr("\"a\" ++ payload.b"));
        assertEquals("dw.plus(1, dw.multiply(2, 3))", expr("1 + 2 * 3"));
        assertEquals("dw.minus(1, (dw.minus(2, 3)))", expr("1 - (2 - 3)"));
        assertEquals("dw.concat([\"a\", 1, 2])", expr("\"a\" ++ 1 ++ 2"));
        assertEquals("dw.multiply((dw.plus(1, 2)), 3)", expr("(1 + 2) * 3"));
        assertEquals("true && (false || true)", expr("true and (false or true)"));
        assertEquals("!true", expr("not true"));
        assertEquals("dw.default(dw.sel(body, \"a\"), \"x\")", expr("payload.a default \"x\""));
        assertEquals("dw.similar(\"1\", 1)", expr("\"1\" ~= 1"));
        assertEquals("dw.minus(body, \"password\")", expr("payload - \"password\""));
        assertEquals("dw.removeAll(body, [\"a\", \"b\"])", expr("payload -- [\"a\", \"b\"]"));
        assertEquals("dw.range(1, 3)", expr("1 to 3"));
        assertEquals("if true then 1 else 2", expr("if (true) 1 else 2"));
        assertEquals("if true then 2 else 1", expr("unless (true) 1 else 2"));
        assertEquals("if true then 2 else 1", expr("unless (true) 1 otherwise 2"));
    }

    @Test
    void testPrecedenceOfMinusAndNot() {
        assertEquals("dw.negate(dw.plus(dw.sel(body, \"a\"), 3))", expr("-payload.a + 3"));
        assertEquals("dw.plus(-5, 3)", expr("-5 + 3"));
        assertEquals("dw.minus(2, 1)", expr("2 -1"));
        assertEquals("!(true && false)", expr("not true and false"));
        assertEquals("(!true) && false", expr("!true and false"));
        assertEquals("(!true) == false", expr("!true == false"));
        assertThrows(DataWeaveConversionException.class, () -> converter.convertExpression("- * 5"));
    }

    @Test
    void testLargeNumbers() {
        assertEquals("9007199254740991", expr("9007199254740991"));
        assertEquals("cml.toDecimal(\"12345678901234567\")", expr("12345678901234567"));
        assertEquals("cml.toDecimal(\"-12345678901234567\")", expr("-12345678901234567"));
        assertEquals("51.50735091234567", expr("51.50735091234567"));
    }

    @Test
    void testNullInDefault() {
        // a default catches the failure of its left side on null
        assertEquals("dw.default((dw.opt.plus(dw.sel(body, \"a\"), 1)), 5)", expr("(payload.a + 1) default 5"));
        assertEquals(
                "dw.default(dw.opt.interpolate([\"x\", dw.sel(body, \"a\")]), dw.interpolate([\"y\", dw.sel(body, \"b\")]))",
                expr("\"x$(payload.a)\" default \"y$(payload.b)\""));
        assertEquals("dw.default(cml.toDecimal(dw.sel(body, \"a\")), 0)", expr("payload.a as Number default 0"));
        assertEquals("cml.toDecimal(dw.required(dw.sel(body, \"a\")))", expr("payload.a as Number"));
        // but not in a function that is called for each item
        assertEquals("dw.default((dw.map(body, function(i, _1) dw.concat([i, \"x\"]))), [])",
                expr("(payload map ((i) -> i ++ \"x\")) default []"));
        assertEquals(
                "dw.default(dw.map(dw.opt.concat([dw.sel(body, \"a\"), [1]]), function(item, index) dw.concat([item, 1])), [])",
                expr("payload.a ++ [1] map ($ ++ 1) default []").replace("(dw.concat([item, 1]))", "dw.concat([item, 1])"));
        assertEquals("dw.default(dw.opt.and(dw.sel(body, \"a\"), dw.opt.not(dw.sel(body, \"b\"))), true)",
                expr("payload.a and !payload.b default true"));
        assertEquals("dw.sel(body, \"a\") && (!dw.sel(body, \"b\"))", expr("payload.a and !payload.b"));
        // f(x == 1) would be a named argument
        assertEquals("dw.default(dw.sel(body, \"a\"), (1 == 1))", expr("payload.a default 1 == 1"));
        // nor in a function of the script
        assertEquals("local trim(x) = 1;\ndw.default(trim(dw.concat([dw.sel(body, \"a\"), \"x\"])), 2)",
                expr("do { fun trim(x) = 1 --- trim(payload.a ++ \"x\") default 2 }").strip());
    }

    @Test
    void testDateComparison() {
        assertEquals("cml.dateKey(\"2020-01-31\") < cml.dateKey(cml.now())", expr("|2020-01-31| < now()"));
        assertEquals("cml.dateKey(cml.dateAdd(\"2020-01-31\", \"P1D\")) == cml.dateKey(dw.sel(body, \"a\"))",
                expr("|2020-01-31| + |P1D| == payload.a"));
        assertEquals("(\"2020-01-31\") == null", expr("|2020-01-31| == null"));
        assertEquals("dw.orderBy(body, function(item, index) cml.dateKey(cml.parseDateTime(dw.required(dw.sel(item, \"d\")), "
                     + "null, \"DateTime\")))",
                expr("payload orderBy ($.d as DateTime)"));
        assertEquals("dw.maxBy([\"2020-01-31\", \"2020-02-01\"], cml.dateKey)", expr("max([|2020-01-31|, |2020-02-01|])"));
        assertEquals(0, converter.getTodoCount());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "p(\"secure::db.user\")", "p(\"secure::\" ++ payload.name)", "p(\"secure::$(payload.name)\")",
            "|2020-01-31| == \"2020-01-31\"", "|2020-01-31| - |2020-01-01|", "now() - payload.age" })
    void testDifferentResultIsTodo(String dataWeave) {
        String result = converter.convertExpression(dataWeave);
        assertEquals(1, converter.getTodoCount(), result);
    }

    @Test
    void testModule() {
        Map<String, String> modules = Map.of(
                "modules::Text", """
                        %dw 2.0
                        import suffix from modules::Other
                        fun shout(text: String) = text ++ suffix
                        fun unused(x) = x update { case .a -> 1 }
                        """,
                "modules::Other", """
                        %dw 2.0
                        var suffix = "!"
                        """);
        converter.setModuleLoader(modules::get);
        String result = converter.convert("""
                %dw 2.0
                import shout from modules::Text
                ---
                shout(payload.name)
                """);
        assertEquals(DW_IMPORT + """
                local modules_Other = (
                  local suffix = "!";
                  { suffix:: suffix }
                );
                local modules_Text = (
                  local shout(text) = dw.typed(text, "String", function(text) dw.concat([text, modules_Other.suffix]));
                  { shout:: shout }
                );
                modules_Text.shout(dw.sel(body, "name"))""", result);
        assertEquals(List.of(), converter.getTodos());
        assertEquals("modules/Text.dwl", DataWeaveConverter.modulePath("modules::Text"));
    }

    @Test
    void testModuleTodos() {
        converter.setModuleLoader(Map.of("modules::Text", "%dw 2.0\nfun f(x) = payload.a ++ vars.b ++ x")::get);
        converter.convert("%dw 2.0\nimport cut from modules::Missing\nimport g from modules::Text\n---\ncut(1)");
        assertEquals(List.of("import of module: modules::Missing", "import of an unknown name: modules::Text::g",
                "unknown function: cut"), converter.getTodos());

        // a module cannot read the message
        converter.convertExpression("modules::Text::f(1)");
        assertEquals(2, converter.getTodoCount(), converter.getTodos().toString());
    }

    @Test
    void testInvalidModule() {
        Map<String, String> modules = Map.of(
                "A", "%dw 2.0\nimport b from B\nfun a() = b()", "B", "%dw 2.0\nimport a from A\nfun b() = a()",
                "C", "%dw 2.0\nfun c( = 1");
        converter.setModuleLoader(modules::get);
        String message = assertThrows(DataWeaveConversionException.class,
                () -> converter.convert("%dw 2.0\nimport a from A\n---\na()")).getMessage();
        assertTrue(message.contains("imports itself"), message);
        message = assertThrows(DataWeaveConversionException.class,
                () -> converter.convert("%dw 2.0\nimport c from C\n---\nc()")).getMessage();
        assertTrue(message.startsWith("DataWeave module C: DataWeave parse error at 2:8"), message);
    }

    @Test
    void testMuleErrorAndCorrelationId() {
        assertEquals("cml.correlationId()", expr("correlationId"));
        assertEquals("cml.errorDescription()", expr("error.description"));
        assertEquals("cml.errorDescription()", expr("error[\"description\"]"));
        assertEquals("dw.concat([cml.errorType(\"namespace\"), \":\", cml.errorType(\"identifier\")])",
                expr("error.errorType.namespace ++ \":\" ++ error.errorType.identifier"));
        assertEquals("(cml.errorDescription() != null)", expr("error.description?"));
        // a variable or parameter of the script with such a name
        assertEquals("local correlationId = 1;\ncorrelationId", expr("do { var correlationId = 1 --- correlationId }").strip());
        assertEquals("dw.map(body, function(error_, _1) dw.sel(error_, \"description\"))",
                expr("payload map ((error) -> error.description)"));
        assertEquals("dw.sel(body, \"correlationId\")", expr("payload.correlationId"));
    }

    @Test
    void testMuleErrorTodos() {
        for (String script : List.of("error", "error.message", "error.errorType", "error.errorType.parentErrorType",
                "error.message.payload", "error.cause", "error == null")) {
            converter.convertExpression(script);
            assertEquals(1, converter.getTodoCount(), script + ": " + converter.getTodos());
        }
        // a module has no access to the message
        converter.setModuleLoader(Map.of("modules::A", "%dw 2.0\nfun f() = correlationId\nfun g() = error.description")::get);
        converter.convertExpression("[modules::A::f(), modules::A::g()]");
        assertEquals(2, converter.getTodoCount(), converter.getTodos().toString());
    }

    @Test
    void testConditionalItems() {
        assertEquals("([1] + (if true then [2] else []) + [3])", expr("[1, (2) if (true), 3]").replace("(true)", "true"));
        assertEquals("(if true then [1] else [])", expr("[(1) if true]"));
        assertThrows(DataWeaveConversionException.class, () -> converter.convertExpression("[1 if (true)]"));
    }

    @Test
    void testRegularExpressionValues() {
        assertEquals("local r = dw.regexValue(\"a+\");\ndw.replaceAny(ds.replace, dw.sel(body, \"t\"), r, \"b\")",
                expr("do { var r = /a+/ --- payload.t replace r with \"b\" }"));
        // no regular expression in the script: it is a string
        assertEquals("local r = \"a\";\ndw.replace(dw.sel(body, \"t\"), r, \"b\")",
                expr("do { var r = \"a\" --- payload.t replace r with \"b\" }"));
    }

    @Test
    void testTimeZone() {
        assertEquals("cml.dateShift(cml.now(), \"Europe/Paris\")", expr("now() >> \"Europe/Paris\""));
        assertEquals("cml.dateAddInZone((cml.dateShift(cml.now(), \"Europe/Paris\")), \"P1D\", \"Europe/Paris\")",
                expr("(now() >> \"Europe/Paris\") + |P1D|"));
        assertEquals("cml.dateAdd((cml.dateShift(cml.now(), \"-03:00\")), \"P1D\")", expr("(now() >> \"-03:00\") + |P1D|"));
    }

    @Test
    void testDateArithmetic() {
        assertEquals("cml.dateAdd(\"2020-01-31\", \"P1D\")", expr("|2020-01-31| + |P1D|"));
        assertEquals("cml.dateAdd(\"2020-01-31\", \"-P1M\")", expr("|2020-01-31| - |P1M|"));
    }

    @Test
    void testCoercions() {
        assertEquals("cml.toDecimal(\"1\")", expr("\"1\" as Number"));
        assertEquals("dw.toString(1)", expr("1 as String"));
        assertEquals("cml.formatNumber(1, \"#.00\")", expr("1 as String {format: \"#.00\"}"));
        assertEquals("cml.formatNumberLocale(1, \"#.00\", \"de\")", expr("1 as String {format: \"#.00\", locale: \"de\"}"));
        // a date coerced with a format is written in that format, and is an ISO-8601 date otherwise
        assertEquals("cml.formatDate(cml.parseDateTime(\"01/31/2020\", \"MM/dd/yyyy\", \"Date\"), \"MM/dd/yyyy\")",
                expr("\"01/31/2020\" as Date {format: \"MM/dd/yyyy\"}"));
        assertEquals("cml.formatDate(cml.parseDateTime(\"01/31/2020\", \"MM/dd/yyyy\", \"Date\"), \"yyyy-MM-dd\")",
                expr("\"01/31/2020\" as Date {format: \"MM/dd/yyyy\"} as String {format: \"yyyy-MM-dd\"}"));
        assertEquals("cml.toBoolean(\"true\")", expr("\"true\" as Boolean"));
        assertEquals("dw.isString(1)", expr("1 is String"));
        assertEquals(0, converter.getTodoCount());
        expr("1 as Foo");
        assertEquals(1, converter.getTodoCount());
    }

    // -- Strings

    @Test
    void testStrings() {
        assertEquals("\"say \\\"hi\\\"\"", expr("\"say \\\"hi\\\"\""));
        assertEquals("\"it's \\\"x\\\"\"", expr("'it\\'s \"x\"'"));
        assertEquals("dw.interpolate([\"Hello \", dw.sel(body, \"name\"), \"!\"])", expr("\"Hello $(payload.name)!\""));
        assertEquals("\"$ 5\"", expr("\"\\$ 5\""));
        assertEquals("dw.map([1, 2], function(item, index) dw.interpolate([\"v\", item]))", expr("[1, 2] map \"v$\""));
    }

    @Test
    void testRegularExpressions() {
        assertEquals("dw.replaceRegex(ds.replace, \"a  b\", \"\\\\s+\", \"_\")", expr("\"a  b\" replace /\\s+/ with \"_\""));
        assertEquals("dw.replace(\"a.b\", \".\", \"_\")", expr("\"a.b\" replace \".\" with \"_\""));
        assertEquals("dw.containsMatch(\"abc\", ds.scan, \"b+\")", expr("\"abc\" contains /b+/"));
        assertEquals("dw.splitByMatch(\"a1b\", ds.splitBy, \"[0-9]\")", expr("\"a1b\" splitBy /[0-9]/"));
        assertEquals("dw.regex(ds.matches, \"abc\", \"a.c\", false)", expr("\"abc\" matches /a.c/"));
    }

    // -- Functions

    @Test
    void testCoreFunctions() {
        assertEquals("dw.upper(dw.sel(body, \"a\"))", expr("upper(payload.a)"));
        assertEquals("dw.sizeOf(body)", expr("sizeOf(payload)"));
        assertEquals("dw.nullSafe(ds.strings.camelize, \"a_b\")", expr("camelize(\"a_b\")"));
        assertEquals("dw.nullSafe(ds.strings.capitalize, \"a_b\")", expr("Strings::capitalize(\"a_b\")"));
        assertEquals("dw.leftPad(\"a\", 3, \" \")", expr("leftPad(\"a\", 3, \" \")"));
        assertEquals("dw.mod(10, 3)", expr("10 mod 3"));
        assertEquals("cml.uuid()", expr("uuid()"));
        assertEquals("ds.write(body, \"application/xml\")", expr("write(payload, \"application/xml\")"));
        assertEquals("error \"bad\"", expr("fail(\"bad\")"));
        assertEquals("body", expr("log(payload)"));
        assertEquals(0, converter.getTodoCount());
    }

    @Test
    void testLambdas() {
        // DataWeave passes the index too: a lambda is given the parameters it does not declare
        assertEquals("dw.map(body, function(item, _1) dw.sel(item, \"name\"))", expr("payload map (item) -> item.name"));
        assertEquals("dw.map(body, function(i, idx) idx)", expr("payload map ((i, idx) -> idx)"));
        assertEquals("dw.mapObject(body, function(v, k, _2) {\n  [dw.key(k)]: v\n})",
                expr("payload mapObject (v, k) -> { (k): v }"));
        assertEquals("dw.map(body, function(item, index) {\n  line: index,\n  name: dw.sel(item, \"name\")\n})",
                expr("payload map { line: $$, name: $.name }"));
        assertEquals("dw.orderBy(body, function(item, index) dw.negate(dw.sel(item, \"price\")))",
                expr("payload orderBy -$.price"));
        assertEquals("dw.pluck(body, function(value, key, index) key)", expr("payload pluck $$"));
        assertEquals("dw.pipe(body, function(value) dw.sizeOf(value))", expr("payload then sizeOf($)"));
        assertEquals(0, converter.getTodoCount());
    }

    @Test
    void testReduce() {
        assertEquals("dw.reduce(body, function(item, acc) dw.plus(acc, item), 0)",
                expr("payload reduce ((item, acc = 0) -> acc + item)"));
        assertEquals("dw.reduce1(body, function(item, acc) dw.plus(acc, item))",
                expr("payload reduce ((item, acc) -> acc + item)"));
        assertEquals("dw.reduce1(body, function(item, acc) (dw.plus(acc, item)))", expr("payload reduce ($$ + $)"));
    }

    @Test
    void testImplicitLambdaDoesNotHideVariables() {
        // the inner $ is the line and the outer item stays visible
        assertEquals("dw.map(body, function(item, _1) dw.map(dw.sel(item, \"lines\"), "
                     + "function(item2, index) (dw.concat([dw.sel(item2, \"n\"), dw.sel(item, \"id\")]))))",
                expr("payload map (item) -> item.lines map ($.n ++ item.id)"));
    }

    @Test
    void testFunctionReferenceArguments() {
        String result = expr("do {\n  fun name(x) = x.name\n  ---\n  payload map name\n}");
        assertTrue(result.endsWith("dw.map(body, function(item, index) name(item))"), result);
        assertEquals("function(f) dw.map(body, dw.fn(f))", expr("(f) -> payload map f"));
    }

    @Test
    void testLambdaWithTooManyParametersIsTodo() {
        expr("payload map (a, b, c) -> a");
        assertEquals(1, converter.getTodoCount());
    }

    // -- Objects

    @Test
    void testObjects() {
        assertEquals("{\n  a: 1,\n  \"first-name\": 2,\n  \"if\": 3\n}", expr("{ a: 1, 'first-name': 2, if: 3 }"));
        assertEquals("{\n  [dw.key(dw.sel(body, \"k\"))]: 1\n}", expr("{ (payload.k): 1 }"));
        assertEquals("{\n  [if dw.sel(body, \"flag\") then \"b\" else null]: 2\n}", expr("{ (b: 2) if payload.flag }"));
        assertEquals("({\n  a: 1\n} + dw.toObject(dw.sel(body, \"extra\")))", expr("{ a: 1, (payload.extra) }"));
        assertEquals("{}", expr("{}"));
    }

    // -- XML

    @Test
    void testXmlOutput() {
        String result = converter.convert("""
                %dw 2.0
                output application/xml writeDeclaration=false, indent=false
                ns ns0 http://example.com/order
                ---
                { ns0#order @(id: payload.id): { item: payload.sku } }
                """);
        assertEquals("""
                /** DataSonnet
                version=2.0
                output application/xml; nullasemptyelement=true; omitxmldeclaration=true
                */
                """ + DW_IMPORT + """
                dw.xmlOutput({
                  "ns0:order": dw.withAttributes({
                    item: dw.sel(body, "sku")
                  }, { id: dw.sel(body, "id") })
                }, { ns0: "http://example.com/order" })""", result);
        assertEquals(0, converter.getTodoCount());
    }

    @Test
    void testXmlOutputSkipsNullAttributes() {
        String result
                = converter.convert("%dw 2.0\noutput application/xml skipNullOn=\"attributes\"\n---\n{ a @(x: null): 1 }");
        assertTrue(result.endsWith("dw.xmlOutput({\n  a: dw.withAttributes(1, { x: null }, true)\n}, {})"), result);
        result = converter.convert("%dw 2.0\noutput application/xml skipNullOn=\"everywhere\"\n---\n{ a @(x: null): 1 }");
        assertTrue(result.endsWith(
                "dw.xmlOutput(dw.skipNulls({\n  a: dw.withAttributes(1, { x: null }, true)\n}, \"everywhere\"), {})"),
                result);
        assertEquals(0, converter.getTodoCount());
    }

    @Test
    void testXmlObjectWithRepeatedKeys() {
        // in XML a key that repeats is an element that repeats: the fields and object spreads are merged by dw.xmlObject
        String result = converter.convert("%dw 2.0\noutput application/xml\n---\n{ root: { a: 1, (payload.items), a: 2 } }");
        assertTrue(result.endsWith("dw.xmlOutput({\n  root: dw.xmlObject([{\n    a: 1\n  }, dw.sel(body, \"items\"), {\n"
                                   + "    a: 2\n  }])\n}, {})"),
                result);
        assertEquals(0, converter.getTodoCount());
    }

    @Test
    void testXmlKeysInOtherOutputs() {
        // attributes and namespace prefixes are only written in XML
        assertTrue(converter.convert("%dw 2.0\noutput application/json\n---\n{ a @(x: 1): 2, o#b: 3 }")
                .endsWith("dw.output({\n  a: 2,\n  b: 3\n}, body)"));
        assertEquals(0, converter.getTodoCount());
    }

    @Test
    void testNamespaceDirectiveOnlyInHeader() {
        // a line "ns a b" in the body is an expression (ns is a variable)
        String result = converter.convert("%dw 2.0\noutput application/json\nvar ns = [1]\n---\nns map $");
        assertTrue(result.endsWith("dw.output(local ns = [1];\ndw.map(ns, function(item, index) item), body)"), result);
        assertEquals(0, converter.getTodoCount());
    }

    @Test
    void testUndeclaredNamespacePrefixIsTodo() {
        String result = converter.convert("%dw 2.0\noutput application/xml\n---\n{ x#a: 1 }");
        assertTrue(result.contains("/* TODO: manual conversion needed -- undeclared namespace prefix: x#a */"), result);
        assertEquals(1, converter.getTodoCount());
        converter.convert("%dw 2.0\noutput application/json\n---\npayload.x#a");
        assertEquals(1, converter.getTodoCount());
    }

    @Test
    void testXmlSelectors() {
        String result = converter.convert("""
                %dw 2.0
                output application/json
                ns o http://example.com/orders
                ---
                [payload.o#order.@, payload..*item, payload.order.o#item]
                """);
        assertTrue(result.endsWith("dw.output([dw.attrs(dw.selNsRaw(body, \"http://example.com/orders\", \"order\")), "
                                   + "dw.descAll(body, \"item\"), dw.selNs(dw.selRaw(body, \"order\"), "
                                   + "\"http://example.com/orders\", \"item\")], body)"),
                result);
        assertEquals(0, converter.getTodoCount());
    }

    @Test
    void testAttributesOfLambdaItems() {
        // the items are kept as XML elements for their attributes, and used as their text otherwise
        assertEquals("dw.map(dw.multiRaw(body, \"order\"), function(item, index) {\n  id: dw.attr(item, \"id\"),\n"
                     + "  text: dw.text(item)\n})",
                expr("payload.*order map { id: $.@id, text: $ }"));
        assertEquals("dw.map(dw.multiRaw(body, \"order\"), function(o, _1) {\n  all: dw.attrs(o),\n  v: dw.text(o)\n})",
                expr("payload.*order map ((o) -> { all: o.@, v: o })"));
        // an inner lambda with a parameter of the same name does not change the outer one
        assertEquals("dw.map(dw.multiRaw(body, \"order\"), function(o, _1) {\n"
                     + "  items: (dw.map(dw.multiRaw(o, \"item\"), function(o, _1) dw.attr(o, \"sku\"))),\n  v: dw.text(o)\n})",
                expr("payload.*order map ((o) -> { items: (o.*item map ((o) -> o.@sku)), v: o })"));
        assertEquals(0, converter.getTodoCount());
    }

    // -- Match

    @Test
    void testMatch() {
        assertEquals(
                """
                        (local match = dw.sel(body, "status");
                        if match == "A" then 1
                        else if dw.isNumber(match) then 2
                        else if dw.isString(match) && ds.matches(match, "x(.)") then (local m = ds.scan(match, "x(.)")[0]; dw.idx(m, 1))
                        else if (local n = match; dw.gt(n, 3)) then (local n = match; n)
                        else 5)""",
                expr("""
                        payload.status match {
                          case "A" -> 1
                          case is Number -> 2
                          case m matches /x(.)/ -> m[1]
                          case n if n > 3 -> n
                          else -> 5
                        }"""));
        assertTrue(expr("1 match { case 1 -> 2 }").endsWith("else error 'No case of the match expression matched: ' + "
                                                            + "std.toString(match))"));
    }

    // -- Declarations

    @Test
    void testDeclarations() {
        String result = converter.convert("""
                %dw 2.0
                var rate = 0.5
                fun total(a, b = 1) = a * b * rate
                fun fact(n) = if (n <= 1) 1 else n * fact(n - 1)
                ---
                total(fact(3))
                """);
        assertTrue(result.endsWith("""
                local rate = 0.5,
                      total(a, b = 1) = dw.multiply(dw.multiply(a, b), rate),
                      fact(n) = if dw.le(n, 1) then 1 else dw.multiply(n, fact(dw.minus(n, 1)));
                total(fact(3))"""), result);
        assertEquals(0, converter.getTodoCount());
    }

    @Test
    void testDoBlock() {
        assertEquals("local x = 1;\ndw.plus(x, 1)", expr("do {\n  var x = 1\n  ---\n  x + 1\n}"));
    }

    @Test
    void testReservedNames() {
        assertEquals("local local_ = 1;\nlocal_", expr("do {\n  var local = 1\n  ---\n  local\n}"));
    }

    @Test
    void testOverloadedFunctionIsTodo() {
        converter.convert("%dw 2.0\nfun f(x: String) = x\nfun f(x: Number) = x\n---\nf(1)");
        assertEquals(1, converter.getTodoCount());
    }

    // -- TODO comments

    @Test
    void testTodoWithoutComments() {
        converter.setIncludeComments(false);
        assertEquals("null", converter.convertExpression("foo"));
        assertEquals(1, converter.getTodoCount());
    }

    @Test
    void testTodoCommentCannotBeClosedEarly() {
        String result = converter.convertExpression("payload update { case .a -> \"*/\" }");
        assertTrue(result.contains("* /"), result);
        assertFalse(result.contains("\"*/\""), result);
    }

    @Test
    void testUnsupportedConstructs() {
        assertTrue(converter.convertExpression("payload update { case .a -> 1 }").contains("update operator"));
        assertEquals(1, converter.getTodoCount());
        converter.convertExpression("payload..@id");
        assertEquals(1, converter.getTodoCount());
    }

    @Test
    void testParseErrors() {
        assertThrows(DataWeaveConversionException.class, () -> converter.convertExpression("payload.a )"));
        assertThrows(DataWeaveConversionException.class, () -> converter.convert("%dw 2.0\n---\n{ a: 1 } )"));
        assertThrows(DataWeaveConversionException.class, () -> converter.convertExpression("var x = 1\nx"));
    }

    // -- Scripts

    @ParameterizedTest
    @ValueSource(strings = {
            "simple-rename.dwl", "collection-map.dwl", "event-message.dwl", "null-handling.dwl", "string-ops.dwl",
            "type-coercion.dwl" })
    void testScripts(String name) throws IOException {
        String result = converter.convert(loadResource("dataweave/" + name));
        assertEquals(0, converter.getTodoCount(), result);
        assertTrue(result.startsWith("/** DataSonnet"), result);
    }

    private static String loadResource(String path) throws IOException {
        try (InputStream is = DataWeaveConverterTest.class.getClassLoader().getResourceAsStream(path)) {
            if (is == null) {
                throw new IOException("Resource not found: " + path);
            }
            return new String(is.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
