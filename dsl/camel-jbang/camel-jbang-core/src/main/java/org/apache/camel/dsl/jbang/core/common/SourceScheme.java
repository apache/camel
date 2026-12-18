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

package org.apache.camel.dsl.jbang.core.common;

import java.util.Arrays;
import java.util.Locale;

/**
 * Supported set of file resource and URL schemes that may be used to resolve a resource (e.g. source file).
 */
public enum SourceScheme {

    GIST("https://gist.github", true),
    GITHUB("https://github.com/", true),
    RAW_GITHUB("https://raw.githubusercontent.com/", true),
    FILE,
    CLASSPATH,
    HTTP(true),
    HTTPS(true),
    UNKNOWN;

    private final String uri;
    private final boolean remote;

    SourceScheme() {
        this(false);
    }

    SourceScheme(boolean remote) {
        this(null, remote);
    }

    SourceScheme(String uri, boolean remote) {
        this.uri = uri;
        this.remote = remote;
    }

    public boolean isRemote() {
        return remote;
    }

    /**
     * Try to resolve source scheme from given file path URL. Checks for special GIST and GITHUB endpoint URLs. By
     * default, uses unknown scheme usually leads to loading resource from file system.
     *
     * @param  path
     * @return
     */
    public static SourceScheme fromUri(String path) {
        return Arrays.stream(values())
                .filter(scheme -> path.startsWith(scheme.name().toLowerCase(Locale.US) + ":") ||
                        (scheme.uri != null && path.startsWith(scheme.uri)))
                .findFirst()
                .orElse(UNKNOWN); // use file as default scheme
    }

    /**
     * The scheme of a file, such as classpath or github, or null for a file without scheme. A single letter is the
     * drive of a path on Windows (C:\work\route.camel.yaml), not a scheme (CAMEL-28392).
     *
     * @param  name the file, as given by the user
     * @return      the scheme without the colon, or null for a path on the file system
     */
    public static String getScheme(String name) {
        int pos = name.indexOf(':');
        return pos > 1 ? name.substring(0, pos) : null;
    }

    /**
     * If any strip scheme prefix from given name.
     *
     * @param  name
     * @return
     */
    public static String onlyName(String name) {
        for (SourceScheme scheme : values()) {
            if (name.startsWith(scheme.name().toLowerCase(Locale.US) + ":")) {
                return name.substring(scheme.name().length() + 1);
            }
        }

        return name;
    }
}
