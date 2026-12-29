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
package org.apache.camel.language.jq;

import java.util.Collection;
import java.util.List;
import java.util.Map;

import net.thisptr.jackson.jq.v2.core.EnvironmentBuilder;
import net.thisptr.jackson.jq.v2.core.version.Versions;
import net.thisptr.jackson.jq.v2.json.JsonNodeType;
import net.thisptr.jackson.jq.v2.json.JsonProvider;
import net.thisptr.jackson.jq.v2.json.impl.jackson3.Jackson3JsonProvider;
import net.thisptr.jackson.jq.v2.spi.BindContext;
import net.thisptr.jackson.jq.v2.spi.Expression;
import net.thisptr.jackson.jq.v2.spi.Function;
import net.thisptr.jackson.jq.v2.spi.FunctionParameter;
import net.thisptr.jackson.jq.v2.spi.FunctionSignature;
import net.thisptr.jackson.jq.v2.spi.JqFunction;
import net.thisptr.jackson.jq.v2.spi.JqLibrary;
import net.thisptr.jackson.jq.v2.spi.Output;
import net.thisptr.jackson.jq.v2.spi.RuntimeContext;
import net.thisptr.jackson.jq.v2.spi.annotations.FunctionRegistration;
import net.thisptr.jackson.jq.v2.spi.exception.JsonQueryException;
import net.thisptr.jackson.jq.v2.spi.path.Path;
import net.thisptr.jackson.jq.v2.spi.path.UntrackedPath;
import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.StreamCache;
import org.apache.camel.util.concurrent.ContextValue;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.JsonNode;

/**
 * The Camel supplied jq functions.
 * <p/>
 * A new function must be annotated with {@link FunctionRegistration}, listed in
 * {@code META-INF/services/net.thisptr.jackson.jq.v2.spi.Function} and added to {@link #CAMEL_FUNCTIONS}. The
 * {@code ServiceLoader} lookup brings the functions to an environment that Camel does not build, such as one from a CDI
 * producer, as a built environment cannot be changed. There a function of the same signature in another jar may win, as
 * jackson-jq resolves such a clash in classpath order.
 */
public final class JqFunctions {

    public static final ContextValue<Exchange> EXCHANGE_LOCAL = ContextValue.newThreadLocal("JqExchange");

    private static final Logger LOGGER = LoggerFactory.getLogger(JqFunctions.class);

    private static final Map<FunctionSignature, Function> CAMEL_FUNCTIONS = Map.ofEntries(
            Map.entry(FunctionSignature.of(Header.NAME, 1), new Header()),
            Map.entry(FunctionSignature.of(Header.NAME, 2), new Header()),
            Map.entry(FunctionSignature.of(Property.NAME, 1), new Property()),
            Map.entry(FunctionSignature.of(Property.NAME, 2), new Property()),
            Map.entry(FunctionSignature.of(Constant.NAME, 1), new Constant()),
            Map.entry(FunctionSignature.of(Constant.NAME, 2), new Constant()),
            Map.entry(FunctionSignature.of(Variable.NAME, 1), new Variable()),
            Map.entry(FunctionSignature.of(Variable.NAME, 2), new Variable()),
            Map.entry(FunctionSignature.of(Body.NAME, 0), new Body()));

    /**
     * The jq builtins that jackson-jq does not have, written in jq as jq 1.7 defines them: IN tests whether a value is
     * one of a stream of values, as in {@code .country | IN("DK", "SE")}, and INDEX makes an object of a stream keyed
     * by an expression (CAMEL-28469). An AI model, or a person who knows jq, writes them.
     */
    static final List<JqFunction> JQ_FUNCTIONS = List.of(
            JqFunction.of("IN", List.of(FunctionParameter.ofFilter("s")), "any(s == .; .)"),
            JqFunction.of("IN", List.of(FunctionParameter.ofFilter("src"), FunctionParameter.ofFilter("s")),
                    "any(src == s; .)"),
            JqFunction.of("INDEX", List.of(FunctionParameter.ofFilter("stream"), FunctionParameter.ofFilter("idx_expr")),
                    "reduce stream as $row ({}; .[$row | idx_expr | tostring] |= $row)"),
            JqFunction.of("INDEX", List.of(FunctionParameter.ofFilter("idx_expr")), "INDEX(.[]; idx_expr)"));

