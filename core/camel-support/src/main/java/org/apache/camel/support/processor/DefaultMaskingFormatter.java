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
package org.apache.camel.support.processor;

import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.camel.CamelContext;
import org.apache.camel.spi.MaskingFormatter;
import org.apache.camel.util.SensitiveUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The {@link MaskingFormatter} that searches the specified keywords in the source and replace its value with mask
 * string.
 * <p>
 * The values of XML elements, JSON fields and key=value pairs are masked, anywhere in the source.
 * <p>
 * By default all the known secret keys from {@link SensitiveUtils#getSensitiveKeys()} are used. Custom keywords can be
 * added with the {@link #addKeyword(String)} method.
 * <p>
 * In addition to name-based masking, this formatter also masks URI userinfo passwords
 * ({@code scheme://user:password@host}) and PEM private-key blocks via
 * {@link SensitiveUtils#maskSensitiveValueShapes(String, String)}. Value-shape masking runs even when the keyword set
 * is empty (for example a custom formatter constructed with no sensitive key names), so embedded credentials in
 * connection strings are still redacted.
 */
public class DefaultMaskingFormatter implements MaskingFormatter {

    private static final Logger LOG = LoggerFactory.getLogger(DefaultMaskingFormatter.class);

    private final Set<String> keywords;
    private boolean maskKeyValue;
    private boolean maskXmlElement;
    private boolean maskJson;
    private String maskString = "xxxxx";
    private Pattern keyValueMaskPattern;
    private Pattern xmlElementMaskPattern;
    private Pattern jsonMaskPattern;

    public DefaultMaskingFormatter() {
        this(SensitiveUtils.getSensitiveKeys(), true, true, true);
    }

    public DefaultMaskingFormatter(CamelContext camelContext) {
        this.keywords = new TreeSet<>(SensitiveUtils.getSensitiveKeys());
        if (camelContext.getCamelContextExtension().getAdditionalSensitiveKeywords() != null) {
            for (String key : camelContext.getCamelContextExtension().getAdditionalSensitiveKeywords().split(",")) {
                key = key.toLowerCase(Locale.ROOT).trim();
                this.keywords.add(key);
            }
        }
        setMaskKeyValue(true);
        setMaskXmlElement(true);
        setMaskJson(true);

        initPatterns();
    }

    public DefaultMaskingFormatter(boolean maskKeyValue, boolean maskXml, boolean maskJson) {
        this(SensitiveUtils.getSensitiveKeys(), maskKeyValue, maskXml, maskJson);
    }

    public DefaultMaskingFormatter(Set<String> keywords, boolean maskKeyValue, boolean maskXmlElement, boolean maskJson) {
        this.keywords = new TreeSet<>(keywords);
        setMaskKeyValue(maskKeyValue);
        setMaskXmlElement(maskXmlElement);
        setMaskJson(maskJson);

        initPatterns();
    }

    /**
     * Adds a custom keyword for masking.
     */
    public void addKeyword(String keyword) {
        keywords.add(keyword);
        // recreate patterns as keywords changed
        initPatterns();
    }

    /**
     * Adds custom keywords for masking.
     */
    public void setCustomKeywords(Set<String> keywords) {
        this.keywords.addAll(keywords);
        // recreate patterns as keywords changed
        initPatterns();
    }

    /**
     * The string to use for replacement such as xxxxx
     */
    public String getMaskString() {
        return maskString;
    }

    /**
     * The string to use for replacement such as xxxxx
     */
    public void setMaskString(String maskString) {
        this.maskString = maskString;
    }

    @Override
    public String format(String source) {
        if (source == null || source.isEmpty()) {
            return source;
        }

        String answer = source;
        if (keywords != null && !keywords.isEmpty()) {
            String replacement = Matcher.quoteReplacement(maskString);
            // the text can have the formats in any mix, such as a message with a JSON body after some words, so apply all of
            // them, but skip a format when the text does not have the characters it cannot do without, as this is much
            // faster than its pattern
            if (maskXmlElement && xmlElementMaskPattern != null && answer.contains("</")) {
                answer = xmlElementMaskPattern.matcher(answer).replaceAll("$1" + replacement + "$3");
            }
            if (maskJson && jsonMaskPattern != null && answer.indexOf('"') != -1) {
                answer = jsonMaskPattern.matcher(answer).replaceAll("\"$1\"$2:$3\"" + replacement + "\"");
            }
            if (maskKeyValue && keyValueMaskPattern != null && answer.indexOf('=') != -1) {
                // key=value pairs, and the attributes in the XML tags
                answer = keyValueMaskPattern.matcher(answer).replaceAll("$1" + replacement);
            }
        }

        // Value-shape secrets (URI userinfo passwords, PEM private keys) are not name-based
        answer = SensitiveUtils.maskSensitiveValueShapes(answer, maskString);
        return answer;
    }

    public boolean isMaskKeyValue() {
        return maskKeyValue;
    }

    public void setMaskKeyValue(boolean maskKeyValue) {
        this.maskKeyValue = maskKeyValue;
    }

    public boolean isMaskXmlElement() {
        return maskXmlElement;
    }

    public void setMaskXmlElement(boolean maskXml) {
        this.maskXmlElement = maskXml;
    }

    public boolean isMaskJson() {
        return maskJson;
    }

    public void setMaskJson(boolean maskJson) {
        this.maskJson = maskJson;
    }

    protected void initPatterns() {
        if (maskKeyValue) {
            keyValueMaskPattern = createKeyValueMaskPattern(keywords);
        } else {
            keyValueMaskPattern = null;
        }
        if (maskXmlElement) {
            xmlElementMaskPattern = createXmlElementMaskPattern(keywords);
        } else {
            xmlElementMaskPattern = null;
        }
        if (maskJson) {
            jsonMaskPattern = createJsonMaskPattern(keywords);
        } else {
            jsonMaskPattern = null;
        }
    }

    protected Pattern createKeyValueMaskPattern(Set<String> keywords) {
        StringBuilder regex = createOneOfThemRegex(keywords);
        if (regex == null) {
            return null;
        }
        regex.insert(0, "([\\w]*(?:");
        regex.append(")[\\w]*[\\s]*?=[\\s]*?['\"]?)([^'\",]+)");

        if (LOG.isDebugEnabled()) {
            LOG.debug("KeyValue Pattern: {}", regex);
        }
        return Pattern.compile(regex.toString(), Pattern.CASE_INSENSITIVE);
    }

    protected Pattern createXmlElementMaskPattern(Set<String> keywords) {
        StringBuilder regex = createOneOfThemRegex(keywords);
        if (regex == null) {
            return null;
        }
        regex.insert(0, "(<([\\w]*(?:");
        regex.append(")[\\w]*)(?:[\\s][^>]*)?>[\\s]*?)(?:[\\S&&[^<]]+(?:\\s+[\\S&&[^<]]+)*?)([\\s]*?</\\2>)");

        if (LOG.isDebugEnabled()) {
            LOG.debug("XML Pattern: {}", regex);
        }
        return Pattern.compile(regex.toString(), Pattern.CASE_INSENSITIVE);
    }

    protected Pattern createJsonMaskPattern(Set<String> keywords) {
        StringBuilder regex = createOneOfThemRegex(keywords);
        if (regex == null) {
            return null;
        }
        regex.insert(0, "\\\"(");
        regex.append(")\\\"(\\s*?):(\\s*?)\\\"([^\"]*)\\\"");

        if (LOG.isDebugEnabled()) {
            LOG.debug("JSon Pattern: {}", regex);
        }
        return Pattern.compile(regex.toString(), Pattern.CASE_INSENSITIVE);
    }

    protected StringBuilder createOneOfThemRegex(Set<String> keywords) {
        StringBuilder regex = new StringBuilder(256);
        if (keywords == null || keywords.isEmpty()) {
            return null;
        }
        String[] strKeywords = keywords.toArray(new String[0]);
        regex.append(Pattern.quote(strKeywords[0]));
        if (strKeywords.length > 1) {
            for (int i = 1; i < strKeywords.length; i++) {
                regex.append('|');
                regex.append(Pattern.quote(strKeywords[i]));
            }
        }
        return regex;
    }
}
