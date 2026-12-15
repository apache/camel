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
package org.apache.camel.component.language;

import org.apache.camel.Exchange;
import org.apache.camel.spi.Metadata;

public final class LanguageConstants {

    /**
     * The script to evaluate for this message, as the script text or an org.apache.camel.Expression. Read only when
     * allowTemplateFromHeader is enabled. It takes precedence over the script of the endpoint, is never cached as the
     * script of the endpoint (also with cacheScript=true), and the header is removed after use. Text that starts with
     * resource:, classpath:, file:, http:, https:, ref: or bean: is loaded from that resource, and #name looks it up in
     * the Registry.
     */
    @Metadata(description = "The script to evaluate for this message, as the script text or an"
                            + " org.apache.camel.Expression. Read only when allowTemplateFromHeader is enabled. It takes"
                            + " precedence over the script of the endpoint, is never cached as the script of the endpoint"
                            + " (also with cacheScript=true), and the header is removed after use. Text that starts with"
                            + " resource:, classpath:, file:, http:, https:, ref: or bean: is loaded from that resource,"
                            + " and #name looks it up in the Registry.",
              javaType = "String or org.apache.camel.Expression")
    public static final String LANGUAGE_SCRIPT = Exchange.LANGUAGE_SCRIPT;

    private LanguageConstants() {
    }
}
