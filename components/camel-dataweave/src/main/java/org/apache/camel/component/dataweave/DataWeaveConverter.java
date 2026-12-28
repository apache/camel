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

import java.lang.reflect.RecordComponent;
import java.math.BigDecimal;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Pattern;

import org.apache.camel.component.dataweave.DataWeaveAst.AllAttributes;
import org.apache.camel.component.dataweave.DataWeaveAst.ArrayLit;
import org.apache.camel.component.dataweave.DataWeaveAst.AttributeAccess;
import org.apache.camel.component.dataweave.DataWeaveAst.BinaryOp;
import org.apache.camel.component.dataweave.DataWeaveAst.Block;
import org.apache.camel.component.dataweave.DataWeaveAst.BooleanLit;
import org.apache.camel.component.dataweave.DataWeaveAst.DefaultExpr;
import org.apache.camel.component.dataweave.DataWeaveAst.DescendantSelector;
import org.apache.camel.component.dataweave.DataWeaveAst.Dollar;
import org.apache.camel.component.dataweave.DataWeaveAst.ExistenceCheck;
import org.apache.camel.component.dataweave.DataWeaveAst.FieldAccess;
import org.apache.camel.component.dataweave.DataWeaveAst.FilterSelector;
import org.apache.camel.component.dataweave.DataWeaveAst.FunDecl;
import org.apache.camel.component.dataweave.DataWeaveAst.FunctionCall;
import org.apache.camel.component.dataweave.DataWeaveAst.Header;
import org.apache.camel.component.dataweave.DataWeaveAst.Identifier;
import org.apache.camel.component.dataweave.DataWeaveAst.IfElse;
import org.apache.camel.component.dataweave.DataWeaveAst.IndexAccess;
import org.apache.camel.component.dataweave.DataWeaveAst.InputDecl;
import org.apache.camel.component.dataweave.DataWeaveAst.Interpolation;
import org.apache.camel.component.dataweave.DataWeaveAst.Lambda;
import org.apache.camel.component.dataweave.DataWeaveAst.LambdaParam;
import org.apache.camel.component.dataweave.DataWeaveAst.Match;
import org.apache.camel.component.dataweave.DataWeaveAst.MatchCase;
import org.apache.camel.component.dataweave.DataWeaveAst.MultiValueSelector;
import org.apache.camel.component.dataweave.DataWeaveAst.NullLit;
import org.apache.camel.component.dataweave.DataWeaveAst.NumberLit;
import org.apache.camel.component.dataweave.DataWeaveAst.ObjectEntry;
import org.apache.camel.component.dataweave.DataWeaveAst.ObjectLit;
import org.apache.camel.component.dataweave.DataWeaveAst.Parens;
import org.apache.camel.component.dataweave.DataWeaveAst.QName;
import org.apache.camel.component.dataweave.DataWeaveAst.QualifiedFieldAccess;
import org.apache.camel.component.dataweave.DataWeaveAst.Range;
import org.apache.camel.component.dataweave.DataWeaveAst.RegexLit;
import org.apache.camel.component.dataweave.DataWeaveAst.Script;
import org.apache.camel.component.dataweave.DataWeaveAst.StringLit;
import org.apache.camel.component.dataweave.DataWeaveAst.TemporalLit;
import org.apache.camel.component.dataweave.DataWeaveAst.TypeCheck;
import org.apache.camel.component.dataweave.DataWeaveAst.TypeCoercion;
import org.apache.camel.component.dataweave.DataWeaveAst.UnaryOp;
import org.apache.camel.component.dataweave.DataWeaveAst.Unsupported;
import org.apache.camel.component.dataweave.DataWeaveAst.VarDecl;

/**
 * Converts DataWeave 2.0 scripts to DataSonnet.
 * <p>
 * The generated DataSonnet keeps the DataWeave semantics with the {@code camel-dataweave.libsonnet} library of the
 * camel-datasonnet component (imported as {@code dw}): a selector on a missing field, an index out of range or a
 * {@code null} value gives {@code null}, a selector on an array selects from every element, {@code default} applies to
 * missing values, the core functions accept {@code null}, and so on.
 * <p>
 * A construct that cannot be converted, including any unknown function or variable, is emitted as a TODO comment and
 * {@code null}, and counted in {@link #getTodoCount()}, so the caller can reject the conversion rather than run a
 * script that gives a different result. Invalid DataWeave fails with a {@link DataWeaveConversionException}.
 */
public class DataWeaveConverter {

    // (a library cannot see the cml functions, so it is given them)
    private static final String DW_IMPORT = "local dw = (import 'camel-dataweave.libsonnet') + { cml:: cml };\n";

    private static final Set<String> JSONNET_RESERVED = Set.of(
            "assert", "else", "error", "false", "for", "function", "if", "import", "importstr", "importbin", "in",
            "local", "null", "tailstrict", "then", "self", "super", "true", "std", "ds", "cml", "dw", "body");

    // A function argument of a higher-order function: its position, and the parameters DataWeave passes to the
    // function (the names of the variables $, $$ and $$$ refer to in an implicit lambda)
    private record FunctionArg(int position, List<String> params) {
    }

    private static final List<String> ITEM_INDEX = List.of("item", "index");
    private static final List<String> VALUE_KEY_INDEX = List.of("value", "key", "index");
    private static final List<String> ITEM = List.of("item");

    private static final Map<String, FunctionArg> FUNCTION_ARGS = new HashMap<>();

    static {
        for (String name : List.of("map", "filter", "flatMap", "distinctBy", "groupBy", "orderBy")) {
            FUNCTION_ARGS.put(name, new FunctionArg(1, ITEM_INDEX));
        }
        for (String name : List.of("mapObject", "filterObject", "pluck")) {
            FUNCTION_ARGS.put(name, new FunctionArg(1, VALUE_KEY_INDEX));
        }
        for (String name : List.of("maxBy", "minBy", "sumBy", "countBy", "every", "some", "partition", "firstWith",
                "takeWhile", "dropWhile")) {
            FUNCTION_ARGS.put(name, new FunctionArg(1, ITEM));
        }
        FUNCTION_ARGS.put("reduce", new FunctionArg(1, List.of("item", "acc")));
        FUNCTION_ARGS.put("then", new FunctionArg(1, List.of("value")));
        FUNCTION_ARGS.put("replace", new FunctionArg(2, List.of("match")));
    }

    // dw::core::Strings functions provided by DataSonnet's ds.strings (with the string as first argument)
    private static final Set<String> DS_STRINGS = Set.of(
            "appendIfMissing", "camelize", "capitalize", "charCode", "charCodeAt", "dasherize", "isAlpha",
            "isAlphanumeric", "isLowerCase", "isNumeric", "isUpperCase", "isWhitespace", "leftPad", "ordinalize",
            "pluralize", "prependIfMissing", "repeat", "rightPad", "singularize", "substringAfter",
            "substringAfterLast", "substringBefore", "substringBeforeLast", "underscore", "unwrap", "withMaxSize",
            "wrapIfMissing", "wrapWith");

    // Functions of camel-dataweave.libsonnet, by the number of arguments
    private static final Set<String> LIB_FUNCTIONS_1 = Set.of(
            "upper", "lower", "trim", "sizeOf", "isEmpty", "isBlank", "typeOf", "flatten", "keysOf", "namesOf",
            "valuesOf", "entriesOf", "sum", "avg", "min", "max", "abs", "round", "isEven", "isOdd", "isInteger",
            "isDecimal");
    private static final Set<String> LIB_FUNCTIONS_2 = Set.of(
            "contains", "startsWith", "endsWith", "splitBy", "joinBy", "zip", "indexOf", "lastIndexOf", "take",
            "drop", "splitAt", "divideBy");

    // The DataWeave modules the converter knows the functions of
    private static final Set<String> KNOWN_MODULES = Set.of(
            "dw::Core", "dw::Runtime", "dw::core::Strings", "dw::core::Arrays", "dw::core::Objects", "dw::core::Numbers",
            "dw::core::Types");

    // HTTP request attributes of Mule, and the Camel message headers with the same information
    private static final Map<String, String> HTTP_ATTRIBUTES = Map.of(
            "method", "CamelHttpMethod",
            "requestPath", "CamelHttpPath",
            "requestUri", "CamelHttpUri",
            "queryString", "CamelHttpQuery",
            "statusCode", "CamelHttpResponseCode",
            "reasonPhrase", "CamelHttpResponseText");

    private static final Set<String> ATTRIBUTE_MAPS = Set.of("headers", "queryParams", "uriParams");

    private static final Set<String> COMPARISONS = Set.of("==", "!=", "<", ">", "<=", ">=");

