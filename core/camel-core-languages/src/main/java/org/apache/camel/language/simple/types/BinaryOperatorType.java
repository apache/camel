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
package org.apache.camel.language.simple.types;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Types of binary operators supported
 */
public enum BinaryOperatorType {

    EQ,
    EQ_IGNORE,
    GT,
    GTE,
    LT,
    LTE,
    NOT_EQ,
    NOT_EQ_IGNORE,
    CONTAINS,
    NOT_CONTAINS,
    CONTAINS_IGNORECASE,
    NOT_CONTAINS_IGNORECASE,
    REGEX,
    NOT_REGEX,
    IN,
    NOT_IN,
    IS,
    NOT_IS,
    RANGE,
    NOT_RANGE,
    STARTS_WITH,
    NOT_STARTS_WITH,
    ENDS_WITH,
    NOT_ENDS_WITH,
    EQUALS,
    NOT_EQUALS,
    REGEX_FIND,
    NOT_REGEX_FIND;

    private static final Logger LOG = LoggerFactory.getLogger(BinaryOperatorType.class);

    public static BinaryOperatorType asOperator(String text) {
        if ("==".equals(text)) {
            return EQ;
        } else if ("=~".equals(text)) {
            // a regex that matches a part of the value, as in Groovy, Perl, Ruby and Bash (CAMEL-28474)
            return REGEX_FIND;
        } else if ("==~".equals(text)) {
            // a regex that matches the whole value, as in Groovy
            return REGEX;
        } else if ("equalsIgnoreCase".equals(text)) {
            return EQ_IGNORE;
        } else if ("!equalsIgnoreCase".equals(text)) {
            return NOT_EQ_IGNORE;
        } else if (">".equals(text)) {
            return GT;
        } else if (">=".equals(text)) {
            return GTE;
        } else if ("<".equals(text)) {
            return LT;
        } else if ("<=".equals(text)) {
            return LTE;
        } else if ("!=".equals(text)) {
            return NOT_EQ;
        } else if ("!=~".equals(text) || "!~".equals(text)) {
            return NOT_REGEX_FIND;
        } else if ("contains".equals(text)) {
            return CONTAINS;
        } else if ("!contains".equals(text)) {
            return NOT_CONTAINS;
        } else if ("not contains".equals(text)) {
            LOG.warn("Simple operator `not contains` is deprecated, use `!contains` instead");
            return NOT_CONTAINS;
        } else if ("containsIgnoreCase".equals(text)) {
            return CONTAINS_IGNORECASE;
        } else if ("!containsIgnoreCase".equals(text)) {
            return NOT_CONTAINS_IGNORECASE;
        } else if ("~~".equals(text)) {
            LOG.warn("Simple operator `~~` is deprecated, use `containsIgnoreCase` instead");
            return CONTAINS_IGNORECASE;
        } else if ("!~~".equals(text)) {
            LOG.warn("Simple operator `!~~` is deprecated, use `!containsIgnoreCase` instead");
            return NOT_CONTAINS_IGNORECASE;
        } else if ("regex".equals(text)) {
            return REGEX;
        } else if ("!regex".equals(text)) {
            return NOT_REGEX;
        } else if ("not regex".equals(text)) {
            LOG.warn("Simple operator `not regex` is deprecated, use `!regex` instead");
            return NOT_REGEX;
        } else if ("in".equals(text)) {
            return IN;
        } else if ("!in".equals(text)) {
            return NOT_IN;
        } else if ("not in".equals(text)) {
            // as Python and SQL write it (CAMEL-28474)
            return NOT_IN;
        } else if ("is".equals(text)) {
            return IS;
        } else if ("!is".equals(text)) {
            return NOT_IS;
        } else if ("not is".equals(text)) {
            LOG.warn("Simple operator `not is` is deprecated, use `!is` instead");
            return NOT_IS;
        } else if ("range".equals(text)) {
            return RANGE;
        } else if ("!range".equals(text)) {
            return NOT_RANGE;
        } else if ("not range".equals(text)) {
            LOG.warn("Simple operator `not range` is deprecated, use `!range` instead");
            return NOT_RANGE;
        } else if ("startsWith".equals(text)) {
            return STARTS_WITH;
        } else if ("starts with".equals(text)) {
            LOG.warn("Simple operator `starts with` is deprecated, use `startsWith` instead");
            return STARTS_WITH;
        } else if ("endsWith".equals(text)) {
            return ENDS_WITH;
        } else if ("ends with".equals(text)) {
            LOG.warn("Simple operator `ends with` is deprecated, use `endsWith` instead");
            return ENDS_WITH;
        } else if ("!startsWith".equals(text)) {
            return NOT_STARTS_WITH;
        } else if ("!endsWith".equals(text)) {
            return NOT_ENDS_WITH;
        } else if ("equals".equals(text)) {
            return EQUALS;
        } else if ("!equals".equals(text)) {
            return NOT_EQUALS;
        }
        throw new IllegalArgumentException("Operator not supported: " + text);
    }