    private JqFunctions() {
    }

    /**
     * The jq builtins of {@link #JQ_FUNCTIONS} as a library, which the {@code ServiceLoader} lookup brings to an
     * environment that Camel does not build.
     */
    public static class Library implements JqLibrary {
        @Override
        public List<JqFunction> getJqFunctions() {
            return JQ_FUNCTIONS;
        }
    }

    /**
     * Creates an environment builder with the jq builtins, the functions and modules found on the classpath, and the
     * Camel functions in this class. The Camel functions are defined on the builder, so they win over a function of the
     * same signature in another jar.
     */
    public static EnvironmentBuilder<JsonNode> newEnvironmentBuilder(CamelContext camelContext) {
        ClassLoader classLoader = camelContext != null && camelContext.getApplicationContextClassLoader() != null
                ? camelContext.getApplicationContextClassLoader()
                : JqFunctions.class.getClassLoader();
        EnvironmentBuilder<JsonNode> builder
                = EnvironmentBuilder.withDefaultLoaders(Jackson3JsonProvider.getInstance(), Versions.JQ_1_7, classLoader);
        CAMEL_FUNCTIONS.forEach(builder::defineFunction);
        JQ_FUNCTIONS.forEach(builder::defineJqFunction);
        return builder;
    }

    /**
     * Adds the functions bound in the registry. A function bound as {@code name/arity} gets that arity, otherwise it is
     * variadic. A function with the signature of a Camel function is skipped, as the Camel function wins.
     */
    public static void loadFromRegistry(CamelContext camelContext, EnvironmentBuilder<JsonNode> builder) {
        Map<String, Function> fromRegistry = camelContext.getRegistry().findByTypeWithName(Function.class);
        if (fromRegistry != null) {
            LOGGER.debug("Loading {} jq functions from Registry", fromRegistry.size());
            fromRegistry.forEach((name, function) -> {
                FunctionSignature signature = signature(name);
                if (CAMEL_FUNCTIONS.containsKey(signature)) {
                    LOGGER.warn("Ignoring the jq function {} from the registry, as it has the name of a Camel jq function",
                            name);
                } else {
                    builder.defineFunction(signature, function);
                }
            });
        }
    }

    private static FunctionSignature signature(String name) {
        int pos = name.lastIndexOf('/');
        if (pos > 0) {
            try {
                return FunctionSignature.of(name.substring(0, pos), Integer.parseInt(name.substring(pos + 1)));
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException(
                        "Invalid jq function name in the registry, expected name/arity: " + name, e);
            }
        }
        return FunctionSignature.ofVariadic(name);
    }

    private static <J> String asText(JsonProvider<J> provider, J node) {
        JsonNodeType type = provider.getNodeType(node);
        if (type == JsonNodeType.STRING) {
            return provider.getString(node);
        } else if (type == JsonNodeType.NULL) {
            return null;
        }
        return provider.format(node);
    }

    private static <J> void emit(Output<J> output, J node) throws JsonQueryException {
        // the value is not a part of the input: it has no path there, which without a path that says so fails a later
        // step of the expression that reads a field of it
        output.emit(node, UntrackedPath.getInstance());
    }

    private static <J> void emitText(JsonProvider<J> provider, Output<J> output, String text) throws JsonQueryException {
        emit(output, text == null ? provider.createNull() : provider.createString(text));
    }

    private static <J> boolean isContainer(JsonProvider<J> provider, J node) {
        JsonNodeType type = provider.getNodeType(node);
        return type == JsonNodeType.OBJECT || type == JsonNodeType.ARRAY;
    }