    // The operators that are functions of camel-dataweave.libsonnet: DataWeave calculates with decimal numbers, converts
    // a string to a number and a number to a string, and fails on null, where Jsonnet does not
    private static final Map<String, String> OPERATOR_FUNCTIONS = Map.of(
            "+", "plus", "-", "minus", "*", "multiply", "/", "divide",
            "<", "lt", ">", "gt", "<=", "le", ">=", "ge", "--", "removeAll", "~=", "similar");

    // The operators and functions that give null for null when a default catches the failure of DataWeave on null
    private static final Set<String> NULL_PASSING_OPERATORS = Set.of("+", "-", "*", "/", "++", "--", "and", "or");
    private static final Set<String> NULL_PASSING_FUNCTIONS = Set.of(
            "abs", "avg", "ceil", "distinctBy", "filter", "filterObject", "flatMap", "floor", "groupBy",
            "joinBy", "lower", "map", "mapObject", "max", "maxBy", "min", "minBy", "mod", "orderBy", "pluck", "pow",
            "reduce", "replace", "round", "splitBy", "sum", "trim", "upper");
    // Those of one argument that fail on null in DataWeave
    private static final Set<String> NULL_FAILING_FUNCTIONS = Set.of("avg", "max", "min", "sum");

    private static final Map<String, String> JSONNET_OPERATORS = Map.of("and", "&&", "or", "||");

    // The precedence of the Jsonnet operators the other DataWeave operators are emitted as (higher binds stronger)
    private static final Map<String, Integer> JSONNET_PRECEDENCE = Map.of("==", 2, "!=", 2, "and", 1, "or", 0);

    private static final Pattern NAMED_ARGUMENT = Pattern.compile("\\w+ ==");

    // From this number on, a double does not have every integer
    private static final BigDecimal MAX_SAFE_INTEGER = new BigDecimal(1L << 53);

    // A function of the converter: the key to compare the date of its argument with, in the function of orderBy and others
    private static final String DATE_KEY = "#dateKey";
    private static final Set<String> KEY_FUNCTIONS = Set.of("orderBy", "distinctBy", "maxBy", "minBy");

    private static final String SECURE_PROPERTY = "secure::";

    private static final Set<String> DATE_TYPES = Set.of("Date", "DateTime", "LocalDateTime", "Time", "LocalTime");

    // The selectors of a date or time: (payload.date as Date).year
    private static final Set<String> DATE_PARTS = Set.of(
            "year", "month", "day", "hour", "minutes", "seconds", "milliseconds", "nanoseconds", "dayOfWeek",
            "dayOfYear", "offsetSeconds", "quarter", "timezone");

    // A variable or function in scope: the arity of a function, or -1 for any other value, for a variable with a date
    // or time (an ISO-8601 string) the coercion that gave the date (for its format), and whether it is a lambda
    // parameter kept as an XML element (raw) because the lambda reads its attributes (its value is then its text);
    // dateValue is a variable with a date or time (an ISO-8601 string) of another expression than a coercion
    private record Binding(String name, int arity, TypeCoercion date, boolean raw, boolean dateValue) {
        static final int VALUE = -1;

        Binding(String name, int arity, TypeCoercion date, boolean raw) {
            this(name, arity, date, raw, false);
        }

        Binding(String name, int arity) {
            this(name, arity, null, false, false);
        }

        boolean isDate() {
            return date != null || dateValue;
        }
    }

    private boolean includeComments = true;
    private int todoCount;
    private int convertedCount;
    private boolean needsDataWeaveLib;
    private int matchCount;
    // whether a null argument of the expression gives null: x default y catches the failure of x on a null
    private boolean nullable;
    private final Deque<Map<String, Binding>> scopes = new ArrayDeque<>();
    // the variables $, $$ and $$$ refer to in the body of an implicit lambda, or null
    private List<String> dollars;
    // whether the script writes XML, the XML namespaces of its header, and whether null attributes are left out
    private boolean xmlOutput;
    private Map<String, String> namespaces = Map.of();
    private boolean skipNullAttributes;

    public DataWeaveConverter() {
    }

    public void setIncludeComments(boolean includeComments) {
        this.includeComments = includeComments;
    }

    /** The number of constructs that could not be converted, which are emitted as a TODO comment and null. */
    public int getTodoCount() {
        return todoCount;
    }

    public int getConvertedCount() {
        return convertedCount;
    }

    /** Whether the converted DataSonnet imports {@code camel-dataweave.libsonnet}. */
    public boolean needsDataWeaveLib() {
        return needsDataWeaveLib;
    }

    /**
     * Convert a DataWeave script (with or without header) to DataSonnet.
     */
    public String convert(String dataWeave) {
        reset();
        DataWeaveAst ast = new DataWeaveParser(new DataWeaveLexer(dataWeave).tokenize()).parse();
        return emitScript((Script) ast);
    }

    /**
     * Convert a DataWeave expression (without header) to DataSonnet.
     */
    public String convertExpression(String expression) {
        reset();
        DataWeaveAst ast = new DataWeaveParser(new DataWeaveLexer(expression).tokenize()).parseExpressionOnly();
        String body = emit(ast);
        return needsDataWeaveLib ? DW_IMPORT + body : body;
    }

    private void reset() {
        todoCount = 0;
        convertedCount = 0;
        matchCount = 0;
        nullable = false;
        needsDataWeaveLib = false;
        scopes.clear();
        dollars = null;
        xmlOutput = false;
        namespaces = Map.of();
        skipNullAttributes = false;
    }

    // -- Script

    private String emitScript(Script script) {
        Header header = script.header();
        String output = header.outputType() != null ? mediaType(header.outputType()) : null;
        xmlOutput = output != null && output.contains("xml");
        namespaces = header.namespaces();
        String skipNullOn = xmlOutput ? header.outputProperties().get("skipNullOn") : null;
        skipNullAttributes = "attributes".equals(skipNullOn) || "everywhere".equals(skipNullOn);
        StringBuilder todos = new StringBuilder();
        for (String module : header.imports()) {
            if (!KNOWN_MODULES.contains(module)) {
                todos.append(todoComment("import of module", module));
            }
        }
        // DataSonnet writes a null as an empty XML element only when asked to, DataWeave always does
        List<String> outputParameters = new ArrayList<>();
        if (xmlOutput) {
            outputParameters.add("nullasemptyelement=true");
        }
        String body = applyWriterProperties(emit(script.body()), output, header.outputProperties(), outputParameters);
        if (xmlOutput) {
            // an element of the input is written as its content, the elements in the order of the script, and the
            // namespaces declared on the root element
            List<String> declarations = new ArrayList<>();
            namespaces.forEach((prefix, uri) -> declarations
                    .add((isJsonnetIdentifier(prefix) ? prefix : string(prefix)) + ": " + string(uri)));
            body = lib("xmlOutput") + "(" + body + ", "
                   + (declarations.isEmpty() ? "{}" : "{ " + String.join(", ", declarations) + " }") + ")";
        } else if (output != null) {
            // the elements of an XML input are written as DataWeave writes them, without the XML details
            body = lib("output") + "(" + body + ", body)";
        }

        StringBuilder sb = new StringBuilder();
        if (output != null || !header.inputs().isEmpty()) {
            sb.append("/** DataSonnet\nversion=2.0\n");
            if (output != null) {
                sb.append("output ").append(output);
                outputParameters.forEach(p -> sb.append("; ").append(p));
                sb.append('\n');
            }
            for (InputDecl input : header.inputs()) {
                sb.append("input ").append(input.name()).append(' ').append(mediaType(input.mediaType())).append('\n');
            }
            sb.append("*/\n");
        }
        if (needsDataWeaveLib) {
            sb.append(DW_IMPORT);
        }
        return sb.append(todos).append(body).toString();
    }

    private static String mediaType(String mediaType) {
        return switch (mediaType) {
            case "json" -> "application/json";
            case "xml" -> "application/xml";
            case "csv" -> "application/csv";
            case "java", "application/java" -> "application/x-java-object";
            case "text", "plain" -> "text/plain";
            default -> mediaType;
        };
    }

    private String applyWriterProperties(
            String body, String output, Map<String, String> properties, List<String> outputParameters) {
        String result = body;
        for (Map.Entry<String, String> property : properties.entrySet()) {
            String name = property.getKey();
            String value = property.getValue();
            if ("indent".equals(name) || "encoding".equals(name) || (xmlOutput && "inlineCloseOn".equals(name))) {
                continue; // formatting only
            }
            if (xmlOutput && "skipNullOn".equals(name) && "attributes".equals(value)) {
                continue; // left out by withAttributes
            }
            if ("skipNullOn".equals(name) && (output == null || output.endsWith("json") || xmlOutput)) {
                result = lib("skipNulls") + "(" + result + ", " + string(value) + ")";
            } else if (xmlOutput && "writeDeclaration".equals(name)) {
                if ("false".equalsIgnoreCase(value)) {
                    outputParameters.add("omitxmldeclaration=true");
                }
            } else {
                result = todoComment("writer property", name + "=" + value) + result;
            }
        }
        return result;
    }

