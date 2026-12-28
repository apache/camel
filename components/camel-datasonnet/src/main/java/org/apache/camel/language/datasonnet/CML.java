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
package org.apache.camel.language.datasonnet;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetTime;
import java.time.Period;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoField;
import java.time.temporal.IsoFields;
import java.time.temporal.Temporal;
import java.time.temporal.TemporalAccessor;
import java.time.temporal.TemporalAmount;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BinaryOperator;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.datasonnet.document.DefaultDocument;
import com.datasonnet.document.Document;
import com.datasonnet.document.MediaType;
import com.datasonnet.document.MediaTypes;
import com.datasonnet.header.Header;
import com.datasonnet.jsonnet.Error;
import com.datasonnet.jsonnet.Expr;
import com.datasonnet.jsonnet.Materializer;
import com.datasonnet.jsonnet.Val;
import com.datasonnet.spi.DataFormatService;
import com.datasonnet.spi.Library;
import com.datasonnet.spi.PluginException;
import org.apache.camel.Exchange;
import org.apache.camel.ExchangePropertyKey;
import org.apache.camel.StreamCache;
import org.apache.camel.util.concurrent.ContextValue;
import scala.Option;
import scala.Tuple3;
import scala.collection.immutable.List$;

import static scala.jdk.javaapi.CollectionConverters.asJava;
import static scala.jdk.javaapi.CollectionConverters.asScala;

public final class CML extends Library {
    private static final CML INSTANCE = new CML();
    private static final BigDecimal MAX_EXACT_EXPONENT = BigDecimal.valueOf(9999);
    private static final MathContext POW_CONTEXT = new MathContext(400);
    private static final DateTimeFormatter DATE_KEY
            = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss.SSSSSSSSS", Locale.ROOT);
    private static final String CORRELATION_ID_HEADER = "X-Correlation-ID";
    private static final String ERROR_TYPE_VARIABLE = "errorType";

    private final ContextValue<Exchange> exchange = ContextValue.newThreadLocal("DataSonnetExchange");

    private CML() {
    }

    public static CML getInstance() {
        return INSTANCE;
    }

    public ContextValue<Exchange> getExchange() {
        return exchange;
    }

    @Override
    public String namespace() {
        return "cml";
    }

    @Override
    public Set<String> libsonnets() {
        return Collections.emptySet();
    }

