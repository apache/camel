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
package org.apache.camel.component.as2.api.util;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

import org.apache.camel.component.as2.api.AS2Header;
import org.apache.camel.component.as2.api.entity.Importance;
import org.apache.camel.util.ObjectHelper;
import org.apache.hc.core5.http.Header;
import org.apache.hc.core5.http.HeaderElement;
import org.apache.hc.core5.http.HttpMessage;
import org.apache.hc.core5.http.NameValuePair;
import org.apache.hc.core5.http.message.BasicHeader;
import org.apache.hc.core5.http.message.MessageSupport;
import org.apache.hc.core5.http.message.ParserCursor;
import org.apache.hc.core5.util.CharArrayBuffer;
import org.apache.hc.core5.util.Tokenizer;

public final class AS2HeaderUtils {

    public static class Parameter {
        private final String attribute;
        private final Importance importance;
        private final String[] values;

        public Parameter(String attribute, String importance, String[] values) {
            this.attribute = ObjectHelper.notNull(attribute, "attribute");
            this.importance = Importance.get(importance);
            this.values = values;
        }

        public String getAttribute() {
            return attribute;
        }

        public Importance getImportance() {
            return importance;
        }

        public String[] getValues() {
            return values;
        }

        @Override
        public String toString() {
            StringBuilder sb = new StringBuilder();
            sb.append(attribute);
            if (importance != null) {
                sb.append('=').append(importance);
            }
            if (values != null) {
                boolean first = true;
                for (String value : values) {
                    // without an importance the first value follows the '=': attribute=value, ...
                    sb.append(first && importance == null ? '=' : ',').append(value);
                    first = false;
                }
            }
            return sb.toString();
        }
    }

    private static final char PARAM_DELIMITER = ',';
    private static final char ELEM_DELIMITER = ';';
    private static final char NAME_VALUE_DELIMITER = '=';

    private static final Tokenizer TOKEN_PARSER = Tokenizer.INSTANCE;

    private static final Tokenizer.Delimiter TOKEN_DELIMS
            = Tokenizer.delimiters(NAME_VALUE_DELIMITER, PARAM_DELIMITER, ELEM_DELIMITER);
    private static final Tokenizer.Delimiter VALUE_DELIMS = Tokenizer.delimiters(PARAM_DELIMITER, ELEM_DELIMITER);

    private AS2HeaderUtils() {
    }

    public static Header createHeader(String headerName, String[]... elements) {
        StringBuilder sb = new StringBuilder();

        boolean firstElement = true;
        for (String[] element : elements) {
            if (element.length == 0) {
                continue;
            }
            if (firstElement) {
                firstElement = false;
            } else {
                sb.append(ELEM_DELIMITER);
            }
            sb.append(element[0]);
            if (element.length > 1) {
                sb.append(NAME_VALUE_DELIMITER).append(element[1]);
            }
        }
        return new BasicHeader(headerName, sb.toString());
    }

    public static Parameter parseParameter(final CharArrayBuffer buffer, final ParserCursor cursor) {
        ObjectHelper.notNull(buffer, "Char array buffer");
        ObjectHelper.notNull(cursor, "Parser cursor");

        final String name = TOKEN_PARSER.parseToken(buffer, cursor, TOKEN_DELIMS);
        if (cursor.atEnd()) {
            return new Parameter(name, null, null);
        }

        final int delim = buffer.charAt(cursor.getPos());
        cursor.updatePos(cursor.getPos() + 1);
        if (delim != NAME_VALUE_DELIMITER) {
            return new Parameter(name, null, null);
        }

        // RFC 4130 section 7.3: attribute=importance, value, ... where the importance is required or
        // optional. A sender that leaves the importance out sends attribute=value, ... instead: the
        // first token is then a value, not an importance to drop (CAMEL-28970).
        final String first = TOKEN_PARSER.parseValue(buffer, cursor, VALUE_DELIMS);
        String importance = null;
        List<String> values = new ArrayList<>();
        if (Importance.get(first) != null) {
            importance = first;
        } else if (!first.isEmpty()) {
            values.add(first);
        }

        while (!cursor.atEnd()) {
            final int delimiter = buffer.charAt(cursor.getPos());
            cursor.updatePos(cursor.getPos() + 1);
            if (delimiter == ELEM_DELIMITER) {
                // the next parameter starts here; it is not values of this one
                break;
            }
            String value = TOKEN_PARSER.parseValue(buffer, cursor, VALUE_DELIMS);
            if (!value.isEmpty()) {
                values.add(value);
            }
        }

        return new Parameter(name, importance, values.toArray(new String[0]));
    }

    public static String getParameterValue(Header[] headers, String headerName, String parameterName) {
        ObjectHelper.notNull(headers, "headers");
        ObjectHelper.notNull(headerName, "headerName");
        for (Header header : headers) {
            if (header.getName().equalsIgnoreCase(headerName)) {
                for (HeaderElement headerElement : MessageSupport.parseElements(header)) {
                    for (NameValuePair nameValuePair : headerElement.getParameters()) {
                        if (nameValuePair.getName().equalsIgnoreCase(parameterName)) {
                            return nameValuePair.getValue();
                        }
                    }
                }
            }
        }
        return null;
    }

    public static void addAuthorizationHeader(HttpMessage message, String userName, String password, String accessToken) {
        if (userName != null && password != null) {
            message.addHeader(AS2Header.AUTHORIZATION,
                    ("Basic " + Base64.getEncoder()
                            .encodeToString((userName + ":" + password).getBytes(StandardCharsets.UTF_8))));
        } else if (accessToken != null) {
            message.addHeader(AS2Header.AUTHORIZATION, "Bearer " + accessToken);
        }
    }
}