    // -- Expressions

    private String emit(DataWeaveAst node) {
        boolean saved = nullable;
        nullable = saved && passesNull(node);
        try {
            return emitNode(node);
        } finally {
            nullable = saved;
        }
    }

    // Whether the expression gives null when an operand is null and the failure on that is caught
    private boolean passesNull(DataWeaveAst node) {
        return node instanceof Parens || node instanceof Interpolation || node instanceof TypeCoercion
                || node instanceof UnaryOp || node instanceof IfElse || node instanceof Range
                || node instanceof BinaryOp binary && NULL_PASSING_OPERATORS.contains(binary.op())
                || node instanceof FunctionCall call && NULL_PASSING_FUNCTIONS.contains(call.name())
                        && lookup(call.name()) == null;
    }

    // The body of a function, which is called for each item: a default after the call does not catch its failures
    private String emitBody(DataWeaveAst body) {
        boolean saved = nullable;
        nullable = false;
        try {
            return emit(body);
        } finally {
            nullable = saved;
        }
    }

    // An expression whose failure on null is caught by a default
    private String emitNullable(DataWeaveAst node) {
        boolean saved = nullable;
        nullable = true;
        try {
            return emit(node);
        } finally {
            nullable = saved;
        }
    }

    private String emitNode(DataWeaveAst node) {
        convertedCount++;
        if (node instanceof StringLit s) {
            return string(s.value());
        } else if (node instanceof NumberLit n) {
            return emitNumber(n.value());
        } else if (node instanceof BooleanLit b) {
            return String.valueOf(b.value());
        } else if (node instanceof NullLit) {
            return "null";
        } else if (node instanceof Interpolation i) {
            return emitInterpolation(i);
        } else if (node instanceof RegexLit r) {
            return todo("regular expression outside of a function argument", "/" + r.pattern() + "/");
        } else if (node instanceof TemporalLit t) {
            return t.isPeriod() ? todo("period outside of date arithmetic", "|" + t.value() + "|") : string(t.value());
        } else if (node instanceof Identifier id) {
            return emitIdentifier(id);
        } else if (node instanceof Dollar d) {
            return emitDollar(d);
        } else if (node instanceof FieldAccess || node instanceof IndexAccess || node instanceof MultiValueSelector
                || node instanceof QualifiedFieldAccess) {
            return emitSelector(node, false);
        } else if (node instanceof AllAttributes aa) {
            return lib("attrs") + "(" + emitSelector(aa.object(), true) + ")";
        } else if (node instanceof AttributeAccess aa) {
            return lib("attr") + "(" + emitSelector(aa.object(), true) + ", " + string(aa.attribute()) + ")";
        } else if (node instanceof DescendantSelector ds) {
            return lib(ds.multi() ? "descAll" : "desc") + "(" + emit(ds.object()) + ", " + string(ds.field()) + ")";
        } else if (node instanceof FilterSelector fs) {
            return lib("filter") + "(" + emit(fs.object()) + ", " + emitImplicitLambda(fs.condition(), ITEM_INDEX)
                   + ")";
        } else if (node instanceof ExistenceCheck ec) {
            return emitExistenceCheck(ec);
        } else if (node instanceof Range r) {
            return nullSensitive("range") + "(" + emit(r.from()) + ", " + emit(r.to()) + ")";
        } else if (node instanceof ObjectLit obj) {
            return emitObject(obj);
        } else if (node instanceof ArrayLit arr) {
            List<String> parts = new ArrayList<>();
            for (DataWeaveAst element : arr.elements()) {
                parts.add(emit(element));
            }
            return "[" + String.join(", ", parts) + "]";
        } else if (node instanceof BinaryOp op) {
            return emitBinaryOp(op);
        } else if (node instanceof UnaryOp op) {
            if ("not".equals(op.op())) {
                return nullable ? nullSensitive("not") + "(" + emit(op.operand()) + ")" : "!" + operand(op.operand());
            }
            return nullSensitive("negate") + "(" + emit(op.operand()) + ")";
        } else if (node instanceof IfElse ie) {
            return "if " + emit(ie.condition()) + " then " + emit(ie.thenExpr()) + " else "
                   + (ie.elseExpr() != null ? emit(ie.elseExpr()) : "null");
        } else if (node instanceof DefaultExpr def) {
            return lib("default") + "(" + argument(emitNullable(def.expr())) + ", " + argument(emit(def.fallback())) + ")";
        } else if (node instanceof TypeCoercion tc) {
            return emitCoercion(tc);
        } else if (node instanceof TypeCheck tc) {
            return typeCheck(emit(tc.expr()), tc.type());
        } else if (node instanceof FunctionCall fc) {
            return emitCall(fc);
        } else if (node instanceof Lambda lam) {
            return emitLambda(lam, lam.params().size());
        } else if (node instanceof Match m) {
            return emitMatch(m);
        } else if (node instanceof Block b) {
            return emitBlock(b);
        } else if (node instanceof Parens p) {
            return "(" + emit(p.expr()) + ")";
        } else if (node instanceof Unsupported u) {
            return todo(u.reason(), u.originalText());
        }
        return todo("unsupported construct", node.getClass().getSimpleName());
    }

    // An operand of an operator, in parentheses unless it is a simple expression
    private String operand(DataWeaveAst node) {
        String s = emit(node);
        boolean simple = node instanceof StringLit || node instanceof NumberLit || node instanceof BooleanLit
                || node instanceof NullLit || node instanceof Identifier || node instanceof Dollar
                || node instanceof Parens || node instanceof FunctionCall || node instanceof FieldAccess
                || node instanceof IndexAccess || node instanceof ObjectLit || node instanceof ArrayLit
                || node instanceof DefaultExpr || node instanceof AttributeAccess || node instanceof Interpolation;
        return simple || node instanceof BinaryOp op && isFunction(op) ? s : "(" + s + ")";
    }

    // A number literal; one that a double cannot hold is read from its digits
    private static String emitNumber(String value) {
        return isLarge(value) ? "cml.toDecimal(" + string(value) + ")" : value;
    }

    private static boolean isLarge(String number) {
        return number.length() > 15 && new BigDecimal(number).abs().compareTo(MAX_SAFE_INTEGER) >= 0;
    }

    private String emitInterpolation(Interpolation interpolation) {
        return nullSensitive("interpolate") + "([" + emitAll(interpolation.parts()) + "])";
    }

    private String emitAll(List<DataWeaveAst> nodes) {
        List<String> emitted = new ArrayList<>();
        for (DataWeaveAst node : nodes) {
            emitted.add(argument(emit(node)));
        }
        return String.join(", ", emitted);
    }

    // An argument of a function: Jsonnet reads f(x == 1) as the start of a named argument, f(x = ...)
    private static String argument(String expr) {
        return NAMED_ARGUMENT.matcher(expr).lookingAt() ? "(" + expr + ")" : expr;
    }

    private String emitIdentifier(Identifier id) {
        Binding binding = lookup(id.name());
        if (binding != null && binding.date() != null && binding.date().properties().containsKey("format")) {
            // a date coerced with a format is written in that format
            return formatDate(binding.name(), binding.date().properties());
        }
        if (binding != null && binding.raw()) {
            return lib("text") + "(" + binding.name() + ")";
        }
        if (binding != null) {
            return binding.name();
        }
        return switch (id.name()) {
            case "payload" -> "body";
            case "vars", "attributes", "flowVars" -> todo("'" + id.name() + "' without selector", id.name());
            default -> todo("unknown variable", id.name());
        };
    }

    private String emitDollar(Dollar d) {
        if (dollars != null && d.level() <= dollars.size()) {
            String name = dollars.get(d.level() - 1);
            Binding binding = lookup("$" + name);
            return binding != null && binding.raw() ? lib("text") + "(" + name + ")" : name;
        }
        return todo("$ outside of a lambda", "$".repeat(d.level()));
    }

    // -- Selectors