    @Override
    public Map<String, Val.Func> functions(DataFormatService dataFormats, Header header) {
        Map<String, Val.Func> answer = new HashMap<>();

        // Existing Camel exchange access functions
        answer.put("properties", makeSimpleFunc(
                Collections.singletonList("key"),
                params -> properties(params.get(0))));
        // the optional mediaType reads the value (a String, byte[], InputStream...) with that DataSonnet format
        answer.put("header", makeFuncWithOptionalLastParam(
                Arrays.asList("key", "mediaType"),
                params -> header(params.get(0), params.get(1), dataFormats)));
        answer.put("variable", makeFuncWithOptionalLastParam(
                Arrays.asList("key", "mediaType"),
                params -> variable(params.get(0), params.get(1), dataFormats)));
        answer.put("exchangeProperty", makeFuncWithOptionalLastParam(
                Arrays.asList("key", "mediaType"),
                params -> exchangeProperty(params.get(0), params.get(1), dataFormats)));

        // Mule variables of a DataWeave script
        answer.put("correlationId", makeSimpleFunc(
                Collections.emptyList(),
                params -> correlationId()));
        answer.put("errorDescription", makeSimpleFunc(
                Collections.emptyList(),
                params -> errorDescription()));
        answer.put("errorType", makeSimpleFunc(
                Collections.singletonList("part"),
                params -> errorType(params.get(0))));

        // Null handling functions
        answer.put("defaultVal", makeSimpleFunc(
                Arrays.asList("value", "fallback"),
                params -> defaultVal(params.get(0), params.get(1))));
        answer.put("isEmpty", makeSimpleFunc(
                Collections.singletonList("value"),
                params -> isEmpty(params.get(0))));

        // Type coercion functions
        answer.put("toInteger", makeSimpleFunc(
                Collections.singletonList("value"),
                params -> toInteger(params.get(0))));
        answer.put("toDecimal", makeSimpleFunc(
                Collections.singletonList("value"),
                params -> toDecimal(params.get(0))));
        answer.put("toString", makeSimpleFunc(
                Collections.singletonList("value"),
                params -> toText(params.get(0))));
        answer.put("toBoolean", makeSimpleFunc(
                Collections.singletonList("value"),
                params -> toBoolean(params.get(0))));

        // Date/time functions
        answer.put("now", makeSimpleFunc(
                Collections.emptyList(),
                params -> now()));
        answer.put("nowFmt", makeSimpleFunc(
                Collections.singletonList("format"),
                params -> nowFmt(params.get(0))));
        answer.put("formatDate", makeSimpleFunc(
                Arrays.asList("value", "format"),
                params -> formatDate(params.get(0), params.get(1), Val.Null$.MODULE$)));
        answer.put("parseDate", makeSimpleFunc(
                Arrays.asList("value", "format"),
                params -> parseDate(params.get(0), params.get(1))));

        // Formatting, parsing and arithmetic of numbers, and of dates and times as ISO-8601 strings
        answer.put("formatDateLocale", makeSimpleFunc(
                Arrays.asList("value", "format", "locale"),
                params -> formatDate(params.get(0), params.get(1), params.get(2))));
        answer.put("formatNumber", makeSimpleFunc(
                Arrays.asList("value", "format"),
                params -> formatNumber(params.get(0), params.get(1), Val.Null$.MODULE$)));
        answer.put("formatNumberLocale", makeSimpleFunc(
                Arrays.asList("value", "format", "locale"),
                params -> formatNumber(params.get(0), params.get(1), params.get(2))));
        answer.put("parseDateTime", makeSimpleFunc(
                Arrays.asList("value", "format", "type"),
                params -> parseDateTime(params.get(0), params.get(1), params.get(2))));
        answer.put("dateAdd", makeSimpleFunc(
                Arrays.asList("value", "amount"),
                params -> dateAdd(params.get(0), params.get(1))));
        answer.put("dateAddInZone", makeSimpleFunc(
                Arrays.asList("value", "amount", "zone"),
                params -> dateAddInZone(params.get(0), params.get(1), params.get(2))));
        answer.put("dateShift", makeSimpleFunc(
                Arrays.asList("value", "zone"),
                params -> dateShift(params.get(0), params.get(1))));
        answer.put("dateKey", makeSimpleFunc(
                Collections.singletonList("value"),
                params -> dateKey(params.get(0))));
        answer.put("datePart", makeSimpleFunc(
                Arrays.asList("value", "part"),
                params -> datePart(params.get(0), params.get(1))));

        // The positions of a string or a regular expression, for camel-dataweave.libsonnet
        answer.put("find", makeSimpleFunc(
                Arrays.asList("text", "value", "regex"),
                params -> find(params.get(0), params.get(1), params.get(2))));

        // Math functions
        answer.put("sqrt", makeSimpleFunc(
                Collections.singletonList("value"),
                params -> sqrt(params.get(0))));

        // Decimal arithmetic, with numbers and strings with a number
        answer.put("add", arithmetic(BigDecimal::add));
        answer.put("subtract", arithmetic(BigDecimal::subtract));
        answer.put("multiply", arithmetic(BigDecimal::multiply));
        answer.put("divide", arithmetic((a, b) -> a.divide(notZero(b), MathContext.DECIMAL128)));
        answer.put("mod", arithmetic((a, b) -> a.remainder(notZero(b))));
        answer.put("pow", arithmetic(CML::pow));
        answer.put("round", rounding(CML::roundHalfAwayFromZero));
        answer.put("floor", rounding(n -> n.setScale(0, RoundingMode.FLOOR)));
        answer.put("ceil", rounding(n -> n.setScale(0, RoundingMode.CEILING)));
        answer.put("compare", makeSimpleFunc(
                Arrays.asList("a", "b"),
                params -> new Val.Num(compare(params.get(0), params.get(1)))));
        answer.put("numberKey", makeSimpleFunc(
                Collections.singletonList("value"),
                params -> new Val.Str(numberKey(number(params.get(0))))));

        // Utility functions
        answer.put("uuid", makeSimpleFunc(
                Collections.emptyList(),
                params -> uuid()));
        answer.put("typeOf", makeSimpleFunc(
                Collections.singletonList("value"),
                params -> typeOf(params.get(0))));

        return answer;
    }

    @Override
    public Map<String, Val.Obj> modules(DataFormatService dataFormats, Header header) {
        return Collections.emptyMap();
    }

    // ---- Existing exchange access functions ----

    private Val properties(Val key) {
        if (key instanceof Val.Str str) {
            return new Val.Str(
                    exchange.get().getContext().resolvePropertyPlaceholders("{{" + str.value() + "}}"));
        }
        throw new IllegalArgumentException("Expected String got: " + key.prettyName());
    }

    private Val header(Val key, Val mediaType, DataFormatService dataformats) {
        if (key instanceof Val.Str str) {
            return valFrom(exchange.get().getMessage().getHeader(str.value()), mediaType, dataformats);
        }
        throw new IllegalArgumentException("Expected String got: " + key.prettyName());
    }

