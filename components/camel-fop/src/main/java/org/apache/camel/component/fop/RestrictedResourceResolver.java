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
package org.apache.camel.component.fop;

import java.io.IOException;
import java.io.OutputStream;
import java.net.URI;

import org.apache.fop.apps.io.ResourceResolverFactory;
import org.apache.xmlgraphics.io.Resource;
import org.apache.xmlgraphics.io.ResourceResolver;
import org.apache.xmlgraphics.io.TempResourceURIGenerator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * A {@link ResourceResolver} that does not load the external file, HTTP or HTTPS resources that a rendered document
 * references through {@code fo:external-graphic}, {@code pdf:embedded-file} or images inside an inline SVG, nor the
 * resources that a configuration file names, such as custom fonts, a PDF/A output profile or hyphenation.
 * <p>
 * Apache FOP resolves inline {@code data:} resources before a resolver is consulted, and the temporary files that the
 * rendering itself writes use the {@code tmp:} scheme, so both of those keep working. Every other reference is declined
 * with an {@link IOException}, which FOP logs: a referenced image is then left out of the document, while a referenced
 * {@code pdf:embedded-file} or a resource named by the configuration makes the rendering fail. This resolver is
 * installed on the {@code FopFactory} that camel-fop builds itself; it is not used when the endpoint is given a custom
 * {@code fopFactory} or when {@code allowExternalResources} is set.
 */
final class RestrictedResourceResolver implements ResourceResolver {

    private static final Logger LOG = LoggerFactory.getLogger(RestrictedResourceResolver.class);

    private final ResourceResolver delegate = ResourceResolverFactory.createDefaultResourceResolver();

    @Override
    public Resource getResource(URI uri) throws IOException {
        if (TempResourceURIGenerator.isTempURI(uri)) {
            return delegate.getResource(uri);
        }
        throw declined(uri);
    }

    @Override
    public OutputStream getOutputStream(URI uri) throws IOException {
        if (TempResourceURIGenerator.isTempURI(uri)) {
            return delegate.getOutputStream(uri);
        }
        throw declined(uri);
    }

    private static IOException declined(URI uri) {
        LOG.warn("Not loading the external resource {} referenced by the rendered document or the FOP configuration."
                 + " Set allowExternalResources=true on the fop endpoint to load it.",
                uri);
        return new IOException("Loading external resources is disabled on the fop endpoint: " + uri);
    }
}