    // A selector; raw keeps an XML element with only text as an object (for its attributes)
    private String emitSelector(DataWeaveAst node, boolean raw) {
        String rawName = rawReference(node);
        if (rawName != null) {
            return rawName;
        }
        if (isExchangeAccess(node)) {
            return emitExchangeAccess(node);
        }
        if (node instanceof QualifiedFieldAccess q) {
            String uri = namespaces.get(q.prefix());
            if (uri == null) {
                return todo("undeclared namespace prefix", q.prefix() + "#" + q.field());
            }
            return lib(raw ? "selNsRaw" : "selNs") + "(" + emitSelector(q.object(), true) + ", " + string(uri) + ", "
                   + string(q.field()) + ")";
        }
        if (node instanceof FieldAccess fa && DATE_PARTS.contains(fa.field()) && isDateValue(fa.object())) {
            return "cml.datePart(" + emitDate(fa.object()) + ", " + string(fa.field()) + ")";
        }
        if (node instanceof MultiValueSelector mv) {
            return lib(raw ? "multiRaw" : "multi") + "(" + emitSelector(mv.object(), true) + ", " + string(mv.field())
                   + ")";
        }
        if (node instanceof FieldAccess fa) {
            // a.b.c -> dw.path(a, ["b", "c"])
            List<String> fields = new ArrayList<>();
            DataWeaveAst base = fa;
            while (base instanceof FieldAccess f && !isExchangeAccess(f)) {
                fields.add(0, string(f.field()));
                base = f.object();
            }
            String object = emitSelector(base, true);
            if (fields.size() == 1) {
                return lib(raw ? "selRaw" : "sel") + "(" + object + ", " + fields.get(0) + ")";
            }
            return lib(raw ? "pathRaw" : "path") + "(" + object + ", [" + String.join(", ", fields) + "])";
        }
        if (node instanceof IndexAccess ia) {
            String object = emitSelector(ia.object(), true);
            if (ia.index() instanceof Range r) {
                return lib("slice") + "(" + object + ", " + emit(r.from()) + ", " + emit(r.to()) + ")";
            }
            return lib("idx") + "(" + object + ", " + emit(ia.index()) + ")";
        }
        return emit(node);
    }

    // The Jsonnet name of a lambda parameter that is an XML element kept as an object, or null
    private String rawReference(DataWeaveAst node) {
        Binding binding = null;
        if (node instanceof Identifier id) {
            binding = lookup(id.name());
        } else if (node instanceof Dollar d && dollars != null && d.level() <= dollars.size()) {
            binding = lookup("$" + dollars.get(d.level() - 1));
        }
        return binding != null && binding.raw() ? binding.name() : null;
    }

    // A date or time: a date literal, now(), a coercion to a date or time type, or a variable with one
    private boolean isDateValue(DataWeaveAst node) {
        DataWeaveAst n = unwrap(node);
        return n instanceof TemporalLit t && !t.isPeriod()
                || n instanceof TypeCoercion tc && DATE_TYPES.contains(tc.type())
                || n instanceof FunctionCall fc && "now".equals(fc.name()) && fc.args().isEmpty()
                || n instanceof Identifier id && lookup(id.name()) != null && lookup(id.name()).isDate()
                || n instanceof BinaryOp op && isDateArithmetic(op)
                || n instanceof DefaultExpr def && (isDateValue(def.expr()) || isDateValue(def.fallback()))
                || n instanceof IfElse ie && (isDateValue(ie.thenExpr()) || isDateValue(ie.elseExpr()));
    }

    // A date or time plus or minus a period
    private static boolean isDateArithmetic(BinaryOp op) {
        return ("+".equals(op.op()) || "-".equals(op.op())) && isPeriod(op.right())
                || "+".equals(op.op()) && isPeriod(op.left());
    }

    // An array of dates or times: [a as Date, b as Date] or xs map ($ as Date)
    private boolean isDateArray(DataWeaveAst node) {
        DataWeaveAst n = unwrap(node);
        if (n instanceof ArrayLit array) {
            return array.elements().stream().anyMatch(this::isDateValue);
        }
        return n instanceof FunctionCall fc && "map".equals(fc.name()) && fc.args().size() == 2
                && isDateValue(fc.args().get(1) instanceof Lambda lambda ? lambda.body() : fc.args().get(1));
    }

    private static DataWeaveAst unwrap(DataWeaveAst node) {
        DataWeaveAst n = node;
        while (n instanceof Parens p) {
            n = p.expr();
        }
        return n;
    }

    // A date or time as an ISO-8601 string, also when it was coerced with a format (which only applies to writing it)
    private String emitDate(DataWeaveAst node) {
        DataWeaveAst n = unwrap(node);
        if (n instanceof TypeCoercion tc && DATE_TYPES.contains(tc.type())) {
            return emitDateCoercion(tc);
        }
        if (n instanceof Identifier id && lookup(id.name()) != null && lookup(id.name()).isDate()) {
            return lookup(id.name()).name();
        }
        if (n instanceof DefaultExpr def) {
            boolean saved = nullable;
            nullable = true;
            String date = emitDate(def.expr());
            nullable = saved;
            return lib("default") + "(" + date + ", " + emitDate(def.fallback()) + ")";
        }
        if (n instanceof IfElse ie) {
            return "(if " + emit(ie.condition()) + " then " + emitDate(ie.thenExpr()) + " else "
                   + (ie.elseExpr() != null ? emitDate(ie.elseExpr()) : "null") + ")";
        }
        return emit(node);
    }

    // A date or time as a text that sorts in the order of time
    private String emitDateKey(DataWeaveAst node) {
        return "cml.dateKey(" + emitDate(node) + ")";
    }

    // expr as Date {format: ...} -> the date as an ISO-8601 string
    private String emitDateCoercion(TypeCoercion tc) {
        String format = tc.properties().get("format");
        return "cml.parseDateTime(" + required(tc.expr(), emitDate(tc.expr())) + ", "
               + (format != null ? string(format) : "null") + ", "
               + string(tc.type()) + ")";
    }

    // The value of a coercion, which fails on null
    private String required(DataWeaveAst node, String value) {
        DataWeaveAst n = unwrap(node);
        boolean literal = n instanceof StringLit || n instanceof NumberLit || n instanceof BooleanLit
                || n instanceof Interpolation || n instanceof ArrayLit || n instanceof ObjectLit
                || n instanceof BinaryOp op && isFunction(op) || n instanceof TypeCoercion || isDateValue(n);
        return nullable || literal ? value : lib("required") + "(" + value + ")";
    }

    private static String formatDate(String date, Map<String, String> properties) {
        String locale = properties.get("locale");
        return locale != null
                ? "cml.formatDateLocale(" + date + ", " + string(properties.get("format")) + ", " + string(locale) + ")"
                : "cml.formatDate(" + date + ", " + string(properties.get("format")) + ")";
    }

    // vars.x, attributes.headers.x, attributes.method, ...
    private boolean isExchangeAccess(DataWeaveAst node) {
        String key = selectedKey(node);
        if (key == null) {
            return false;
        }
        DataWeaveAst object = selectedObject(node);
        if (isGlobal(object, "vars") || isGlobal(object, "flowVars")) {
            return true;
        }
        if (isGlobal(object, "attributes")) {
            return !ATTRIBUTE_MAPS.contains(key);
        }
        String mapKey = selectedKey(object);
        return mapKey != null && ATTRIBUTE_MAPS.contains(mapKey) && isGlobal(selectedObject(object), "attributes");
    }

    // vars.x -> cml.variable("x"), attributes.headers.x -> cml.header("x"), attributes.method -> cml.header(...)
    private String emitExchangeAccess(DataWeaveAst node) {
        String key = selectedKey(node);
        DataWeaveAst object = selectedObject(node);
        if (isGlobal(object, "vars") || isGlobal(object, "flowVars")) {
            return "cml.variable(" + string(key) + ")";
        }
        if (isGlobal(object, "attributes")) {
            String header = HTTP_ATTRIBUTES.get(key);
            return header != null ? "cml.header(" + string(header) + ")" : todo("Mule attribute", "attributes." + key);
        }
        return "cml.header(" + string(key) + ")";
    }

    private boolean isGlobal(DataWeaveAst node, String name) {
        return node instanceof Identifier id && id.name().equals(name) && lookup(name) == null;
    }

    // The key of x.key or x["key"], or null
    private static String selectedKey(DataWeaveAst node) {
        if (node instanceof FieldAccess fa) {
            return fa.field();
        }
        if (node instanceof IndexAccess ia && ia.index() instanceof StringLit s) {
            return s.value();
        }
        return null;
    }

    private static DataWeaveAst selectedObject(DataWeaveAst node) {
        if (node instanceof FieldAccess fa) {
            return fa.object();
        }
        return node instanceof IndexAccess ia ? ia.object() : null;
    }

    private String emitExistenceCheck(ExistenceCheck ec) {
        DataWeaveAst expr = ec.expr();
        if (expr instanceof FieldAccess fa && !isExchangeAccess(fa)) {
            return lib("has") + "(" + emitSelector(fa.object(), true) + ", " + string(fa.field()) + ")";
        }
        if (expr instanceof AttributeAccess aa) {
            return lib("has") + "(" + emitSelector(aa.object(), true) + ", " + string("@" + aa.attribute()) + ")";
        }
        return "(" + emit(expr) + " != null)";
    }