    private Val variable(Val key, Val mediaType, DataFormatService dataformats) {
        if (key instanceof Val.Str str) {
            return valFrom(exchange.get().getVariable(str.value()), mediaType, dataformats);
        }
        throw new IllegalArgumentException("Expected String got: " + key.prettyName());
    }

    private Val exchangeProperty(Val key, Val mediaType, DataFormatService dataformats) {
        if (key instanceof Val.Str str) {
            return valFrom(exchange.get().getProperty(str.value()), mediaType, dataformats);
        }
        throw new IllegalArgumentException("Expected String got: " + key.prettyName());
    }

    // ---- Mule variables ----

    private Val correlationId() {
        String id = exchange.get().getMessage().getHeader(CORRELATION_ID_HEADER, String.class);
        return new Val.Str(id != null && !id.isBlank() ? id : exchange.get().getExchangeId());
    }

    private Val errorDescription() {
        Exception exception = exchange.get().getException();
        if (exception == null) {
            exception = exchange.get().getProperty(ExchangePropertyKey.EXCEPTION_CAUGHT, Exception.class);
        }
        return exception != null && exception.getMessage() != null
                ? new Val.Str(exception.getMessage()) : Val.Null$.MODULE$;
    }

    // The namespace or identifier of the variable with the error type, such as HTTP:NOT_FOUND. An exception has no error
    // type of Mule, and a guess could answer a client with the wrong error, so without the variable this fails.
    private Val errorType(Val part) {
        String type = exchange.get().getVariable(ERROR_TYPE_VARIABLE, String.class);
        if (type == null) {
            throw new IllegalArgumentException(
                    "The variable " + ERROR_TYPE_VARIABLE + " with the Mule error type, such as HTTP:NOT_FOUND, is not set");
        }
        String[] parts = type.split(":", -1);
        if (parts.length != 2 || parts[0].isBlank() || parts[1].isBlank()) {
            throw new IllegalArgumentException(
                    "The variable " + ERROR_TYPE_VARIABLE + " must be NAMESPACE:IDENTIFIER, such as HTTP:NOT_FOUND, but is: "
                                               + type);
        }
        return new Val.Str("namespace".equals(((Val.Str) part).value()) ? parts[0] : parts[1]);
    }

    // ---- Null handling functions ----

    private Val defaultVal(Val value, Val fallback) {
        if (isNull(value)) {
            return fallback;
        }
        return value;
    }

    private Val isEmpty(Val value) {
        if (isNull(value)) {
            return Val.True$.MODULE$;
        }
        if (value instanceof Val.Str str) {
            return str.value().isEmpty() ? Val.True$.MODULE$ : Val.False$.MODULE$;
        }
        if (value instanceof Val.Arr arr) {
            return arr.value().isEmpty() ? Val.True$.MODULE$ : Val.False$.MODULE$;
        }
        return Val.False$.MODULE$;
    }

    // ---- Type coercion functions ----

    private Val toInteger(Val value) {
        if (isNull(value)) {
            return Val.Null$.MODULE$;
        }
        if (value instanceof Val.Num num) {
            return new Val.Num((int) num.value());
        }
        if (largeNumber(value) != null) {
            throw new IllegalArgumentException("Cannot convert " + largeNumber(value) + " to integer: the number is too large");
        }
        if (value instanceof Val.Str str) {
            return new Val.Num(Integer.parseInt(str.value().trim()));
        }
        if (value instanceof Val.Bool) {
            return new Val.Num(value == Val.True$.MODULE$ ? 1 : 0);
        }
        throw new IllegalArgumentException("Cannot convert " + value.prettyName() + " to integer");
    }

    private Val toDecimal(Val value) {
        if (isNull(value)) {
            return Val.Null$.MODULE$;
        }
        if (value instanceof Val.Num || largeNumber(value) != null) {
            return value;
        }
        if (value instanceof Val.Str str) {
            return LargeNumbers.toVal(new BigDecimal(str.value().trim()));
        }
        throw new IllegalArgumentException("Cannot convert " + value.prettyName() + " to decimal");
    }

    // A number (with all its digits) or a boolean as text; a string is returned as is
    private Val toText(Val value) {
        if (isNull(value)) {
            return Val.Null$.MODULE$;
        }
        BigDecimal number = largeNumber(value);
        if (number != null) {
            return new Val.Str(number.toPlainString());
        }
        if (value instanceof Val.Str) {
            return value;
        }
        if (value instanceof Val.Num num) {
            // without an exponent
            BigDecimal decimal = BigDecimal.valueOf(num.value());
            return new Val.Str((decimal.signum() == 0 ? BigDecimal.ZERO : decimal.stripTrailingZeros()).toPlainString());
        }
        if (value instanceof Val.Bool) {
            return new Val.Str(String.valueOf(value == Val.True$.MODULE$));
        }
        throw new IllegalArgumentException("Cannot convert " + value.prettyName() + " to string");
    }

