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
package org.apache.camel.model.language;

import java.util.List;
import java.util.StringJoiner;

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlAttribute;
import jakarta.xml.bind.annotation.XmlID;
import jakarta.xml.bind.annotation.XmlRootElement;
import jakarta.xml.bind.annotation.XmlTransient;
import jakarta.xml.bind.annotation.XmlType;
import jakarta.xml.bind.annotation.XmlValue;

import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.Expression;
import org.apache.camel.ExpressionFactory;
import org.apache.camel.Predicate;
import org.apache.camel.PredicateFactory;
import org.apache.camel.builder.LanguageBuilder;
import org.apache.camel.model.HasExpressionType;
import org.apache.camel.model.ModelCamelContext;
import org.apache.camel.spi.ExpressionFactoryAware;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.PredicateFactoryAware;
import org.apache.camel.util.ObjectHelper;

/**
 * A useful base class for an expression
 */
@Metadata(label = "language", title = "Expression", description = "A useful base class for an expression")
@XmlRootElement
@XmlType(name = "expression") // must be named expression
@XmlAccessorType(XmlAccessType.FIELD)
public class ExpressionDefinition
        implements Expression, Predicate, ExpressionFactory, ExpressionFactoryAware, PredicateFactory, PredicateFactoryAware,
        HasExpressionType {

    @XmlTransient
    private Predicate predicate;
    @XmlTransient
    private Expression expressionValue;
    @XmlTransient
    private ExpressionDefinition expressionType;

    @XmlAttribute
    @XmlID
    @Metadata(description = "The id of this node.")
    private String id;
    @XmlValue
    @Metadata(required = true, description = "The expression value in your chosen language syntax.")
    private String expression;
    @XmlAttribute
    @Metadata(label = "advanced", defaultValue = "true", javaType = "java.lang.Boolean",
              description = "Whether to trim the source code to remove leading and trailing whitespaces and line breaks.")
    private String trim;
    @XmlAttribute
    @Metadata(label = "advanced", defaultValue = "false", javaType = "java.lang.Boolean",
              description = "Whether a result of the expression that is a String starting with resource: is loaded as a resource"
                            + " and its content becomes the result, e.g. a script that returns resource:templates/order.json."
                            + " The name has no scheme and is loaded from the classpath: camel run puts the files given on"
                            + " the command line on the classpath and export puts them in src/main/resources, so the same"
                            + " name works in both. A name with a scheme (file:, http: ...) or with .. fails. Let the route"
                            + " choose the name, such as a fixed folder with a name picked by the route, and do not take it"
                            + " straight from the message. Off by default; the resource: prefix on the expression text"
                            + " itself is always resolved. Applies to the expression used as a value, not as a predicate.")
    private String resolveResource;

    public ExpressionDefinition() {
    }

    public ExpressionDefinition(ExpressionDefinition source) {
        this.predicate = source.predicate;
        this.expressionValue = source.expressionValue;
        this.expressionType = source.expressionType != null ? source.expressionType.copyDefinition() : null;
        this.id = source.id;
        this.expression = source.expression;
        this.trim = source.trim;
        this.resolveResource = source.resolveResource;
    }

    public ExpressionDefinition(String expression) {
        this.expression = expression;
    }

    public ExpressionDefinition(Predicate predicate) {
        this.predicate = predicate;
    }

    public ExpressionDefinition(Expression expression) {
        this.expressionValue = expression;
    }

    protected ExpressionDefinition(AbstractBuilder<?, ?> builder) {
        this.id = builder.id;
        this.expression = builder.expression;
        this.trim = builder.trim;
        this.resolveResource = builder.resolveResource;
        this.predicate = builder.predicate;
    }

    public ExpressionDefinition copyDefinition() {
        return new ExpressionDefinition(this);
    }

    public static String getLabel(List<ExpressionDefinition> expressions) {
        StringJoiner buffer = new StringJoiner(", ");
        for (ExpressionDefinition expression : expressions) {
            buffer.add(expression.getLabel());
        }
        return buffer.toString();
    }

    @Override
    public String toString() {
        // favour using the output from expression value
        if (getExpressionValue() != null) {
            return getExpressionValue().toString();
        }

        StringBuilder sb = new StringBuilder(256);
        if (getLanguage() != null) {
            sb.append(getLanguage()).append("{");
        }
        if (getPredicate() != null) {
            sb.append(getPredicate().toString());
        } else if (getExpression() != null) {
            sb.append(getExpression());
        }
        if (getLanguage() != null) {
            sb.append("}");
        }
        return sb.toString();
    }

    public String getLanguage() {
        return "";
    }

    public String getExpression() {
        return expression;
    }

    public void setExpression(String expression) {
        this.expression = expression;
    }

    public String getId() {
        return id;
    }

    public void setId(String value) {
        this.id = value;
    }

    public Predicate getPredicate() {
        return predicate;
    }

    public Expression getExpressionValue() {
        return expressionValue;
    }

    protected void setExpressionValue(Expression expressionValue) {
        this.expressionValue = expressionValue;
    }

    @Override
    public ExpressionDefinition getExpressionType() {
        return expressionType;
    }

    @Override
    public void setExpressionType(ExpressionDefinition expressionType) {
        this.expressionType = expressionType;
    }

    public String getTrim() {
        return trim;
    }

    public void setTrim(String trim) {
        this.trim = trim;
    }

    public String getResolveResource() {
        return resolveResource;
    }

    public void setResolveResource(String resolveResource) {
        this.resolveResource = resolveResource;
    }

    public String getLabel() {
        Predicate predicate = getPredicate();
        if (predicate != null) {
            return predicate.toString();
        }
        Expression expressionValue = getExpressionValue();
        if (expressionValue != null) {
            return expressionValue.toString();
        }

        String exp = getExpression();
        return exp != null ? exp : "";
    }

    //
    // ExpressionFactory
    //

    @Override
    public ExpressionFactory getExpressionFactory() {
        return this;
    }

    @Override
    public PredicateFactory getPredicateFactory() {
        return this;
    }

    @Override
    public Expression createExpression(CamelContext camelContext) {
        return ((ModelCamelContext) camelContext).createExpression(this);
    }

    public Predicate createPredicate(CamelContext camelContext) {
        return ((ModelCamelContext) camelContext).createPredicate(this);
    }

    //
    // Expression
    //

    @Override
    public <T> T evaluate(Exchange exchange, Class<T> type) {
        if (expressionValue == null) {
            expressionValue = createExpression(exchange.getContext());
        }
        ObjectHelper.notNull(expressionValue, "expressionValue");
        return expressionValue.evaluate(exchange, type);
    }

    //
    // Predicate
    //

    @Override
    public boolean matches(Exchange exchange) {
        if (predicate == null) {
            predicate = createPredicate(exchange.getContext());
        }
        ObjectHelper.notNull(predicate, "predicate");
        return predicate.matches(exchange);
    }

    @Override
    public void init(CamelContext context) {
        if (expressionValue == null) {
            expressionValue = createExpression(context);
        }
        if (predicate == null) {
            predicate = createPredicate(context);
        }
    }

    @Override
    public void initPredicate(CamelContext context) {
        if (predicate == null) {
            predicate = createPredicate(context);
        }
    }

    /**
     * {@code AbstractBuilder} is the base expression builder.
     */
    @XmlTransient
    @SuppressWarnings("unchecked")
    protected abstract static class AbstractBuilder<T extends AbstractBuilder<T, E>, E extends ExpressionDefinition>
            implements LanguageBuilder<E> {

        private String id;
        private String expression;
        private String trim;
        private String resolveResource;
        private Predicate predicate;

        /**
         * The id of this node.
         */
        public T id(String id) {
            this.id = id;
            return (T) this;
        }

        /**
         * Whether to trim the source code to remove leading and trailing whitespaces and line breaks.
         */
        public T trim(String trim) {
            this.trim = trim;
            return (T) this;
        }

        /**
         * Whether to trim the source code to remove leading and trailing whitespaces and line breaks.
         */
        public T trim(boolean trim) {
            this.trim = Boolean.toString(trim);
            return (T) this;
        }

        /**
         * Whether a result of the expression that is a String starting with resource: is loaded as a resource and its
         * content becomes the result, e.g. a script that returns resource:templates/order.json. The name has no scheme
         * and is loaded from the classpath: camel run puts the files given on the command line on the classpath and
         * export puts them in src/main/resources, so the same name works in both. A name with a scheme (file:, http:
         * ...) or with .. fails. Let the route choose the name, such as a fixed folder with a name picked by the route,
         * and do not take it straight from the message. Off by default; the resource: prefix on the expression text
         * itself is always resolved. Applies to the expression used as a value, not as a predicate.
         */
        public T resolveResource(String resolveResource) {
            this.resolveResource = resolveResource;
            return (T) this;
        }

        /**
         * Whether a result of the expression that is a String starting with resource: is loaded as a resource and its
         * content becomes the result, e.g. a script that returns resource:templates/order.json. The name has no scheme
         * and is loaded from the classpath: camel run puts the files given on the command line on the classpath and
         * export puts them in src/main/resources, so the same name works in both. A name with a scheme (file:, http:
         * ...) or with .. fails. Let the route choose the name, such as a fixed folder with a name picked by the route,
         * and do not take it straight from the message. Off by default; the resource: prefix on the expression text
         * itself is always resolved. Applies to the expression used as a value, not as a predicate.
         */
        public T resolveResource(boolean resolveResource) {
            this.resolveResource = Boolean.toString(resolveResource);
            return (T) this;
        }

        /**
         * The expression value in your chosen language syntax.
         */
        public T expression(String expression) {
            this.expression = expression;
            return (T) this;
        }

        public T predicate(Predicate predicate) {
            this.predicate = predicate;
            return (T) this;
        }
    }
}