    // -- Objects

    private String emitObject(ObjectLit obj) {
        if (xmlOutput && (obj.entries().stream().anyMatch(e -> e.key() == null) || hasRepeatedKey(obj))) {
            return emitXmlObject(obj);
        }
        // fields are emitted as object literals, and an object spread (expr) is merged in between
        List<String> parts = new ArrayList<>();
        List<String> fields = new ArrayList<>();
        for (ObjectEntry entry : obj.entries()) {
            if (entry.key() == null) {
                if (!fields.isEmpty()) {
                    parts.add(objectLiteral(fields));
                    fields = new ArrayList<>();
                }
                String spread = lib("toObject") + "(" + emit(entry.value()) + ")";
                if (entry.condition() != null) {
                    spread = "(if " + emit(entry.condition()) + " then " + spread + " else {})";
                }
                parts.add(spread);
            } else {
                fields.add(emitField(entry));
            }
        }
        if (!fields.isEmpty() || parts.isEmpty()) {
            parts.add(objectLiteral(fields));
        }
        return parts.size() == 1 ? parts.get(0) : "(" + String.join(" + ", parts) + ")";
    }

    // An object written as XML: a key that repeats (also by object spreads) is an element that repeats, so its parts
    // (fields, and object spreads) are merged by dw.xmlObject
    private String emitXmlObject(ObjectLit obj) {
        List<String> parts = new ArrayList<>();
        List<String> fields = new ArrayList<>();
        Set<String> names = new HashSet<>();
        for (ObjectEntry entry : obj.entries()) {
            String name = entry.key() != null && !entry.dynamic() ? keyName(entry.key()) : null;
            if (entry.key() == null || (name != null && names.contains(name))) {
                if (!fields.isEmpty()) {
                    parts.add(objectLiteral(fields));
                    fields = new ArrayList<>();
                    names.clear();
                }
            }
            if (entry.key() == null) {
                String spread = emit(entry.value());
                parts.add(entry.condition() != null
                        ? "(if " + emit(entry.condition()) + " then " + spread + " else null)" : spread);
            } else {
                if (name != null) {
                    names.add(name);
                }
                fields.add(emitField(entry));
            }
        }
        if (!fields.isEmpty()) {
            parts.add(objectLiteral(fields));
        }
        return lib("xmlObject") + "([" + String.join(", ", parts) + "])";
    }

    private static boolean hasRepeatedKey(ObjectLit obj) {
        Set<String> names = new HashSet<>();
        for (ObjectEntry entry : obj.entries()) {
            if (entry.key() != null && !entry.dynamic() && !names.add(keyName(entry.key()))) {
                return true;
            }
        }
        return false;
    }

    // the name of a key as written in XML
    private static String keyName(DataWeaveAst key) {
        return key instanceof QName q ? q.prefix() + ":" + q.name() : ((StringLit) key).value();
    }

    private static String objectLiteral(List<String> fields) {
        if (fields.isEmpty()) {
            return "{}";
        }
        return "{\n" + indent(String.join(",\n", fields)) + "\n}";
    }

    private String emitField(ObjectEntry entry) {
        String key;
        String name = null;
        if (entry.dynamic()) {
            DataWeaveAst k = entry.key();
            key = k instanceof StringLit || k instanceof Interpolation ? emit(k) : lib("key") + "(" + emit(k) + ")";
        } else {
            name = staticName(entry.key());
            key = string(name);
        }
        String value = emit(entry.value());
        if (!entry.attributes().isEmpty() && xmlOutput) {
            // attributes are only written in XML (DataWeave leaves them out in the other formats)
            List<String> attributes = new ArrayList<>();
            for (ObjectEntry attribute : entry.attributes()) {
                attributes.add(emitField(attribute));
            }
            value = lib("withAttributes") + "(" + value + ", { " + String.join(", ", attributes) + " }"
                    + (skipNullAttributes ? ", true" : "") + ")";
        }
        String todo = entry.key() instanceof QName q && xmlOutput && !namespaces.containsKey(q.prefix())
                ? todoComment("undeclared namespace prefix", q.prefix() + "#" + q.name()) : "";
        if (entry.condition() != null) {
            // a field with a null name is left out
            return todo + "[if " + emit(entry.condition()) + " then " + key + " else null]: " + value;
        }
        if (entry.dynamic()) {
            return "[" + key + "]: " + value;
        }
        return todo + (isJsonnetIdentifier(name) ? name : key) + ": " + value;
    }

    // The name of a static key: a name, or prefix#name (written with the prefix in XML only, as DataWeave does)
    private String staticName(DataWeaveAst key) {
        if (key instanceof QName q) {
            return xmlOutput ? q.prefix() + ":" + q.name() : q.name();
        }
        return ((StringLit) key).value();
    }

    private static boolean isJsonnetIdentifier(String name) {
        return name.matches("[A-Za-z_][A-Za-z0-9_]*") && !JSONNET_RESERVED.contains(name);
    }

    // -- Operators

    private String emitBinaryOp(BinaryOp op) {
        DataWeaveAst left = op.left();
        DataWeaveAst right = op.right();
        String o = op.op();
        if (("+".equals(o) || "-".equals(o)) && isPeriod(right)) {
            String period = ((TemporalLit) right).value();
            if ("-".equals(o)) {
                period = period.startsWith("-") ? period.substring(1) : "-" + period;
            }
            return "cml.dateAdd(" + emitDate(left) + ", " + string(period) + ")";
        }
        if ("+".equals(o) && isPeriod(left)) {
            return "cml.dateAdd(" + emitDate(right) + ", " + string(((TemporalLit) left).value()) + ")";
        }
        if (isDateComparison(op)) {
            if (isText(left) || isText(right)) {
                return todo("comparison of a date with a string", o);
            }
            return emitDateKey(left) + " " + o + " " + emitDateKey(right);
        }
        if (isDateValue(left) && ("+".equals(o) || "-".equals(o))) {
            return todo("date arithmetic without a period literal", o);
        }
        if ("++".equals(o)) {
            // a ++ b ++ c -> dw.concat([a, b, c])
            List<DataWeaveAst> parts = new ArrayList<>(List.of(right));
            while (left instanceof BinaryOp l && "++".equals(l.op())) {
                parts.add(0, l.right());
                left = l.left();
            }
            parts.add(0, left);
            return nullSensitive("concat") + "([" + emitAll(parts) + "])";
        }
        if (OPERATOR_FUNCTIONS.containsKey(o)) {
            String function = OPERATOR_FUNCTIONS.get(o);
            return (NULL_PASSING_OPERATORS.contains(o) ? nullSensitive(function) : lib(function)) + "(" + emit(left) + ", "
                   + emit(right) + ")";
        }
        if (nullable && NULL_PASSING_OPERATORS.contains(o)) {
            return nullSensitive(o) + "(" + emitAll(List.of(left, right)) + ")"; // and, or
        }
        return binaryOperand(left, o, true) + " " + JSONNET_OPERATORS.getOrDefault(o, o) + " "
               + binaryOperand(right, o, false);
    }

    // Whether the operator is emitted as a function call
    private boolean isFunction(BinaryOp op) {
        return !JSONNET_PRECEDENCE.containsKey(op.op()) && !isDateComparison(op);
    }

    // Whether the operator compares dates or times (a comparison with null is as any other)
    private boolean isDateComparison(BinaryOp op) {
        return COMPARISONS.contains(op.op()) && (isDateValue(op.left()) || isDateValue(op.right()))
                && !(unwrap(op.left()) instanceof NullLit) && !(unwrap(op.right()) instanceof NullLit);
    }

    private static boolean isText(DataWeaveAst node) {
        DataWeaveAst n = unwrap(node);
        return n instanceof StringLit || n instanceof Interpolation;
    }

    // An operand of a binary operator, in parentheses unless it binds stronger in Jsonnet (or as strong, on the left)
    private String binaryOperand(DataWeaveAst node, String op, boolean left) {
        if (node instanceof BinaryOp child && JSONNET_PRECEDENCE.containsKey(child.op()) && !isDateComparison(child)) {
            int childLevel = JSONNET_PRECEDENCE.get(child.op());
            int level = JSONNET_PRECEDENCE.get(op);
            if (childLevel > level || left && childLevel == level) {
                return emit(node);
            }
        }
        return operand(node);
    }

    private static boolean isPeriod(DataWeaveAst node) {
        return node instanceof TemporalLit t && t.isPeriod();
    }