    private Val toBoolean(Val value) {
        if (isNull(value)) {
            return Val.Null$.MODULE$;
        }
        if (value instanceof Val.Bool) {
            return value;
        }
        if (value instanceof Val.Str str) {
            String s = str.value().trim().toLowerCase();
            return switch (s) {
                case "true", "1", "yes" -> Val.True$.MODULE$;
                case "false", "0", "no" -> Val.False$.MODULE$;
                default -> throw new IllegalArgumentException("Cannot convert string '" + s + "' to boolean");
            };
        }
        if (value instanceof Val.Num num) {
            return num.value() != 0 ? Val.True$.MODULE$ : Val.False$.MODULE$;
        }
        throw new IllegalArgumentException("Cannot convert " + value.prettyName() + " to boolean");
    }

    // ---- Date/time functions ----

    private Val now() {
        return new Val.Str(Instant.now().toString());
    }

    private Val nowFmt(Val format) {
        if (!(format instanceof Val.Str str)) {
            throw new IllegalArgumentException("Expected String format, got: " + format.prettyName());
        }
        DateTimeFormatter formatter = DateTimeFormatter.ofPattern(str.value());
        return new Val.Str(ZonedDateTime.now(ZoneId.of("UTC")).format(formatter));
    }

    // An ISO-8601 date or time (or epoch milliseconds, as returned by parseDate) with a DateTimeFormatter pattern,
    // in the given locale (null for the default locale)
    private Val formatDate(Val value, Val format, Val locale) {
        if (isNull(value)) {
            return Val.Null$.MODULE$;
        }
        if (!(format instanceof Val.Str fmtStr)) {
            throw new IllegalArgumentException("Expected String format, got: " + format.prettyName());
        }
        TemporalAccessor temporal;
        if (value instanceof Val.Num num) {
            temporal = Instant.ofEpochMilli((long) num.value()).atZone(ZoneId.of("UTC"));
        } else if (value instanceof Val.Str valStr) {
            temporal = parseTemporal(valStr.value());
        } else {
            throw new IllegalArgumentException("Expected String or Number date value, got: " + value.prettyName());
        }
        return new Val.Str(DateTimeFormatter.ofPattern(fmtStr.value(), locale(locale)).format(temporal));
    }

    // A number with a java.text.DecimalFormat pattern (rounded half up), in the given locale (null for the default
    // locale); any other value is returned as is
    private Val formatNumber(Val value, Val format, Val locale) {
        BigDecimal number = value instanceof Val.Num num ? BigDecimal.valueOf(num.value()) : largeNumber(value);
        if (number != null) {
            DecimalFormat decimalFormat
                    = new DecimalFormat(string(format, "format"), DecimalFormatSymbols.getInstance(locale(locale)));
            decimalFormat.setRoundingMode(RoundingMode.HALF_UP);
            return new Val.Str(decimalFormat.format(number));
        }
        return value;
    }

    private static Locale locale(Val locale) {
        if (isNull(locale)) {
            return Locale.getDefault(Locale.Category.FORMAT);
        }
        return Locale.forLanguageTag(string(locale, "locale").replace('_', '-'));
    }

    // A date or time (as an ISO-8601 string) of the given type (Date, DateTime, LocalDateTime, Time or LocalTime),
    // from a string in the given format (or ISO-8601 when the format is null) or a number of seconds since the epoch
    private Val parseDateTime(Val value, Val format, Val type) {
        if (isNull(value)) {
            return Val.Null$.MODULE$;
        }
        String kind = string(type, "type");
        TemporalAccessor parsed;
        if (value instanceof Val.Num num) {
            parsed = Instant.ofEpochSecond((long) num.value()).atZone(ZoneOffset.UTC);
        } else if (value instanceof Val.Str str && isNull(format)) {
            parsed = parseTemporal(str.value());
        } else if (value instanceof Val.Str str) {
            parsed = DateTimeFormatter.ofPattern(string(format, "format"), Locale.getDefault(Locale.Category.FORMAT))
                    .parse(str.value());
        } else {
            throw new IllegalArgumentException("Cannot convert " + value.prettyName() + " to " + kind);
        }
        return new Val.Str(switch (kind) {
            case "Date" -> LocalDate.from(parsed).toString();
            case "DateTime" -> DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(toZonedDateTime(parsed));
            case "LocalDateTime" -> DateTimeFormatter.ISO_LOCAL_DATE_TIME.format(toLocalDateTime(parsed));
            case "Time" -> DateTimeFormatter.ISO_OFFSET_TIME.format(toOffsetTime(parsed));
            case "LocalTime" -> DateTimeFormatter.ISO_LOCAL_TIME.format(LocalTime.from(parsed));
            default -> throw new IllegalArgumentException("Unknown date type: " + kind);
        });
    }

