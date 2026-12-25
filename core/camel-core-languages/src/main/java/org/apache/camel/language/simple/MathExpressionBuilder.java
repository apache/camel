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
package org.apache.camel.language.simple;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.Arrays;
import java.util.function.BinaryOperator;
import java.util.regex.Pattern;

import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.Expression;
import org.apache.camel.support.ExpressionAdapter;
import org.apache.camel.support.ObjectHelper;

/**
 * Expression builder for numeric and math functions used by the simple language.
 * <p>
 * The values are read as decimal numbers: a whole number result is a {@link Long}, as before, and a result with a
 * fraction is a {@link BigDecimal}. A value that is not a number fails with an error that names the function and its
 * argument, and that says that Simple has no arithmetic operators when the argument has one (CAMEL-28826): the argument
 * text went as it was to the number conversion, whose error was about a character, and sum, min, max and average left
 * out a value they could not read, such as 12.5, without a word.
 */
public final class MathExpressionBuilder {

    /** The longest value an error shows. */
    private static final int MAX_VALUE_LENGTH = 100;

    /** An arithmetic operator between two values, in the text of an argument without its functions. */
    private static final Pattern ARITHMETIC = Pattern.compile("[\\w.)\\]]\\s*[-+*/]\\s*[\\w.(\\[]");

    /** The functions in the text of an argument, ${...}, without nesting. */
    private static final Pattern FUNCTION = Pattern.compile("\\$\\{[^${}]*}");

    private MathExpressionBuilder() {
    }

    /**
     * Converts the given expressions to a number and return the absolute value (uses message body if expression is
     * null)
     */
    public static Expression absExpression(final String expression) {
        return new SingleNumberExpression("abs", expression) {
            @Override
            Object apply(BigDecimal number) {
                return result(number.abs());
            }
        };
    }

    /**
     * Converts the given expressions to a floating number and return the floor value (uses message body if expression
     * is null)
     */
    public static Expression floorExpression(final String expression) {
        return new SingleNumberExpression("floor", expression) {
            @Override
            Object apply(BigDecimal number) {
                return result(number.setScale(0, RoundingMode.FLOOR));
            }
        };
    }

    /**
     * Converts the given expressions to a floating number and return the ceil value (uses message body if expression is
     * null)
     */
    public static Expression ceilExpression(final String expression) {
        return new SingleNumberExpression("ceil", expression) {
            @Override
            Object apply(BigDecimal number) {
                return result(number.setScale(0, RoundingMode.CEILING));
            }
        };
    }

    /**
     * Converts the given expression to a number and rounds it, half up (away from zero), uses message body if
     * expression is null. Without digits the result is a whole number (long). With digits the result is the number with
     * that many decimals, as plain text without an exponent, such as 0.0000 or 0.1929.
     */
    public static Expression roundExpression(final String expression, final String digits) {
        return new ExpressionAdapter() {
            private Expression exp;
            private Expression digitsExp;

            @Override
            public void init(CamelContext context) {
                if (expression != null) {
                    exp = context.resolveLanguage("simple").createExpression(expression);
                    exp.init(context);
                }
                if (digits != null) {
                    digitsExp = context.resolveLanguage("simple").createExpression(digits);
                    digitsExp.init(context);
                }
            }

            @Override
            public Object evaluate(Exchange exchange) {
                Object value = exp != null ? exp.evaluate(exchange, Object.class) : exchange.getMessage().getBody();
                BigDecimal number = toNumber(exchange, "round", expression, value);
                if (number == null) {
                    return null;
                }
                if (digitsExp == null) {
                    return number.setScale(0, RoundingMode.HALF_UP).longValueExact();
                }
                Integer scale = digitsExp.evaluate(exchange, Integer.class);
                if (scale == null || scale < 0) {
                    throw new IllegalArgumentException(
                            "The digits of round must be zero or more, was: " + digitsExp.evaluate(exchange, String.class));
                }
                return number.setScale(scale, RoundingMode.HALF_UP).toPlainString();
            }

            @Override
            public String toString() {
                if (expression == null) {
                    return "round()";
                }
                return digits != null ? "round(" + expression + "," + digits + ")" : "round(" + expression + ")";
            }
        };
    }

    /**
     * An expression that converts the expressions to number and sum the values
     */
    public static Expression sumExpression(String[] numbers) {
        return new ManyNumbersExpression("sum", numbers, BigDecimal::add);
    }

    /**
     * An expression that converts the expressions to number and returns the maximum number
     */
    public static Expression maxExpression(String[] numbers) {
        return new ManyNumbersExpression("max", numbers, BigDecimal::max);
    }

    /**
     * An expression that converts the expressions to number and returns the minimum number
     */
    public static Expression minExpression(String[] numbers) {
        return new ManyNumbersExpression("min", numbers, BigDecimal::min);
    }

    /**
     * An expression that converts the expressions to number and returns the average number
     */
    public static Expression averageExpression(String[] numbers) {
        return new ManyNumbersExpression("average", numbers, BigDecimal::add) {
            @Override
            BigDecimal finish(BigDecimal total, int count) {
                // the mean of 1 and 2 is 1.5, not 1 as the division of whole numbers gave before
                return total.divide(BigDecimal.valueOf(count), MathContext.DECIMAL64);
            }
        };
    }