    private String emitCoercion(TypeCoercion tc) {
        Map<String, String> properties = new LinkedHashMap<>(tc.properties());
        String format = properties.remove("format");
        String locale = properties.remove("locale");
        properties.remove("class"); // the Java class only matters for Java output
        if (!properties.isEmpty() || locale != null && (format == null || !"String".equals(tc.type()))) {
            return todo("coercion property", tc.type() + " " + tc.properties());
        }
        if (DATE_TYPES.contains(tc.type())) {
            // a date coerced with a format is written in that format
            String date = emitDateCoercion(tc);
            return format != null ? formatDate(date, tc.properties()) : date;
        }
        if ("String".equals(tc.type()) && format != null) {
            // the format applies to a date or a number, and a string stays as it is
            if (isDateValue(tc.expr())) {
                return formatDate(emitDate(tc.expr()), tc.properties());
            }
            String expr = required(tc.expr(), emit(tc.expr()));
            return locale != null
                    ? "cml.formatNumberLocale(" + expr + ", " + string(format) + ", " + string(locale) + ")"
                    : "cml.formatNumber(" + expr + ", " + string(format) + ")";
        }
        String expr = emit(tc.expr());
        if ("String".equals(tc.type()) || "Number".equals(tc.type()) || "Boolean".equals(tc.type())) {
            expr = required(tc.expr(), expr);
        }
        return switch (tc.type()) {
            case "String" -> lib("toString") + "(" + expr + ")";
            case "Number" -> format != null ? todo("Number coercion with a format", format) : "cml.toDecimal(" + expr + ")";
            case "Boolean" -> "cml.toBoolean(" + expr + ")";
            case "Object", "Array", "Any" -> expr;
            default -> todo("coercion to type", tc.type());
        };
    }

    private String typeCheck(String expr, String type) {
        return switch (type) {
            case "String" -> lib("isString") + "(" + expr + ")";
            case "Number" -> lib("isNumber") + "(" + expr + ")";
            case "Boolean" -> "std.isBoolean(" + expr + ")";
            case "Object" -> "std.isObject(" + expr + ")";
            case "Array" -> "std.isArray(" + expr + ")";
            case "Function" -> "std.isFunction(" + expr + ")";
            case "Null" -> "(" + expr + " == null)";
            case "Any" -> "true";
            default -> todo("type check", "is " + type);
        };
    }

    // -- Functions

    private String emitCall(FunctionCall fc) {
        String name = fc.name();
        List<DataWeaveAst> args = fc.args();
        Binding binding = lookup(name);
        if (binding != null) {
            return binding.name() + "(" + emitAll(args) + ")";
        }
        if ("reduce".equals(name)) {
            return emitReduce(args);
        }
        if ("replace".equals(name)) {
            return emitReplace(args);
        }
        if (DATE_KEY.equals(name)) {
            return isDateValue(args.get(0)) ? emitDateKey(args.get(0)) : emit(args.get(0));
        }
        if (("min".equals(name) || "max".equals(name)) && args.size() == 1 && isDateArray(args.get(0))) {
            return lib(name + "By") + "(" + required(args.get(0), emit(args.get(0))) + ", cml.dateKey)";
        }
        FunctionArg functionArg = FUNCTION_ARGS.get(name);
        if (functionArg != null) {
            if (KEY_FUNCTIONS.contains(name) && args.size() == 2) {
                args = List.of(args.get(0), dateKey(args.get(1)));
            }
            String target = switch (name) {
                case "takeWhile", "dropWhile" -> "ds.arrays." + name;
                case "then" -> lib("pipe"); // then is a Jsonnet keyword
                default -> lib(name);
            };
            return call(name, target, args, 2, functionArg);
        }
        if (DS_STRINGS.contains(name)) {
            if (args.size() == 1) {
                return lib("nullSafe") + "(ds.strings." + name + ", " + emit(args.get(0)) + ")";
            }
            // the string can be a number
            return args.isEmpty()
                    ? wrongArguments(name, args)
                    : "ds.strings." + name + "(" + (args.get(0) instanceof StringLit
                            ? emit(args.get(0)) : lib("toString") + "(" + emit(args.get(0)) + ")")
                      + ", " + emitAll(args.subList(1, args.size())) + ")";
        }
        if (LIB_FUNCTIONS_1.contains(name)) {
            return call(name, NULL_FAILING_FUNCTIONS.contains(name) ? nullSensitive(name) : lib(name), args, 1, null);
        }
        if (LIB_FUNCTIONS_2.contains(name)) {
            if (isRegex(args, 1) && ("contains".equals(name) || "splitBy".equals(name))) {
                // contains /re/ -> any match; splitBy /re/ -> split on the matches
                String fn = "contains".equals(name) ? "containsMatch" : "splitByMatch";
                String scan = "contains".equals(name) ? "ds.scan" : "ds.splitBy";
                return lib(fn) + "(" + emit(args.get(0)) + ", " + scan + ", " + regex(args.get(1)) + ")";
            }
            return call(name, NULL_PASSING_FUNCTIONS.contains(name) ? nullSensitive(name) : lib(name), args, 2, null);
        }
        return switch (name) {
            case "matches", "scan", "find" -> args.size() == 2
                    ? lib("regex") + "(ds." + name + ", " + emit(args.get(0)) + ", " + regex(args.get(1)) + ", "
                      + ("matches".equals(name) ? "false" : "scan".equals(name) ? "null" : "[]") + ")"
                    : wrongArguments(name, args);
            // numbers
            case "ceil", "floor" -> call(name, nullSensitive(name), args, 1, null);
            case "sqrt" -> call(name, "std.sqrt", args, 1, null);
            case "pow", "mod" -> call(name, nullSensitive(name), args, 2, null);
            case "random" -> call(name, "ds.math.random", args, 0, null);
            case "randomInt" -> call(name, "ds.math.randomInt", args, 1, null);
            // objects and arrays
            case "mergeWith" -> call(name, "ds.objects.mergeWith", args, 2, null);
            case "unzip" -> call(name, "ds.unzip", args, 1, null);
            case "to" -> call(name, lib("range"), args, 2, null);
            // others
            case "now" -> call(name, "cml.now", args, 0, null);
            case "uuid" -> call(name, "cml.uuid", args, 0, null);
            case "p" -> args.size() == 1 && leadingText(args.get(0)).startsWith(SECURE_PROPERTY)
                    ? todo("property of the Mule Secure Configuration Properties module", leadingText(args.get(0)))
                    : call(name, "cml.properties", args, 1, null);
            case "log" -> emitLog(args);
            case "fail" -> args.size() == 1 ? "error " + operand(args.get(0)) : wrongArguments(name, args);
            case "read", "write" -> emitReadWrite(name, args);
            default -> todo("unknown function", name);
        };
    }

    // The text an expression starts with, or an empty string
    private static String leadingText(DataWeaveAst node) {
        DataWeaveAst n = unwrap(node);
        if (n instanceof BinaryOp op && "++".equals(op.op())) {
            return leadingText(op.left());
        }
        if (n instanceof DefaultExpr def) {
            return leadingText(def.expr());
        }
        if (n instanceof Interpolation i) {
            return leadingText(i.parts().get(0));
        }
        return n instanceof StringLit s ? s.value() : "";
    }

    // The function of orderBy and others with, when it gives a date or time, the key to compare it with
    private static DataWeaveAst dateKey(DataWeaveAst function) {
        if (function instanceof Lambda lambda) {
            return new Lambda(lambda.params(), new FunctionCall(DATE_KEY, List.of(lambda.body())));
        }
        return containsDollar(function) ? new FunctionCall(DATE_KEY, List.of(function)) : function;
    }

    private String emitReplace(List<DataWeaveAst> args) {
        if (args.size() != 3) {
            return wrongArguments("replace", args);
        }
        DataWeaveAst replacement = args.get(2);
        if (replacement instanceof Lambda || containsDollar(replacement)) {
            // replace /regex/ with ($[1] ++ ...): the function is given the match and its groups
            if (!isRegex(args, 1)) {
                return todo("replace of a string with a function", "replace");
            }
            String regex = regex(args.get(1));
            String input = emit(args.get(0));
            String text = freshNames(List.of("text")).get(0);
            scopes.push(Map.of("$" + text, new Binding(text, Binding.VALUE))); // reserve the name
            try {
                return "(local " + text + " = " + input + ";\n" + lib("replaceMatches") + "(" + text + ", ds.find(" + text
                       + ", " + regex + "), ds.scan(" + text + ", " + regex + "), "
                       + emitFunctionArg(replacement, List.of("match")) + "))";
            } finally {
                scopes.pop();
            }
        }
        if (isRegex(args, 1)) {
            return nullSensitive("replaceRegex") + "(ds.replace, " + emit(args.get(0)) + ", " + regex(args.get(1)) + ", "
                   + emit(args.get(2)) + ")";
        }
        return call("replace", nullSensitive("replace"), args, 3, null);
    }