    // A date or time (as an ISO-8601 string) plus an ISO-8601 period or duration such as P1D, PT1H or -P1M
    private Val dateAdd(Val value, Val amount) {
        if (isNull(value)) {
            return Val.Null$.MODULE$;
        }
        TemporalAccessor temporal = parseTemporal(string(value, "value"));
        return new Val.Str(formatIso(((Temporal) temporal).plus(amount(amount))));
    }

    private static TemporalAmount amount(Val amount) {
        // Duration and Period parse a sign of the whole amount (-P1D) and of its parts (P-1D, PT-2H)
        String period = string(amount, "amount");
        return period.contains("T") ? Duration.parse(period) : Period.parse(period);
    }

    // A date-time plus a period or duration in a time zone, where the offset of the result can be another one
    private Val dateAddInZone(Val value, Val amount, Val zone) {
        if (isNull(value) || isNull(zone)) {
            return Val.Null$.MODULE$;
        }
        return new Val.Str(formatIso(shift(value, zone).plus(amount(amount))));
    }

    // A date-time in another time zone, such as Europe/Paris or -03:00; without an offset it is in UTC
    private Val dateShift(Val value, Val zone) {
        if (isNull(value) || isNull(zone)) {
            return Val.Null$.MODULE$;
        }
        return new Val.Str(formatIso(shift(value, zone)));
    }

    private static ZonedDateTime shift(Val value, Val zone) {
        TemporalAccessor temporal = parseTemporal(string(value, "value"));
        if (temporal instanceof ZonedDateTime || temporal instanceof LocalDateTime) {
            return toZonedDateTime(temporal).withZoneSameInstant(ZoneId.of(string(zone, "zone")));
        }
        throw new IllegalArgumentException("A date or time without the other has no time zone to shift: " + temporal);
    }

    // The start of each match of a string, or for a regular expression an array with the start of the match and of its
    // groups (-1 for a group without a match)
    private Val find(Val text, Val value, Val regex) {
        String input = string(text, "text");
        String pattern = string(value, "value");
        boolean groups = regex instanceof Val.True$;
        Matcher matcher = Pattern.compile(groups ? pattern : Pattern.quote(pattern)).matcher(input);
        List<Val> answer = new ArrayList<>();
        while (matcher.find()) {
            if (groups) {
                List<Val> starts = new ArrayList<>();
                for (int i = 0; i <= matcher.groupCount(); i++) {
                    starts.add(new Val.Num(matcher.start(i)));
                }
                answer.add(array(starts));
            } else if (matcher.start() < input.length()) {
                answer.add(new Val.Num(matcher.start()));
            }
        }
        return array(answer);
    }

    private static Val array(List<Val> values) {
        List<Val.Lazy> items = new ArrayList<>();
        values.forEach(value -> items.add(new Val.Lazy(() -> value)));
        return new Val.Arr(asScala(items).toSeq());
    }

    // A text for a date or time (an ISO-8601 string) that sorts in the order of time, also for times with another offset
    // or without a fraction of a second. Two date-times of the same instant have the same key. A date or time without
    // an offset sorts as UTC, but is not equal to one with an offset.
    private Val dateKey(Val value) {
        if (isNull(value)) {
            return Val.Null$.MODULE$;
        }
        TemporalAccessor temporal = parseTemporal(string(value, "value"));
        String key;
        if (temporal instanceof ZonedDateTime zdt) {
            key = DATE_KEY.format(zdt.withZoneSameInstant(ZoneOffset.UTC)) + "Z";
        } else if (temporal instanceof LocalDateTime ldt) {
            key = DATE_KEY.format(ldt);
        } else if (temporal instanceof OffsetTime time) {
            // two times of the same instant with another offset are not equal, as for OffsetTime.compareTo
            key = timeKey(time.toLocalTime(), time.getOffset().getTotalSeconds()) + "Z" + time.toLocalTime();
        } else if (temporal instanceof LocalTime time) {
            key = timeKey(time, 0);
        } else {
            key = temporal.toString();
        }
        return new Val.Str(key);
    }

    // the time in UTC, which can be on the day before or after
    private static String timeKey(LocalTime time, int offsetSeconds) {
        long day = Duration.ofDays(1).toNanos();
        return String.format(Locale.ROOT, "%016d", day + time.toNanoOfDay() - Duration.ofSeconds(offsetSeconds).toNanos());
    }