    /**
     * The number as the result of a function: a whole number is a Long, and a number with a fraction a BigDecimal
     * without trailing zeros.
     */
    static Object result(BigDecimal number) {
        BigDecimal stripped = number.signum() == 0 ? BigDecimal.ZERO : number.stripTrailingZeros();
        if (stripped.scale() <= 0) {
            BigInteger whole = stripped.toBigIntegerExact();
            return whole.bitLength() < 64 ? (Object) whole.longValue() : new BigDecimal(whole);
        }
        return stripped;
    }

    /**
     * The value as a number.
     *
     * @param  function              the name of the function, for the error
     * @param  argument              the argument of the function as written, for the error, or null for the message
     *                               body
     * @param  value                 the value of the argument (or of one of its elements)
     * @return                       the number, or null for a null or blank value
     * @throws NumberFormatException when the value is not a number
     */
    static BigDecimal toNumber(Exchange exchange, String function, String argument, Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof BigDecimal bd) {
            return bd;
        }
        if (value instanceof BigInteger bi) {
            return new BigDecimal(bi);
        }
        if (value instanceof Number || value instanceof CharSequence) {
            // the text of a double, such as 1.4072709914313566E-8, is exact, where new BigDecimal(double) is not
            String text = value.toString().trim();
            if (text.isEmpty()) {
                return null;
            }
            try {
                return new BigDecimal(text);
            } catch (NumberFormatException e) {
                throw notANumber(function, argument, text);
            }
        }
        BigDecimal bd = exchange.getContext().getTypeConverter().tryConvertTo(BigDecimal.class, exchange, value);
        if (bd != null) {
            return bd;
        }
        Double d = exchange.getContext().getTypeConverter().tryConvertTo(Double.class, exchange, value);
        if (d != null && !d.isNaN() && !d.isInfinite()) {
            return new BigDecimal(d.toString());
        }
        throw notANumber(function, argument, String.valueOf(value));
    }

    /**
     * The error for a value that is not a number: it names the function and the argument, and when the argument as
     * written has an arithmetic operator, says that Simple has none, as ${round(3 * 12.5, 2)} reads like a calculation.
     */
    static NumberFormatException notANumber(String function, String argument, String text) {
        String value = text.length() > MAX_VALUE_LENGTH ? text.substring(0, MAX_VALUE_LENGTH) + "..." : text;
        String what;
        if (argument == null) {
            what = "the message body " + value + " is not a number";
        } else if (argument.trim().equals(text)) {
            what = "the argument " + value + " is not a number";
        } else {
            what = "the argument " + argument.trim() + " gives " + value + ", which is not a number";
        }
        StringBuilder sb = new StringBuilder("Function ").append(function).append(": ").append(what);
        if (argument != null && ARITHMETIC.matcher(FUNCTION.matcher(argument).replaceAll("x")).find()) {
            sb.append(". Simple has no arithmetic operators (+ - * /): calculate in another language, such as groovy");
        }
        return new NumberFormatException(sb.toString());
    }

    /** A function of one number: the argument, or the message body without one. */
    private abstract static class SingleNumberExpression extends ExpressionAdapter {
        private final String function;
        private final String expression;
        private Expression exp;

        SingleNumberExpression(String function, String expression) {
            this.function = function;
            this.expression = expression;
        }

        abstract Object apply(BigDecimal number);

        @Override
        public void init(CamelContext context) {
            if (expression != null) {
                exp = context.resolveLanguage("simple").createExpression(expression);
                exp.init(context);
            }
        }

        @Override
        public Object evaluate(Exchange exchange) {
            Object value = exp != null ? exp.evaluate(exchange, Object.class) : exchange.getMessage().getBody();
            BigDecimal number = toNumber(exchange, function, expression, value);
            return number != null ? apply(number) : null;
        }

        @Override
        public String toString() {
            return expression != null ? function + "(" + expression + ")" : function + "()";
        }
    }

    /**
     * A function of several numbers, each argument a number or a collection of them (such as the message body): the
     * values are combined in turn, and null and blank values are left out.
     */
    private static class ManyNumbersExpression extends ExpressionAdapter {
        private final String function;
        private final String[] numbers;
        private final BinaryOperator<BigDecimal> combine;
        private final Expression[] exps;

        ManyNumbersExpression(String function, String[] numbers, BinaryOperator<BigDecimal> combine) {
            this.function = function;
            this.numbers = numbers;
            this.combine = combine;
            this.exps = new Expression[numbers != null ? numbers.length : 0];
        }

        /** The result of the combined values and their count. */
        BigDecimal finish(BigDecimal total, int count) {
            return total;
        }

        @Override
        public void init(CamelContext context) {
            for (int i = 0; numbers != null && i < numbers.length; i++) {
                Expression exp = context.resolveLanguage("simple").createExpression(numbers[i]);
                exp.init(context);
                exps[i] = exp;
            }
        }

        @Override
        public Object evaluate(Exchange exchange) {
            BigDecimal answer = null;
            int count = 0;
            for (int n = 0; n < exps.length; n++) {
                Object o = exps[n].evaluate(exchange, Object.class);
                // this may be an object that we can iterate
                Iterable<?> it = ObjectHelper.createIterable(o);
                for (Object i : it) {
                    BigDecimal val = toNumber(exchange, function, numbers[n], i);
                    if (val != null) {
                        answer = answer == null ? val : combine.apply(answer, val);
                        count++;
                    }
                }
            }
            return answer != null ? result(finish(answer, count)) : null;
        }

        @Override
        public String toString() {
            return function + "(" + Arrays.toString(numbers) + ")";
        }
    }
}