    /**
     * The JSON of a value that is an object or a list: a Map, a Collection, or a JSON node that is an object or an
     * array.
     *
     * @return null when the value is anything else, which is used as text
     */
    private static JsonNode asJson(Exchange exchange, Object value) {
        if (value instanceof JsonNode node) {
            return node.isContainer() ? node : null;
        } else if (value instanceof Map || value instanceof Collection) {
            // there is only a converter from Map (and not from List) to JsonNode
            JsonNode node = exchange.getContext().getTypeConverter()
                    .convertTo(JsonNode.class, exchange, Map.of("value", value));
            return node != null ? node.get("value") : null;
        } else if (JqExpression.isJackson2Node(value)) {
            // Jackson 3 cannot convert a Jackson 2 node, whose text is its JSON
            JsonNode node = exchange.getContext().getTypeConverter().convertTo(JsonNode.class, exchange, value.toString());
            return node != null && node.isContainer() ? node : null;
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private static <J> void emitJson(JsonProvider<J> provider, Output<J> output, JsonNode node) throws JsonQueryException {
        // an environment that Camel does not build can have another provider
        emit(output, provider instanceof Jackson3JsonProvider ? (J) node : provider.parse(node.toString()));
    }

    public abstract static class ExchangeAwareFunction implements Function {
        @Override
        public <C extends RuntimeContext, J> Expression<C, J> bind(BindContext<J> bindCtx, List<Expression<C, J>> args)
                throws JsonQueryException {
            JsonProvider<J> provider = bindCtx.getJsonProvider();
            return (context, in, ipath, output) -> {
                Exchange exchange = EXCHANGE_LOCAL.get();
                if (exchange != null) {
                    doApply(provider, context, args, in, ipath, output, exchange);
                }
            };
        }

        protected abstract <C extends RuntimeContext, J> void doApply(
                JsonProvider<J> provider,
                C context,
                List<Expression<C, J>> args,
                J in,
                Path<J> ipath,
                Output<J> output,
                Exchange exchange)
                throws JsonQueryException;
    }

    /**
     * Evaluates the name argument, and the optional default value argument, and emits the value looked up with them. A
     * Map, a List or a JSON object or array is emitted as JSON, and any other value as text.
     */
    public abstract static class NamedValueFunction extends ExchangeAwareFunction {
        @Override
        protected <C extends RuntimeContext, J> void doApply(
                JsonProvider<J> provider,
                C context,
                List<Expression<C, J>> args,
                J in,
                Path<J> ipath,
                Output<J> output,
                Exchange exchange)
                throws JsonQueryException {
            args.get(0).apply(context, in, ipath, (name, namePath) -> {
                String key = asText(provider, name);
                JsonNode json = asJson(exchange, lookup(exchange, key));
                if (args.size() == 2) {
                    args.get(1).apply(context, in, ipath, (defval, defvalPath) -> {
                        if (json != null) {
                            emitJson(provider, output, json);
                        } else if (isContainer(provider, defval) && lookup(exchange, key) == null) {
                            emit(output, defval);
                        } else {
                            emitText(provider, output, lookup(exchange, key, asText(provider, defval)));
                        }
                    });
                } else if (json != null) {
                    emitJson(provider, output, json);
                } else {
                    emitText(provider, output, lookup(exchange, key, null));
                }
            });
        }

        /**
         * Looks up the value as it is, to tell whether it is JSON.
         */
        protected Object lookup(Exchange exchange, String name) {
            return null;
        }

        /**
         * Looks up the value as text.
         */
        protected abstract String lookup(Exchange exchange, String name, String defaultValue);
    }

    /**
     * A function that allow to retrieve an {@link org.apache.camel.Message} header value as part of JQ expression
     * evaluation.
     *
     * As example, the following JQ expression sets the {@code .name} property to the value of the header named
     * {@code CommitterName}.
     *
     * <pre>
     * {@code
     * .name = header(\"CommitterName\")"
     * }
     * </pre>
     *
     */
    @FunctionRegistration(name = Header.NAME, nargs = 1)
    @FunctionRegistration(name = Header.NAME, nargs = 2)
    public static class Header extends NamedValueFunction {
        public static final String NAME = "header";

        @Override
        protected Object lookup(Exchange exchange, String name) {
            return exchange.getMessage().getHeader(name);
        }

        @Override
        protected String lookup(Exchange exchange, String name, String defaultValue) {
            return exchange.getMessage().getHeader(name, defaultValue, String.class);
        }
    }

    /**
     * A function that allow to retrieve an {@link org.apache.camel.Message} property value as part of JQ expression
     * evaluation.
     *
     * As example, the following JQ expression sets the {@code .name} property to the value of the header named
     * {@code CommitterName}.
     *
     * <pre>
     * {@code
     * .name = property(\"CommitterName\")"
     * }
     * </pre>
     *
     */
    @FunctionRegistration(name = Property.NAME, nargs = 1)
    @FunctionRegistration(name = Property.NAME, nargs = 2)
    public static class Property extends NamedValueFunction {
        public static final String NAME = "property";

        @Override
        protected Object lookup(Exchange exchange, String name) {
            return exchange.getProperty(name);
        }

        @Override
        protected String lookup(Exchange exchange, String name, String defaultValue) {
            return exchange.getProperty(name, defaultValue, String.class);
        }
    }

    /**
     * A function that returns a constant value as part of JQ expression evaluation.
     *
     * As example, the following JQ expression sets the {@code .name} property to the constant value Donald.
     *
     * <pre>
     * {@code
     * .name = constant(\"Donald\")"
     * }
     * </pre>
     *
     */
    @FunctionRegistration(name = Constant.NAME, nargs = 1)
    @FunctionRegistration(name = Constant.NAME, nargs = 2)
    public static class Constant implements Function {
        public static final String NAME = "constant";

        @Override
        public <C extends RuntimeContext, J> Expression<C, J> bind(BindContext<J> bindCtx, List<Expression<C, J>> args)
                throws JsonQueryException {
            JsonProvider<J> provider = bindCtx.getJsonProvider();
            return (context, in, ipath, output) -> args.get(0).apply(context, in, ipath,
                    (value, path) -> emitText(provider, output, asText(provider, value)));
        }
    }

    /**
     * A function that allow to retrieve an {@link org.apache.camel.Exchange} variable value as part of JQ expression
     * evaluation.
     *
     * As example, the following JQ expression sets the {@code .name} property to the value of the variable named
     * {@code CommitterName}.
     *
     * <pre>
     * {@code
     * .name = variable(\"CommitterName\")"
     * }
     * </pre>
     *
     */
    @FunctionRegistration(name = Variable.NAME, nargs = 1)
    @FunctionRegistration(name = Variable.NAME, nargs = 2)
    public static class Variable extends NamedValueFunction {
        public static final String NAME = "variable";

        @Override
        protected Object lookup(Exchange exchange, String name) {
            return exchange.getVariable(name);
        }

        @Override
        protected String lookup(Exchange exchange, String name, String defaultValue) {
            return exchange.getVariable(name, defaultValue, String.class);
        }
    }

    /**
     * A function that returns the message body as part of JQ expression evaluation.
     *
     * As example, the following JQ expression sets the {@code .name} property to the message body.
     *
     * <pre>
     * {@code
     * .name = body()"
     * }
     * </pre>
     *
     */
    @FunctionRegistration(name = Body.NAME, nargs = 0)
    public static class Body implements Function {
        public static final String NAME = "body";

        @Override
        public <C extends RuntimeContext, J> Expression<C, J> bind(BindContext<J> bindCtx, List<Expression<C, J>> args)
                throws JsonQueryException {
            JsonProvider<J> provider = bindCtx.getJsonProvider();
            return (context, in, ipath, output) -> {
                Exchange exchange = EXCHANGE_LOCAL.get();
                if (exchange != null) {
                    // in case you refer to the body multiple times then we need to handle stream-caching
                    Object body = exchange.getMessage().getBody();
                    if (body instanceof StreamCache sc) {
                        sc.reset();
                    }
                    emitText(provider, output, exchange.getMessage().getBody(String.class));
                }
            };
        }
    }
}