    // A part of a date or time (as an ISO-8601 string): year, month, day, hour, minutes, seconds, ...
    private Val datePart(Val value, Val part) {
        if (isNull(value)) {
            return Val.Null$.MODULE$;
        }
        TemporalAccessor temporal = parseTemporal(string(value, "value"));
        String name = string(part, "part");
        if ("timezone".equals(name)) {
            return temporal instanceof ZonedDateTime zdt ? new Val.Str(zdt.getZone().getId()) : Val.Null$.MODULE$;
        }
        ChronoField field = switch (name) {
            case "year" -> ChronoField.YEAR;
            case "month" -> ChronoField.MONTH_OF_YEAR;
            case "day" -> ChronoField.DAY_OF_MONTH;
            case "hour" -> ChronoField.HOUR_OF_DAY;
            case "minutes" -> ChronoField.MINUTE_OF_HOUR;
            case "seconds" -> ChronoField.SECOND_OF_MINUTE;
            case "milliseconds" -> ChronoField.MILLI_OF_SECOND;
            case "nanoseconds" -> ChronoField.NANO_OF_SECOND;
            case "dayOfWeek" -> ChronoField.DAY_OF_WEEK;
            case "dayOfYear" -> ChronoField.DAY_OF_YEAR;
            case "offsetSeconds" -> ChronoField.OFFSET_SECONDS;
            case "quarter" -> null;
            default -> throw new IllegalArgumentException("Unknown date part: " + name);
        };
        if (field == null) {
            return temporal.isSupported(IsoFields.QUARTER_OF_YEAR)
                    ? new Val.Num(temporal.get(IsoFields.QUARTER_OF_YEAR)) : Val.Null$.MODULE$;
        }
        return temporal.isSupported(field) ? new Val.Num(temporal.get(field)) : Val.Null$.MODULE$;
    }

    private static String string(Val value, String name) {
        if (value instanceof Val.Str str) {
            return str.value();
        }
        throw new IllegalArgumentException("Expected String " + name + ", got: " + value.prettyName());
    }

    // An ISO-8601 date-time with offset or zone, local date-time, date, time with offset or local time
    private static TemporalAccessor parseTemporal(String value) {
        try {
            return ZonedDateTime.parse(value);
        } catch (DateTimeParseException e) {
            // try the next
        }
        try {
            return LocalDateTime.parse(value);
        } catch (DateTimeParseException e) {
            // try the next
        }
        try {
            return LocalDate.parse(value);
        } catch (DateTimeParseException e) {
            // try the next
        }
        try {
            return OffsetTime.parse(value);
        } catch (DateTimeParseException e) {
            // try the next
        }
        try {
            return LocalTime.parse(value);
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("Cannot parse date or time: " + value, e);
        }
    }

    private static String formatIso(TemporalAccessor temporal) {
        if (temporal instanceof ZonedDateTime zdt) {
            return DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(zdt);
        }
        if (temporal instanceof LocalDateTime ldt) {
            return DateTimeFormatter.ISO_LOCAL_DATE_TIME.format(ldt);
        }
        if (temporal instanceof OffsetTime ot) {
            return DateTimeFormatter.ISO_OFFSET_TIME.format(ot);
        }
        if (temporal instanceof LocalTime lt) {
            return DateTimeFormatter.ISO_LOCAL_TIME.format(lt);
        }
        return temporal.toString();
    }

    private static ZonedDateTime toZonedDateTime(TemporalAccessor parsed) {
        if (parsed.isSupported(ChronoField.OFFSET_SECONDS)) {
            return ZonedDateTime.from(parsed);
        }
        if (parsed.isSupported(ChronoField.HOUR_OF_DAY)) {
            return LocalDateTime.from(parsed).atZone(ZoneOffset.UTC);
        }
        return LocalDate.from(parsed).atStartOfDay(ZoneOffset.UTC);
    }

    private static LocalDateTime toLocalDateTime(TemporalAccessor parsed) {
        if (parsed.isSupported(ChronoField.HOUR_OF_DAY)) {
            return LocalDateTime.from(parsed);
        }
        return LocalDate.from(parsed).atStartOfDay();
    }

    private static OffsetTime toOffsetTime(TemporalAccessor parsed) {
        if (parsed.isSupported(ChronoField.OFFSET_SECONDS)) {
            return OffsetTime.from(parsed);
        }
        return LocalTime.from(parsed).atOffset(ZoneOffset.UTC);
    }