    private String emitLog(List<DataWeaveAst> args) {
        // log(value) and log(prefix, value) return the value
        if (args.size() == 1) {
            return emit(args.get(0));
        }
        if (args.size() == 2) {
            return "std.trace(" + lib("str") + "(" + emit(args.get(0)) + "), " + emit(args.get(1)) + ")";
        }
        return wrongArguments("log", args);
    }

    private String emitReadWrite(String name, List<DataWeaveAst> args) {
        if (args.isEmpty() || args.size() > 3) {
            return wrongArguments(name, args);
        }
        if (args.size() == 3) {
            return todo(name + " with reader or writer properties", name);
        }
        if (args.size() == 1) {
            // the default is the DataWeave format (application/dw); read accepts JSON as DataWeave
            return "read".equals(name)
                    ? "ds.read(" + emit(args.get(0)) + ", " + string("application/json") + ")"
                    : todo("write in the DataWeave format", "write without a media type");
        }
        if ("write".equals(name) && args.get(1) instanceof StringLit mt && "application/json".equals(mt.value())) {
            return "std.manifestJsonEx(" + emit(args.get(0)) + ", \"  \")";
        }
        return "ds." + name + "(" + emit(args.get(0)) + ", " + emit(args.get(1)) + ")";
    }

    private static boolean isRegex(List<DataWeaveAst> args, int index) {
        return args.size() > index && args.get(index) instanceof RegexLit;
    }

    // A regular expression argument: a regex literal, or a string used as pattern
    private String regex(DataWeaveAst arg) {
        if (arg instanceof RegexLit r) {
            return string(r.pattern());
        }
        return emit(arg);
    }

    // target(args...), where the argument at the position of functionArg is a function
    private String call(String name, String target, List<DataWeaveAst> args, int arity, FunctionArg functionArg) {
        if (args.size() != arity) {
            return wrongArguments(name, args);
        }
        List<String> emitted = new ArrayList<>();
        boolean rawItems = functionArg != null && readsItemAttributes(args.get(functionArg.position()));
        for (int i = 0; i < args.size(); i++) {
            if (functionArg != null && i == functionArg.position()) {
                emitted.add(emitFunctionArg(args.get(i), functionArg.params(), rawItems));
            } else if (rawItems && i == 0) {
                // keep XML elements with only text as objects, as the function reads their attributes
                emitted.add(emitSelector(args.get(i), true));
            } else {
                emitted.add(argument(emit(args.get(i))));
            }
        }
        return target + "(" + String.join(", ", emitted) + ")";
    }

    private String wrongArguments(String name, List<DataWeaveAst> args) {
        return todo("unexpected number of arguments (" + args.size() + ")", name);
    }

    private String emitReduce(List<DataWeaveAst> args) {
        if (args.size() != 2) {
            return wrongArguments("reduce", args);
        }
        String array = emit(args.get(0));
        DataWeaveAst fn = args.get(1);
        if (fn instanceof Lambda lam) {
            // (item, acc = init) -> body; without an initial value the accumulator starts with the first item
            if (lam.params().size() != 2) {
                return todo("reduce with a lambda of " + lam.params().size() + " parameter(s)", "reduce");
            }
            DataWeaveAst init = lam.params().get(1).defaultValue();
            Lambda withoutInit = new Lambda(
                    List.of(lam.params().get(0), new LambdaParam(lam.params().get(1).name(), null)), lam.body());
            String function = emitLambda(withoutInit, 2);
            if (init != null) {
                return lib("reduce") + "(" + array + ", " + function + ", " + emitBody(init) + ")";
            }
            return lib("reduce1") + "(" + array + ", " + function + ")";
        }
        return lib("reduce1") + "(" + array + ", " + emitFunctionArg(fn, List.of("item", "acc")) + ")";
    }

    // A function argument of a higher-order function, which DataWeave calls with params.size() arguments
    private String emitFunctionArg(DataWeaveAst arg, List<String> params) {
        return emitFunctionArg(arg, params, false);
    }

    // rawItem: the first parameter is an XML element kept as an object, because the function reads its attributes
    private String emitFunctionArg(DataWeaveAst arg, List<String> params, boolean rawItem) {
        if (arg instanceof Lambda lam) {
            if (lam.params().size() > params.size()) {
                return todo("lambda with " + lam.params().size() + " parameters", "expected at most " + params.size());
            }
            return emitLambda(lam, params.size(), rawItem);
        }
        if (containsDollar(arg)) {
            return emitImplicitLambda(arg, params, rawItem);
        }
        if (arg instanceof Identifier id && lookup(id.name()) != null && lookup(id.name()).arity() >= 0) {
            // a function by name: pass the arguments it accepts
            Binding fn = lookup(id.name());
            if (fn.arity() > params.size()) {
                return todo("function with " + fn.arity() + " parameters", id.name());
            }
            if (fn.arity() == params.size()) {
                return fn.name();
            }
            List<String> names = freshNames(params);
            return "function(" + String.join(", ", names) + ") " + fn.name() + "("
                   + String.join(", ", names.subList(0, fn.arity())) + ")";
        }
        // an expression that gives a function
        return lib("fn") + "(" + emit(arg) + ")";
    }

    // An expression with $, $$, $$$ (such as payload map $.name): a function of the parameters
    private String emitImplicitLambda(DataWeaveAst body, List<String> params) {
        return emitImplicitLambda(body, params, false);
    }

    private String emitImplicitLambda(DataWeaveAst body, List<String> params, boolean rawItem) {
        List<String> names = freshNames(params);
        Map<String, Binding> scope = new HashMap<>();
        for (int i = 0; i < names.size(); i++) {
            // reserve the names
            scope.put("$" + names.get(i), new Binding(names.get(i), Binding.VALUE, null, rawItem && i == 0));
        }
        List<String> saved = dollars;
        dollars = names;
        scopes.push(scope);
        try {
            return "function(" + String.join(", ", names) + ") " + emitBody(body);
        } finally {
            scopes.pop();
            dollars = saved;
        }
    }

    // A lambda with at least the given number of parameters (DataWeave passes arguments a lambda does not declare)
    private String emitLambda(Lambda lam, int arity) {
        return emitLambda(lam, arity, false);
    }

    private String emitLambda(Lambda lam, int arity, boolean rawFirst) {
        Map<String, Binding> scope = new HashMap<>();
        List<String> params = new ArrayList<>();
        Set<String> used = new HashSet<>();
        for (int i = 0; i < lam.params().size(); i++) {
            LambdaParam param = lam.params().get(i);
            String name = jsonnetName(param.name());
            used.add(name);
            String p = name;
            if (param.defaultValue() != null) {
                p += " = " + emitBody(param.defaultValue());
            }
            params.add(p);
            scope.put(param.name(), new Binding(name, Binding.VALUE, null, rawFirst && i == 0));
        }
        for (int i = lam.params().size(); i < arity; i++) {
            String name = "_" + i;
            while (used.contains(name)) {
                name = "_" + name;
            }
            params.add(name);
        }
        List<String> saved = dollars;
        dollars = null;
        scopes.push(scope);
        try {
            return "function(" + String.join(", ", params) + ") " + emitBody(lam.body());
        } finally {
            scopes.pop();
            dollars = saved;
        }
    }

    // Names for the given parameters that do not hide a variable in scope
    private List<String> freshNames(List<String> params) {
        List<String> names = new ArrayList<>();
        for (String param : params) {
            String name = param;
            int n = 1;
            while (isNameInScope(name) || names.contains(name)) {
                name = param + ++n;
            }
            names.add(name);
        }
        return names;
    }

    // Whether a function argument reads the attributes of its (first) parameter: (e) -> e.@id, $.@id or $.@
    private static boolean readsItemAttributes(DataWeaveAst fn) {
        Predicate<DataWeaveAst> item;
        DataWeaveAst body;
        if (fn instanceof Lambda lam) {
            if (lam.params().isEmpty()) {
                return false;
            }
            String name = lam.params().get(0).name();
            item = n -> n instanceof Identifier id && id.name().equals(name);
            body = lam.body();
        } else {
            item = n -> n instanceof Dollar d && d.level() == 1;
            body = fn;
        }
        return anyNode(body, n -> (n instanceof AttributeAccess aa && item.test(aa.object()))
                || (n instanceof AllAttributes all && item.test(all.object())));
    }

    private static boolean anyNode(DataWeaveAst node, Predicate<DataWeaveAst> predicate) {
        if (node == null) {
            return false;
        }
        if (predicate.test(node)) {
            return true;
        }
        for (Object child : children(node)) {
            if (child instanceof DataWeaveAst c && anyNode(c, predicate)) {
                return true;
            }
        }
        return false;
    }