    public static String getOperatorText(BinaryOperatorType operator) {
        if (operator == EQ) {
            return "==";
        } else if (operator == EQ_IGNORE) {
            return "equalsIgnoreCase";
        } else if (operator == GT) {
            return ">";
        } else if (operator == GTE) {
            return ">=";
        } else if (operator == LT) {
            return "<";
        } else if (operator == LTE) {
            return "<=";
        } else if (operator == NOT_EQ) {
            return "!=";
        } else if (operator == NOT_EQ_IGNORE) {
            return "!equalsIgnoreCase";
        } else if (operator == CONTAINS) {
            return "contains";
        } else if (operator == NOT_CONTAINS) {
            return "!contains";
        } else if (operator == CONTAINS_IGNORECASE) {
            return "containsIgnoreCase";
        } else if (operator == NOT_CONTAINS_IGNORECASE) {
            return "!containsIgnoreCase";
        } else if (operator == REGEX) {
            return "regex";
        } else if (operator == NOT_REGEX) {
            return "!regex";
        } else if (operator == IN) {
            return "in";
        } else if (operator == NOT_IN) {
            return "!in";
        } else if (operator == IS) {
            return "is";
        } else if (operator == NOT_IS) {
            return "!is";
        } else if (operator == RANGE) {
            return "range";
        } else if (operator == NOT_RANGE) {
            return "!range";
        } else if (operator == STARTS_WITH) {
            return "startsWith";
        } else if (operator == NOT_STARTS_WITH) {
            return "!startsWith";
        } else if (operator == ENDS_WITH) {
            return "endsWith";
        } else if (operator == NOT_ENDS_WITH) {
            return "!endsWith";
        } else if (operator == EQUALS) {
            return "equals";
        } else if (operator == NOT_EQUALS) {
            return "!equals";
        } else if (operator == REGEX_FIND) {
            return "=~";
        } else if (operator == NOT_REGEX_FIND) {
            return "!=~";
        }
        return "";
    }

    /**
     * Parameter types a binary operator supports on the right hand side.
     * <ul>
     * <li>Literal - Only literals enclosed by single quotes</li>
     * <li>LiteralWithFunction - literals which may have embedded functions enclosed by single quotes</li>
     * <li>Function - A function</li>
     * <li>NumericValue - A numeric value</li>
     * <li>BooleanValue - A boolean value</li>
     * <li>NullValue - A null value</li>
     * </ul>
     */
    public enum ParameterType {
        Literal,
        LiteralWithFunction,
        Function,
        NumericValue,
        BooleanValue,
        NullValue,
        MinusValue;

        public boolean isLiteralSupported() {
            return this == Literal;
        }

        public boolean isLiteralWithFunctionSupport() {
            return this == LiteralWithFunction;
        }

        public boolean isFunctionSupport() {
            return this == Function;
        }

        public boolean isNumericValueSupported() {
            return this == NumericValue;
        }

        public boolean isBooleanValueSupported() {
            return this == BooleanValue;
        }

        public boolean isNullValueSupported() {
            return this == NullValue;
        }

        public boolean isMinusValueSupported() {
            return this == MinusValue;
        }
    }

    /**
     * Returns the types of right hand side parameters this operator supports.
     *
     * @param  operator the operator
     * @return          <code>null</code> if accepting all types, otherwise the array of accepted types
     */
    public static ParameterType[] supportedParameterTypes(BinaryOperatorType operator) {
        if (operator == EQ) {
            return null;
        } else if (operator == EQ_IGNORE) {
            return null;
        } else if (operator == GT) {
            return null;
        } else if (operator == GTE) {
            return null;
        } else if (operator == LT) {
            return null;
        } else if (operator == LTE) {
            return null;
        } else if (operator == NOT_EQ) {
            return null;
        } else if (operator == NOT_EQ_IGNORE) {
            return null;
        } else if (operator == CONTAINS) {
            return null;
        } else if (operator == NOT_CONTAINS) {
            return null;
        } else if (operator == CONTAINS_IGNORECASE) {
            return null;
        } else if (operator == NOT_CONTAINS_IGNORECASE) {
            return null;
        } else if (operator == REGEX) {
            return new ParameterType[] { ParameterType.Literal, ParameterType.Function };
        } else if (operator == NOT_REGEX) {
            return new ParameterType[] { ParameterType.Literal, ParameterType.Function };
        } else if (operator == REGEX_FIND || operator == NOT_REGEX_FIND) {
            return new ParameterType[] { ParameterType.Literal, ParameterType.Function };
        } else if (operator == IN) {
            return null;
        } else if (operator == NOT_IN) {
            return null;
        } else if (operator == IS) {
            // is null, as Python and SQL write it (CAMEL-28474)
            return new ParameterType[] { ParameterType.LiteralWithFunction, ParameterType.Function, ParameterType.NullValue };
        } else if (operator == NOT_IS) {
            return new ParameterType[] {
                    ParameterType.LiteralWithFunction, ParameterType.Function, ParameterType.NullValue };
        } else if (operator == RANGE) {
            return new ParameterType[] { ParameterType.LiteralWithFunction, ParameterType.Function };
        } else if (operator == NOT_RANGE) {
            return new ParameterType[] { ParameterType.LiteralWithFunction, ParameterType.Function };
        } else if (operator == STARTS_WITH || operator == NOT_STARTS_WITH) {
            return null;
        } else if (operator == ENDS_WITH || operator == NOT_ENDS_WITH) {
            return null;
        } else if (operator == EQUALS || operator == NOT_EQUALS) {
            return null;
        }
        return null;
    }

    @Override
    public String toString() {
        return getOperatorText(this);
    }

}