    private Val parseDate(Val value, Val format) {
        if (isNull(value)) {
            return Val.Null$.MODULE$;
        }
        if (!(value instanceof Val.Str valStr)) {
            throw new IllegalArgumentException("Expected String date value, got: " + value.prettyName());
        }
        if (!(format instanceof Val.Str fmtStr)) {
            throw new IllegalArgumentException("Expected String format, got: " + format.prettyName());
        }
        DateTimeFormatter formatter = DateTimeFormatter.ofPattern(fmtStr.value()).withZone(ZoneId.of("UTC"));
        TemporalAccessor parsed = formatter.parse(valStr.value());
        Instant instant;
        try {
            instant = Instant.from(parsed);
        } catch (DateTimeException e) {
            // If the format has no time component, default to start of day
            LocalDate date = LocalDate.from(parsed);
            instant = date.atStartOfDay(ZoneId.of("UTC")).toInstant();
        }
        return new Val.Num(instant.toEpochMilli());
    }

    // ---- Math functions ----

    private Val sqrt(Val value) {
        if (isNull(value)) {
            return Val.Null$.MODULE$;
        }
        if (value instanceof Val.Num num) {
            return new Val.Num(Math.sqrt(num.value()));
        }
        throw new IllegalArgumentException("Cannot compute sqrt of " + value.prettyName());
    }

    private Val.Func arithmetic(BinaryOperator<BigDecimal> operator) {
        return makeSimpleFunc(Arrays.asList("a", "b"), params -> isNull(params.get(0)) || isNull(params.get(1))
                ? Val.Null$.MODULE$ : LargeNumbers.toVal(operator.apply(number(params.get(0)), number(params.get(1)))));
    }

    private Val.Func rounding(UnaryOperator<BigDecimal> operator) {
        return makeSimpleFunc(Collections.singletonList("value"), params -> isNull(params.get(0))
                ? Val.Null$.MODULE$ : LargeNumbers.toVal(operator.apply(number(params.get(0)))));
    }

    private static BigDecimal roundHalfAwayFromZero(BigDecimal number) {
        return number.setScale(0, RoundingMode.HALF_UP);
    }

    private static BigDecimal pow(BigDecimal base, BigDecimal exponent) {
        if (exponent.signum() >= 0 && exponent.compareTo(MAX_EXACT_EXPONENT) <= 0
                && exponent.stripTrailingZeros().scale() <= 0) {
            return base.pow(exponent.intValueExact(), POW_CONTEXT);
        }
        double power = Math.pow(base.doubleValue(), exponent.doubleValue());
        if (Double.isNaN(power) || Double.isInfinite(power)) {
            throw new IllegalArgumentException("Cannot calculate " + base + " to the power " + exponent);
        }
        return BigDecimal.valueOf(power);
    }

    private static BigDecimal notZero(BigDecimal divisor) {
        if (divisor.signum() == 0) {
            throw new IllegalArgumentException("Division by zero");
        }
        return divisor;
    }

    // The decimal number of a number or a string: 0.1 is 0.1, and not the nearest double
    private static BigDecimal number(Val value) {
        if (value instanceof Val.Num num) {
            return BigDecimal.valueOf(num.value());
        }
        BigDecimal large = largeNumber(value);
        if (large != null) {
            return large;
        }
        if (value instanceof Val.Str str) {
            try {
                return new BigDecimal(str.value().trim());
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("Expected a number, got the string: " + str.value(), e);
            }
        }
        throw new IllegalArgumentException("Expected a number, got: " + value.prettyName());
    }

    // A text that sorts in the order of the numbers: the sign, the exponent and the digits. A negative number has the
    // complement of the exponent and digits, and an end that sorts after a digit (-1.2 is more than -1.23)
    private static String numberKey(BigDecimal number) {
        if (number.signum() == 0) {
            return "1";
        }
        BigDecimal n = number.abs().stripTrailingZeros();
        String key = String.format(Locale.ROOT, "%010d", 5_000_000_000L + n.precision() - n.scale()) + n.unscaledValue();
        if (number.signum() > 0) {
            return "2" + key;
        }
        StringBuilder sb = new StringBuilder("0");
        key.chars().forEach(digit -> sb.append((char) ('9' - digit + '0')));
        return sb.append('~').toString();
    }

    // Compares two strings or booleans, or two numbers of which one can be a string with a number
    private static int compare(Val a, Val b) {
        if (a instanceof Val.Bool && b instanceof Val.Bool) {
            return Boolean.compare(a == Val.True$.MODULE$, b == Val.True$.MODULE$);
        }
        if (a instanceof Val.Str x && b instanceof Val.Str y && largeNumber(a) == null && largeNumber(b) == null) {
            return Integer.signum(x.value().compareTo(y.value()));
        }
        if (isNull(a) || isNull(b)) {
            throw new IllegalArgumentException("Cannot compare " + a.prettyName() + " with " + b.prettyName());
        }
        return number(a).compareTo(number(b));
    }