    // The child nodes of a node (its record components that are nodes or lists of nodes)
    private static List<Object> children(DataWeaveAst node) {
        List<Object> children = new ArrayList<>();
        for (RecordComponent component : node.getClass().getRecordComponents()) {
            Object value;
            try {
                value = component.getAccessor().invoke(node);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
            if (value instanceof DataWeaveAst) {
                children.add(value);
            } else if (value instanceof List<?> list) {
                children.addAll(list);
            }
        }
        return children;
    }

    // Whether the node uses $, $$ or $$$ of the enclosing implicit lambda; not those of a nested function argument
    private static boolean containsDollar(DataWeaveAst node) {
        if (node == null || node instanceof Lambda) {
            return false;
        }
        if (node instanceof Dollar) {
            return true;
        }
        if (node instanceof FilterSelector fs) {
            return containsDollar(fs.object());
        }
        if (node instanceof FunctionCall fc) {
            FunctionArg functionArg = FUNCTION_ARGS.get(fc.name());
            for (int i = 0; i < fc.args().size(); i++) {
                if ((functionArg == null || i != functionArg.position()) && containsDollar(fc.args().get(i))) {
                    return true;
                }
            }
            return false;
        }
        for (Object child : children(node)) {
            if (child instanceof DataWeaveAst c && containsDollar(c)) {
                return true;
            }
        }
        return false;
    }

    // -- Match

    private String emitMatch(Match m) {
        String value = "match" + (matchCount++ == 0 ? "" : String.valueOf(matchCount));
        StringBuilder sb = new StringBuilder("(local ").append(value).append(" = ").append(emit(m.expr())).append(";\n");
        scopes.push(Map.of("$" + value, new Binding(value, Binding.VALUE))); // reserve the name
        try {
            for (MatchCase c : m.cases()) {
                if (c.otherwise()) {
                    return sb.append(emit(c.body())).append(')').toString();
                }
                sb.append("if ").append(emitCaseCondition(c, value)).append(" then ").append(emitCaseBody(c, value))
                        .append("\nelse ");
            }
            return sb.append("error 'No case of the match expression matched: ' + std.toString(").append(value)
                    .append("))").toString();
        } finally {
            scopes.pop();
        }
    }

    // The value a case binds: the matched value, or for a regular expression the matched groups
    private static String caseValue(MatchCase c, String value) {
        return c.regex() != null ? "ds.scan(" + value + ", " + string(c.regex()) + ")[0]" : value;
    }

    private String emitCaseCondition(MatchCase c, String value) {
        List<String> conditions = new ArrayList<>();
        if (c.regex() != null) {
            conditions.add(lib("isString") + "(" + value + ") && ds.matches(" + value + ", " + string(c.regex()) + ")");
        }
        if (c.literal() != null) {
            conditions.add(value + " == " + operand(c.literal()));
        }
        if (c.type() != null) {
            conditions.add(typeCheck(value, c.type()));
        }
        if (c.guard() != null) {
            if (c.binding() != null) {
                String name = jsonnetName(c.binding());
                scopes.push(Map.of(c.binding(), new Binding(name, Binding.VALUE)));
                try {
                    conditions.add("(local " + name + " = " + caseValue(c, value) + "; " + emit(c.guard()) + ")");
                } finally {
                    scopes.pop();
                }
            } else {
                conditions.add(operand(c.guard()));
            }
        }
        return conditions.isEmpty() ? "true" : String.join(" && ", conditions);
    }

    private String emitCaseBody(MatchCase c, String value) {
        if (c.binding() == null) {
            return emit(c.body());
        }
        String name = jsonnetName(c.binding());
        scopes.push(Map.of(c.binding(), new Binding(name, Binding.VALUE)));
        try {
            return "(local " + name + " = " + caseValue(c, value) + "; " + emit(c.body()) + ")";
        } finally {
            scopes.pop();
        }
    }

    // -- Declarations

    private String emitBlock(Block block) {
        Map<String, Binding> scope = new HashMap<>();
        Set<String> functions = new HashSet<>();
        StringBuilder sb = new StringBuilder();
        scopes.push(scope);
        for (DataWeaveAst decl : block.declarations()) {
            if (decl instanceof VarDecl vd) {
                int arity = vd.value() instanceof Lambda lam ? lam.params().size() : Binding.VALUE;
                TypeCoercion date = unwrap(vd.value()) instanceof TypeCoercion tc && DATE_TYPES.contains(tc.type())
                        ? tc : null;
                // (a variable that can be a date written in a format is not an ISO-8601 string)
                boolean dateValue = isDateValue(vd.value())
                        && !anyNode(vd.value(), n -> n instanceof TypeCoercion tc && tc.properties().containsKey("format"));
                scope.put(vd.name(), new Binding(jsonnetName(vd.name()), arity, date, false, dateValue));
            } else if (decl instanceof FunDecl fd) {
                if (!functions.add(fd.name())) {
                    sb.append(todoComment("overloaded function", fd.name()));
                }
                scope.put(fd.name(), new Binding(jsonnetName(fd.name()), fd.params().size()));
            }
        }
        try {
            List<String> bindings = new ArrayList<>();
            for (DataWeaveAst decl : block.declarations()) {
                if (decl instanceof VarDecl vd) {
                    // a variable with a date keeps it as an ISO-8601 string
                    String value = scope.get(vd.name()).date() != null ? emitDate(vd.value()) : emit(vd.value());
                    bindings.add(jsonnetName(vd.name()) + " = " + value);
                } else if (decl instanceof FunDecl fd) {
                    bindings.add(emitFunDecl(fd));
                } else if (decl instanceof Unsupported u) {
                    sb.append(todoComment(u.reason(), u.originalText()));
                } else {
                    sb.append(todoComment("unsupported declaration", decl.getClass().getSimpleName()));
                }
            }
            if (!bindings.isEmpty()) {
                // one local: the functions may call each other
                sb.append("local ").append(String.join(",\n      ", bindings)).append(";\n");
            }
            return sb.append(emit(block.expr())).toString();
        } finally {
            scopes.pop();
        }
    }

    private String emitFunDecl(FunDecl fd) {
        Map<String, Binding> scope = new HashMap<>();
        List<String> params = new ArrayList<>();
        for (LambdaParam param : fd.params()) {
            String name = jsonnetName(param.name());
            params.add(param.defaultValue() != null ? name + " = " + emit(param.defaultValue()) : name);
            scope.put(param.name(), new Binding(name, Binding.VALUE));
        }
        List<String> saved = dollars;
        dollars = null;
        scopes.push(scope);
        try {
            return jsonnetName(fd.name()) + "(" + String.join(", ", params) + ") = " + emit(fd.body());
        } finally {
            scopes.pop();
            dollars = saved;
        }
    }

    // -- Helpers

    private Binding lookup(String name) {
        for (Map<String, Binding> scope : scopes) {
            Binding binding = scope.get(name);
            if (binding != null) {
                return binding;
            }
        }
        return null;
    }

    private boolean isNameInScope(String jsonnetName) {
        if (JSONNET_RESERVED.contains(jsonnetName)) {
            return true;
        }
        for (Map<String, Binding> scope : scopes) {
            for (Binding binding : scope.values()) {
                if (binding.name().equals(jsonnetName)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static String jsonnetName(String name) {
        return JSONNET_RESERVED.contains(name) ? name + "_" : name;
    }

    private String lib(String function) {
        needsDataWeaveLib = true;
        return "dw." + function;
    }

    // A function that fails on null, or gives null when a default catches that
    private String nullSensitive(String function) {
        needsDataWeaveLib = true;
        return (nullable ? "dw.opt." : "dw.") + function;
    }

    // A construct that cannot be converted, in place of an expression
    private String todo(String reason, String text) {
        String comment = todoComment(reason, text);
        return comment.isEmpty() ? "null" : comment.substring(0, comment.length() - 1) + " null";
    }

    // A construct that cannot be converted, as a line before the expression
    private String todoComment(String reason, String text) {
        todoCount++;
        if (!includeComments) {
            return "";
        }
        String comment = reason + (text != null && !text.isEmpty() ? ": " + text : "");
        return "/* TODO: manual conversion needed -- " + comment.replace("*/", "* /") + " */\n";
    }

    private static String indent(String text) {
        return "  " + text.replace("\n", "\n  ");
    }

    /** A Jsonnet string literal. */
    static String string(String value) {
        StringBuilder sb = new StringBuilder("\"");
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            switch (ch) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                case '\b' -> sb.append("\\b");
                case '\f' -> sb.append("\\f");
                default -> {
                    if (ch < 0x20) {
                        sb.append(String.format("\\u%04x", (int) ch));
                    } else {
                        sb.append(ch);
                    }
                }
            }
        }
        return sb.append('"').toString();
    }
}
