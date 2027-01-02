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
package org.apache.camel.maven.packaging;

import java.util.regex.Pattern;

import org.apache.camel.tooling.model.ApiMethodModel;
import org.apache.camel.tooling.model.ApiModel;

public final class MvelHelper {

    public static final MvelHelper INSTANCE = new MvelHelper();

    private static final Pattern CURLY_BRACKET_ESCAPE = Pattern.compile("(\\{[a-zA-Z0-9]+?)\\}");

    private static final Pattern URL_ESCAPE = Pattern.compile("(?<!href=\")(http(:?s)?://|(:?s)?ftp(?:s)?://)");

    private static final Pattern ASTERISK_ESCAPE = Pattern.compile("\\\\?\\*");
    private static final Pattern HASH_TOKEN_ESCAPE = Pattern.compile("#([a-zA-Z0-9]+)#");
    private static final Pattern PIPE_ESCAPE = Pattern.compile("(?<!\\\\)\\|");

    private MvelHelper() {
        // utility class
    }

    public static String escape(final String raw) {
        if (raw == null) {
            return null;
        }

        final String escapedCurlyBrackets = CURLY_BRACKET_ESCAPE.matcher(raw).replaceAll("\\\\$1\\}");

        // the templates render the escaped text inside table cells, where a bare pipe starts a new cell;
        // pipes the description already escapes are left alone
        final String escapedPipes = PIPE_ESCAPE.matcher(escapedCurlyBrackets).replaceAll("\\\\|");

        // a token such as #name# is not highlighted text; this is before the star, as its character reference has a hash
        final String escapedHashes = HASH_TOKEN_ESCAPE.matcher(escapedPipes).replaceAll("&#35;$1&#35;");

        // a star is a wildcard and not bold text; it is a character reference, as Asciidoctor renders the backslash of
        // \* when the star would not have started bold text
        final String escapedStars = ASTERISK_ESCAPE.matcher(escapedHashes).replaceAll("&#42;");

        return URL_ESCAPE.matcher(escapedStars).replaceAll("\\\\$1");
    }

    /**
     * Escapes a text that is not in a table, where a pipe is a plain character.
     */
    public static String escapeText(final String raw) {
        return raw == null ? null : CURLY_BRACKET_ESCAPE.matcher(raw).replaceAll("\\\\$1\\}");
    }

    public static String componentName(String scheme) {
        String text = SchemaHelper.dashToCamelCase(scheme);
        // first char should be upper cased
        return Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }

    public static String formatSignature(String signature) {
        signature = signature.replace('$', '.');
        return signature + ";";
    }

    public static String apiMethodAlias(ApiModel api, ApiMethodModel method) {
        String name = method.getName();
        for (String alias : api.getAliases()) {
            int pos = alias.indexOf('=');
            String pattern = alias.substring(0, pos);
            String aliasMethod = alias.substring(pos + 1);
            // match ignore case
            if (Pattern.compile(pattern, Pattern.CASE_INSENSITIVE).matcher(name).matches()) {
                return aliasMethod;
            }
        }
        // empty if no alias
        return "";
    }

    public static String producerOrConsumer(ApiModel api) {
        if (api.isConsumerOnly()) {
            return "Consumer";
        } else if (api.isProducerOnly()) {
            return "Producer";
        }
        return "Both";
    }

}