    // ---- Utility functions ----

    private Val uuid() {
        return new Val.Str(UUID.randomUUID().toString());
    }

    private Val typeOf(Val value) {
        if (isNull(value)) {
            return new Val.Str("null");
        }
        if (value instanceof Val.Str && largeNumber(value) == null) {
            return new Val.Str("string");
        }
        if (value instanceof Val.Num || largeNumber(value) != null) {
            return new Val.Str("number");
        }
        if (value instanceof Val.Bool) {
            return new Val.Str("boolean");
        }
        if (value instanceof Val.Arr) {
            return new Val.Str("array");
        }
        if (value instanceof Val.Obj) {
            return new Val.Str("object");
        }
        if (value instanceof Val.Func) {
            return new Val.Str("function");
        }
        return new Val.Str("unknown");
    }

    // ---- Helper methods ----

    private static boolean isNull(Val value) {
        return value == null || value instanceof Val.Null$;
    }

    // A number of a JSON document that is too large for DataSonnet, or null
    private static BigDecimal largeNumber(Val value) {
        return value instanceof Val.Str str ? LargeNumbers.valueOf(str.value()) : null;
    }

    // DataSonnet reports an exception of a function as an "Internal Error", with its message far down in a stack trace that
    // is a text. As an error of the script the message comes first.
    @Override
    public Val.Func makeSimpleFunc(List<String> names, Function<List<Val>, Val> eval) {
        return super.makeSimpleFunc(names, params -> {
            try {
                return eval.apply(params);
            } catch (RuntimeException e) {
                String message = e.getMessage() != null ? e.getMessage() : e.toString();
                throw CML.<RuntimeException> sneakyThrow(new Error(message, List$.MODULE$.empty(), Option.apply(e)));
            }
        });
    }

    // The errors of DataSonnet are checked exceptions, that its Scala code does not declare
    @SuppressWarnings("unchecked")
    private static <E extends Throwable> E sneakyThrow(Throwable e) throws E {
        throw (E) e;
    }

    // Like makeSimpleFunc, but the last parameter is optional and null when the call leaves it out
    private Val.Func makeFuncWithOptionalLastParam(
            List<String> names, Function<List<Val>, Val> eval) {
        Val.Func func = makeSimpleFunc(names, eval);
        List<Tuple3<String, Option<Expr>, Object>> args = new ArrayList<>(asJava(func.params().args()));
        int last = args.size() - 1;
        Tuple3<String, Option<Expr>, Object> param = args.get(last);
        args.set(last, new Tuple3<>(param._1(), Option.apply(new Expr.Null(0)), param._3()));
        return func.copy(func.defSiteScopes(), new Expr.Params(asScala(args).toIndexedSeq()), func.evalRhs(),
                (expr, scope, evalScope) -> Val.Null$.MODULE$);
    }

    private Val valFrom(Object obj, Val mediaType, DataFormatService dataformats) {
        if (isNull(mediaType)) {
            return valFrom(obj, dataformats);
        }
        String name = string(mediaType, "mediaType");
        MediaType type;
        try {
            type = MediaType.valueOf(name);
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("Invalid mediaType: " + name, e);
        }
        // a value that is already structured data (a Map or a List, for example after an unmarshal) has no text to parse
        if (obj == null || obj instanceof Document<?> || obj instanceof Map || obj instanceof Collection
                || type.equalsTypeAndSubtype(MediaTypes.APPLICATION_JAVA)) {
            return valFrom(obj, dataformats);
        }
        // read the text of the value (String, byte[], InputStream, ...) in the given format
        Exchange ex = exchange.get();
        if (obj instanceof StreamCache sc) {
            sc.reset();
        }
        String text = ex.getContext().getTypeConverter().tryConvertTo(String.class, ex, obj);
        if (obj instanceof StreamCache sc) {
            sc.reset();
        }
        if (text == null) {
            throw new IllegalArgumentException(
                    "Cannot read a value of type " + obj.getClass().getName() + " as " + type);
        }
        return valFrom(new DefaultDocument<>(text, type), dataformats);
    }

    private Val valFrom(Object obj, DataFormatService dataformats) {
        Document<?> doc;
        if (obj instanceof Document<?> document) {
            doc = document;
        } else {
            doc = new DefaultDocument<>(obj, MediaTypes.APPLICATION_JAVA);
        }

        try {
            return Materializer.reverse(dataformats.mandatoryRead(doc));
        } catch (PluginException e) {
            throw new IllegalStateException(e);
        }
    }
}
