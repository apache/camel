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
package org.apache.camel.component.jte;

import java.io.IOException;
import java.io.InputStream;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

import gg.jte.CodeResolver;
import org.apache.camel.CamelContext;
import org.apache.camel.support.ResourceHelper;
import org.apache.camel.util.IOHelper;

/**
 * To load JTE templates from Camel resources such as classpath
 */
public class JteCodeResolver implements CodeResolver {

    private final CamelContext camelContext;
    private final Map<String, String> headerTemplates = new ConcurrentHashMap<>();
    private final Map<String, String> pathMappings = new ConcurrentHashMap<>();
    private final Set<String> templatesWithoutCache = ConcurrentHashMap.newKeySet();
    private final Map<String, Version> versions = new ConcurrentHashMap<>();
    private final AtomicLong counter = new AtomicLong();

    public JteCodeResolver(CamelContext camelContext) {
        this.camelContext = camelContext;
    }

    public void addTemplateFromHeader(String name, String template) {
        if (name != null && template != null) {
            // resolve removes the entry, but the engine resolves a name only when it compiles it: after the first
            // exchange with a template, its text stays here (one copy per distinct template, as in the engine)
            headerTemplates.put(name, template);
        }
    }

    /**
     * Maps a template name to the resource URI (with a scheme, such as ref:myTemplate) that the template is loaded
     * from.
     */
    public void addPathMapping(String name, String uri) {
        if (name != null && uri != null) {
            // kept, as the template is loaded again after the engine cache is cleared, or when it changed
            pathMappings.put(name, uri);
        }
    }

    /**
     * The template of this name is loaded again whenever the engine renders it (contentCache=false), and compiled again
     * when it has changed.
     */
    public void addTemplateWithoutCache(String name) {
        if (name != null) {
            templatesWithoutCache.add(name);
        }
    }

    @Override
    public String resolve(String name) {
        String answer = headerTemplates.remove(name);
        if (answer == null) {
            answer = loadResource(name);
        }
        return answer;
    }

    @Override
    public long getLastModified(String name) {
        if (!templatesWithoutCache.contains(name)) {
            return 0;
        }
        // the engine compiles a template again when its last modified is newer than when it was compiled: a resource
        // has no last modified time, so load it and count up when its content is not the same as the last time
        String content = loadResource(name);
        return versions.compute(name, (k, v) -> v == null || !Objects.equals(v.content(), content)
                ? new Version(content, counter.incrementAndGet()) : v).number();
    }

    private String loadResource(String name) {
        String uri = pathMappings.getOrDefault(name, name);
        try {
            InputStream is = ResourceHelper.resolveResourceAsInputStream(camelContext, uri);
            if (is != null) {
                return IOHelper.loadText(is);
            }
        } catch (IOException e) {
            // ignore
        }
        return null;
    }

    private record Version(String content, long number) {
    }
}
